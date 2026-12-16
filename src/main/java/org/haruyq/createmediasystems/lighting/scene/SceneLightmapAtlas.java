package org.haruyq.createmediasystems.lighting.scene;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

/**
 * Shared 2048x2048 RGBA16F GPU Surface Cache Lightmap Atlas holding up to 262,144 block-face tiles (4x4 texels each,
 * GL_LINEAR filtered). All STATIC and STATIONARY architectural lights affecting a chunk section sum linearly in HDR
 * into each face's 4x4 tile so runtime shading of 100+ lights costs ONE texture lookup in ONE draw call per section.
 */
final class SceneLightmapAtlas {
    static final int ATLAS_SIZE = 2048;
    static final int TILE_SIZE = 4;
    static final int TILES_PER_ROW = ATLAS_SIZE / TILE_SIZE; // 512
    static final int MAX_TILES = TILES_PER_ROW * TILES_PER_ROW; // 262,144 block faces

    private static int fbo;
    private static int texture;
    private static boolean usable = true;
    private static final List<Range> freeList = new ArrayList<>();

    static final class Range {
        int start;
        int count;

        Range(int start, int count) {
            this.start = start;
            this.count = count;
        }
    }

    static {
        resetAllocator();
    }

    private SceneLightmapAtlas() {}

    private static void resetAllocator() {
        freeList.clear();
        freeList.add(new Range(0, MAX_TILES));
    }

    static boolean ensureReady() {
        if (!usable) return false;
        if (fbo != 0) return true;
        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevTex = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            texture = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, ATLAS_SIZE, ATLAS_SIZE, 0,
                    GL11.GL_RGBA, GL30.GL_HALF_FLOAT, (ByteBuffer) null);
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

    static int fbo() {
        return fbo;
    }

    static int texture() {
        return texture;
    }

    /** Allocates a contiguous slice of {@code count} 4x4 tiles, or returns null if the atlas is full. */
    static Range allocate(int count) {
        if (count <= 0) return null;
        for (int i = 0; i < freeList.size(); i++) {
            Range r = freeList.get(i);
            if (r.count >= count) {
                int start = r.start;
                r.start += count;
                r.count -= count;
                if (r.count == 0) {
                    freeList.remove(i);
                }
                return new Range(start, count);
            }
        }
        return null;
    }

    /** Frees a previously allocated range and coalesces adjacent free blocks. */
    static void free(Range range) {
        if (range == null || range.count <= 0) return;
        freeList.add(new Range(range.start, range.count));
        freeList.sort(Comparator.comparingInt(r -> r.start));
        for (int i = 0; i + 1 < freeList.size(); ) {
            Range a = freeList.get(i);
            Range b = freeList.get(i + 1);
            if (a.start + a.count == b.start) {
                a.count += b.count;
                freeList.remove(i + 1);
            } else {
                i++;
            }
        }
    }

    static void close() {
        resetAllocator();
        if (fbo != 0) {
            GL30.glDeleteFramebuffers(fbo);
            fbo = 0;
        }
        if (texture != 0) {
            GL11.glDeleteTextures(texture);
            texture = 0;
        }
    }
}
