package org.haruyq.createmediasystems.client;

import java.util.function.BooleanSupplier;
import java.util.function.DoublePredicate;
import java.util.function.Predicate;

import org.haruyq.createmediasystems.Reach;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;

/** What the range quill and the Tuning Wrench work alike: when, with which input, on what, and what they say. */
public final class Quill {
    /** Outline colour of what is being set up: the range quill's selection, a display linked to the picked player. */
    public static final int SETTING = 0x5cc8b0;
    /** Outline colour of what is picked, or set up some other way: the picked source, a display not linked to it. */
    public static final int PICKED = 0xf0c040;
    public static final float LINE_WIDTH = 1 / 16f;

    /** Result of stepping along a ray until a block predicate matches. */
    public record FaceTrace(@Nullable BlockPos pos, @Nullable Direction facing) {
        public boolean missed() {
            return pos == null || facing == null;
        }
    }

    private Quill() {
    }

    /**
     * Runs {@code tick} every client tick, and hands the mouse wheel to {@code scroll} and right-clicks to
     * {@code rightClick}; either returns true to keep that input from the game.
     */
    public static void listen(Runnable tick, DoublePredicate scroll, BooleanSupplier rightClick) {
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> tick.run());
        NeoForge.EVENT_BUS.addListener((InputEvent.MouseScrollingEvent event) -> {
            if (scroll.test(event.getScrollDeltaY())) {
                event.setCanceled(true);
            }
        });
        NeoForge.EVENT_BUS.addListener((InputEvent.MouseButton.Pre event) -> {
            if (event.getButton() == 1 && event.getAction() != 0 && rightClick.getAsBoolean()) {
                event.setCanceled(true);
            }
        });
    }

    public static boolean held(Item quill) {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.player != null && mc.screen == null && mc.player.getMainHandItem().is(quill);
    }

    @Nullable
    public static BlockHitResult pointedAt() {
        return pointedAt(Reach.QUILL);
    }

    @Nullable
    public static BlockHitResult pointedAt(double reach) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return null;
        }
        return rayTraceRange(mc.level, mc.player, reach);
    }

    @Nullable
    public static BlockHitResult rayTraceRange(Level level, Player player, double range) {
        Vec3 start = player.getEyePosition(1.0f);
        Vec3 end = start.add(player.getViewVector(1.0f).scale(range));
        BlockHitResult trace = level.clip(new ClipContext(start, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return trace.getType() == HitResult.Type.BLOCK ? trace : null;
    }

    /** Steps through blocks along {@code player}'s gaze up to {@code range}, returning the first block and entry face where {@code predicate} holds. */
    public static FaceTrace rayTraceUntil(Player player, double range, Predicate<BlockPos> predicate) {
        Vec3 start = player.getEyePosition(1.0f);
        Vec3 dir = player.getViewVector(1.0f);
        int x = (int) Math.floor(start.x);
        int y = (int) Math.floor(start.y);
        int z = (int) Math.floor(start.z);

        int stepX = dir.x > 0 ? 1 : (dir.x < 0 ? -1 : 0);
        int stepY = dir.y > 0 ? 1 : (dir.y < 0 ? -1 : 0);
        int stepZ = dir.z > 0 ? 1 : (dir.z < 0 ? -1 : 0);

        double tDeltaX = stepX == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dir.x);
        double tDeltaY = stepY == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dir.y);
        double tDeltaZ = stepZ == 0 ? Double.POSITIVE_INFINITY : Math.abs(1.0 / dir.z);

        double tMaxX = stepX == 0 ? Double.POSITIVE_INFINITY : ((stepX > 0 ? x + 1.0 : x) - start.x) / dir.x;
        double tMaxY = stepY == 0 ? Double.POSITIVE_INFINITY : ((stepY > 0 ? y + 1.0 : y) - start.y) / dir.y;
        double tMaxZ = stepZ == 0 ? Double.POSITIVE_INFINITY : ((stepZ > 0 ? z + 1.0 : z) - start.z) / dir.z;

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos(x, y, z);
        double t = 0;
        while (t <= range) {
            Direction entered;
            if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                t = tMaxX;
                tMaxX += tDeltaX;
                x += stepX;
                entered = stepX > 0 ? Direction.WEST : Direction.EAST;
            } else if (tMaxY < tMaxZ) {
                t = tMaxY;
                tMaxY += tDeltaY;
                y += stepY;
                entered = stepY > 0 ? Direction.DOWN : Direction.UP;
            } else {
                t = tMaxZ;
                tMaxZ += tDeltaZ;
                z += stepZ;
                entered = stepZ > 0 ? Direction.NORTH : Direction.SOUTH;
            }
            if (t > range) {
                break;
            }
            cursor.set(x, y, z);
            if (predicate.test(cursor)) {
                return new FaceTrace(cursor.immutable(), entered);
            }
        }
        return new FaceTrace(null, null);
    }

    public static void status(String key, Object... args) {
        Minecraft.getInstance().player.displayClientMessage(Component.translatable(key, args), true);
    }
}
