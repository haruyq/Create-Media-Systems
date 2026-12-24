package org.haruyq.mediasystems.blocks.piano.pxs1100we.client;

import org.haruyq.mediasystems.platform.MsMath;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import javax.sound.sampled.AudioFormat;

import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.haruyq.mediasystems.SableCompat;
import org.haruyq.mediasystems.api.audio.client.SpatialAudio;
import org.haruyq.mediasystems.api.media.Speakers;
import org.haruyq.mediasystems.audio.AudioSourceNode;
import org.haruyq.mediasystems.audio.SpatialAudioClient;
import org.haruyq.mediasystems.audio.SpatialAudioMixer;
import org.haruyq.mediasystems.blocks.keyboard.a88mkii.synth.Synth;
import org.haruyq.mediasystems.blocks.piano.grand.client.GrandPianoSampler;
import org.haruyq.mediasystems.blocks.piano.grand.client.PianoClient;
import org.haruyq.mediasystems.blocks.piano.pxs1100we.KeyboardBlockEntity;
import org.haruyq.mediasystems.blocks.piano.pxs1100we.PxS1100Feature;
import org.haruyq.mediasystems.blocks.piano.pxs1100we.KeyboardMidi;
import org.haruyq.mediasystems.blocks.piano.pxs1100we.KeyboardPackets.Frame;
import org.haruyq.mediasystems.blocks.piano.pxs1100we.KeyboardPackets.Output;
import org.haruyq.mediasystems.blocks.piano.pxs1100we.KeyboardPackets.Routing;
import org.haruyq.mediasystems.blocks.piano.pxs1100we.KeyboardSettings;
import org.haruyq.mediasystems.playback.AudibleTimeline;
import org.haruyq.mediasystems.playback.CmsStream;
import org.haruyq.mediasystems.playback.StreamPump;
import org.haruyq.mediasystems.stream.EmitterRange;
import org.haruyq.mediasystems.stream.Streams.Channel;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;

final class KeyboardAudio implements AutoCloseable {
    private static final int SCORE_FRAMES = KeyboardSynth.RATE / 20, SLOTS = 16;
    private static final int MAX_LIVE_FRAMES = 19 * Synth.BLOCK;
    private static final int DEVICE_HEADROOM_FRAMES = KeyboardSynth.RATE * 6 / 1000;
    private static final int QUEUED_BUFFERS = 4;
    private static final int MAX_PENDING = 64;
    private static final AudioFormat MONO = new AudioFormat(KeyboardSynth.RATE, 16, 1, true, false);

    private record Change(KeyboardSettings settings, boolean reset, List<KeyboardMidi> events) {}
    private record SpeakerKey(@Nullable BlockPos pos, Channel channel) {}

    private static final class StereoStart {
        final long cursor;
        long deviceTime;

        StereoStart(long cursor) { this.cursor = cursor; }

        long attach(long now, long delay) {
            if (now == 0) return 0;
            if (deviceTime == 0) deviceTime = now + delay;
            return Math.max(deviceTime, now);
        }
    }

    private final String font;
    private final int polyphony;
    private final int framesPerBuffer;
    private final byte[][] stereo;
    private int liveFrames = KeyboardSynth.FRAMES_PER_BUFFER;
    private final ArrayDeque<Change> changes = new ArrayDeque<>();
    private final Map<SpeakerKey, Speaker> speakers = new LinkedHashMap<>();
    @Nullable private AudioSourceNode spatialNode;
    private final Map<SpeakerKey, SpatialAudioMixer.VirtualSpeaker> spatialSpeakers = new LinkedHashMap<>();
    @Nullable private final PonderScore.Cursor score;
    @Nullable private final AudibleTimeline audible;
    private final int scoreStart;
    @Nullable private volatile GrandPianoSampler grand;
    private boolean preparingGrand;
    private volatile KeyboardSynth synth;
    private volatile boolean closed;
    private Frame frame;
    private int volume;
    private long rendered;

    KeyboardAudio(KeyboardSettings settings, Frame frame) {
        this(settings, frame, null, 0);
    }

