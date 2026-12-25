package dev.ryanhcode.sable.companion.math;

import org.joml.Matrix4d;
import org.joml.Quaterniondc;
import org.joml.Vector3d;
import org.joml.Vector3dc;

import net.minecraft.world.phys.Vec3;

/** Compile-time stub for Sable Companion's {@code Pose3dc} on MC 1.20.1. */
public interface Pose3dc {
    Vector3dc position();

    Quaterniondc orientation();

    Vector3dc rotationPoint();

    Vector3dc scale();

    default Vector3d transformPosition(Vector3dc pos, Vector3d dest) {
        return dest.set(pos);
    }

    default Vector3d transformPosition(Vector3d pos) {
        return pos;
    }

    default Vec3 transformPosition(Vec3 pos) {
        return pos;
    }

    default Vector3d transformPositionInverse(Vector3dc pos, Vector3d dest) {
        return dest.set(pos);
    }

    default Vector3d transformPositionInverse(Vector3d pos) {
        return pos;
    }

    default Vec3 transformPositionInverse(Vec3 pos) {
        return pos;
    }

    default Vector3d transformNormal(Vector3dc normal, Vector3d dest) {
        return dest.set(normal);
    }

    default Vector3d transformNormal(Vector3d normal) {
        return normal;
    }

    default Vec3 transformNormal(Vec3 normal) {
        return normal;
    }

    default Vector3d transformNormalInverse(Vector3dc normal, Vector3d dest) {
        return dest.set(normal);
    }

    default Vector3d transformNormalInverse(Vector3d normal) {
        return normal;
    }

    default Vec3 transformNormalInverse(Vec3 normal) {
        return normal;
    }

    default Pose3d lerp(Pose3dc other, double t, Pose3d dest) {
        return dest;
    }

    default Matrix4d bakeIntoMatrix(Matrix4d dest) {
        return dest.identity();
    }

    default boolean withinTolerance(Pose3d other, double posTol, double rotTol) {
        return true;
    }
}
