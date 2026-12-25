package dev.ryanhcode.sable.companion.math;

import org.joml.Matrix4d;
import org.joml.Matrix4dc;

import net.minecraft.world.phys.AABB;

/** Compile-time stub for Sable Companion's {@code BoundingBox3d} on MC 1.20.1. */
public final class BoundingBox3d implements BoundingBox3dc {
    public static final BoundingBox3d EMPTY = new BoundingBox3d();

    public double minX;
    public double minY;
    public double minZ;
    public double maxX;
    public double maxY;
    public double maxZ;

    public BoundingBox3d() {
    }

    public BoundingBox3d(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.maxX = maxX;
        this.maxY = maxY;
        this.maxZ = maxZ;
    }

    public BoundingBox3d(BoundingBox3dc other) {
        this(other.minX(), other.minY(), other.minZ(), other.maxX(), other.maxY(), other.maxZ());
    }

    public BoundingBox3d(AABB aabb) {
        this(aabb.minX, aabb.minY, aabb.minZ, aabb.maxX, aabb.maxY, aabb.maxZ);
    }

    public BoundingBox3d transform(Pose3dc pose) {
        return this;
    }

    public BoundingBox3d transform(Pose3dc pose, Matrix4d scratch) {
        return this;
    }

    public BoundingBox3d transform(Matrix4dc matrix) {
        return this;
    }

    public BoundingBox3d transformInverse(Pose3dc pose) {
        return this;
    }

    public BoundingBox3d transformInverse(Pose3dc pose, Matrix4d scratch) {
        return this;
    }

    public BoundingBox3d transformInverse(Matrix4dc matrix) {
        return this;
    }

    @Override
    public double minX() {
        return minX;
    }

    @Override
    public double minY() {
        return minY;
    }

    @Override
    public double minZ() {
        return minZ;
    }

    @Override
    public double maxX() {
        return maxX;
    }

    @Override
    public double maxY() {
        return maxY;
    }

    @Override
    public double maxZ() {
        return maxZ;
    }
}
