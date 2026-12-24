package org.haruyq.mediasystems.items.instrument.client;

import org.haruyq.mediasystems.platform.MsMath;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.AudioFormat;

import org.haruyq.mediasystems.SableCompat;
import org.haruyq.mediasystems.api.audio.client.SpatialAudio;
import org.haruyq.mediasystems.api.media.Speakers;
import org.haruyq.mediasystems.audio.AudioSourceNode;
import org.haruyq.mediasystems.audio.SpatialAudioClient;
import org.haruyq.mediasystems.audio.SpatialAudioMixer;
import org.haruyq.mediasystems.blocks.keyboard.a88mkii.KeyboardFeature;
import org.haruyq.mediasystems.blocks.keyboard.a88mkii.client.KeyboardAudio;
import org.haruyq.mediasystems.blocks.keyboard.a88mkii.synth.Synth;
import org.haruyq.mediasystems.items.instrument.InstrumentState;
import org.haruyq.mediasystems.items.instrument.WearableInstruments.Kind;
import org.haruyq.mediasystems.pedalboard.LiveOutputTracker;
import org.haruyq.mediasystems.pedalboard.PedalNetworkSnapshot.ResolvedRig;
import org.haruyq.mediasystems.pedalboard.client.PedalClientState;
import org.haruyq.mediasystems.pedalboard.dsp.PedalChainDsp;
import org.haruyq.mediasystems.playback.CmsStream;
import org.haruyq.mediasystems.playback.StreamPump;
import org.haruyq.mediasystems.stream.EmitterRange;
import org.haruyq.mediasystems.stream.Streams;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import static org.haruyq.mediasystems.items.instrument.InstrumentState.*;

final class WearableAudio {
    private static final int MAX_FALLBACK_SPEAKERS = 4;
    /** Wide guitar monitor dispersion so standing beside/behind a nearby speaker keeps distortion & wah harmonics crisp. */
    private static final SpatialAudio.Directivity RIG_SPEAKER_DIRECTIVITY =
            new SpatialAudio.Directivity(165f, 280f, 0.50f, 5500f);

    @Nullable private Synth synth;
    @Nullable private Emitter emitter;
    @Nullable private InstrumentVoices voices;
    @Nullable private GuitarSound guitar;

    // Electric rig speaker outputs (used by Stratocaster and shielded Keytar).
    @Nullable private AudioSourceNode spatialNode;
    private final Map<BlockPos, SpatialAudioMixer.VirtualSpeaker> spatialSpeakers = new HashMap<>();
    private final Map<BlockPos, RigSpeakerEmitter> fallbackSpeakers = new HashMap<>();
    private final PedalChainDsp keytarChain = new PedalChainDsp();
    private final double[] keytarStereo = new double[2];
    private volatile ResolvedRig keytarRig = ResolvedRig.DISCONNECTED;

    GuitarSound guitar() {
        if (guitar == null) guitar = new GuitarSound();
        return guitar;
    }

    private InstrumentVoices voices() {
        if (voices == null) voices = new InstrumentVoices();
        return voices;
    }

