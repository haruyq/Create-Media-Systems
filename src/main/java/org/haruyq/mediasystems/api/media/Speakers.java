package org.haruyq.mediasystems.api.media;

import java.util.Optional;

import org.haruyq.mediasystems.blocks.audio.AudioFeature;
import org.haruyq.mediasystems.blocks.audio.Jukeboxes;
import org.haruyq.mediasystems.blocks.audio.RangeQuill;
import org.haruyq.mediasystems.platform.MsAttachments;
import org.haruyq.mediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.mediasystems.blocks.broadcast.BroadcastTowerBlock;
import org.haruyq.mediasystems.stream.EmitterRange;
import org.haruyq.mediasystems.stream.Link;
import org.haruyq.mediasystems.stream.MediaSource;
import org.haruyq.mediasystems.stream.MixBus;
import org.haruyq.mediasystems.stream.Streams;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/**
 * Speakers (every block a range quill links to a source: speakers of each shape, hi-fi speakers, radio transmitters,
 * broadcast towers) and the range a jukebox is heard over, as a range quill sets them.
 */
@ApiStatus.Experimental
public final class Speakers {
    /** Longest side of a jukebox's area, in blocks. */
    public static final int MAX_AREA = RangeQuill.MAX_SIZE;

    private Speakers() {
    }

    /** Which side of its source's track a speaker plays: a LEFT and a RIGHT speaker on one source play it in stereo. */
    public enum Channel {
        MIX, LEFT, RIGHT;

        private Streams.Channel own() {
            return switch (this) {
                case MIX -> Streams.Channel.MIX;
                case LEFT -> Streams.Channel.LEFT;
                case RIGHT -> Streams.Channel.RIGHT;
            };
        }

        private static Channel of(Streams.Channel channel) {
            return switch (channel) {
                case MIX -> MIX;
                case LEFT -> LEFT;
                case RIGHT -> RIGHT;
            };
        }
    }

    /** A speaker's settings: the source it is linked to (null for none), its volume (0 to 1) and its channel. */
    public record Speaker(@Nullable BlockPos source, float volume, Channel channel) {
    }

    /** The speaker at {@code pos}; null for none. Either side, a client's as last sent. */
    @Nullable
    public static Speaker speaker(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof SpeakerBlock.Entity speaker
                ? new Speaker(speaker.source().orElse(null), speaker.volume(), Channel.of(speaker.channel())) : null;
    }

    /**
     * Links the speaker at {@code pos} to the source at {@code source} (null: to none), at {@code volume} (0 to 1) on
     * {@code channel}, as a range quill does: within Link's reach of it, and no broadcast tower to a mixer. Its
     * listeners keep playing at a new volume, and start over on a new source or channel. Server. Whether it was set.
     */
    public static boolean link(Level level, BlockPos pos, @Nullable BlockPos source, float volume, Channel channel) {
        if (!(level instanceof ServerLevel server) || !level.isLoaded(pos)
                || !(level.getBlockEntity(pos) instanceof SpeakerBlock.Entity speaker)) {
            return false;
        }
        if (source != null && (!Link.linkable(level, source, pos, MediaSource.class)
                || speaker instanceof BroadcastTowerBlock.Tower && level.getBlockEntity(source) instanceof MixBus)) {
            return false;
        }
        speaker.configure(server, source, volume, channel.own());
        return true;
    }

    /**
     * Where the jukebox at {@code pos} is heard: the area set for it (in the world, inclusive), or null for the
     * default of 64 blocks around it. Null too where there is no jukebox; see {@link #jukeboxVolume}.
     */
    @Nullable
    public static BoundingBox jukeboxArea(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof JukeboxBlockEntity jukebox
                ? MsAttachments.get(jukebox, AudioFeature.JUKEBOX_SETTINGS).area().map(box -> box.moved(pos.getX(), pos.getY(), pos.getZ()))
                .orElse(null) : null;
    }

    /** How loud (0 to 1) the jukebox at {@code pos} plays beside it; -1 for no jukebox. */
    public static float jukeboxVolume(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof JukeboxBlockEntity jukebox
                ? MsAttachments.get(jukebox, AudioFeature.JUKEBOX_SETTINGS).volume() : -1;
    }

    /**
     * Has the jukebox at {@code pos} heard over {@code area} (in the world, inclusive; null for the default range) at
     * {@code volume} (0 to 1), as a range quill does: its listeners hear the change at once. The area goes wherever
     * the jukebox does. Server. Whether it was set: false for no jukebox, or an area with a side over
     * {@link #MAX_AREA}.
     */
    public static boolean setJukeboxRange(Level level, BlockPos pos, @Nullable BoundingBox area, float volume) {
        if (!(level instanceof ServerLevel server) || !level.isLoaded(pos)
                || !(level.getBlockEntity(pos) instanceof JukeboxBlockEntity jukebox)
                || area != null && RangeQuill.tooBig(area)) {
            return false;
        }
        MsAttachments.set(jukebox, AudioFeature.JUKEBOX_SETTINGS, new EmitterRange(Optional.ofNullable(area)
                .map(box -> box.moved(-pos.getX(), -pos.getY(), -pos.getZ())), volume));
        jukebox.setChanged();
        Jukeboxes.relay(server, jukebox);
        return true;
    }
}
