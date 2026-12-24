package org.haruyq.mediasystems.client;

import org.joml.Matrix4f;
//? if >=1.21 {
import org.joml.Matrix4fStack;
//? }

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.valueproviders.SampledFloat;

/**
 * Client-only version-compat helpers bridging MC 1.21.1 and MC 1.20.1 rendering, camera, timer, and sound APIs.
 */
public final class MsClientCompat {
    private MsClientCompat() {
    }

    public static float partialTick(Minecraft mc, boolean runsNormally) {
        //? if >=1.21 {
        return mc.getTimer().getGameTimeDeltaPartialTick(runsNormally);
        //? } else {
        /*return mc.getFrameTime();
        *///? }
    }

    public static float partialTick(Camera camera) {
        //? if >=1.21 {
        return camera.getPartialTickTime();
        //? } else {
        /*return Minecraft.getInstance().getFrameTime();
        *///? }
    }

    public static float realtimeDeltaTicks(Minecraft mc) {
        //? if >=1.21 {
        return mc.getTimer().getRealtimeDeltaTicks();
        //? } else {
        /*return mc.getDeltaFrameTime();
        *///? }
    }

    public static boolean showDebugScreen(Minecraft mc) {
        //? if >=1.21 {
        return mc.getDebugOverlay().showDebugScreen();
        //? } else {
        /*return mc.options.renderDebug;
        *///? }
    }

    public static void pushModelView(Matrix4f matrix) {
        //? if >=1.21 {
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.set(matrix);
        RenderSystem.applyModelViewMatrix();
        //? } else {
        /*PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.setIdentity();
        view.mulPoseMatrix(matrix);
        RenderSystem.applyModelViewMatrix();
        *///? }
    }

    public static void pushModelViewIdentity() {
        //? if >=1.21 {
        Matrix4fStack view = RenderSystem.getModelViewStack();
        view.pushMatrix();
        view.identity();
        RenderSystem.applyModelViewMatrix();
        //? } else {
        /*PoseStack view = RenderSystem.getModelViewStack();
        view.pushPose();
        view.setIdentity();
        RenderSystem.applyModelViewMatrix();
        *///? }
    }

    public static void popModelView() {
        //? if >=1.21 {
        RenderSystem.getModelViewStack().popMatrix();
        RenderSystem.applyModelViewMatrix();
        //? } else {
        /*RenderSystem.getModelViewStack().popPose();
        RenderSystem.applyModelViewMatrix();
        *///? }
    }

    public static void mulPose(PoseStack pose, Matrix4f matrix) {
        //? if >=1.21 {
        pose.mulPose(matrix);
        //? } else {
        /*pose.mulPoseMatrix(matrix);
        *///? }
    }

    public static BufferBuilder tesselatorBegin(VertexFormat.Mode mode, VertexFormat format) {
        //? if >=1.21 {
        return Tesselator.getInstance().begin(mode, format);
        //? } else {
        /*BufferBuilder out = Tesselator.getInstance().getBuilder();
        out.begin(mode, format);
        return out;
        *///? }
    }

    public static void tesselatorDraw(BufferBuilder out) {
        //? if >=1.21 {
        BufferUploader.drawWithShader(out.buildOrThrow());
        //? } else {
        /*BufferUploader.drawWithShader(out.end());
        *///? }
    }

    public static void setShaderDefaultUniforms(ShaderInstance shader, VertexFormat.Mode mode,
                                                Matrix4f modelView, Matrix4f projection) {
        //? if >=1.21 {
        shader.setDefaultUniforms(mode, modelView, projection, Minecraft.getInstance().getWindow());
        //? } else {
        /*if (shader.MODEL_VIEW_MATRIX != null) {
            shader.MODEL_VIEW_MATRIX.set(modelView);
        }
        if (shader.PROJECTION_MATRIX != null) {
            shader.PROJECTION_MATRIX.set(projection);
        }
        if (shader.COLOR_MODULATOR != null) {
            shader.COLOR_MODULATOR.set(RenderSystem.getShaderColor());
        }
        if (shader.GLINT_ALPHA != null) {
            shader.GLINT_ALPHA.set(RenderSystem.getShaderGlintAlpha());
        }
        if (shader.FOG_START != null) {
            shader.FOG_START.set(RenderSystem.getShaderFogStart());
        }
        if (shader.FOG_END != null) {
            shader.FOG_END.set(RenderSystem.getShaderFogEnd());
        }
        if (shader.FOG_COLOR != null) {
            shader.FOG_COLOR.set(RenderSystem.getShaderFogColor());
        }
        if (shader.FOG_SHAPE != null) {
            shader.FOG_SHAPE.set(RenderSystem.getShaderFogShape().getIndex());
        }
        if (shader.TEXTURE_MATRIX != null) {
            shader.TEXTURE_MATRIX.set(RenderSystem.getTextureMatrix());
        }
        if (shader.GAME_TIME != null) {
            shader.GAME_TIME.set(RenderSystem.getShaderGameTime());
        }
        if (shader.SCREEN_SIZE != null) {
            var window = Minecraft.getInstance().getWindow();
            shader.SCREEN_SIZE.set((float) window.getWidth(), (float) window.getHeight());
        }
        if (shader.LINE_WIDTH != null && (mode == VertexFormat.Mode.LINES || mode == VertexFormat.Mode.LINE_STRIP)) {
            shader.LINE_WIDTH.set(RenderSystem.getShaderLineWidth());
        }
        *///? }
    }

    public static Sound createSound(ResourceLocation location, SampledFloat volume, SampledFloat pitch,
                                    int weight, Sound.Type type, boolean stream, boolean preload,
                                    int attenuationDistance) {
        //? if >=1.21 {
        return new Sound(location, volume, pitch, weight, type, stream, preload, attenuationDistance);
        //? } else {
        /*return new Sound(location.toString(), volume, pitch, weight, type, stream, preload, attenuationDistance);
        *///? }
    }
}
