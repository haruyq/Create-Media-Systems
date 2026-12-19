package org.haruyq.createmediasystems.playback;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import javax.sound.sampled.AudioFormat;

import org.haruyq.createmediasystems.client.Reports;
import org.haruyq.createmediasystems.stream.MediaKind;
import org.haruyq.createmediasystems.stream.StreamFeature;
import org.haruyq.createmediasystems.stream.Streams;

import org.jetbrains.annotations.Nullable;

import com.mojang.logging.LogUtils;

import net.minecraft.Util;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Plays a {@link StreamSpec} natively on this client (see NativeAudio and LiveFeeds).
 */
public final class StreamSound extends AbstractTickableSoundInstance {
    /**
     * Ticks to fade from silence to full volume and back: a stream fades in as it starts and as its volume rises,
     * and out before it stops for the listener leaving (getting off a train), so nothing cuts in or off.
     */
    private static final int FADE_TICKS = 20;
    /** How often (ticks) a stream the engine had no channel for asks again, after the first tick (see waitingForChannel). */
    private static final int CHANNEL_RETRY_TICKS = 20;

    private final StreamSpec spec;
    /** When the server said to play: a stream joining mid-way catches up on its own start-up delay from here. */
    private final long requestedAt = System.nanoTime();
    /**
     * The server's word to play, which a source's stream waits for once loaded (see NativeAudio#open); null for one
     * that plays at once (an announcement, a portable emitter).
     */
    @Nullable
    private final CompletableFuture<NativeAudio.Go> go;
    private int ticksWithoutReason;
    private boolean seenPresent;
    private int ticksPlayed = Math.floorMod(System.identityHashCode(this), SoundPhysicsCompat.INTERVAL_TICKS);
    private final SoundPhysicsCompat soundPhysics = new SoundPhysicsCompat();
    /** Ticks since it was made, so one that keeps being dropped at once isn't started again every tick. */
    private int age;
    /** The engine asked for its audio, which it does only once it has a channel for it (see waitingForChannel). */
    private boolean requested;
    private int channelWaits;
    // Written on the main thread (release) and the IO pool (open); volatile so whichever runs second sees the other.
    private volatile boolean released;
    /** The native player's audio (see NativeAudio). */
    @Nullable
    private volatile AudioStream direct;

    /**
     * Plays {@code spec} from where it says, heard from its emitter (see StreamSpec.Emitter). The emitter's grace for
     * being absent also covers the start: the server sends "play" right away but the jukebox's "has a disc" block
     * state only at the end of its tick, so at first the disc may not be there yet.
     */
    public StreamSound(StreamSpec spec) {
        super(StreamFeature.STREAM.get(), spec.category(), SoundInstance.createUnseededRandom());
        this.spec = spec;
        go = spec.source() == null ? null : new CompletableFuture<>();
        attenuation = Attenuation.NONE;
        relative = spec.emitter().position() == null;
        follow();
        volume = 0;
    }

    /** Starts even at the silent edge of the range; the volume rises as the listener walks in. */
    @Override
    public boolean canStartSilent() {
        return true;
    }

    @Override
    public void tick() {
        StreamSpec.Emitter emitter = spec.emitter();
        if (emitter.pitch() != null) {
            // The very same music stream gets Doppler pitch, not an overlaid sound effect.
            double next = emitter.pitch().getAsDouble();
            if (Double.isFinite(next)) {
                pitch = DopplerMath.smooth(pitch, next);
            }
        }
        age++;
        boolean isPresent = emitter.present().getAsBoolean();
        boolean heard = isPresent && emitter.nearby().getAsBoolean();
        seenPresent |= isPresent;
        ticksWithoutReason = heard ? 0 : ticksWithoutReason + 1;
        if (seenPresent && !isPresent || ticksWithoutReason > FADE_TICKS) {
            stop();
        }
        double step = 1.0 / FADE_TICKS;
        volume = (float) Mth.clamp(heard ? emitter.gain().getAsDouble() : 0, volume - step, volume + step);
        follow();
        if (!relative && emitter.useSoundPhysics() && SoundPhysicsCompat.available()
                && ticksPlayed++ % SoundPhysicsCompat.INTERVAL_TICKS == 0) {
            Vec3 at = new Vec3(x, y, z);
            Vec3 from = emitter.tracedFrom() == null ? null : emitter.tracedFrom().get();
            soundPhysics.update(this, from == null ? at : from, at);
        }
    }

    private boolean wanted() {
        return spec.emitter().present().getAsBoolean() && spec.emitter().nearby().getAsBoolean();
    }

    /**
     * Whether the sound engine dropped it while it was still to play: its native audio neither ended nor broke off,
     * nothing here stopped it, and its block is still there and in range.
     */
    boolean wantsRestart() {
        return !released && !isStopped() && age > FADE_TICKS && direct instanceof NativeAudio.Owned owned
                && !owned.done() && wanted();
    }

    /**
     * Whether it is still to play but the engine had no free streaming channel for it, and so dropped it unheard.
     */
    boolean waitingForChannel() {
        return !requested && !released && !isStopped() && wanted();
    }

    /**
     * While {@link #waitingForChannel}, whether to ask again now: the tick after, when the restart's old channels are
     * free, then once a second, as each ask waits on the sound thread.
     */
    boolean retryChannelNow() {
        return channelWaits++ % CHANNEL_RETRY_TICKS == 0;
    }

