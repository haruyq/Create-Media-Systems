package org.haruyq.mediasystems.client.mesh;

import org.haruyq.mediasystems.platform.MsMath;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;

/** A coloured point light spilling onto the actual receiver/skin vertices, including the first-person hand pass. */
public final class CellLight {
    private final Vector3f position;
    private final int color;
    private final float radius, strength;

    public CellLight(Matrix4f pose, float x, float y, float z, float radius, int color, float strength) {
        position = pose.transformPosition(new Vector3f(x, y, z));
        this.radius = pose.transformDirection(new Vector3f(radius, 0, 0)).length();
        this.color = color;
        this.strength = strength;
    }

    public VertexConsumer wrap(VertexConsumer target) { return strength <= 0 ? target : new Lit(target); }
    public MultiBufferSource wrap(MultiBufferSource target) { return type -> wrap(target.getBuffer(type)); }

    /** How much of the light reaches {@code distance} from it: none at {@code radius} or beyond. */
    public static float falloff(float distance, float radius) {
        if (radius <= 0 || distance >= radius) return 0;
        float edge = 1 - Math.max(0, distance) / radius;
        return edge * edge;
    }

    /** A surface colour channel {@code base} under a light channel {@code lightChannel} at {@code amount} 0..1. */
    public static int channel(int base, int lightChannel, float amount) {
        float blend = MsMath.clamp(amount * .9f, 0f, .95f);
        return MsMath.clamp(Math.round(base * (1 - blend * (1 - lightChannel / 255f))), 0, 255);
    }

    private final class Lit implements VertexConsumer {
        private final VertexConsumer target;
        private float x, y, z;
        private int r = 255, g = 255, b = 255, a = 255, block, sky;

        Lit(VertexConsumer target) { this.target = target; }

        //? if >=1.21 {
        @Override public VertexConsumer addVertex(float x, float y, float z) {
            this.x = x; this.y = y; this.z = z;
            target.addVertex(x, y, z); return this;
        }
        // Hold these attributes until the normal arrives. BufferBuilder accepts each element once.
        @Override public VertexConsumer setColor(int r, int g, int b, int a) {
            this.r = r; this.g = g; this.b = b; this.a = a; return this;
        }
        @Override public VertexConsumer setUv(float u, float v) { target.setUv(u, v); return this; }
        @Override public VertexConsumer setUv1(int u, int v) { target.setUv1(u, v); return this; }
        @Override public VertexConsumer setUv2(int u, int v) { block = u; sky = v; return this; }
        @Override public VertexConsumer setNormal(float nx, float ny, float nz) {
            float dx = position.x - x, dy = position.y - y, dz = position.z - z;
            float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            float normalLength = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            float facing = distance < .0001f || normalLength < .0001f ? 1
                    : Math.max(0, (dx * nx + dy * ny + dz * nz) / (distance * normalLength));
            float amount = Math.min(1, strength * falloff(distance, radius) * (.24f + .76f * facing));
            target.setColor(channel(r, color >> 16 & 255, amount),
                    channel(g, color >> 8 & 255, amount), channel(b, color & 255, amount), a);
            target.setUv2(Math.max(block, Math.round(amount * 240)), sky);
            target.setNormal(nx, ny, nz);
            return this;
        }
        //? } else {
        /*@Override public VertexConsumer vertex(double x, double y, double z) {
            this.x = (float) x; this.y = (float) y; this.z = (float) z;
            target.vertex(x, y, z); return this;
        }
        @Override public VertexConsumer color(int r, int g, int b, int a) {
            this.r = r; this.g = g; this.b = b; this.a = a; return this;
        }
        @Override public VertexConsumer uv(float u, float v) { target.uv(u, v); return this; }
        @Override public VertexConsumer overlayCoords(int u, int v) { target.overlayCoords(u, v); return this; }
        @Override public VertexConsumer uv2(int u, int v) { block = u; sky = v; return this; }
        @Override public VertexConsumer normal(float nx, float ny, float nz) {
            float dx = position.x - x, dy = position.y - y, dz = position.z - z;
            float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            float normalLength = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            float facing = distance < .0001f || normalLength < .0001f ? 1
                    : Math.max(0, (dx * nx + dy * ny + dz * nz) / (distance * normalLength));
            float amount = Math.min(1, strength * falloff(distance, radius) * (.24f + .76f * facing));
            target.color(channel(r, color >> 16 & 255, amount),
                    channel(g, color >> 8 & 255, amount), channel(b, color & 255, amount), a);
            target.uv2(Math.max(block, Math.round(amount * 240)), sky);
            target.normal(nx, ny, nz);
            return this;
        }
        @Override public void endVertex() { target.endVertex(); }
        @Override public void defaultColor(int r, int g, int b, int a) { target.defaultColor(r, g, b, a); }
        @Override public void unsetDefaultColor() { target.unsetDefaultColor(); }
        *///? }
    }
}
