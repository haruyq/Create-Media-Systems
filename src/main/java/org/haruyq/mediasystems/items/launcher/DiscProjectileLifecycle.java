package org.haruyq.mediasystems.items.launcher;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;


import org.haruyq.mediasystems.platform.MsEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/** Attachment and expiry keep working when a loaded CD stops receiving movement ticks. */
public final class DiscProjectileLifecycle {
    private static final Set<DiscProjectile> LOADED = ConcurrentHashMap.newKeySet();

    private DiscProjectileLifecycle() {}

    static void registerEvents() {
        MsEvents.onEntityJoinLevel(DiscProjectileLifecycle::joined);
        MsEvents.onEntityLeaveLevel(DiscProjectileLifecycle::left);
        MsEvents.onServerTickPost(DiscProjectileLifecycle::tick);
        MsEvents.onServerStopped(DiscProjectileLifecycle::stopped);
    }

    public static boolean joined(Entity entity, Level level) {
        if (level.isClientSide || !(entity instanceof DiscProjectile disc)) return false;
        if (disc.attachmentExpired()) return true;
        LOADED.add(disc);
        return false;
    }

    public static void left(Entity entity, Level level) {
        if (!level.isClientSide && entity instanceof DiscProjectile disc) LOADED.remove(disc);
    }

    public static void tick(MinecraftServer server) {
        // Removing a recovered entity emits EntityLeaveLevelEvent, so iterate a snapshot.
        boolean checkPlayback = server.getTickCount() % 20 == 0;
        for (DiscProjectile disc : List.copyOf(LOADED)) {
            disc.tickLoaded(checkPlayback);
        }
    }

    public static void stopped(MinecraftServer server) {
        LOADED.clear();
    }
}
