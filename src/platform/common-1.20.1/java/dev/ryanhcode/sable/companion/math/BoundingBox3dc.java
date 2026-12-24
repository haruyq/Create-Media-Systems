package dev.ryanhcode.sable.companion.math;

import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import net.minecraft.world.phys.AABB;

/** Compile-time stub for Sable Companion's {@code BoundingBox3dc} on MC 1.20.1. */
public interface BoundingBox3dc {
    double minX();

    double minY();

    double minZ();

    double maxX();

    double maxY();

    double maxZ();

    default boolean intersects(BoundingBox3dc other) {
        return false;
    }

    default boolean intersects(AABB aabb) {
        return false;
    }

    default boolean intersects(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        return false;
    }

    default boolean contains(Vector3dc point) {
        return false;
    }

    default boolean contains(double x, double y, double z) {
        return false;
    }

    default BoundingBox3d transform(Pose3dc pose, BoundingBox3d dest) {
        return dest;
    }

    default BoundingBox3d transform(Pose3dc pose, Matrix4d scratch, BoundingBox3d dest) {
        return dest;
    }

    default BoundingBox3d transform(Matrix4dc matrix, BoundingBox3d dest) {
        return dest;
    }

    default BoundingBox3d transformInverse(Pose3dc pose, BoundingBox3d dest) {
        return dest;
    }

    default BoundingBox3d transformInverse(Pose3dc pose, Matrix4d scratch, BoundingBox3d dest) {
        return dest;
    }

    default BoundingBox3d transformInverse(Matrix4dc matrix, BoundingBox3d dest) {
        return dest;
    }

    default Vector3d center() {
        return new Vector3d((minX() + maxX()) * 0.5, (minY() + maxY()) * 0.5, (minZ() + maxZ()) * 0.5);
    }

    default Vector3d center(Vector3d dest) {
        return dest.set((minX() + maxX()) * 0.5, (minY() + maxY()) * 0.5, (minZ() + maxZ()) * 0.5);
    }

    default Vector3d size() {
        return new Vector3d(width(), height(), length());
    }

    default Vector3d size(Vector3d dest) {
        return dest.set(width(), height(), length());
    }

    default double width() {
        return maxX() - minX();
    }

    default double height() {
        return maxY() - minY();
    }

    default double length() {
        return maxZ() - minZ();
    }

    default double volume() {
        return width() * height() * length();
    }

    default AABB toMojang() {
        return new AABB(minX(), minY(), minZ(), maxX(), maxY(), maxZ());
    }
}
