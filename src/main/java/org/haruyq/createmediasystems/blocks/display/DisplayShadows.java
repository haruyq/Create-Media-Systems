package org.haruyq.createmediasystems.blocks.display;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;

/**
 * Bakes per-sub-block 8-zone screen visibility (4x4 texels per quad across 2 half-height bands) and 1-bounce colored
 * GI (2x2 texels per quad) on the GPU in bounded batches using a 2-level Hierarchical DDA (4x4x4 coarse empty-brick
 * grid + fine 4x4x4 sub-block shapes). Releases the temporary 3D voxel textures as soon as baking finishes, so runtime
 * rendering performs ZERO per-pixel voxel raymarching.
 */
final class DisplayShadows implements AutoCloseable {
    private static final int WIDTH = 1024;
    static final int QUADS_PER_ROW = WIDTH / 4; // 256 quads per 4-texel band row
    private static final int RAYS_PER_FRAME = 524_288;
    /** Total rays per quad across all 3 passes: 16*16 (pass 0) + 16*16 (pass 1) + 4*64 (pass 2) = 768. */
    private static final int RAYS_PER_QUAD = 768;

    private static ShaderInstance shader;
    private static final Budget BUDGET = new Budget(RAYS_PER_FRAME);
    private final TextureTarget visibility;
    private final BlockPos min;
    private final DisplayBlock.Screen screen;
    private final float width;
    private final float height;
    private final int bandHeight;
    private int voxels;
    private int coarseVoxels;
    private int shapes;
    private int shadedQuads;

    static void setShader(ShaderInstance loaded) {
        shader = loaded;
    }

    static final class Budget {
        private final int limit;
        private long frame = -1;
        private int remaining;

        Budget(int limit) {
            this.limit = limit;
        }

        int take(long frame, int vertices, int rays) {
            if (this.frame != frame) {
                this.frame = frame;
                remaining = limit;
            }
            int count = Math.min(vertices, remaining / rays);
            remaining -= count * rays;
            return count;
        }
    }

    /**
     * The cells of a block's 4 x 4 x 4 whose middles the box holds, a bit each (x + 4y + 16z): what of the block
     * stands in the light's way, to a quarter of a block.
     */
    static long cells(double x0, double y0, double z0, double x1, double y1, double z1) {
        long bits = 0;
        for (int i = 0; i < 64; i++) {
            double x = ((i & 3) + 0.5) / 4, y = ((i >> 2 & 3) + 0.5) / 4, z = ((i >> 4) + 0.5) / 4;
            if (x >= x0 && x < x1 && y >= y0 && y < y1 && z >= z0 && z < z1) {
                bits |= 1L << i;
            }
        }
        return bits;
    }

    /**
     * Two bytes per block: what stands in the light's way there (0 nothing, 255 all of it, else which of shapes), and
     * its map colour's id, for the light it reflects. Also builds a 4x4x4 coarse empty-brick mask for HDDA skipping.
     */
    static final class Grid implements AutoCloseable {
        final BlockPos min;
        final int width;
        final int height;
        final int depth;
        final int coarseWidth;
        final int coarseHeight;
        final int coarseDepth;
        final ByteBuffer cells;
        final ByteBuffer coarse;
        /** What less than a whole block fills of it (see DisplayShadows.cells), from 1. */
        final long[] shapes = new long[255];
        private int count = 1;

        Grid(BlockPos min, BlockPos max) {
            this.min = min;
            width = max.getX() - min.getX() + 1;
            height = max.getY() - min.getY() + 1;
            depth = max.getZ() - min.getZ() + 1;
            coarseWidth = (width + 3) >> 2;
            coarseHeight = (height + 3) >> 2;
            coarseDepth = (depth + 3) >> 2;
            cells = MemoryUtil.memCalloc(Math.multiplyExact(Math.multiplyExact(width, height), depth * 2));
            coarse = MemoryUtil.memCalloc(Math.multiplyExact(Math.multiplyExact(coarseWidth, coarseHeight), coarseDepth));
        }

