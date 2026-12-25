package org.haruyq.mediasystems.client;

import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.block.model.BakedQuad;

/**
 * Version-neutral vertex emission helpers bridging MC 1.21's {@code addVertex/setColor/setUv/setOverlay/setLight/setNormal}
 * and MC 1.20.1's {@code vertex/color/uv/overlayCoords/uv2/normal/endVertex}.
 */
public final class MsVertex {
    private MsVertex() {
    }

    public static void pos(VertexConsumer out, float x, float y, float z) {
        //? if >=1.21 {
        out.addVertex(x, y, z);
        //? } else {
        /*out.vertex(x, y, z).endVertex();
        *///? }
    }

    public static void posUv(VertexConsumer out, float x, float y, float z, float u, float v) {
        //? if >=1.21 {
        out.addVertex(x, y, z).setUv(u, v);
        //? } else {
        /*out.vertex(x, y, z).uv(u, v).endVertex();
        *///? }
    }

    public static void posColor(VertexConsumer out, Matrix4f mat, float x, float y, float z, int argb) {
        //? if >=1.21 {
        out.addVertex(mat, x, y, z).setColor(argb);
        //? } else {
        /*out.vertex(mat, x, y, z).color(argb).endVertex();
        *///? }
    }

    public static void posColor(VertexConsumer out, Matrix4f mat, float x, float y, float z,
                                int r, int g, int b, int a) {
        //? if >=1.21 {
        out.addVertex(mat, x, y, z).setColor(r, g, b, a);
        //? } else {
        /*out.vertex(mat, x, y, z).color(r, g, b, a).endVertex();
        *///? }
    }

    public static void posColor(VertexConsumer out, PoseStack.Pose pose, float x, float y, float z,
                                int r, int g, int b, int a) {
        //? if >=1.21 {
        out.addVertex(pose, x, y, z).setColor(r, g, b, a);
        //? } else {
        /*out.vertex(pose.pose(), x, y, z).color(r, g, b, a).endVertex();
        *///? }
    }

    public static void posUvColor(VertexConsumer out, Matrix4f mat, float x, float y, float z,
                                  float u, float v, int r, int g, int b, int a) {
        //? if >=1.21 {
        out.addVertex(mat, x, y, z).setUv(u, v).setColor(r, g, b, a);
        //? } else {
        /*out.vertex(mat, x, y, z).uv(u, v).color(r, g, b, a).endVertex();
        *///? }
    }

    public static void posColorLight(VertexConsumer out, Matrix4f mat, float x, float y, float z,
                                     int r, int g, int b, int a, int light) {
        //? if >=1.21 {
        out.addVertex(mat, x, y, z).setColor(r, g, b, a).setLight(light);
        //? } else {
        /*out.vertex(mat, x, y, z).color(r, g, b, a).uv2(light).endVertex();
        *///? }
    }

    public static void posColorUvLight(VertexConsumer out, Matrix4f mat, float x, float y, float z,
                                       int r, int g, int b, int a, float u, float v, int light) {
        //? if >=1.21 {
        out.addVertex(mat, x, y, z).setColor(r, g, b, a).setUv(u, v).setLight(light);
        //? } else {
        /*out.vertex(mat, x, y, z).color(r, g, b, a).uv(u, v).uv2(light).endVertex();
        *///? }
    }

    public static void posColorUvOverlayLightNormal(VertexConsumer out, PoseStack.Pose pose,
                                                    float x, float y, float z,
                                                    int r, int g, int b, int a,
                                                    float u, float v, int overlay, int light,
                                                    float nx, float ny, float nz) {
        //? if >=1.21 {
        out.addVertex(pose, x, y, z).setColor(r, g, b, a).setUv(u, v)
                .setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        //? } else {
        /*out.vertex(pose.pose(), x, y, z).color(r, g, b, a).uv(u, v)
                .overlayCoords(overlay).uv2(light).normal(pose.normal(), nx, ny, nz).endVertex();
        *///? }
    }

    public static void posColorUvOverlayLightNormal(VertexConsumer out, Matrix4f mat,
                                                    float x, float y, float z,
                                                    int r, int g, int b, int a,
                                                    float u, float v, int overlay, int light,
                                                    float nx, float ny, float nz) {
        //? if >=1.21 {
        out.addVertex(mat, x, y, z).setColor(r, g, b, a).setUv(u, v)
                .setOverlay(overlay).setLight(light).setNormal(nx, ny, nz);
        //? } else {
        /*out.vertex(mat, x, y, z).color(r, g, b, a).uv(u, v)
                .overlayCoords(overlay).uv2(light).normal(nx, ny, nz).endVertex();
        *///? }
    }

    public static void posColorUvOverlayLightNormalArgb(VertexConsumer out, PoseStack.Pose pose,
                                                        float x, float y, float z,
                                                        int argb, float u, float v, int overlay, int light,
                                                        float nx, float ny, float nz) {
        //? if >=1.21 {
        out.addVertex(pose, x, y, z).setColor(argb).setUv(u, v)
                .setOverlay(overlay).setLight(light).setNormal(pose, nx, ny, nz);
        //? } else {
        /*out.vertex(pose.pose(), x, y, z).color(argb).uv(u, v)
                .overlayCoords(overlay).uv2(light).normal(pose.normal(), nx, ny, nz).endVertex();
        *///? }
    }

    public static void posColorUvOverlayLightNormalArgb(VertexConsumer out, org.joml.Matrix4f poseMat, org.joml.Matrix3f normalMat,
                                                        float x, float y, float z,
                                                        int argb, float u, float v, int overlay, int light,
                                                        float nx, float ny, float nz) {
        //? if >=1.21 {
        org.joml.Vector3f n = normalMat.transform(new org.joml.Vector3f(nx, ny, nz));
        out.addVertex(poseMat, x, y, z).setColor(argb).setUv(u, v)
                .setOverlay(overlay).setLight(light).setNormal(n.x, n.y, n.z);
        //? } else {
        /*out.vertex(poseMat, x, y, z).color(argb).uv(u, v)
                .overlayCoords(overlay).uv2(light).normal(normalMat, nx, ny, nz).endVertex();
        *///? }
    }

    public static float spriteU(net.minecraft.client.renderer.texture.TextureAtlasSprite sprite, float normalized) {
        //? if >=1.21 {
        return sprite.getU(normalized);
        //? } else {
        /*return sprite.getU(normalized * 16.0);
        *///? }
    }

    public static float spriteV(net.minecraft.client.renderer.texture.TextureAtlasSprite sprite, float normalized) {
        //? if >=1.21 {
        return sprite.getV(normalized);
        //? } else {
        /*return sprite.getV(normalized * 16.0);
        *///? }
    }

    public static void putBulkData(VertexConsumer out, PoseStack.Pose pose, BakedQuad quad,
                                   float r, float g, float b, float a, int light, int overlay) {
        //? if >=1.21 {
        out.putBulkData(pose, quad, r, g, b, a, light, overlay);
        //? } else {
        /*out.putBulkData(pose, quad, r, g, b, light, overlay);
        *///? }
    }
}