    /**
     * The same stream again, from where it is now: it joins its playback's native player, which plays on, so it is
     * back in step with the others at once, at the volume it had. A moving disc's is where its own clock says.
     */
    StreamSound again() {
        double resumeAt = spec.disc() == null ? spec.startSeconds() + (System.nanoTime() - requestedAt) / 1e9
                : spec.disc().seconds().getAsDouble();
        StreamSound again = new StreamSound(spec.startingAt(resumeAt));
        again.volume = volume;
        again.pitch = pitch;
        return again;
    }

    /** The server says to play, from {@code seconds} in as of now (see NativeAudio.Go). */
    void sync(double seconds) {
        if (go != null) {
            go.complete(new NativeAudio.Go(seconds, System.nanoTime()));
        }
    }

    /** Native streams track their own clock directly (see NativeAudio); always -1 here. */
    public double audibleSeconds() {
        return -1;
    }

    @Nullable
    Streams.Video video() {
        return spec.video();
    }

    String track() {
        return spec.track();
    }

    /** Where its sound comes from, for what is in its way: its loudest emitter, not the middle of them all. */
    public Vec3 tracedFrom() {
        var traced = spec.emitter().tracedFrom();
        Vec3 from = traced == null ? null : traced.get();
        return from != null ? from : new Vec3(x, y, z);
    }

    private void follow() {
        if (spec.emitter().position() != null) {
            Vec3 at = spec.emitter().position().get();
            x = at.x;
            y = at.y;
            z = at.z;
        }
    }

    @Override
    public CompletableFuture<AudioStream> getStream(SoundBufferLibrary soundBuffers, Sound sound, boolean looping) {
        requested = true;
        return CompletableFuture.supplyAsync(this::open, Util.nonCriticalIoPool()).thenApply(spec::decorate);
    }

    /** Opens this stream's decoded PCM source for direct feeding into CMS's spatial audio mixer (0 OpenAL channels). */
    public CompletableFuture<AudioStream> openForSpatial() {
        requested = true;
        return CompletableFuture.supplyAsync(this::open, Util.nonCriticalIoPool()).thenApply(spec::decorate);
    }

    /** Whether this stream is linked to a video display (used for video lip-sync delay clamping). */
    public boolean hasVideo() {
        return spec.video() != null;
    }

    /** Source block position if backed by a block source; null for portable/announcement streams. */
    @Nullable
    public BlockPos sourceBlock() {
        return spec.source();
    }

    public SoundSource category() {
        return spec.category();
    }

    /** Whether the underlying decoded stream has reached natural EOF (used by SpatialStreamFeeder). */
    public boolean isUnderlyingDone() {
        if (released || isStopped()) {
            return true;
        }
        return direct instanceof NativeAudio.Owned owned && owned.done();
    }

    /** Stops and closes this stream immediately. */
    public void stopAndRelease() {
        stop();
        release();
    }

    /** Closes the stream once the engine no longer plays this sound. */
    void release() {
        released = true;
        close(direct);
    }

    private AudioStream open() {
        if (MediaKind.of(spec.track()) == MediaKind.RAW) {
            // Live: nothing to load or keep in step, it plays as the feed makes it.
            AudioStream feed = LiveFeeds.open(spec.track(), spec.source(), spec.channel());
            spec.started().accept(0);
            if (feed == null) {
                stop();
                return new Silence();
            }
            direct = feed;
            if (released) {
                close(feed);
            }
            return feed;
        }
        return openNatively();
    }

    private AudioStream openNatively() {
        try {
            String missing = Vlc.missing();
            if (missing != null) {
                throw new IOException(missing);
            }
            boolean screen = MediaKind.of(spec.track()) == MediaKind.SCREEN;
            AudioStream opened = NativeAudio.play(() -> screen ? new ScreenPlayer(spec.video())
                            : new VlcPlayer(spec.video(), spec.startSeconds()),
                    spec, requestedAt, () -> released, go);
            direct = opened;
            if (released) {
                close(opened);
            }
            return opened;
        } catch (IOException | RuntimeException | LinkageError error) {
            if (!released) {
                reportFailure(error instanceof IOException ? error.getMessage()
                        : "Native playback failed to initialize");
                // Silent here, but no longer loading: the source and its other listeners don't wait on this one.
                spec.started().accept(0);
            }
            stop();
            return new Silence();
        }
    }

    private static void close(@Nullable AudioStream stream) {
        try {
            if (stream != null) {
                stream.close();
            }
        } catch (IOException ignored) {
            // closing a pipe or a tap can't meaningfully fail
        }
    }

    /** Silence, a tenth of a second at a time: the engine stops a stream that has nothing to give. */
    private static final class Silence implements CmsStream {
        @Override
        public AudioFormat getFormat() {
            return Pcm.FORMAT;
        }

        @Override
        public ByteBuffer read(int size) {
            return ByteBuffer.allocateDirect(Pcm.BYTES_PER_SECOND / 10);
        }

        @Override
        public void close() {
        }
    }

    /** A stream couldn't start: shown above the hotbar. */
    private static void reportFailure(String reason) {
        // The overlay is gone in seconds; a stalled playlist is looked into from the log.
        LogUtils.getLogger().warn("CMS stream failed: {}", reason);
        Reports.show(Component.translatable("create_media_systems.stream.failed", reason), true);
    }
}
