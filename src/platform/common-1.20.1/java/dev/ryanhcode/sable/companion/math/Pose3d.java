package dev.ryanhcode.sable.companion.math;

import org.joml.Quaterniond;
import org.joml.Vector3d;

/** Compile-time stub for Sable Companion's {@code Pose3d} on MC 1.20.1. */
public final class Pose3d implements Pose3dc {
    private final Vector3d position;
    private final Quaterniond orientation;
    private final Vector3d rotationPoint;
    private final Vector3d scale;

    public Pose3d() {
        this(new Vector3d(), new Quaterniond(), new Vector3d(), new Vector3d(1, 1, 1));
    }

    public Pose3d(Pose3dc other) {
        this(new Vector3d(other.position()), new Quaterniond(other.orientation()),
                new Vector3d(other.rotationPoint()), new Vector3d(other.scale()));
    }

    public Pose3d(Vector3d position, Quaterniond orientation, Vector3d rotationPoint, Vector3d scale) {
        this.position = position;
        this.orientation = orientation;
        this.rotationPoint = rotationPoint;
        this.scale = scale;
    }

    public Pose3d set(Pose3dc other) {
        position.set(other.position());
        orientation.set(other.orientation());
        rotationPoint.set(other.rotationPoint());
        scale.set(other.scale());
        return this;
    }

    public Pose3d lerp(Pose3dc other, double t) {
        return new Pose3d(this);
    }

    @Override
    public Vector3d position() {
        return position;
    }

    @Override
    public Quaterniond orientation() {
        return orientation;
    }

    @Override
    public Vector3d rotationPoint() {
        return rotationPoint;
    }

    @Override
    public Vector3d scale() {
        return scale;
    }
}
