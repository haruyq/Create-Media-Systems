package org.haruyq.createmediasystems.api.media;

import java.util.List;
import java.util.Set;

import org.haruyq.createmediasystems.ItemSlot;
import org.haruyq.createmediasystems.blocks.display.DisplayBlock;
import org.haruyq.createmediasystems.stream.MediaSource;
import org.haruyq.createmediasystems.stream.PlaybackClock;
import org.haruyq.createmediasystems.stream.PlaylistView;
import org.haruyq.createmediasystems.stream.Remotable;
import org.haruyq.createmediasystems.stream.Streams;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/** What a media source (a jukebox, a Blu-ray player, a hi-fi stack: any block that plays tracks) is playing. */
@ApiStatus.Experimental
public final class MediaSources {
    private MediaSources() {
    }

    /**
     * A track as its source plays it: its address, as clients are given it; how far into it the source is (ms, by
     * the server's clock); the tallest picture (pixels) its disc plays, 0 for sound alone; and which load of it this
     * is, another each time the source starts a track or takes one up elsewhere.
     */
    public record Track(String url, long millis, int videoHeight, long load) {
    }

    /**
     * A screen showing a source's picture, as it stands in the world: the middle of its panel (in its block's space,
     * as block positions are), the way it faces, which is towards whoever watches it, and how wide and high its
     * panel is (blocks).
     */
    public record Screen(Vec3 middle, Direction facing, double width, double height) {
    }

    /**
     * The screens showing what the source at {@code pos} plays: each display linked to it that is loaded and has
     * taken up its track, which it does within half a second of the track starting. For a mod that lays something
     * out round the picture (a light show telling a stage's middle and its audience's side) rather than round the
     * source, which may stand anywhere. None while the source plays nothing, and none on a client: the server keeps
     * them.
     */
    public static List<Screen> screens(Level level, BlockPos pos) {
        return Streams.emitters(level, pos).stream().filter(DisplayBlock.Entity.class::isInstance)
                .map(DisplayBlock.Entity.class::cast)
                .map(display -> new Screen(display.center(), display.facing(), display.width(), display.height())).toList();
    }

    /**
     * Holds the track the source at {@code pos} plays where it is (pausing it), or lets it go on: for a mod that needs
     * a moment before it does, a show analysing the whole track say. Only a source a remote works (a disc player, a
     * hi-fi stack's) can be held. Whether it is now as asked: false for one that can't be, or plays nothing.
     */
    public static boolean hold(Level level, BlockPos pos, boolean hold) {
        if (!(level.getBlockEntity(pos) instanceof Remotable source) || !source.playing()) {
            return false;
        }
        if (source.paused() != hold) {
            source.control(Remotable.Action.PLAY_PAUSE, 0, null);
        }
        return source.paused() == hold;
    }