    void tick(Player player, InstrumentState notes, boolean powered) {
        var mc = Minecraft.getInstance();
        if (notes.kind == Kind.STRATOCASTER) {
            guitar().refreshRig(player);
        } else if (notes.kind == Kind.KEYTAR) {
            keytarRig = PedalClientState.resolveForPlayer(player.level(), player.getUUID());
        }

        if (!powered || mc.options.getSoundSourceVolume(SoundSource.MASTER) == 0
                || mc.options.getSoundSourceVolume(SoundSource.RECORDS) == 0) {
            stopEmitter();
            closeRigOutputs(mc);
            return;
        }

        if (notes.kind == Kind.STRATOCASTER) {
            ensureGuitarAcousticEmitter(mc, player, notes);
            tickRigSpeakers(mc, player, guitar().rig(), true);
            return;
        }

        if (notes.kind == Kind.KEYTAR && keytarRig.connected()) {
            // Keytar plugged into a shield cable routes its synth through pedals -> speakers.
            if (emitter != null) {
                emitter.end();
                mc.getSoundManager().stop(emitter);
                emitter = null;
            }
            if (synth == null) {
                var font = KeyboardAudio.bank(mc);
                if (font != null) {
                    synth = new Synth(font);
                    send(Synth.PROGRAM, notes.program(), 0);
                    for (int msg : notes.snapshot()) message(notes, msg, notes.breath());
                }
            }
            if (synth != null) {
                tickRigSpeakers(mc, player, keytarRig, false);
            }
            return;
        }

        closeRigOutputs(mc);
        if (emitter != null && !emitter.isStopped()
                && (mc.getSoundManager().isActive(emitter) || System.nanoTime() - emitter.started < 1_000_000_000L)) return;
        if (emitter != null) stopEmitter();
        var font = KeyboardAudio.bank(mc);
        if (font == null || player != mc.player && notes.kind.model == null && !notes.sounding()) return;
        synth = new Synth(font);
        send(Synth.PROGRAM, notes.program(), 0);
        if (notes.kind == Kind.MELODICA) {
            send(Synth.CONTROL, Synth.EXPRESSION, notes.breath());
            send(Synth.CONTROL, Synth.REVERB_SEND, 0);
        }
        if (notes.kind.model != null) {
            voices().update(notes, 0, System.nanoTime());
        } else {
            for (int message : notes.snapshot()) message(notes, message, notes.breath());
        }
        emitter = new Emitter(player, synth, notes.kind.model == null ? null : voices, null);
        mc.getSoundManager().play(emitter);
    }

    private void ensureGuitarAcousticEmitter(Minecraft mc, Player player, InstrumentState notes) {
        if (emitter != null && !emitter.isStopped()
                && (mc.getSoundManager().isActive(emitter) || System.nanoTime() - emitter.started < 1_000_000_000L)) {
            return;
        }
        if (emitter != null) {
            emitter.end();
            mc.getSoundManager().stop(emitter);
            emitter = null;
        }
        guitar().update(notes, 0, System.nanoTime());
        emitter = new Emitter(player, null, null, guitar);
        mc.getSoundManager().play(emitter);
    }

