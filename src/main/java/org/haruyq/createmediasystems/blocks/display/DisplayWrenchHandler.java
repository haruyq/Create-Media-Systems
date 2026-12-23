package org.haruyq.createmediasystems.blocks.display;

import org.haruyq.createmediasystems.Reach;
import org.haruyq.createmediasystems.SableCompat;
import org.haruyq.createmediasystems.client.Quill;
import org.haruyq.createmediasystems.lighting.LightingFeature;
import org.haruyq.createmediasystems.playback.VideoFrame;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllKeys;

import net.createmod.catnip.outliner.Outliner;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Tuning Wrench's controls on screens, beside its right-clicks (DisplayWrench, sent by LightingLinkHandler).
 * Right-click a display or image viewer to select it first, then scroll makes it a block wider or narrower (with Shift,
 * a sixteenth), its height following its ratio; Ctrl+scroll steps through the ratios (free, 16:9, 4:3, 21:9, 1:1, the
 * video's or image's own), keeping the width; Alt+scroll sets the height alone (and the ratio to free). Ctrl+right-click
 * on a display (or while one is selected) opens its lighting panel. The selected screen, the hovered screen, and the
 * picked player are outlined.
 */
public final class DisplayWrenchHandler {
    private static final Object SCREEN_OUTLINE = new Object();
    private static final Object SELECTED_OUTLINE = new Object();
    private static final Object SOURCE_OUTLINE = new Object();
    /** Keeps rapid scroll notches chaining smoothly while the previous resize packet is in flight. */
    private static final long PENDING_RESIZE_MS = 250;

    @Nullable
    private static BlockPos hovered;
    @Nullable
    private static BlockPos pendingPos;
    private static int pendingWidth;
    private static int pendingHeight;
    private static DisplayBlock.Ratio pendingRatio = DisplayBlock.Ratio.WIDE;
    private static long pendingAt;

    private DisplayWrenchHandler() {
    }

    static void register() {
        Quill.listen(DisplayWrenchHandler::tick, DisplayWrenchHandler::mouseScrolled, () -> false);
    }

    @Nullable
    private static ScreenEntity screen(@Nullable BlockPos pos) {
        var level = Minecraft.getInstance().level;
        return pos != null && level != null && level.getBlockEntity(pos) instanceof ScreenEntity screen ? screen : null;
    }

