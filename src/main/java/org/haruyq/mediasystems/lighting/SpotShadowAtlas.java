package org.haruyq.mediasystems.lighting;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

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

/**
 * Voxel-derived spotlight shadow map atlas: renders a 256x256 Euclidean hit-distance map per spotlight directly from
 * {@link LightingOcclusion}'s 3D occupancy grid and caches it until the light moves or blocks change.
 * Eliminates per-pixel 512-step 3D DDA raymarching in {@code spot_light.fsh} and enables smooth 4-tap PCF shadows.
 */
final class SpotShadowAtlas {
    static final int ATLAS_UNIT = 6;
    static final int ATLAS_SIZE = 2048;
    static final int TILE_SIZE = 256;
    private static final int GRID = ATLAS_SIZE / TILE_SIZE; // 8 x 8 = 64 tiles
    private static final int MAX_TILES = GRID * GRID;
    private static final float MAX_FRUSTUM_TAN = 1.85f;

    private static ShaderInstance shader;
    private static int fbo;
    private static int texture;
    private static boolean usable = true;
    private static final boolean[] used = new boolean[MAX_TILES];
    private static final Map<Object, Slot> SLOTS = new HashMap<>();

    static final class Slot {
        final int index;
        final float u0;
        final float v0;
        final float scale = (float) TILE_SIZE / ATLAS_SIZE;
        final Vector3f origin = new Vector3f(Float.NaN, Float.NaN, Float.NaN);
        final Vector3f direction = new Vector3f(Float.NaN, Float.NaN, Float.NaN);
        final Vector3f right = new Vector3f(1, 0, 0);
        final Vector3f up = new Vector3f(0, 0, 1);
        float frustumTan;
        float range;
        BlockPos lampPos = BlockPos.ZERO;
        long occlusionRevision = -1;
        long lastFrame;
        boolean ready;

        Slot(int index) {
            this.index = index;
            this.u0 = (index % GRID) * scale;
            this.v0 = (index / GRID) * scale;
        }
    }

    private SpotShadowAtlas() {}

    static void setShader(ShaderInstance loaded) {
        shader = loaded;
        // Force all tiles to rebake after shader reload.
        SLOTS.values().forEach(slot -> slot.ready = false);
    }

    /**
     * Ensures {@code key}'s spotlight shadow tile is up to date (0 GPU work if unchanged since last frame).
     * Returns null if cone is too wide or atlas is full/unavailable (caller falls back to per-pixel HDDA).
     */
    static Slot prepare(Object key, BlockPos lampPos, Vector3f origin, Vector3f direction,
                        float tangent, float range, long frame) {
        float frustumTan = Math.max(tangent, 0.06f) * 1.04f;
        if (shader == null || !usable || frustumTan > MAX_FRUSTUM_TAN || LightingOcclusion.origin() == null) {
            return null;
        }
        if (!ensureAtlas()) {
            return null;
        }
        Slot slot = SLOTS.get(key);
        if (slot == null) {
            int free = allocateSlot(frame);
            if (free < 0) return null;
            slot = new Slot(free);
            SLOTS.put(key, slot);
        }
        slot.lastFrame = frame;
        long rev = LightingOcclusion.revision();
        boolean unchanged = slot.ready
                && slot.occlusionRevision == rev
                && slot.lampPos.equals(lampPos)
                && Math.abs(slot.frustumTan - frustumTan) < 1e-4f
                && Math.abs(slot.range - range) < 1e-3f
                && slot.origin.distanceSquared(origin) < 1e-6f
                && slot.direction.distanceSquared(direction) < 1e-7f;
        if (unchanged) {
            return slot;
        }
        slot.origin.set(origin);
        slot.direction.set(direction).normalize();
        Vector3f refUp = Math.abs(slot.direction.y) > 0.99f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
        slot.right.set(slot.direction).cross(refUp).normalize();
        slot.up.set(slot.right).cross(slot.direction);
        slot.frustumTan = frustumTan;
        slot.range = range;
        slot.lampPos = lampPos.immutable();
        slot.occlusionRevision = rev;
        bakeTile(slot);
        slot.ready = true;
        return slot;
    }

    static void bind(ShaderInstance target, Slot slot) {
        if (slot == null || texture == 0) {
            target.safeGetUniform("ShadowTile").set(0f, 0f, 0f, 1f);
            return;
        }
        GlStateManager._activeTexture(GL13.GL_TEXTURE0 + ATLAS_UNIT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        target.safeGetUniform("ShadowAtlas").set(ATLAS_UNIT);
        target.safeGetUniform("ShadowTile").set(slot.u0, slot.v0, slot.scale, slot.frustumTan);
        target.safeGetUniform("ShadowRight").set(slot.right);
        target.safeGetUniform("ShadowUp").set(slot.up);
    }

    static void release(Object key) {
        Slot removed = SLOTS.remove(key);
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
        // Evict any stale slot not drawn for > 60 frames.
        for (Iterator<Map.Entry<Object, Slot>> it = SLOTS.entrySet().iterator(); it.hasNext(); ) {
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
            try {
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, fbo);
                int tx = (slot.index % GRID) * TILE_SIZE;
                int ty = (slot.index / GRID) * TILE_SIZE;
                RenderSystem.viewport(tx, ty, TILE_SIZE, TILE_SIZE);
                RenderSystem.disableDepthTest();
                RenderSystem.depthMask(false);
                RenderSystem.disableBlend();
                RenderSystem.disableCull();
                RenderSystem.colorMask(true, true, true, true);

                LightingOcclusion.bind(shader, slot.lampPos);
                shader.safeGetUniform("Origin").set(slot.origin);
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
                RenderSystem.enableCull();
                RenderSystem.depthMask(true);
                RenderSystem.enableDepthTest();
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
                RenderSystem.viewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
            }
        }
    }
}