    /**
     * Sends the track the source at {@code pos} plays back to its start, held or playing, every listener loading it
     * there: whether it could (see hold).
     */
    public static boolean rewind(Level level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof Remotable source) || !source.playing()) {
            return false;
        }
        source.control(Remotable.Action.SEEK, 0, null);
        return true;
    }

    /** What the source at {@code pos} plays now, its listeners having it loaded; null for nothing, or while it loads. */
    @Nullable
    public static Track playing(Level level, BlockPos pos) {
        Streams.Source source = Streams.source(level, pos);
        BlockEntity entity = source == null ? null : level.getBlockEntity(pos);
        if (entity == null || !Streams.loaded(entity)) {
            return null;
        }
        return new Track(source.url(), source.ticks() * PlaybackClock.NANOS_PER_TICK / 1_000_000,
                source.video() == null ? 0 : source.video().maxHeight(), Streams.loadId(entity));
    }

    /**
     * Whether a media source stands at {@code pos}: a block speakers, displays, mixers and consoles link to (a jukebox,
     * a disc reader, a Blu-ray player, a hi-fi stack, an instrument, another mod's {@link MediaBlock}). Either side.
     */
    public static boolean isSource(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof MediaSource;
    }

    /**
     * Whether the source at {@code pos} is one a remote works (a Blu-ray player, a hi-fi stack): what the playlist
     * and transport calls below need. Either side.
     */
    public static boolean remotable(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof Remotable;
    }

    /** The links the source at {@code pos} plays in order, from its disc or drive (a boombox's too); empty for none. */
    public static List<String> playlist(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof PlaylistView source ? List.copyOf(source.playlist())
                : List.of();
    }

    /** The entry (from 0) of its playlist the source at {@code pos} plays, is paused at or stopped at; -1 for none. */
    public static int entry(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof PlaylistView source ? source.shownIndex() : -1;
    }

    /** Whether the source at {@code pos} plays an entry of its playlist: paused too, if {@code paused}. */
    public static boolean isPlaying(Level level, BlockPos pos, boolean paused) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof Remotable source && source.playing()
                && (paused || !source.paused());
    }

    /**
     * Plays the source at {@code pos}: on from where it is paused, or from the top of the entry it is stopped at, as
     * its play button does. Server. Whether it now plays.
     */
    public static boolean play(Level level, BlockPos pos) {
        Remotable source = remote(level, pos);
        if (source == null) {
            return false;
        }
        if (!source.playing() || source.paused()) {
            source.control(Remotable.Action.PLAY_PAUSE, 0, null);
        }
        return source.playing() && !source.paused();
    }

    /** Plays entry {@code entry} (from 0) of its playlist from the top. Server. Whether it has that entry. */
    public static boolean select(Level level, BlockPos pos, int entry) {
        Remotable source = remote(level, pos);
        if (source == null || entry < 0 || entry >= source.playlist().size()) {
            return false;
        }
        source.control(Remotable.Action.SELECT, entry + 1, null);
        return source.playing();
    }

    /** Goes on to the next entry, as its button does. Server. Whether it is a source a remote works. */
    public static boolean next(Level level, BlockPos pos) {
        return control(level, pos, Remotable.Action.NEXT, 0);
    }

    /** Goes back an entry (or to the top of this one, on a CD player), as its button does. Server. */
    public static boolean previous(Level level, BlockPos pos) {
        return control(level, pos, Remotable.Action.PREVIOUS, 0);
    }

    /** Stops the source at {@code pos}. Server. Whether it is a source a remote works. */
    public static boolean stop(Level level, BlockPos pos) {
        return control(level, pos, Remotable.Action.STOP, 0);
    }

    /**
     * Sends the entry the source at {@code pos} plays (or is paused in) to {@code seconds} in, every listener loading
     * it there. Server. Whether it plays one.
     */
    public static boolean seek(Level level, BlockPos pos, int seconds) {
        Remotable source = remote(level, pos);
        if (source == null || !source.playing()) {
            return false;
        }
        source.control(Remotable.Action.SEEK, Math.max(0, seconds), null);
        return true;
    }

    /** The volume (0 to 1) the source at {@code pos} is set to, as a remote's slider shows it; -1 for no source. */
    public static float volume(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof MediaSource source ? source.volume() : -1;
    }

    /**
     * Sets the volume (0 to 1) of a source a remote works, its listeners hearing it at once. Server. Whether it took
     * it: a hi-fi stack does only while it is on.
     */
    public static boolean setVolume(Level level, BlockPos pos, float volume) {
        Remotable source = remote(level, pos);
        if (source == null || !Float.isFinite(volume)) {
            return false;
        }
        int percent = Math.round(Mth.clamp(volume, 0, 1) * 100);
        source.control(Remotable.Action.VOLUME, percent, null);
        return Math.round(source.volume() * 100) == percent;
    }

    /**
     * A copy of the disc (or cassette, or schedule) in the source at {@code pos} that holds one (a disc reader, a
     * Blu-ray player); empty for none.
     */
    public static ItemStack disc(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof ItemSlot.Holder holder ? holder.slot().get().copy()
                : ItemStack.EMPTY;
    }

    /**
     * Puts one of {@code disc} into the source at {@code pos} that holds one, or takes its disc out with an empty
     * stack, as a player's right-click does: it plays what it now holds. {@code disc} itself is left as it is. Server.
     * The disc it held before (empty for none), which is the caller's to keep or drop; null, changing nothing, if it
     * doesn't take {@code disc} (see MediaDiscs).
     */
    @Nullable
    public static ItemStack insert(Level level, BlockPos pos, ItemStack disc) {
        if (level.isClientSide() || !level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof ItemSlot.Holder holder)
                || !disc.isEmpty() && !holder.slot().fits(disc)) {
            return null;
        }
        ItemStack before = holder.slot().get();
        holder.insert(disc.copyWithCount(Math.min(disc.getCount(), 1)), null);
        return before;
    }

    /** The players who hear the source at {@code pos} through its speakers and displays now. Server; empty on a client. */
    public static Set<ServerPlayer> listeners(Level level, BlockPos pos) {
        return level instanceof ServerLevel server ? Set.copyOf(Streams.listeners(server, pos)) : Set.of();
    }

    /** Told as a source block's listeners are to load its track. */
    @FunctionalInterface
    @ApiStatus.OverrideOnly
    public interface Started {
        /**
         * The source at {@code source} starts {@code url}, or takes it up again elsewhere in it (a seek, a tape played
         * on), as {@code by} asked; null when nobody did (the entry before ended, a mod).
         */
        void started(ServerLevel level, BlockPos source, String url, @Nullable Player by);
    }

    /**
     * Runs {@code started} on the server each time a source block starts a track this server allows; added from the
     * mod's constructor.
     */
    public static void onStarted(Started started) {
        Streams.onStarted(started::started);
    }

    @Nullable
    private static Remotable remote(Level level, BlockPos pos) {
        return !level.isClientSide() && level.isLoaded(pos) && level.getBlockEntity(pos) instanceof Remotable source
                ? source : null;
    }

    private static boolean control(Level level, BlockPos pos, Remotable.Action action, int value) {
        Remotable source = remote(level, pos);
        if (source != null) {
            source.control(action, value, null);
        }
        return source != null;
    }
}