    @Nullable
    private static ScreenEntity selectedScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.player.mayBuild()) {
            return null;
        }
        BlockPos pos = DisplayWrench.selected(mc.player.getMainHandItem(), mc.level);
        if (pos == null || !SableCompat.mayInteract(mc.level, mc.player, pos)) {
            return null;
        }
        return ScreenEntity.near(mc.player, pos, Reach.WRENCH_ALLOWED, ScreenEntity.class);
    }

    /** On Ctrl+right-click at a display (or with one selected), opens its lighting panel; false if not that. */
    public static boolean openPanel() {
        if (!isActive() || !AllKeys.ctrlDown()) {
            return false;
        }
        ScreenEntity target = hovered != null ? screen(hovered) : selectedScreen();
        if (!(target instanceof DisplayBlock.Entity display)) {
            return false;
        }
        Minecraft.getInstance().setScreen(new DisplayLightingScreen(display));
        return true;
    }

    private static boolean mouseScrolled(double delta) {
        ScreenEntity display = isActive() ? selectedScreen() : null;
        if (display == null) {
            return false;
        }
        int direction = (int) Math.signum(delta);
        if (direction == 0) {
            return true;
        }
        BlockPos pos = display.getBlockPos();
        boolean usePending = pos.equals(pendingPos) && Util.getMillis() - pendingAt < PENDING_RESIZE_MS;
        int curWidth = usePending ? pendingWidth : display.widthUnits();
        int curHeight = usePending ? pendingHeight : display.heightUnits();
        DisplayBlock.Ratio curRatio = usePending ? pendingRatio : display.ratio();
        int step = direction * (Screen.hasShiftDown() ? 1 : DisplayBlock.UNIT);
        if (Screen.hasAltDown()) {
            resize(display, curWidth, curHeight + step, DisplayBlock.Ratio.FREE);
        } else if (AllKeys.ctrlDown()) {
            DisplayBlock.Ratio ratio = curRatio.step(direction);
            resize(display, curWidth, heightFor(display, ratio, curWidth, curHeight), ratio);
        } else {
            int width = DisplayBlock.clampSize(curWidth + step);
            resize(display, width, heightFor(display, curRatio, width, curHeight), curRatio);
        }
        return true;
    }

    /** The height (sixteenths) a screen {@code width} wide has at {@code ratio}; {@code currentHeight} when free. */
    private static int heightFor(ScreenEntity display, DisplayBlock.Ratio ratio, int width, int currentHeight) {
        double value = ratio.value;
        if (ratio == DisplayBlock.Ratio.VIDEO) {
            value = pictureRatio(display);
        }
        return value <= 0 ? currentHeight : DisplayBlock.clampSize((int) Math.round(width / value));
    }

    /** Width over height of the picture {@code screen} shows: its image, or its video; 16:9 while it shows none. */
    private static double pictureRatio(ScreenEntity screen) {
        if (screen instanceof ImageViewerBlock.Entity viewer) {
            Images.Picture picture = ImageViewerRenderer.picture(viewer);
            return picture != null ? picture.width / (double) picture.height : DisplayBlock.Ratio.WIDE.value;
        }
        VideoFrame frame = DisplayRenderer.frame((DisplayBlock.Entity) screen);
        if (frame != null && frame.height() > 0) {
            return frame.width() / (double) frame.height();
        }
        Images.Picture still = DisplayRenderer.image((DisplayBlock.Entity) screen);
        return still != null ? still.width / (double) still.height : DisplayBlock.Ratio.WIDE.value;
    }

    private static void resize(ScreenEntity display, int width, int height, DisplayBlock.Ratio ratio) {
        int w = DisplayBlock.clampSize(width);
        int h = DisplayBlock.clampSize(height);
        pendingPos = display.getBlockPos();
        pendingWidth = w;
        pendingHeight = h;
        pendingRatio = ratio;
        pendingAt = Util.getMillis();
        PacketDistributor.sendToServer(new DisplayWrench.ResizeDisplay(display.getBlockPos(), w, h, ratio.ordinal()));
        Minecraft.getInstance().player.displayClientMessage(DisplayBlock.sizeText(w, h, ratio), true);
    }

    private static void tick() {
        if (!isActive()) {
            hovered = null;
            pendingPos = null;
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        BlockHitResult trace = mc.hitResult != null && mc.hitResult.getType() == HitResult.Type.ENTITY ? null : Quill.pointedAt(Reach.WRENCH);
        hovered = trace == null ? null : DisplayBlock.anchor(mc.level, trace.getBlockPos());
        ScreenEntity aimed = screen(hovered);
        if (aimed == null) {
            hovered = null;
        }
        ScreenEntity selected = selectedScreen();
        if (selected == null || !selected.getBlockPos().equals(pendingPos)) {
            pendingPos = null;
        }
        BlockPos picked = DisplayWrench.picked(mc.player.getMainHandItem(), mc.level);
        if (selected != null) {
            Outliner.getInstance().showAABB(SELECTED_OUTLINE, SableCompat.toWorld(mc.level, selected.box(0, 0)))
                    .colored(Quill.SETTING).lineWidth(Quill.LINE_WIDTH);
        }
        if (aimed != null && aimed != selected) {
            boolean linked = aimed instanceof DisplayBlock.Entity linkable
                    && picked != null && linkable.source().filter(picked::equals).isPresent();
            Outliner.getInstance().showAABB(SCREEN_OUTLINE, SableCompat.toWorld(mc.level, aimed.box(0, 0)))
                    .colored(linked ? Quill.SETTING : Quill.PICKED).lineWidth(1 / 32f);
        }
        if (picked != null) {
            Outliner.getInstance().showAABB(SOURCE_OUTLINE, SableCompat.toWorld(mc.level, new AABB(picked)))
                    .colored(Quill.PICKED).lineWidth(Quill.LINE_WIDTH);
        }
    }

    private static boolean isActive() {
        return Quill.held(LightingFeature.LIGHTING_LINK.get());
    }
}
