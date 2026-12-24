package org.haruyq.mediasystems.lighting.scene;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import org.haruyq.mediasystems.api.lighting.client.SceneLights;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * Cached 2048x2048 R32F shadow atlas (64 tiles of 256x256) for {@link SceneLights.Kind#SPOT} lights, raymarched
 * directly from {@link SceneVoxels}' 4x4x4 quarter-block HDDA grid ONLY when a spotlight's geometry or world blocks
 * change. Enables pixel-perfect circular spotlight cones with smooth PCF shadows in {@code scene_surface.fsh} at
 * near-zero per-frame cost (0 raymarches per pixel, 0 shadow re-bake on color/dim/toggle changes).
 */
final class SceneSpotShadowAtlas {
    static final int SHADOW_UNIT = 7;
    static final int ATLAS_SIZE = 2048;
    static final int TILE_SIZE = 256;
    private static final int GRID = ATLAS_SIZE / TILE_SIZE; // 8 x 8 = 64 tiles
    private static final int MAX_TILES = GRID * GRID;
    private static final float MAX_FRUSTUM_TAN = 2.4f;

    private static ShaderInstance shader;
    private static int fbo;
    private static int texture;
    private static boolean usable = true;
    private static final boolean[] used = new boolean[MAX_TILES];
    private static final Map<Long, Slot> SLOTS = new HashMap<>();

    static final class Slot {
        final int index;
        final float u0;
        final float v0;
        final float scale = (float) TILE_SIZE / ATLAS_SIZE;
        double originX = Double.NaN;
        double originY = Double.NaN;
        double originZ = Double.NaN;
        final Vector3f direction = new Vector3f(Float.NaN, Float.NaN, Float.NaN);
        final Vector3f right = new Vector3f(1, 0, 0);
        final Vector3f up = new Vector3f(0, 0, 1);
        float frustumTan;
        float range;
        long worldRevision = -1L;
        long lastFrame;
        boolean ready;

        Slot(int index) {
            this.index = index;
            this.u0 = (index % GRID) * scale;
            this.v0 = (index / GRID) * scale;
        }
    }

    private SceneSpotShadowAtlas() {}

    static void setShader(ShaderInstance loaded) {
        shader = loaded;
        SLOTS.values().forEach(s -> s.ready = false);
    }

    static int texture() {
        return texture;
    }

    static Slot getReady(long id) {
        Slot s = SLOTS.get(id);
        return s != null && s.ready ? s : null;
    }

    /** Ensures {@code id}'s spotlight shadow tile is up to date (0 GPU cost when unchanged). */
    static Slot prepare(long id, SceneLights.Spec spec, long frame) {
        if (shader == null || !usable || !SceneVoxels.ready()) {
            return null;
        }
        float frustumTan = Math.max(spec.paramA(), 0.08f) * 1.06f;
        if (frustumTan > MAX_FRUSTUM_TAN) {
            return null;
        }
        Vec3 o = spec.origin();
        if (!SceneVoxels.containsPoint(o.x, o.y, o.z)) {
            return getReady(id);
        }
        if (!ensureAtlas()) {
            return null;
        }
        Slot slot = SLOTS.get(id);
        if (slot == null) {
            int free = allocateSlot(frame);
            if (free < 0) return null;
            slot = new Slot(free);
            SLOTS.put(id, slot);
        }
        slot.lastFrame = frame;
        long wRev = SceneVoxels.worldRevision();
        Vec3 d = spec.direction();
        boolean unchanged = slot.ready
                && slot.worldRevision == wRev
                && Math.abs(slot.frustumTan - frustumTan) < 1e-4f
                && Math.abs(slot.range - spec.range()) < 1e-3f
                && Math.abs(slot.originX - o.x) < 1e-4
                && Math.abs(slot.originY - o.y) < 1e-4
                && Math.abs(slot.originZ - o.z) < 1e-4
                && Math.abs(slot.direction.x - (float) d.x) < 1e-4f
                && Math.abs(slot.direction.y - (float) d.y) < 1e-4f
                && Math.abs(slot.direction.z - (float) d.z) < 1e-4f;
        if (unchanged) {
            return slot;
        }
        slot.originX = o.x;
        slot.originY = o.y;
        slot.originZ = o.z;
        slot.direction.set((float) d.x, (float) d.y, (float) d.z).normalize();
        Vector3f refUp = Math.abs(slot.direction.y) > 0.99f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
        slot.right.set(slot.direction).cross(refUp).normalize();
        slot.up.set(slot.right).cross(slot.direction);
        slot.frustumTan = frustumTan;
        slot.range = spec.range();
        slot.worldRevision = wRev;
        bakeTile(slot);
        slot.ready = true;
        return slot;
    }

    static void bindAtlasTexture() {
        if (texture == 0) return;
        int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + SHADOW_UNIT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        RenderSystem.activeTexture(prevActive);
    }

    static void release(long id) {
        Slot removed = SLOTS.remove(id);
        if (removed != null) {
            used[removed.index] = false;
        }
    }

    static void close() {
        SLOTS.clear();
        for (int i = 0; i < MAX_TILES; i++) used[i] = false;
        if (fbo != 0) {
            GL30.glDeleteFramebuffers(fbo);
            fbo = 0;
        }
        if (texture != 0) {
            GL11.glDeleteTextures(texture);
            texture = 0;
        }
    }

    private static int allocateSlot(long frame) {
        for (int i = 0; i < MAX_TILES; i++) {
            if (!used[i]) {
                used[i] = true;
                return i;
            }
        }
        for (Iterator<Map.Entry<Long, Slot>> it = SLOTS.entrySet().iterator(); it.hasNext(); ) {
            Slot s = it.next().getValue();
            if (frame - s.lastFrame > 60) {
                int idx = s.index;
                it.remove();
                return idx;
            }
        }
        return -1;
    }

    private static boolean ensureAtlas() {
        if (fbo != 0) return true;
        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            texture = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R32F, ATLAS_SIZE, ATLAS_SIZE, 0,
                    GL11.GL_RED, GL11.GL_FLOAT, (ByteBuffer) null);
            fbo = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, fbo);
            GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                    GL11.GL_TEXTURE_2D, texture, 0);
            if (GL30.glCheckFramebufferStatus(GL30.GL_DRAW_FRAMEBUFFER) != GL30.GL_FRAMEBUFFER_COMPLETE) {
                usable = false;
                close();
                return false;
            }
            return true;
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, prevTex);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
        }
    }

    private static void bakeTile(Slot slot) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer viewport = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
            boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            var colorMask = stack.malloc(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, colorMask);
            try {
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, fbo);
                int tx = (slot.index % GRID) * TILE_SIZE;
                int ty = (slot.index / GRID) * TILE_SIZE;
                RenderSystem.viewport(tx, ty, TILE_SIZE, TILE_SIZE);
                GL11.glDisable(GL11.GL_DEPTH_TEST);
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
                GL11.glColorMask(true, true, true, true);

                BlockPos ref = new BlockPos(Mth.floor(slot.originX), Mth.floor(slot.originY), Mth.floor(slot.originZ));
                SceneVoxels.bind(shader, ref);
                shader.safeGetUniform("OriginLocal").set(
                        (float) (slot.originX - ref.getX()),
                        (float) (slot.originY - ref.getY()),
                        (float) (slot.originZ - ref.getZ()));
                shader.safeGetUniform("Direction").set(slot.direction);
                shader.safeGetUniform("ShadowRight").set(slot.right);
                shader.safeGetUniform("ShadowUp").set(slot.up);
                shader.safeGetUniform("FrustumTan").set(slot.frustumTan);
                shader.safeGetUniform("Range").set(slot.range);

                RenderSystem.setShader(() -> shader);
                BufferBuilder quad = org.haruyq.mediasystems.client.MsClientCompat.tesselatorBegin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
                org.haruyq.mediasystems.client.MsVertex.pos(quad, -1f, -1f, 0f);
                org.haruyq.mediasystems.client.MsVertex.pos(quad, 1f, -1f, 0f);
                org.haruyq.mediasystems.client.MsVertex.pos(quad, 1f, 1f, 0f);
                org.haruyq.mediasystems.client.MsVertex.pos(quad, -1f, 1f, 0f);
                org.haruyq.mediasystems.client.MsClientCompat.tesselatorDraw(quad);
            } finally {
                RenderSystem.activeTexture(prevActive);
                if (depth) GL11.glEnable(GL11.GL_DEPTH_TEST); else GL11.glDisable(GL11.GL_DEPTH_TEST);
                if (blend) GL11.glEnable(GL11.GL_BLEND); else GL11.glDisable(GL11.GL_BLEND);
                if (cull) GL11.glEnable(GL11.GL_CULL_FACE); else GL11.glDisable(GL11.GL_CULL_FACE);
                if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST); else GL11.glDisable(GL11.GL_SCISSOR_TEST);
                GL11.glColorMask(colorMask.get(0) != 0, colorMask.get(1) != 0, colorMask.get(2) != 0, colorMask.get(3) != 0);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
                RenderSystem.viewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
            }
        }
    }
}