    KeyboardAudio(KeyboardSettings settings, Frame frame, @Nullable PonderScore score, int startFrame) {
        font = settings.font;
        polyphony = settings.polyphony;
        this.frame = frame;
        this.score = score == null ? null : score.cursor();
        audible = score == null ? null : new AudibleTimeline(KeyboardSynth.RATE);
        framesPerBuffer = score == null ? KeyboardSynth.FRAMES_PER_BUFFER : SCORE_FRAMES;
        stereo = new byte[SLOTS][(score == null ? MAX_LIVE_FRAMES : SCORE_FRAMES) * 4];
        scoreStart = startFrame;
        volume = score == null ? settings.volume : 127;
        if (score != null) return;
        KeyboardSoundbank.synth(font, polyphony).whenComplete((loaded, error) -> {
            if (error != null) {
                LogUtils.getLogger().warn("Could not start keyboard audio", error);
                return;
            }
            synchronized (this) {
                if (!closed) synth = loaded;
            }
        });
    }

    boolean matches(KeyboardSettings settings) { return font.equals(settings.font) && polyphony == settings.polyphony; }

    synchronized void update(KeyboardSettings settings, @Nullable List<KeyboardMidi> initial, List<KeyboardMidi> events,
            Supplier<List<KeyboardMidi>> snapshot) {
        volume = settings.volume;
        if (synth != null) synth.prepare(settings);
        int pending = changes.size() + (synth == null ? 0 : synth.queuedBatches());
        if (initial != null || pending >= MAX_PENDING) {
            changes.clear();
            changes.add(new Change(settings, true, initial == null ? snapshot.get() : initial));
            var remaining = initial != null ? events : events.stream().filter(KeyboardMidi::metronome).toList();
            if (!remaining.isEmpty()) changes.add(new Change(settings, false, remaining));
        } else {
            if (events.isEmpty() && !changes.isEmpty() && changes.getLast().events.isEmpty() && !changes.getLast().reset) changes.removeLast();
            changes.add(new Change(settings, false, events));
        }
    }