    private void tickRigSpeakers(Minecraft mc, Player player, ResolvedRig rig, boolean isGuitar) {
        Level level = player.level();
        if (!rig.audibleElectrically() || mc.gameRenderer == null) {
            closeRigOutputs(mc);
            return;
        }
        Vec3 ear = mc.gameRenderer.getMainCamera().getPosition();
        double reach = EmitterRange.DEFAULT_RANGE;
        List<LiveOutputTracker.Output> nearOutputs = rig.outputs().stream()
                .filter(o -> SableCompat.toBlockSpace(level, o.pos(), ear).distanceTo(o.origin()) <= reach + EmitterRange.DROP_MARGIN)
                .toList();
        if (nearOutputs.isEmpty()) {
            closeRigOutputs(mc);
            return;
        }

        if (SpatialAudioClient.isActive()) {
            if (!fallbackSpeakers.isEmpty()) {
                fallbackSpeakers.values().forEach(s -> { s.end(); mc.getSoundManager().stop(s); });
                fallbackSpeakers.clear();
            }
            if (spatialNode == null) {
                float[] lBuf = new float[2048];
                float[] rBuf = new float[2048];
                spatialNode = AudioSourceNode.callback((interleaved, frames) -> {
                    int remaining = frames, offset = 0;
                    while (remaining > 0) {
                        int chunk = Math.min(remaining, 2048);
                        int aligned = Math.max(Synth.BLOCK, (chunk / Synth.BLOCK) * Synth.BLOCK);
                        int take = Math.min(chunk, aligned);
                        if (isGuitar && guitar != null) {
                            guitar.renderElectric(lBuf, rBuf, aligned);
                        } else {
                            renderKeytarElectric(lBuf, rBuf, aligned);
                        }
                        for (int i = 0; i < take; i++) {
                            interleaved[(offset + i) * 2] = lBuf[i];
                            interleaved[(offset + i) * 2 + 1] = rBuf[i];
                        }
                        offset += take;
                        remaining -= take;
                    }
                    return frames;
                });
            }
            Map<BlockPos, LiveOutputTracker.Output> wanted = new HashMap<>();
            for (var out : nearOutputs) wanted.put(out.pos(), out);
            spatialSpeakers.entrySet().removeIf(entry -> {
                if (wanted.containsKey(entry.getKey())) return false;
                SpatialAudioClient.removeInternalSpeaker(entry.getValue());
                return true;
            });
            for (var out : nearOutputs) {
                Vec3 world = SableCompat.toWorld(level, out.pos(), out.origin());
                Vec3 dir = out.aim().map(a -> {
                    Vec3 diff = SableCompat.toWorld(level, out.pos(), out.origin().add(a)).subtract(world);
                    return diff.lengthSqr() > 1e-6 ? diff.normalize() : a;
                }).orElse(new Vec3(0, 0, 1));
                SpatialAudio.Directivity dirProfile = out.aim().isPresent()
                        ? RIG_SPEAKER_DIRECTIVITY : SpatialAudio.Directivity.OMNI;
                Speakers.Channel channel = switch (out.channel()) {
                    case LEFT -> Speakers.Channel.LEFT;
                    case RIGHT -> Speakers.Channel.RIGHT;
                    case MIX -> Speakers.Channel.MIX;
                };
                double dist = SableCompat.toBlockSpace(level, out.pos(), ear).distanceTo(out.origin());
                float distGain = out.volume() * SpatialAudioMixer.physicalDistanceGain((float) dist, (float) reach);
                SpatialAudioMixer.VirtualSpeaker sp = spatialSpeakers.get(out.pos());
                if (sp == null) {
                    sp = SpatialAudioClient.addInternalSpeaker(
                            spatialNode, world, dir, dirProfile, channel, SoundSource.RECORDS,
                            1f, (float) reach + 8f, true, true, true);
                    spatialSpeakers.put(out.pos(), sp);
                } else {
                    sp.updateTransform(world, dir);
                    sp.setDirectivity(dirProfile);
                    sp.setChannel(channel);
                }
                sp.setCustomDistanceGain(distGain);
            }
            return;
        }

        // Standard OpenAL fallback: drive the nearest connected speaker(s).
        closeSpatial();
        List<LiveOutputTracker.Output> chosen = nearOutputs.stream()
                .sorted(Comparator.comparingDouble(o -> SableCompat.toBlockSpace(level, o.pos(), ear).distanceTo(o.origin())))
                .limit(MAX_FALLBACK_SPEAKERS).toList();
        // Keep only the single closest speaker pulling audio directly (prevents multi-thread synth races).
        LiveOutputTracker.Output primary = chosen.get(0);
        fallbackSpeakers.entrySet().removeIf(entry -> {
            if (entry.getKey().equals(primary.pos()) && mc.getSoundManager().isActive(entry.getValue())) {
                entry.getValue().updateTarget(level, primary);
                return false;
            }
            entry.getValue().end();
            mc.getSoundManager().stop(entry.getValue());
            return true;
        });
        if (!fallbackSpeakers.containsKey(primary.pos())) {
            var sp = new RigSpeakerEmitter(level, primary, isGuitar ? guitar : null, this);
            fallbackSpeakers.put(primary.pos(), sp);
            mc.getSoundManager().play(sp);
        }
    }

