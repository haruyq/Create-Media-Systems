package dev.ryanhcode.sable.companion;

import java.util.UUID;

import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3dc;

/**
 * Compile-time stub for Sable Companion on Minecraft 1.20.1 where Sable Companion is unavailable.
 * {@link org.haruyq.mediasystems.SableCompat} always returns empty/null on 1.20.1, so no instance exists at runtime.
 */
public interface SubLevelAccess {
    Pose3dc logicalPose();

    Pose3dc lastPose();

    BoundingBox3dc boundingBox();

    UUID getUniqueId();

    String getName();
}