    void tick(Minecraft mc, Frame frame, Routing routing) {
        this.frame = frame;
        if (closed) return;
        if (score == null) {
            if (synth == null) return;
        } else if (!prepareGrand()) {
            return;
        }
        var sounds = mc.getSoundManager();
        if (mc.options.getSoundSourceVolume(SoundSource.RECORDS) == 0 || mc.options.getSoundSourceVolume(SoundSource.MASTER) == 0) {
            stop();
            return;
        }
        Map<SpeakerKey, Output> desired = new LinkedHashMap<>();
        if (routing.external()) {
            for (var output : routing.outputs()) desired.put(new SpeakerKey(output.pos(), output.sound().channel()), output);
        } else {
            desired.put(new SpeakerKey(null, Channel.LEFT), null);
            desired.put(new SpeakerKey(null, Channel.RIGHT), null);
        }
        if (score == null && SpatialAudioClient.isActive()) {
            if (!speakers.isEmpty()) {
                speakers.values().forEach(speaker -> speaker.end(sounds));
                speakers.clear();
            }
            if (spatialNode == null) {
                byte[][] scratch = { new byte[MAX_LIVE_FRAMES * 4] };
                spatialNode = AudioSourceNode.callback((interleaved, frames) -> {
                    int renderFrames = (frames / Synth.BLOCK) * Synth.BLOCK;
                    if (renderFrames <= 0) return 0;
                    if (scratch[0].length < renderFrames * 4) {
                        scratch[0] = new byte[renderFrames * 4];
                    }
                    synchronized (KeyboardAudio.this) {
                        if (closed || synth == null) return 0;
                        while (!changes.isEmpty()) {
                            var next = changes.removeFirst();
                            synth.apply(next.settings, next.reset, next.events);
                        }
                        synth.read(scratch[0], renderFrames);
                    }
                    byte[] pcm = scratch[0];
                    for (int i = 0; i < renderFrames; i++) {
                        int off = i * 4;
                        interleaved[i * 2] = sample(pcm, off) * (1f / 32768f);
                        interleaved[i * 2 + 1] = sample(pcm, off + 2) * (1f / 32768f);
                    }
                    for (int i = renderFrames; i < frames; i++) {
                        interleaved[i * 2] = 0f;
                        interleaved[i * 2 + 1] = 0f;
                    }
                    return frames;
                });
            }
            spatialSpeakers.entrySet().removeIf(entry -> {
                if (desired.containsKey(entry.getKey())) return false;
                SpatialAudioClient.removeInternalSpeaker(entry.getValue());
                return true;
            });
            Vec3 ear = mc.gameRenderer.getMainCamera().getPosition();
            double volScale = KeyboardAudio.this.volume / 127.0;
            desired.forEach((key, output) -> {
                Vec3 at;
                Vec3 dir = new Vec3(0, 0, 1);
                SpatialAudio.Directivity dirProfile = SpatialAudio.Directivity.OMNI;
                float distGain;
                float maxRange;
                if (output != null && mc.level != null) {
                    var emitter = output.sound();
                    var local = SableCompat.toRenderBlockSpace(mc.level, output.pos(), ear);
                    at = SableCompat.toRenderWorld(mc.level, output.pos(), emitter.origin());
                    if (emitter.aim().isPresent()) {
                        Vec3 aimWorld = SableCompat.toRenderWorld(mc.level, output.pos(),
                                emitter.origin().add(emitter.aim().get())).subtract(at);
                        if (aimWorld.lengthSqr() > 1e-6) dir = aimWorld.normalize();
                        dirProfile = SpatialAudio.Directivity.PA_SPEAKER;
                    }
                    double dist = local.distanceTo(emitter.origin());
                    maxRange = (float) (EmitterRange.PHYSICAL_REACH + EmitterRange.DROP_MARGIN);
                    distGain = (float) (volScale * output.volume()
                            * SpatialAudioMixer.physicalDistanceGain((float) dist, (float) EmitterRange.PHYSICAL_REACH));
                } else {
                    at = key.channel() == Channel.LEFT ? frame.left() : frame.right();
                    double distance = at.distanceTo(ear);
                    double edge = MsMath.clamp((KeyboardBlockEntity.AUDIBLE_RANGE - distance) / 8, 0, 1);
                    distGain = (float) (volScale * .78 * edge / (1 + distance * distance / 144));
                    maxRange = (float) KeyboardBlockEntity.AUDIBLE_RANGE + 8f;
                }
                Speakers.Channel apiCh = switch (key.channel()) {
                    case LEFT -> Speakers.Channel.LEFT;
                    case RIGHT -> Speakers.Channel.RIGHT;
                    case MIX -> Speakers.Channel.MIX;
                };
                SpatialAudioMixer.VirtualSpeaker sp = spatialSpeakers.get(key);
                if (sp == null) {
                    sp = SpatialAudioClient.addInternalSpeaker(
                            spatialNode, at, dir, dirProfile, apiCh, SoundSource.RECORDS,
                            1f, maxRange, true, true, true);
                    spatialSpeakers.put(key, sp);
                } else {
                    sp.updateTransform(at, dir);
                    sp.setDirectivity(dirProfile);
                    sp.setChannel(apiCh);
                    sp.setMaxRange(maxRange);
                }
                sp.setCustomDistanceGain(distGain);
            });
            return;
        }
        stopSpatial();
        speakers.entrySet().removeIf(entry -> {
            if (desired.containsKey(entry.getKey())) return false;
            entry.getValue().end(sounds);
            return true;
        });

        long now = System.nanoTime();
        var start = new StereoStart(cursor());
        desired.forEach((key, output) -> {
            var speaker = speakers.get(key);
            if (speaker != null && !speaker.ended && (sounds.isActive(speaker) || now - speaker.started < 1_000_000_000)) {
                speaker.output = output;
                return;
            }
            if (speaker != null) speaker.end(sounds);
            var next = new Speaker(key.channel(), output, start, now);
            speakers.put(key, next);
            sounds.play(next);
        });
    }

    private synchronized long cursor() { return rendered; }

    int audibleFrame(long now) {
        double seconds = audible == null ? -1 : audible.seconds(now);
        return seconds < 0 ? -1 : (int) (seconds * KeyboardSynth.RATE + 1e-6);
    }

