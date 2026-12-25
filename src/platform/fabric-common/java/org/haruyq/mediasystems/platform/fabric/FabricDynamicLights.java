package org.haruyq.mediasystems.platform.fabric;

import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;

/**
 * Client-side dynamic block light table reproducing NeoForge's {@code AuxiliaryLightManager} for {@code DisplayBlock}
 * on Fabric (and 1.20.1 targets) without mutating block states or touching servers.
 */
public final class FabricDynamicLights {
    private static final Long2IntOpenHashMap LIGHTS = new Long2IntOpenHashMap();

    static {
        LIGHTS.defaultReturnValue(0);
    }

    private FabricDynamicLights() {
    }

    public static int get(BlockGetter level, BlockPos pos) {
        if (level instanceof Level l && !l.isClientSide) {
            return 0;
        }
        return get(pos.asLong());
    }

    public static int get(long posLong) {
        synchronized (LIGHTS) {
            return LIGHTS.get(posLong);
        }
    }

    public static void set(Level level, BlockPos pos, int light) {
        if (!level.isClientSide) {
            return;
        }
        int clamped = Math.max(0, Math.min(15, light));
        long key = pos.asLong();
        int prev;
        synchronized (LIGHTS) {
            prev = clamped == 0 ? LIGHTS.remove(key) : LIGHTS.put(key, clamped);
        }
        if (prev != clamped) {
            level.getChunkSource().getLightEngine().checkBlock(pos);
        }
    }

    public static void clear() {
        synchronized (LIGHTS) {
            LIGHTS.clear();
        }
    }
}
