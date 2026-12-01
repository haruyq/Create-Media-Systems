package org.haruyq.createmediasystems.api.media;

import org.haruyq.createmediasystems.blocks.display.DisplayBlock;
import org.haruyq.createmediasystems.blocks.display.ImageViewerBlock;
import org.haruyq.createmediasystems.blocks.display.ScreenEntity;
import org.haruyq.createmediasystems.stream.Link;
import org.haruyq.createmediasystems.stream.VideoSource;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Displays, which show a source's picture, and image viewers, which show a picture of their own, as a wrench sets
 * them. Any block of a screen stands for it. Getters work on either side, a client's as last sent; setters on the
 * server, false on a client.
 */
@ApiStatus.Experimental
public final class Displays {
    /** Longest side of a screen, in blocks. */
    public static final int MAX_SIZE = DisplayBlock.MAX_SIZE;

    private Displays() {
    }

    /** The screen (display or image viewer) {@code pos} is a block of, as it stands; null for none. */
    @Nullable
    public static MediaSources.Screen screen(Level level, BlockPos pos) {
        ScreenEntity screen = screenAt(level, pos, ScreenEntity.class);
        if (screen == null) {
            return null;
        }
        Vec3 middle = Vec3.atLowerCornerOf(screen.getBlockPos())
                .add(new DisplayBlock.Screen(screen.facing()).at((float) screen.width() / 2, (float) screen.height() / 2, 0));
        return new MediaSources.Screen(middle, screen.facing(), screen.width(), screen.height());
    }

    /**
     * Resizes the screen {@code pos} is a block of to {@code width} by {@code height} blocks (to a sixteenth, from a
     * quarter to {@link #MAX_SIZE}), its ratio left free. Whether there is one.
     */
    public static boolean resize(Level level, BlockPos pos, double width, double height) {
        ScreenEntity screen = level.isClientSide() ? null : screenAt(level, pos, ScreenEntity.class);
        if (screen == null || !Double.isFinite(width) || !Double.isFinite(height)) {
            return false;
        }
        screen.resize((int) Math.round(width * DisplayBlock.UNIT), (int) Math.round(height * DisplayBlock.UNIT),
                DisplayBlock.Ratio.FREE);
        return true;
    }

    /** The source the display {@code pos} is a block of shows; null for none, or no display. */
    @Nullable
    public static BlockPos source(Level level, BlockPos pos) {
        DisplayBlock.Entity display = screenAt(level, pos, DisplayBlock.Entity.class);
        return display == null ? null : display.source().orElse(null);
    }

    /**
     * Links the display {@code pos} is a block of to the video source at {@code source} (a Blu-ray player, a hi-fi
     * stack, a {@link MediaBlock}), within Link's reach of it; null unlinks it. Its viewers start over. Whether it
     * was set.
     */
    public static boolean link(Level level, BlockPos pos, @Nullable BlockPos source) {
        DisplayBlock.Entity display = level.isClientSide() ? null : screenAt(level, pos, DisplayBlock.Entity.class);
        if (display == null || source != null && !Link.linkable(level, source, display.getBlockPos(), VideoSource.class)) {
            return false;
        }
        display.link(source);
        return true;
    }

    /**
     * How brightly the display {@code pos} is a block of glows on the wall around it ({@code glow}) and lights the
     * room before it ({@code light}) as it plays, each 0 to 1; null for no display.
     */
    @Nullable
    public static Lighting lighting(Level level, BlockPos pos) {
        DisplayBlock.Entity display = screenAt(level, pos, DisplayBlock.Entity.class);
        return display == null ? null : new Lighting(display.cinematic(), display.ambient());
    }

    public record Lighting(float glow, float light) {
    }

    /** Sets {@link #lighting}, each 0 to 1 to a percent, the same for everyone. Whether there is a display. */
    public static boolean setLighting(Level level, BlockPos pos, float glow, float light) {
        DisplayBlock.Entity display = level.isClientSide() ? null : screenAt(level, pos, DisplayBlock.Entity.class);
        if (display == null || !Float.isFinite(glow) || !Float.isFinite(light)) {
            return false;
        }
        display.setLighting(Math.round(glow * 100), Math.round(light * 100));
        return true;
    }

    /**
     * The link of the picture the screen {@code pos} is a block of shows: an image viewer's own, or a display's
     * source's still picture while it shows no video. Empty for none; null for no screen.
     */
    @Nullable
    public static String image(Level level, BlockPos pos) {
        ScreenEntity screen = screenAt(level, pos, ScreenEntity.class);
        return screen instanceof ImageViewerBlock.Entity viewer ? viewer.image()
                : screen instanceof DisplayBlock.Entity display ? display.image() : null;
    }

    /**
     * Has the image viewer {@code pos} is a block of show the picture at {@code url} (PNG, JPEG, BMP, a GIF's first
     * frame), every client fetching it itself; empty takes it away. Whether it was set: false for no image viewer, or
     * a link this server doesn't allow (see MediaLinks#allowed). A display's picture is its source's (see
     * MediaPlayer#show).
     */
    public static boolean setImage(Level level, BlockPos pos, String url) {
        ImageViewerBlock.Entity viewer = level.isClientSide() ? null : screenAt(level, pos, ImageViewerBlock.Entity.class);
        String trimmed = url.trim();
        if (viewer == null || !trimmed.isEmpty() && !MediaLinks.allowed(trimmed)) {
            return false;
        }
        viewer.setImage(trimmed);
        return true;
    }

    @Nullable
    private static <T extends ScreenEntity> T screenAt(Level level, BlockPos pos, Class<T> kind) {
        if (!level.isLoaded(pos)) {
            return null;
        }
        BlockPos anchor = DisplayBlock.anchor(level, pos);
        return level.isLoaded(anchor) && kind.isInstance(level.getBlockEntity(anchor)) ? kind.cast(level.getBlockEntity(anchor))
                : null;
    }
}