    private boolean prepareGrand() {
        if (grand != null) return true;
        if (preparingGrand) return false;
        var sampler = PianoClient.sampler(KeyboardSynth.RATE, framesPerBuffer);
        if (sampler == null) return false;
        if (scoreStart == 0) {
            grand = sampler;
            return true;
        }
        preparingGrand = true;
        CompletableFuture.runAsync(() -> {
            // Recreate the string and pedal state at a seek without adding any new strikes.
            var scratch = new byte[framesPerBuffer * 4];
            for (int frame = 0; frame < scoreStart && !closed; frame += framesPerBuffer) {
                renderScore(sampler, scratch, frame, Math.min(framesPerBuffer, scoreStart - frame));
            }
            if (!closed) grand = sampler;
        }, Util.backgroundExecutor()).exceptionally(error -> {
            LogUtils.getLogger().warn("Could not seek the Ponder performance", error);
            return null;
        });
        return false;
    }

    private void renderScore(GrandPianoSampler sampler, byte[] buffer, int frame, int count) {
        int end = frame + count, offset = 0;
        while (frame < end) {
            score.advance(frame, cue -> sampler.accept(cue.events()));
            int next = Math.min(end, score.nextFrame());
            int frames = next - frame;
            sampler.render(buffer, offset, frames);
            offset += frames * 4;
            frame = next;
        }
    }

    private synchronized void read(Channel channel, Mono pcm) throws IOException {
        var out = pcm.samples;
        out.clear();
        int frames = score == null ? liveFrames : framesPerBuffer;
        if (closed || pcm.closed) {
            for (int i = 0; i < frames; i++) out.putShort((short) 0);
        } else {
            long index = Math.max(pcm.cursor, rendered - SLOTS + 1);
            if (index >= rendered) {
                var buffer = stereo[(int) (rendered % SLOTS)];
                if (score == null) {
                    while (!changes.isEmpty()) {
                        var next = changes.removeFirst();
                        synth.apply(next.settings, next.reset, next.events);
                    }
                    synth.read(buffer, frames);
                } else {
                    renderScore(grand, buffer, scoreStart + (int) (rendered * framesPerBuffer), framesPerBuffer);
                }
                rendered++;
            }
            if (audible != null && channel == Channel.LEFT) {
                audible.queue((scoreStart + index * framesPerBuffer) / (double) KeyboardSynth.RATE, framesPerBuffer);
            }
            byte[] chunk = stereo[(int) (index % SLOTS)];
            if (channel == Channel.MIX) {
                for (int i = 0; i < frames * 4; i += 4) {
                    int left = sample(chunk, i), right = sample(chunk, i + 2);
                    out.putShort((short) ((left + right) / 2));
                }
            } else {
                for (int i = channel == Channel.LEFT ? 0 : 2; i < frames * 4; i += 4) out.put(chunk[i]).put(chunk[i + 1]);
            }
            pcm.cursor = index + 1;
        }
        out.flip();
    }

    private static short sample(byte[] chunk, int offset) {
        return (short) ((chunk[offset] & 255) | chunk[offset + 1] << 8);
    }

    private void stopSpatial() {
        spatialSpeakers.values().forEach(SpatialAudioClient::removeInternalSpeaker);
        spatialSpeakers.clear();
        if (spatialNode != null) {
            spatialNode.close();
            spatialNode = null;
        }
    }

    private void stop() {
        stopSpatial();
        var sounds = Minecraft.getInstance().getSoundManager();
        speakers.values().forEach(speaker -> speaker.end(sounds));
        speakers.clear();
    }