        void block(int x, int y, int z, long shape, int colour) {
            if (shape == 0) {
                return;
            }
            int kind = 255;
            if (shape != -1L) {
                int known = 1;
                while (known < count && shapes[known] != shape) {
                    known++;
                }
                if (known < shapes.length) {
                    shapes[known] = shape;
                    count = Math.max(count, known + 1);
                    kind = known;
                }
            }
            int lx = x - min.getX(), ly = y - min.getY(), lz = z - min.getZ();
            int index = 2 * (lx + width * (ly + height * lz));
            cells.put(index, (byte) kind).put(index + 1, (byte) colour);
            int cx = lx >> 2, cy = ly >> 2, cz = lz >> 2;
            coarse.put(cx + coarseWidth * (cy + coarseHeight * cz), (byte) 1);
        }

        @Override
        public void close() {
            MemoryUtil.memFree(cells);
            MemoryUtil.memFree(coarse);
        }
    }

    DisplayShadows(Grid grid, DisplayBlock.Screen screen, float width, float height, int vertices) {
        min = grid.min;
        this.screen = screen;
        this.width = width;
        this.height = height;
        int totalQuads = Math.max(1, (vertices + 3) / 4);
        int tileRows = Math.max(1, (totalQuads + QUADS_PER_ROW - 1) / QUADS_PER_ROW);
        bandHeight = tileRows * 4;
        int totalHeight = bandHeight * 2 + tileRows * 2;

        int framebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer viewport = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            visibility = new TextureTarget(WIDTH, totalHeight, false, Minecraft.ON_OSX);
            // Smooth hardware bilinear interpolation inside each 4x4 / 2x2 sub-block tile.
            visibility.setFilterMode(GL11.GL_LINEAR);
            RenderSystem.viewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
        }
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);

        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0);
        int previous = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
        int unpackBuffer = GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING);
        int[] stores = {GL11.GL_UNPACK_ALIGNMENT, GL11.GL_UNPACK_ROW_LENGTH, GL12.GL_UNPACK_IMAGE_HEIGHT,
                GL11.GL_UNPACK_SKIP_PIXELS, GL11.GL_UNPACK_SKIP_ROWS, GL12.GL_UNPACK_SKIP_IMAGES};
        int[] values = new int[stores.length];
        for (int i = 0; i < stores.length; i++) {
            values[i] = GL11.glGetInteger(stores[i]);
        }
        voxels = GL11.glGenTextures();
        coarseVoxels = GL11.glGenTextures();
        try {
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            for (int i = 0; i < stores.length; i++) {
                GL11.glPixelStorei(stores[i], i == 0 ? 1 : 0);
            }
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, voxels);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL12.glTexImage3D(GL12.GL_TEXTURE_3D, 0, GL30.GL_RG8UI, grid.width, grid.height, grid.depth, 0,
                    GL30.GL_RG_INTEGER, GL11.GL_UNSIGNED_BYTE, grid.cells);

            GL11.glBindTexture(GL12.GL_TEXTURE_3D, coarseVoxels);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL12.glTexImage3D(GL12.GL_TEXTURE_3D, 0, GL30.GL_R8UI, grid.coarseWidth, grid.coarseHeight, grid.coarseDepth,
                    0, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_BYTE, grid.coarse);

            shapes = TextureUtil.generateTextureId();
            RenderSystem.bindTexture(shapes);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                ByteBuffer bits = stack.calloc(2 * 256 * Long.BYTES);
                bits.asLongBuffer().put(grid.shapes);
                for (int id = 0; id < 64; id++) {
                    bits.putLong((256 + id) * Long.BYTES, MapColor.byId(id).col);
                }
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RG32UI, 256, 2, 0, GL30.GL_RG_INTEGER,
                        GL11.GL_UNSIGNED_INT, bits);
            }
        } catch (Throwable error) {
            close();
            throw error;
        } finally {
            for (int i = 0; i < stores.length; i++) {
                GL11.glPixelStorei(stores[i], values[i]);
            }
            GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, unpackBuffer);
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, previous);
            RenderSystem.activeTexture(active);
        }
    }

    int texture() {
        return visibility.getColorTextureId();
    }

    int bandHeight() {
        return bandHeight;
    }

    boolean advance(long frame, VertexBuffer[] buffers, int[] counts) {
        int q0 = counts[0] / 4;
        int q1 = counts[1] / 4;
        int totalQuads = q0 + q1;
        if (shadedQuads >= totalQuads) {
            releaseVoxels();
            return true;
        }
        if (shader == null || voxels == 0) {
            return false;
        }
        int count = BUDGET.take(frame, totalQuads - shadedQuads, RAYS_PER_QUAD);
        if (count == 0) {
            return false;
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer viewport = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            int framebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            RenderSystem.activeTexture(GL13.GL_TEXTURE2);
            int prev3d2 = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, coarseVoxels);
            RenderSystem.activeTexture(GL13.GL_TEXTURE1);
            RenderSystem.bindTexture(shapes);
            RenderSystem.activeTexture(GL13.GL_TEXTURE0);
            int previous = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
            boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
            boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            ByteBuffer color = stack.malloc(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, color);
            try {
                visibility.bindWrite(true);
                GL11.glDisable(GL11.GL_DEPTH_TEST);
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
                GL11.glColorMask(true, true, true, true);
                GL11.glBindTexture(GL12.GL_TEXTURE_3D, voxels);
                shader.safeGetUniform("Size").set((float) WIDTH, (float) visibility.height);
                shader.safeGetUniform("BandHeight").set(bandHeight);
                shader.safeGetUniform("VoxelMin").set((float) min.getX(), (float) min.getY(), (float) min.getZ());
                Vec3 origin = screen.origin();
                Vec3 right = screen.right();
                Vec3 out = screen.out();
                shader.safeGetUniform("ScreenOrigin").set((float) origin.x, (float) origin.y, (float) origin.z);
                shader.safeGetUniform("ScreenRight").set((float) right.x, (float) right.y, (float) right.z);
                shader.safeGetUniform("ScreenOut").set((float) out.x, (float) out.y, (float) out.z);
                shader.safeGetUniform("PictureSize").set(width, height);
                int end = shadedQuads + count;
                for (int pass = 0; pass < 3; pass++) {
                    shader.safeGetUniform("Pass").set(pass);
                    if (shadedQuads < q0) {
                        drawQuads(buffers[0], shadedQuads, Math.min(end, q0) - shadedQuads, 0, q0);
                    }
                    if (end > q0) {
                        int start = Math.max(shadedQuads, q0);
                        drawQuads(buffers[1], start - q0, end - start, q0, q1);
                    }
                }
                shadedQuads = end;
            } finally {
                shader.clear();
                VertexBuffer.unbind();
                GL11.glBindTexture(GL12.GL_TEXTURE_3D, previous);
                RenderSystem.activeTexture(GL13.GL_TEXTURE2);
                GL11.glBindTexture(GL12.GL_TEXTURE_3D, prev3d2);
                RenderSystem.activeTexture(active);
                if (depth) GL11.glEnable(GL11.GL_DEPTH_TEST);
                if (blend) GL11.glEnable(GL11.GL_BLEND);
                if (cull) GL11.glEnable(GL11.GL_CULL_FACE);
                if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST);
                GL11.glColorMask(color.get(0) != 0, color.get(1) != 0, color.get(2) != 0, color.get(3) != 0);
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
                RenderSystem.viewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
            }
        }
        if (shadedQuads >= totalQuads) {
            releaseVoxels();
            return true;
        }
        return false;
    }

    private void drawQuads(VertexBuffer buffer, int firstQuad, int quadCount, int quadOffset, int totalBufferQuads) {
        if (buffer == null || quadCount <= 0) return;
        shader.safeGetUniform("QuadOffset").set(quadOffset);
        buffer.bind();
        RenderSystem.AutoStorageIndexBuffer auto = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
        auto.bind(totalBufferQuads * 6);
        shader.apply();
        GL11.glDrawElements(GL11.GL_TRIANGLES, quadCount * 6, auto.type().asGLType,
                (long) firstQuad * 6 * auto.type().bytes);
    }

    private void releaseVoxels() {
        if (voxels != 0) {
            GL11.glDeleteTextures(voxels);
            voxels = 0;
        }
        if (coarseVoxels != 0) {
            GL11.glDeleteTextures(coarseVoxels);
            coarseVoxels = 0;
        }
        if (shapes != 0) {
            TextureUtil.releaseTextureId(shapes);
            shapes = 0;
        }
    }

    @Override
    public void close() {
        int framebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        releaseVoxels();
        visibility.destroyBuffers();
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, framebuffer);
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
    }
}
