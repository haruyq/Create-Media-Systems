package org.haruyq.mediasystems.audio;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.haruyq.mediasystems.api.audio.client.AcousticZones.Handle;
import org.haruyq.mediasystems.api.audio.client.AcousticZones.RoomProfile;
import org.jetbrains.annotations.Nullable;

import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Manages client-side {@link RoomProfile} zone overrides and provides combined probe+override sampling.
 */
public final class AcousticZoneRegistry {
    private static final class Entry implements Handle {
        final Level level;
        volatile AABB bounds;
        volatile RoomProfile profile;
        volatile float blendWeight;
        volatile boolean active = true;

        Entry(Level level, AABB bounds, RoomProfile profile, float blendWeight) {
            this.level = level;
            this.bounds = bounds;
            this.profile = profile;
            this.blendWeight = blendWeight;
        }

        @Override
        public void update(AABB bounds, RoomProfile profile, float blendWeight) {
            if (!active) return;
            this.bounds = bounds;
            this.profile = profile;
            this.blendWeight = MsMath.clamp(blendWeight, 0f, 1f);
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public void close() {
            if (active) {
                active = false;
                OVERRIDES.remove(this);
            }
        }
    }

    private static final List<Entry> OVERRIDES = new CopyOnWriteArrayList<>();
    private static volatile RoomProfile latestProbeProfile = RoomProfile.OUTDOOR;
    @Nullable
    private static volatile Level latestProbeLevel;

    private AcousticZoneRegistry() {
    }

    public static Handle addOverride(Level level, AABB bounds, RoomProfile profile, float blendWeight) {
        Entry entry = new Entry(level, bounds, profile, blendWeight);
        OVERRIDES.add(entry);
        return entry;
    }

    public static void updateLatestProbe(@Nullable Level level, RoomProfile profile) {
        latestProbeLevel = level;
        latestProbeProfile = profile;
    }

    public static RoomProfile applyOverrides(@Nullable Level level, Vec3 position, RoomProfile probed) {
        if (level == null || OVERRIDES.isEmpty()) {
            return probed;
        }
        RoomProfile result = probed;
        for (Entry entry : OVERRIDES) {
            if (!entry.active || entry.level != level) continue;
            AABB box = entry.bounds;
            if (box.contains(position)) {
                result = result.lerp(entry.profile, entry.blendWeight);
            }
        }
        return result;
    }

    public static RoomProfile sample(Level level, Vec3 position) {
        RoomProfile base = (level == latestProbeLevel) ? latestProbeProfile : RoomProfile.OUTDOOR;
        return applyOverrides(level, position, base);
    }

    public static void clearAll() {
        for (Entry e : OVERRIDES) {
            e.active = false;
        }
        OVERRIDES.clear();
        latestProbeLevel = null;
        latestProbeProfile = RoomProfile.OUTDOOR;
    }
}