    private void renderKeytarElectric(float[] outL, float[] outR, int frames) {
        Synth s = synth;
        ResolvedRig rig = keytarRig;
        if (s == null || !rig.audibleElectrically()) {
            java.util.Arrays.fill(outL, 0, frames, 0);
            java.util.Arrays.fill(outR, 0, frames, 0);
            return;
        }
        s.render(outL, outR, 0, frames / Synth.BLOCK);
        keytarChain.configureRig(rig.stages());
        for (int i = 0; i < frames; i++) {
            outL[i] *= 0.7f;
            outR[i] *= 0.7f;
        }
        keytarChain.processBlock(outL, outR, frames);
        for (int i = 0; i < frames; i++) {
            outL[i] = MsMath.clamp(outL[i], -1f, 1f);
            outR[i] = MsMath.clamp(outR[i], -1f, 1f);
        }
    }

    void message(InstrumentState notes, int message, int beforeBreath) {
        if (notes.kind == Kind.STRATOCASTER) {
            guitar().update(notes, message, System.nanoTime());
            return;
        }
        if (notes.kind.model != null) {
            voices().update(notes, message, System.nanoTime());
            return;
        }
        if (synth == null) return;
        int number = first(message), value = second(message);
        switch (command(message)) {
            case NOTE -> {
                if (notes.kind == Kind.KEYTAR || notes.breath() > 0) send(Synth.NOTE_ON, number, value);
            }
            case PROGRAM -> send(Synth.PROGRAM, notes.program(), 0);
            case BEND -> send(Synth.BEND, number, value);
            case CONTROL -> {
                if (number == RELEASE_KEYS) {
                    send(Synth.CONTROL, Synth.RESET_CONTROLLERS, 0);
                    send(Synth.CONTROL, Synth.ALL_SOUND_OFF, 0);
                    send(Synth.BEND, 0, 64);
                } else if (number == SUSTAIN) send(Synth.CONTROL, Synth.SUSTAIN_PEDAL, value);
                else if (number == BREATH) breath(notes, beforeBreath);
            }
        }
    }

    private void breath(InstrumentState notes, int before) {
        send(Synth.CONTROL, Synth.EXPRESSION, notes.breath());
        if (notes.breath() == 0) send(Synth.CONTROL, Synth.ALL_SOUND_OFF, 0);
        else if (before == 0) {
            for (int note = notes.kind.first; note <= notes.kind.last(); note++) {
                int velocity = notes.velocity(note);
                if (velocity > 0) send(Synth.NOTE_ON, note, velocity);
            }
        }
    }

    private void send(int command, int first, int second) {
        if (synth != null) synth.send(Synth.message(command, 0, first, second));
    }

    void stop() {
        stopEmitter();
        closeRigOutputs(Minecraft.getInstance());
        guitar = null;
    }

    private void stopEmitter() {
        if (emitter != null) {
            emitter.end();
            Minecraft.getInstance().getSoundManager().stop(emitter);
            emitter = null;
        }
        synth = null;
        voices = null;
    }

    private void closeSpatial() {
        spatialSpeakers.values().forEach(SpatialAudioClient::removeInternalSpeaker);
        spatialSpeakers.clear();
        if (spatialNode != null) {
            spatialNode.close();
            spatialNode = null;
        }
    }

    private void closeRigOutputs(Minecraft mc) {
        closeSpatial();
        if (!fallbackSpeakers.isEmpty()) {
            fallbackSpeakers.values().forEach(s -> { s.end(); mc.getSoundManager().stop(s); });
            fallbackSpeakers.clear();
        }
    }

