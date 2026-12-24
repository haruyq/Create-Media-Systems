package org.haruyq.mediasystems.amp.nam;

import org.haruyq.mediasystems.platform.MsMath;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import org.haruyq.mediasystems.playback.Pcm;

/**
 * Loads mono or stereo RIFF {@code .wav} cabinet impulse responses (16/24/32-bit PCM and 32-bit IEEE float),
 * resamples cleanly to 48 kHz via Catmull-Rom cubic interpolation when needed, trims to 4096 taps (~85 ms)
 * with a short fade-out taper, and normalizes energy so swapping real cabinet IRs preserves consistent loudness.
 */
public final class WavIrLoader {
    public static final int TARGET_RATE = Pcm.RATE; // 48,000 Hz
    public static final int MAX_TAPS = 4096;

    private WavIrLoader() {
    }

    public static float[] load(Path path) throws IOException {
        return parse(Files.readAllBytes(path));
    }

    public static float[] load(InputStream stream) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        stream.transferTo(bos);
        return parse(bos.toByteArray());
    }

    public static float[] parse(byte[] bytes) throws IOException {
        if (bytes.length < 44) {
            throw new IOException("WAV IR file too short: " + bytes.length + " bytes");
        }
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (buf.getInt(0) != 0x46464952 || buf.getInt(8) != 0x45564157) { // "RIFF" ... "WAVE"
            throw new IOException("Invalid WAV header (expected RIFF/WAVE)");
        }

        int audioFormat = -1;
        int channels = 0;
        int sampleRate = 0;
        int bitsPerSample = 0;
        int dataOffset = -1;
        int dataSize = 0;

        int pos = 12;
        while (pos + 8 <= bytes.length) {
            int chunkId = buf.getInt(pos);
            int chunkSize = buf.getInt(pos + 4);
            pos += 8;
            if (chunkSize < 0 || pos + chunkSize > bytes.length) {
                chunkSize = Math.max(0, bytes.length - pos);
            }
            if (chunkId == 0x20746D66 && chunkSize >= 16) { // "fmt "
                audioFormat = buf.getShort(pos) & 0xFFFF;
                channels = buf.getShort(pos + 2) & 0xFFFF;
                sampleRate = buf.getInt(pos + 4);
                bitsPerSample = buf.getShort(pos + 14) & 0xFFFF;
                // Handle WAVE_FORMAT_EXTENSIBLE (0xFFFE)
                if (audioFormat == 0xFFFE && chunkSize >= 40) {
                    audioFormat = buf.getShort(pos + 24) & 0xFFFF;
                }
            } else if (chunkId == 0x61746164) { // "data"
                dataOffset = pos;
                dataSize = chunkSize;
                break;
            }
            pos += chunkSize + (chunkSize & 1);
        }

        if (audioFormat < 0 || dataOffset < 0 || channels <= 0 || sampleRate <= 0) {
            throw new IOException("WAV IR missing fmt or data chunk");
        }
        if (audioFormat != 1 && audioFormat != 3) {
            throw new IOException("Unsupported WAV format tag: " + audioFormat + " (expected PCM=1 or IEEE_FLOAT=3)");
        }

        int bytesPerSample = bitsPerSample / 8;
        int frameBytes = bytesPerSample * channels;
        if (frameBytes <= 0) {
            throw new IOException("Invalid WAV bitsPerSample=" + bitsPerSample);
        }
        int numFrames = Math.min(dataSize / frameBytes, sampleRate * 2); // Cap at 2 seconds before resampling
        if (numFrames <= 0) {
            throw new IOException("WAV IR contains zero audio frames");
        }

        float[] mono = new float[numFrames];
        int p = dataOffset;
        for (int f = 0; f < numFrames; f++) {
            double sum = 0.0;
            for (int c = 0; c < channels; c++) {
                sum += readSample(buf, p, audioFormat, bitsPerSample);
                p += bytesPerSample;
            }
            mono[f] = (float) (sum / channels);
        }

        if (sampleRate != TARGET_RATE) {
            mono = resampleCubic(mono, sampleRate, TARGET_RATE);
        }

        if (mono.length > MAX_TAPS) {
            float[] trimmed = new float[MAX_TAPS];
            System.arraycopy(mono, 0, trimmed, 0, MAX_TAPS);
            // Smooth 64-sample cosine taper at tail so truncation never clicks or rings
            int fade = Math.min(64, MAX_TAPS / 4);
            for (int i = 0; i < fade; i++) {
                double w = 0.5 * (1.0 + Math.cos(Math.PI * (i + 1) / (fade + 1)));
                trimmed[MAX_TAPS - fade + i] *= (float) w;
            }
            mono = trimmed;
        }

        normalizeEnergy(mono);
        return mono;
    }

    /** Writes a 48 kHz mono 24-bit PCM RIFF WAV file (used by the built-in cabinet IR generator). */
    public static byte[] encodeWav24(float[] samples, int sampleRate) {
        int dataBytes = samples.length * 3;
        ByteBuffer buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(0x46464952); // "RIFF"
        buf.putInt(36 + dataBytes);
        buf.putInt(0x45564157); // "WAVE"
        buf.putInt(0x20746D66); // "fmt "
        buf.putInt(16);
        buf.putShort((short) 1); // PCM
        buf.putShort((short) 1); // Mono
        buf.putInt(sampleRate);
        buf.putInt(sampleRate * 3); // ByteRate
        buf.putShort((short) 3); // BlockAlign
        buf.putShort((short) 24); // BitsPerSample
        buf.putInt(0x61746164); // "data"
        buf.putInt(dataBytes);
        for (float s : samples) {
            int v = (int) Math.round(MsMath.clamp(s, -1.0f, 1.0f) * 8388607.0);
            buf.put((byte) (v & 0xFF));
            buf.put((byte) ((v >>> 8) & 0xFF));
            buf.put((byte) ((v >>> 16) & 0xFF));
        }
        return buf.array();
    }

    private static double readSample(ByteBuffer buf, int off, int format, int bits) throws IOException {
        if (format == 3 && bits == 32) {
            return buf.getFloat(off);
        }
        if (format == 1) {
            return switch (bits) {
                case 16 -> buf.getShort(off) / 32768.0;
                case 24 -> {
                    int b0 = buf.get(off) & 0xFF;
                    int b1 = buf.get(off + 1) & 0xFF;
                    int b2 = buf.get(off + 2); // sign-extended
                    int val = (b2 << 16) | (b1 << 8) | b0;
                    yield val / 8388608.0;
                }
                case 32 -> buf.getInt(off) / 2147483648.0;
                default -> throw new IOException("Unsupported PCM bit depth: " + bits);
            };
        }
        throw new IOException("Unsupported WAV encoding: fmt=" + format + " bits=" + bits);
    }

    /** Catmull-Rom cubic resampling with tap-density scaling (matches NAM linear.cpp _resample_impulse_response). */
    public static float[] resampleCubic(float[] input, double srcRate, double dstRate) {
        double ratio = dstRate / srcRate;
        int outLen = Math.max(1, (int) Math.ceil(input.length * ratio));
        float[] out = new float[outLen];
        double densityScale = srcRate / dstRate;
        for (int i = 0; i < outLen; i++) {
            double pos = (i == 0) ? 0.0 : i / ratio;
            int idx = (int) Math.floor(pos);
            double x = pos - idx;
            double p0 = sampleAt(input, idx - 1);
            double p1 = sampleAt(input, idx);
            double p2 = sampleAt(input, idx + 1);
            double p3 = sampleAt(input, idx + 2);
            double val = p1 + 0.5 * x * (p2 - p0 + x * (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3
                    + x * (3.0 * (p1 - p2) + p3 - p0)));
            out[i] = (float) (val * densityScale);
        }
        return out;
    }

    private static double sampleAt(float[] arr, int i) {
        return (i < 0 || i >= arr.length) ? 0.0 : arr[i];
    }

    private static void normalizeEnergy(float[] ir) {
        double sumSq = 0.0;
        for (float v : ir) sumSq += (double) v * v;
        if (sumSq < 1e-12) return;
        // Unit L2 energy (~0 dB passband loudness for broadband guitar signals)
        double scale = 1.0 / Math.sqrt(sumSq);
        for (int i = 0; i < ir.length; i++) ir[i] *= (float) scale;
    }
}
