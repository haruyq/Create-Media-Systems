package org.haruyq.createmediasystems.playback;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.haruyq.createmediasystems.api.audio.client.AcousticZones.RoomProfile;
import org.haruyq.createmediasystems.api.audio.client.SpatialAudio.Directivity;
import org.haruyq.createmediasystems.api.media.Speakers;
import org.haruyq.createmediasystems.audio.AcousticDsp;
import org.haruyq.createmediasystems.audio.AcousticProbe;
import org.haruyq.createmediasystems.audio.AudioSourceNode;
import org.haruyq.createmediasystems.audio.MasterAudioOutput;
import org.haruyq.createmediasystems.audio.SpatialAudioMixer;
import org.haruyq.createmediasystems.stream.Streams;
import org.junit.jupiter.api.Test;

import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that separate LEFT and RIGHT VLC streams sharing one {@link VlcAudio} stay locked to
 * 0-sample phase alignment in {@link SpatialAudioMixer} even when one side starts late (after walking
 * away and returning) or pauses & resumes via Tier 0 virtualization.
 */
final class VlcSpatialSyncTest {

    @Test
    void lateJoiningAndResumedRightChannelLocksToZeroSampleOffset() throws Exception {
        long[] vlcClockMicros = { 10_000_000L };
        VlcAudio vlc = new VlcAudio(new MediaTaps(() -> vlcClockMicros[0]), () -> vlcClockMicros[0]);

        SpatialAudioMixer mixer = new SpatialAudioMixer();
        mixer.configure(16, 8, false, 40f, 0f);
        mixer.setListenerPose(Vec3.ZERO, new Vec3(0, 0, -1), new Vec3(1, 0, 0));
        mixer.setAcousticSnapshot(new AcousticProbe.Snapshot(Vec3.ZERO, RoomProfile.OUTDOOR, new AcousticProbe.EarlyTap[0], 0));

        AudioSourceNode nodeL = AudioSourceNode.pushStream(false);
        AudioSourceNode nodeR = AudioSourceNode.pushStream(false);

        // Place L hard left (-X) and R hard right (+X) at identical distances (5m)
        mixer.addSpeaker(nodeL, new Vec3(-5, 0, 0), new Vec3(1, 0, 0), Directivity.OMNI,
                Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 64f, false, false, true);
        mixer.addSpeaker(nodeR, new Vec3(5, 0, 0), new Vec3(-1, 0, 0), Directivity.OMNI,
                Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 64f, false, false, true);
        mixer.updateSchedule(null, true);

        CmsStream streamL = (CmsStream) vlc.open(Streams.Channel.LEFT);
        CmsStream streamR = null;

        int block = MasterAudioOutput.BLOCK_FRAMES; // 480 frames = 10 ms
        int chunk = 960; // 20 ms
        long outLatencyMicros = 30_000L;
        // VLC delivers decoded stereo audio ~240 ms ahead of vlcClockMicros
        long vlcProducePts = vlcClockMicros[0] + 20_000L;
        long sampleIndex = 0;

        float[] outL = new float[block], outR = new float[block];
        float[] recL = new float[block * 30];
        float[] recR = new float[block * 30];
        int recCursor = 0;

        // Run 120 blocks (1.2 s):
        // - Blocks 0..34  : ONLY LEFT is open (simulating walking out of range of the far RIGHT speaker)
        // - Block 35      : RIGHT joins late on the same VlcAudio (simulating returning!)
        // - Blocks 70..84 : RIGHT is virtualized by Tier 0 (paused), then resumes at block 85
        // - Blocks 90..119: Record rendered stereo L & R and verify 0-sample cross-correlation lag!
        for (int b = 0; b < 120; b++) {
            // Feed VLC stereo audio (a sharp repeating chirp/impulse pattern every 240 samples -> unambiguous lag!)
            while (vlcProducePts < vlcClockMicros[0] + 240_000L) {
                byte[] stereo = new byte[block * 4];
                for (int i = 0; i < block; i++) {
                    long sIdx = sampleIndex++;
                    // Distinct broadband click + 440 Hz tone every 240 samples (5 ms)
                    double v = Math.sin(2.0 * Math.PI * 440.0 * sIdx / Pcm.RATE) * 0.35;
                    if (sIdx % 960 < 12) {
                        v += 0.55 * Math.cos(Math.PI * (sIdx % 960) / 12.0);
                    }
                    short s16 = (short) Math.round(Math.clamp(v, -1.0, 1.0) * 30000.0);
                    int off = i * 4;
                    stereo[off] = (byte) s16;
                    stereo[off + 1] = (byte) (s16 >> 8);
                    stereo[off + 2] = (byte) s16;
                    stereo[off + 3] = (byte) (s16 >> 8);
                }
                vlc.offer(stereo, block, vlcProducePts);
                vlcProducePts += block * 1_000_000L / Pcm.RATE;
            }

            if (b == 35) {
                streamR = (CmsStream) vlc.open(Streams.Channel.RIGHT);
            }
            if (b == 70) {
                nodeR.setVirtualized(true);
                streamR.onSpatialVirtualized();
            }
            if (b == 85) {
                nodeR.setVirtualized(false);
            }

            pumpNode(mixer, nodeL, streamL, chunk, outLatencyMicros);
            if (streamR != null && !nodeR.isVirtualized()) {
                pumpNode(mixer, nodeR, streamR, chunk, outLatencyMicros);
            }

            mixer.renderBlock(outL, outR, block);
            vlcClockMicros[0] += block * 1_000_000L / Pcm.RATE;

            if (b >= 90 && recCursor + block <= recL.length) {
                System.arraycopy(outL, 0, recL, recCursor, block);
                System.arraycopy(outR, 0, recR, recCursor, block);
                recCursor += block;
            }
        }

        // Compute normalized cross-correlation over [-480, +480] sample lags (+/- 10 ms)
        int bestLag = 0;
        double bestCorr = Double.NEGATIVE_INFINITY;
        double energyL = 0, energyR = 0;
        for (int i = 480; i < recCursor - 480; i++) {
            energyL += recL[i] * recL[i];
            energyR += recR[i] * recR[i];
        }
        assertTrue(energyL > 1.0 && energyR > 1.0, "Both L and R must be strongly audible after rejoin");

        for (int lag = -480; lag <= 480; lag++) {
            double dot = 0;
            for (int i = 480; i < recCursor - 480; i++) {
                dot += recL[i] * recR[i + lag];
            }
            if (dot > bestCorr) {
                bestCorr = dot;
                bestLag = lag;
            }
        }
        double normCorr = bestCorr / Math.sqrt(energyL * energyR);
        System.out.printf("Late-joined & post-virtualization L/R sync: bestLag=%d samples (%.3f ms), corr=%.4f%n",
                bestLag, bestLag * 1000.0 / AcousticDsp.SAMPLE_RATE, normCorr);

        // Allow at most +/- 1 sample (ITD is symmetric for -5m vs +5m -> exact 0-sample lag!)
        assertEquals(0, bestLag, "L and R channels must be locked to 0-sample phase after late join & virtualization resume");
        assertTrue(normCorr > 0.98, "L and R waveforms must match closely (corr=" + normCorr + ")");

        streamL.close();
        if (streamR != null) streamR.close();
        nodeL.close();
        nodeR.close();
    }

    private static void pumpNode(SpatialAudioMixer mixer, AudioSourceNode node, CmsStream stream,
                                 int chunkFrames, long outLatencyMicros) throws Exception {
        byte[] tmp = new byte[chunkFrames * 2];
        for (int c = 0; c < 3; c++) {
            int queued = node.queuedFrames();
            if (queued >= 2880) return;
            long playFrame = node.nextWriteMasterFrame(mixer.masterRenderedFrames());
            long masterFrame = Math.max(0L, playFrame - queued);
            stream.setSpatialClock(masterFrame, queued, outLatencyMicros);
            ByteBuffer buf = stream.read(chunkFrames * 2);
            if (buf == null || !buf.hasRemaining()) return;
            buf.order(ByteOrder.LITTLE_ENDIAN);
            int frames = buf.remaining() / 2;
            buf.get(tmp, 0, frames * 2);
            node.pushMonoS16(tmp, 0, frames);
        }
    }
}