    private static final class Emitter extends AbstractTickableSoundInstance
            implements org.haruyq.mediasystems.playback.CustomAudioStreamSound {
        private final Player player;
        @Nullable private final Synth synth;
        final long started = System.nanoTime();
        @Nullable final InstrumentVoices voices;
        @Nullable final GuitarSound guitar;

        Emitter(Player player, @Nullable Synth synth, @Nullable InstrumentVoices voices, @Nullable GuitarSound guitar) {
            super(KeyboardFeature.PLAYED.get(), SoundSource.RECORDS, SoundInstance.createUnseededRandom());
            this.player = player;
            this.synth = synth;
            this.voices = voices;
            this.guitar = guitar;
            volume = guitar != null ? .45f : .75f;
            tick();
        }

        void end() { stop(); }
        @Override public boolean canStartSilent() { return true; }
        @Override public void tick() {
            if (!player.isAlive() || player.isRemoved() || player.level() != Minecraft.getInstance().level) {
                stop();
                return;
            }
            var at = SableCompat.eye(player, 1).add(0, -.45, 0);
            x = at.x;
            y = at.y;
            z = at.z;
        }

        @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean looping) {
            return CompletableFuture.completedFuture(new LiveStream(synth, this));
        }
    }

    private static final class LiveStream implements CmsStream {
        private static final AudioFormat MONO = new AudioFormat(Synth.RATE, 16, 1, true, false);
        private static final int CAPACITY = 2048;
        @Nullable private final Synth synth;
        private final Emitter emitter;
        private final float[] left = new float[CAPACITY], right = new float[CAPACITY];
        private final ByteBuffer pcm = ByteBuffer.allocateDirect(CAPACITY * 2).order(ByteOrder.LITTLE_ENDIAN);
        private final Runnable refill = this::restart;
        private int source = -1, frames = 256;

        LiveStream(@Nullable Synth synth, Emitter emitter) {
            this.synth = synth;
            this.emitter = emitter;
            StreamPump.live(refill);
        }

        @Override public AudioFormat getFormat() { return MONO; }
        @Override public int bufferBytes(int vanillaBytes) { return frames * 2; }
        @Override public boolean needsFastRefill() { return true; }
        @Override public boolean advancesWhilePaused() { return true; }

        @Override public long attach(int source, long deviceNow) {
            this.source = source;
            long context = ALC10.alcGetCurrentContext();
            if (context != 0) {
                int hz = ALC10.alcGetInteger(ALC10.alcGetContextsDevice(context), ALC10.ALC_REFRESH);
                if (hz > 0) frames = MsMath.clamp((Synth.RATE * 3 / (8 * hz) + Synth.BLOCK - 1) / Synth.BLOCK
                        * Synth.BLOCK, 256, CAPACITY);
            }
            return 0;
        }

        @Override public ByteBuffer read(int bytes) {
            if (emitter.guitar != null) {
                emitter.guitar.renderAcoustic(left, frames);
                pcm.clear();
                for (int i = 0; i < frames; i++) pcm.putShort((short) Math.round(MsMath.clamp(left[i], -1, 1) * 32767));
                return pcm.flip();
            }
            if (emitter.voices == null) {
                synth.render(left, right, 0, frames / Synth.BLOCK);
            } else {
                for (int start = 0; start < frames; start += Synth.BLOCK) {
                    emitter.voices.nextBlock(synth);
                    synth.render(left, right, start, 1);
                }
            }
            pcm.clear();
            for (int frame = 0; frame < frames; frame++) {
                pcm.putShort((short) Math.round(MsMath.clamp((left[frame] + right[frame]) * .7f, -1, 1) * 32767));
            }
            return pcm.flip();
        }

        private void restart() {
            if (source >= 0 && !emitter.isStopped() && AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE) == AL10.AL_STOPPED) {
                AL10.alSourcePlay(source);
            }
        }

        @Override public void close() { StreamPump.ended(refill); }
    }

    /** OpenAL fallback emitter positioned at a connected speaker mouth for electric guitar / shielded keytar output. */
    private static final class RigSpeakerEmitter extends AbstractTickableSoundInstance
            implements org.haruyq.mediasystems.playback.CustomAudioStreamSound {
        private Level level;
        private LiveOutputTracker.Output target;
        @Nullable private final GuitarSound guitar;
        private final WearableAudio owner;

        RigSpeakerEmitter(Level level, LiveOutputTracker.Output target, @Nullable GuitarSound guitar, WearableAudio owner) {
            super(KeyboardFeature.PLAYED.get(), SoundSource.RECORDS, SoundInstance.createUnseededRandom());
            this.level = level;
            this.target = target;
            this.guitar = guitar;
            this.owner = owner;
            attenuation = Attenuation.NONE;
            updateTarget(level, target);
        }

        void updateTarget(Level level, LiveOutputTracker.Output target) {
            this.level = level;
            this.target = target;
            tick();
        }

        void end() { stop(); }
        @Override public boolean canStartSilent() { return true; }

        @Override public void tick() {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != level || mc.gameRenderer == null) {
                stop();
                return;
            }
            Vec3 world = SableCompat.toWorld(level, target.pos(), target.origin());
            x = world.x;
            y = world.y;
            z = world.z;
            Vec3 ear = SableCompat.toBlockSpace(level, target.pos(), mc.gameRenderer.getMainCamera().getPosition());
            double reach = EmitterRange.DEFAULT_RANGE;
            double dist = ear.distanceTo(target.origin());
            float gain = (float) (target.volume() * MsMath.clamp(1 - dist / reach, 0, 1)
                    * new Streams.Sound(target.origin(), target.aim(), target.channel(), target.pos()).directivity(ear));
            volume = Math.max(0.0001f, gain);
        }

        @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean looping) {
            return CompletableFuture.completedFuture(new SpeakerStream(this));
        }
    }

    private static final class SpeakerStream implements CmsStream {
        private static final AudioFormat MONO = new AudioFormat(Synth.RATE, 16, 1, true, false);
        private static final int CAPACITY = 2048;
        private final RigSpeakerEmitter emitter;
        private final float[] left = new float[CAPACITY], right = new float[CAPACITY];
        private final ByteBuffer pcm = ByteBuffer.allocateDirect(CAPACITY * 2).order(ByteOrder.LITTLE_ENDIAN);
        private final Runnable refill = this::restart;
        private int source = -1, frames = 256;

        SpeakerStream(RigSpeakerEmitter emitter) {
            this.emitter = emitter;
            StreamPump.live(refill);
        }

        @Override public AudioFormat getFormat() { return MONO; }
        @Override public int bufferBytes(int vanillaBytes) { return frames * 2; }
        @Override public boolean needsFastRefill() { return true; }
        @Override public boolean advancesWhilePaused() { return true; }

        @Override public long attach(int source, long deviceNow) {
            this.source = source;
            long context = ALC10.alcGetCurrentContext();
            if (context != 0) {
                int hz = ALC10.alcGetInteger(ALC10.alcGetContextsDevice(context), ALC10.ALC_REFRESH);
                if (hz > 0) frames = MsMath.clamp((Synth.RATE * 3 / (8 * hz) + Synth.BLOCK - 1) / Synth.BLOCK
                        * Synth.BLOCK, 256, CAPACITY);
            }
            return 0;
        }

        @Override public ByteBuffer read(int bytes) {
            if (emitter.guitar != null) {
                emitter.guitar.renderElectric(left, right, frames);
            } else {
                emitter.owner.renderKeytarElectric(left, right, frames);
            }
            Streams.Channel ch = emitter.target.channel();
            pcm.clear();
            for (int i = 0; i < frames; i++) {
                float sample = switch (ch) {
                    case LEFT -> left[i];
                    case RIGHT -> right[i];
                    case MIX -> (left[i] + right[i]) * .5f;
                };
                pcm.putShort((short) Math.round(MsMath.clamp(sample, -1, 1) * 32767));
            }
            return pcm.flip();
        }

        private void restart() {
            if (source >= 0 && !emitter.isStopped() && AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE) == AL10.AL_STOPPED) {
                AL10.alSourcePlay(source);
            }
        }

        @Override public void close() { StreamPump.ended(refill); }
    }
}
