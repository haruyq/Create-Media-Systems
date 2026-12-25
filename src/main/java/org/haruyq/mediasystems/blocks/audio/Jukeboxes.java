package org.haruyq.mediasystems.blocks.audio;

import java.util.Optional;

import org.haruyq.mediasystems.platform.MsAttachments;
import org.haruyq.mediasystems.stream.DiscKind;
import org.haruyq.mediasystems.stream.MediaItem;
import org.haruyq.mediasystems.stream.PlaybackClock;
import org.haruyq.mediasystems.stream.Streams;

import org.jetbrains.annotations.Nullable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;

/** A vanilla jukebox with a custom disc. Its clock follows its song player. Hooked in by JukeboxBlockEntityMixin. */
public final class Jukeboxes {
    /** MC 1.20.1 bridge implemented by JukeboxBlockEntityMixin to access private jukebox playback state. */
    public interface Legacy120Access {
        long mediaSystems$ticksSinceStarted();

        void mediaSystems$stopPlaying();
    }

    private Jukeboxes() {
    }

    private static ItemStack disc(JukeboxBlockEntity jukebox) {
        //? if >=1.21 {
        return jukebox.getTheItem();
        //?} else {
        /*return jukebox.getFirstItem();*/
        //?}
    }

    private static boolean isPlaying(JukeboxBlockEntity jukebox) {
        //? if >=1.21 {
        return jukebox.getSongPlayer().isPlaying();
        //?} else {
        /*return jukebox.isRecordPlaying();*/
        //?}
    }

    private static long ticksSinceStarted(JukeboxBlockEntity jukebox) {
        //? if >=1.21 {
        return jukebox.getSongPlayer().getTicksSinceSongStarted();
        //?} else {
        /*return jukebox instanceof Legacy120Access access ? access.mediaSystems$ticksSinceStarted() : 0L;*/
        //?}
    }

    private static void stopPlaying(ServerLevel level, JukeboxBlockEntity jukebox) {
        //? if >=1.21 {
        jukebox.getSongPlayer().stop(level, jukebox.getBlockState());
        //?} else {
        /*if (jukebox instanceof Legacy120Access access) {
            access.mediaSystems$stopPlaying();
        }*/
        //?}
    }

    @Nullable
    public static Streams.Source nowPlaying(JukeboxBlockEntity jukebox) {
        PlaybackClock clock = MsAttachments.get(jukebox, AudioFeature.JUKEBOX_CLOCK);
        return plays(jukebox) && clock.running()
                ? new Streams.Source(MediaItem.url(disc(jukebox)), clock.position(), null) : null;
    }

    private static boolean plays(JukeboxBlockEntity jukebox) {
        return MediaItem.fits(disc(jukebox), DiscKind.Slot.JUKEBOX) && isPlaying(jukebox);
    }

    public static void restart(ServerLevel level, JukeboxBlockEntity jukebox) {
        Streams.stop(jukebox);
        PlaybackClock clock = MsAttachments.get(jukebox, AudioFeature.JUKEBOX_CLOCK);
        if (plays(jukebox)) {
            clock.start(0);
            Streams.loading(jukebox, null, clock, level.getGameTime());
        } else {
            clock.stop();
        }
        relay(level, jukebox);
    }

    /** A disc playing since before its chunk loaded is taken up where its song player is. */
    public static void tick(ServerLevel level, JukeboxBlockEntity jukebox) {
        PlaybackClock clock = MsAttachments.get(jukebox, AudioFeature.JUKEBOX_CLOCK);
        boolean plays = plays(jukebox);
        if (plays && !clock.running()) {
            clock.start(ticksSinceStarted(jukebox));
        } else if (!plays && clock.running()) {
            clock.stop();
        }
        long now = level.getGameTime();
        Streams.tick(jukebox, clock, now);
        Streams.Source playing = Streams.source(level, jukebox.getBlockPos());
        if (playing != null && clock.ended(playing.url(), now)) {
            stopPlaying(level, jukebox);
        }
        if (Streams.relayDue(level)) {
            relay(level, jukebox);
        }
    }

    public static void relay(ServerLevel level, JukeboxBlockEntity jukebox) {
        if (nowPlaying(jukebox) != null) {
            // Saves how far in it is: vanilla marks a jukebox changed only as its song starts or stops, so after a
            // server restart its track, and every speaker on it, went back to where the chunk was last saved.
            jukebox.setChanged();
        }
        Streams.relay(level, jukebox, new Streams.Sound(jukebox.getBlockPos().getCenter(), Optional.empty(), Streams.Channel.MIX,
                jukebox.getBlockPos()), MsAttachments.get(jukebox, AudioFeature.JUKEBOX_SETTINGS));
    }
}
