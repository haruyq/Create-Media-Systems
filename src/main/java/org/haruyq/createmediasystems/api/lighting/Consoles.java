package org.haruyq.createmediasystems.api.lighting;

import java.util.function.Consumer;

import org.haruyq.createmediasystems.lighting.LightingConsoleBlock;
import org.haruyq.createmediasystems.lighting.StageLightBlock;
import org.haruyq.createmediasystems.stream.Link;
import org.haruyq.createmediasystems.stream.MediaSource;
import org.haruyq.createmediasystems.stream.VideoSource;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

/** Every lighting console, for a mod that runs their shows. */
@ApiStatus.Experimental
public final class Consoles {
    /** The most fixtures one console runs. */
    public static final int MAX_FIXTURES = LightingConsoleBlock.MAX_LIGHTS;

    private Consoles() {
    }

    /**
     * Runs {@code ticker} on the server each tick for every formed console that is loaded, on its controller: what a
     * mod changing its settings over time (see {@link ConsoleView#set}) works from.
     */
    public static void onTick(Consumer<ConsoleView> ticker) {
        LightingConsoleBlock.onTick(ticker::accept);
    }

    /** The formed console {@code pos} is a block of (desk or monitor), as its controller; null for none. Either side. */
    @Nullable
    public static ConsoleView at(Level level, BlockPos pos) {
        return LightingConsoleBlock.find(level, pos);
    }

    /** The formed console running the fixture (a stage light, a laser, a strip light) at {@code pos}; null for none. */
    @Nullable
    public static ConsoleView ofFixture(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof StageLightBlock.Entity light ? light.controller()
                : null;
    }

    /** The family of the fixture at {@code pos} (see ConsoleView#family); null for no fixture. */
    @Nullable
    public static String family(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof StageLightBlock.Entity light ? light.family() : null;
    }

    /**
     * Links the fixture at {@code fixture} to the console {@code console} is a block of, in group {@code group} (0 to
     * 5), as a wrench does: out of any console it was on before, within Link's reach. Server. Whether it was linked:
     * false for no formed console or fixture there, a full console ({@link #MAX_FIXTURES}), or a group whose fixtures
     * are of another family.
     */
    public static boolean link(Level level, BlockPos console, BlockPos fixture, int group) {
        LightingConsoleBlock.Entity found = level.isClientSide() ? null : LightingConsoleBlock.find(level, console);
        return found != null && level.isLoaded(fixture) && level.getBlockEntity(fixture) instanceof StageLightBlock.Entity light
                && found.bind(light, group);
    }

    /** Unlinks the fixture at {@code pos} from its console. Server. Whether it was linked to one. */
    public static boolean unlink(Level level, BlockPos pos) {
        if (level.isClientSide() || !level.isLoaded(pos) || !(level.getBlockEntity(pos) instanceof StageLightBlock.Entity light)
                || light.console() == null) {
            return false;
        }
        light.unlink();
        return true;
    }

    /**
     * Has the console {@code console} is a block of follow the sound of the source at {@code audio} and the picture of
     * the video source at {@code video} (a Blu-ray player, a hi-fi stack), within Link's reach; null for none. Server.
     * Whether it was set: false for no formed console, or a source that isn't there.
     */
    public static boolean setSources(Level level, BlockPos console, @Nullable BlockPos audio, @Nullable BlockPos video) {
        LightingConsoleBlock.Entity found = level.isClientSide() ? null : LightingConsoleBlock.find(level, console);
        if (found == null || audio != null && !Link.linkable(level, audio, found.getBlockPos(), MediaSource.class)
                || video != null && !Link.linkable(level, video, found.getBlockPos(), VideoSource.class)) {
            return false;
        }
        found.setAudioSource(audio);
        found.setVideoSource(video);
        found.changed();
        return true;
    }
}