    @Override public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
            changes.clear();
            if (audible != null) audible.close();
        }
        stop();
    }

    private final class Speaker extends AbstractTickableSoundInstance
            implements org.haruyq.mediasystems.playback.CustomAudioStreamSound {
        private final Channel channel;
        private final StereoStart start;
        private final long started;
        @Nullable private Output output;
        private volatile boolean ended;

        Speaker(Channel channel, @Nullable Output output, StereoStart start, long started) {
            super(PxS1100Feature.SYNTH.get(), SoundSource.RECORDS, SoundInstance.createUnseededRandom());
            this.channel = channel;
            this.output = output;
            this.start = start;
            this.started = started;
            attenuation = Attenuation.NONE;
            tick();
        }

        @Override public boolean canStartSilent() { return true; }

        void end(SoundManager sounds) {
            ended = true;
            stop();
            sounds.stop(this);
        }

        @Override public WeighedSoundEvents resolve(SoundManager manager) {
            var resolved = super.resolve(manager);
            if (resolved != null && sound != SoundManager.EMPTY_SOUND && sound != SoundManager.INTENTIONALLY_EMPTY_SOUND
                    && !sound.shouldStream()) {
                sound = org.haruyq.mediasystems.client.MsClientCompat.createSound(sound.getLocation(), sound.getVolume(),
                        sound.getPitch(), sound.getWeight(), sound.getType(), true, false, sound.getAttenuationDistance());
            }
            return resolved;
        }

        @Override public void tick() {
            if (closed) {
                stop();
                return;
            }
            var mc = Minecraft.getInstance();
            Vec3 ear = mc.gameRenderer.getMainCamera().getPosition();
            Vec3 at;
            double gain;
            if (output != null && mc.level != null) {
                var emitter = output.sound();
                var local = SableCompat.toRenderBlockSpace(mc.level, output.pos(), ear);
                at = SableCompat.toRenderWorld(mc.level, output.pos(), emitter.origin());
                gain = EmitterRange.at(output.volume()).gain(output.pos(), emitter.origin(), local) * emitter.directivity(local);
            } else {
                at = channel == Channel.LEFT ? frame.left() : frame.right();
                double distance = at.distanceTo(ear);
                double edge = MsMath.clamp((KeyboardBlockEntity.AUDIBLE_RANGE - distance) / 8, 0, 1);
                gain = .78 * edge / (1 + distance * distance / 144);
            }
            x = at.x;
            y = at.y;
            z = at.z;
            volume = (float) (KeyboardAudio.this.volume / 127.0 * gain);
        }

        @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean looping) {
            return CompletableFuture.completedFuture(new Mono(this));
        }
    }

    private final class Mono implements CmsStream {
        private final Speaker speaker;
        private final ByteBuffer samples = ByteBuffer.allocateDirect((score == null ? MAX_LIVE_FRAMES : SCORE_FRAMES) * 2)
                .order(ByteOrder.LITTLE_ENDIAN);
        private final Runnable resume = this::resumeAfterUnderrun;
        private int source;
        private long cursor;
        private boolean closed;

        Mono(Speaker speaker) {
            this.speaker = speaker;
            cursor = speaker.start.cursor;
        }
        @Override public AudioFormat getFormat() { return MONO; }
        @Override public long attach(int source, long now) {
            if (score == null) {
                this.source = source;
                synchronized (KeyboardAudio.this) {
                    long context = ALC10.alcGetCurrentContext();
                    int refresh = context == 0 ? 0 : ALC10.alcGetInteger(ALC10.alcGetContextsDevice(context), ALC10.ALC_REFRESH);
                    if (rendered == 0 && refresh > 0) {
                        int period = KeyboardSynth.RATE / refresh;
                        int queued = period + Math.max(period / 2, DEVICE_HEADROOM_FRAMES);
                        // Whole synth blocks, and so whole buffers of it.
                        liveFrames = MsMath.clamp(MsMath.ceilDiv(queued, QUEUED_BUFFERS * Synth.BLOCK) * Synth.BLOCK,
                                framesPerBuffer, MAX_LIVE_FRAMES);
                    }
                }
                StreamPump.live(resume);
            }
            long at = speaker.start.attach(now, score == null ? 4_000_000 : 32_000_000);
            if (audible != null && speaker.channel == Channel.LEFT) audible.attach(source, at);
            return at;
        }
        @Override public int bufferBytes(int vanillaBytes) { return (score == null ? liveFrames : framesPerBuffer) * 2; }
        @Override public boolean needsFastRefill() { return score != null; }
        @Override public ByteBuffer read(int size) throws IOException {
            KeyboardAudio.this.read(speaker.channel, this);
            return samples;
        }

        private void resumeAfterUnderrun() {
            if (!closed && !speaker.ended && !KeyboardAudio.this.closed && !Minecraft.getInstance().isPaused()
                    && AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE) == AL10.AL_STOPPED
                    && AL10.alGetSourcei(source, AL10.AL_BUFFERS_QUEUED) > 0) {
                AL10.alSourcePlay(source);
            }
        }

        @Override public void close() {
            closed = true;
            if (score == null) {
                speaker.ended = true;
                StreamPump.ended(resume);
            }
        }
    }
}
