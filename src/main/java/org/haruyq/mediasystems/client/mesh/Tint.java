package org.haruyq.mediasystems.client.mesh;

import com.mojang.blaze3d.vertex.VertexConsumer;

/** Multiplies every vertex's colour by {@code color} (0xRRGGBB) and its alpha by {@code alpha}/255. */
public record Tint(VertexConsumer target, int color, int alpha) implements VertexConsumer {
    //? if >=1.21 {
    @Override public VertexConsumer addVertex(float x, float y, float z) { target.addVertex(x, y, z); return this; }
    @Override public VertexConsumer setColor(int r, int g, int b, int a) {
        target.setColor(r * (color >> 16 & 255) / 255, g * (color >> 8 & 255) / 255, b * (color & 255) / 255, a * alpha / 255);
        return this;
    }
    @Override public VertexConsumer setUv(float u, float v) { target.setUv(u, v); return this; }
    @Override public VertexConsumer setUv1(int u, int v) { target.setUv1(u, v); return this; }
    @Override public VertexConsumer setUv2(int u, int v) { target.setUv2(u, v); return this; }
    @Override public VertexConsumer setNormal(float x, float y, float z) { target.setNormal(x, y, z); return this; }
    //? } else {
    /*@Override public VertexConsumer vertex(double x, double y, double z) { target.vertex(x, y, z); return this; }
    @Override public VertexConsumer color(int r, int g, int b, int a) {
        target.color(r * (color >> 16 & 255) / 255, g * (color >> 8 & 255) / 255, b * (color & 255) / 255, a * alpha / 255);
        return this;
    }
    @Override public VertexConsumer uv(float u, float v) { target.uv(u, v); return this; }
    @Override public VertexConsumer overlayCoords(int u, int v) { target.overlayCoords(u, v); return this; }
    @Override public VertexConsumer uv2(int u, int v) { target.uv2(u, v); return this; }
    @Override public VertexConsumer normal(float x, float y, float z) { target.normal(x, y, z); return this; }
    @Override public void endVertex() { target.endVertex(); }
    @Override public void defaultColor(int r, int g, int b, int a) { target.defaultColor(r, g, b, a); }
    @Override public void unsetDefaultColor() { target.unsetDefaultColor(); }
    *///? }
}
