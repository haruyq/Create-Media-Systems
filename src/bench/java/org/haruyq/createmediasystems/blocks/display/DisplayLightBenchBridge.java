package org.haruyq.createmediasystems.blocks.display;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.lwjgl.opengl.EXTTextureFilterAnisotropic;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Package-private bridge allowing the benchmark harness to drive DisplayLight
 * with deterministic mipmapped synthetic textures and inspect bake settlement
 * without modifying baseline DisplayLight code.
 */
public final class DisplayLightBenchBridge {
    public static final ResourceLocation CINEMA_TEX = CreateMediaSystems.id("bench/cinema_test");
    public static final ResourceLocation WARM_PANEL_TEX = CreateMediaSystems.id("bench/warm_panel");
    public static final ResourceLocation OUTDOOR_HD_TEX = CreateMediaSystems.id("bench/outdoor_hd");
    private static boolean texturesRegistered;
    private static final MultiBufferSource.BufferSource SCREEN_BUFFER =
            MultiBufferSource.immediate(new ByteBufferBuilder(4096));

    private DisplayLightBenchBridge() {}

    public static void ensureTextures() {
        if (texturesRegistered) return;
        texturesRegistered = true;
        Minecraft.getInstance().getTextureManager().register(CINEMA_TEX, new SyntheticTexture(256, 256, true));
        Minecraft.getInstance().getTextureManager().register(WARM_PANEL_TEX, new SyntheticTexture(64, 64, false));
        Minecraft.getInstance().getTextureManager().register(OUTDOOR_HD_TEX, new SyntheticTexture(1920, 1080, true));
    }

    public static void renderDisplays(Level level, List<BlockPos> positions, ResourceLocation tex,
                                      Matrix4f modelView, Matrix4f projection, Vec3 camera, float strengthScale) {
        if (positions.isEmpty()) return;
        ensureTextures();
        RenderSystem.backupProjectionMatrix();
        RenderSystem.setProjectionMatrix(projection, VertexSorting.DISTANCE_TO_ORIGIN);
        Matrix4fStack stack = RenderSystem.getModelViewStack();
        stack.pushMatrix();
        stack.set(modelView);
        RenderSystem.applyModelViewMatrix();
        try {
            VertexConsumer screenOut = SCREEN_BUFFER.getBuffer(RenderType.textPolygonOffset(tex));
            for (BlockPos pos : positions) {
                if (!(level.getBlockEntity(pos) instanceof DisplayBlock.Entity display)) continue;
                float w = (float) display.width();
                float h = (float) display.height();
                DisplayBlock.Screen screen = new DisplayBlock.Screen(display.facing());
                Matrix4f matrix = new Matrix4f().translate(
                        (float) (pos.getX() - camera.x),
                        (float) (pos.getY() - camera.y),
                        (float) (pos.getZ() - camera.z));
                // Draw emissive picture quad so the screen itself glows visibly in screenshots.
                float lift = 0.008f;
                putScreenVertex(screenOut, matrix, screen.at(0, 0, lift), 0, 1);
                putScreenVertex(screenOut, matrix, screen.at(w, 0, lift), 1, 1);
                putScreenVertex(screenOut, matrix, screen.at(w, h, lift), 1, 0);
                putScreenVertex(screenOut, matrix, screen.at(0, h, lift), 0, 0);

                float room = display.ambient() * strengthScale;
                if (room > 0f) {
                    DisplayLight.render(display, screen, w, h, matrix, tex, DisplayLight.STRENGTH * room);
                }
            }
            SCREEN_BUFFER.endBatch();
        } finally {
            stack.popMatrix();
            RenderSystem.applyModelViewMatrix();
            RenderSystem.restoreProjectionMatrix();
        }
    }

    private static void putScreenVertex(VertexConsumer out, Matrix4f m, Vec3 p, float u, float v) {
        out.addVertex(m, (float) p.x, (float) p.y, (float) p.z)
                .setColor(255, 255, 255, 255)
                .setUv(u, v)
                .setLight(LightTexture.FULL_BRIGHT);
    }

    public record Stats(boolean allSettled, int activeDisplays, int totalVertices) {}

    @SuppressWarnings("unchecked")
    public static Stats inspect(Level level, List<BlockPos> positions) {
        try {
            Field litField = DisplayLight.class.getDeclaredField("LIT");
            litField.setAccessible(true);
            Map<DisplayBlock.Entity, Object> litMap = (Map<DisplayBlock.Entity, Object>) litField.get(null);
            int active = 0;
            int vertices = 0;
            boolean allSettled = !positions.isEmpty();
            for (BlockPos pos : positions) {
                if (!(level.getBlockEntity(pos) instanceof DisplayBlock.Entity display)) {
                    allSettled = false;
                    continue;
                }
                Object lit = litMap.get(display);
                if (lit == null) {
                    allSettled = false;
                    continue;
                }
                Field currentField = lit.getClass().getDeclaredField("current");
                Field pendingField = lit.getClass().getDeclaredField("pending");
                currentField.setAccessible(true);
                pendingField.setAccessible(true);
                Object current = currentField.get(lit);
                Object pending = pendingField.get(lit);
                if (current == null || pending != null) {
                    allSettled = false;
                } else {
                    active++;
                    Field countsField = current.getClass().getDeclaredField("counts");
                    countsField.setAccessible(true);
                    int[] counts = (int[]) countsField.get(current);
                    vertices += counts[0] + counts[1];
                }
            }
            return new Stats(allSettled, active, vertices);
        } catch (ReflectiveOperationException e) {
            return new Stats(false, 0, 0);
        }
    }

    private static final class SyntheticTexture extends AbstractTexture {
        private final int width;
        private final int height;
        private final boolean cinema;
        private boolean uploaded;

        SyntheticTexture(int width, int height, boolean cinema) {
            this.width = width;
            this.height = height;
            this.cinema = cinema;
        }

        @Override
        public int getId() {
            int id = super.getId();
            if (!uploaded) {
                uploaded = true;
                upload(id);
            }
            return id;
        }

        @Override
        public void setFilter(boolean blur, boolean mipmap) {
            super.setFilter(true, true);
        }

        @Override
        public void load(ResourceManager manager) {}

        private void upload(int id) {
            ByteBuffer pixels = MemoryUtil.memAlloc(width * height * 4);
            try {
                for (int y = 0; y < height; y++) {
                    float fy = (y + 0.5f) / height;
                    for (int x = 0; x < width; x++) {
                        float fx = (x + 0.5f) / width;
                        int r, g, b;
                        if (cinema) {
                            // Vivid dual-color test card: warm orange-amber left, cyan-blue right, bright white studio bar in middle.
                            if (Math.abs(fx - 0.5f) < 0.05f && fy > 0.12f && fy < 0.88f) {
                                r = 255; g = 250; b = 240;
                            } else if (fx < 0.5f) {
                                float wave = 0.82f + 0.18f * (float) Math.sin(fy * Math.PI * 3.0);
                                r = Math.min(255, Math.round(255 * wave));
                                g = Math.min(255, Math.round(135 * wave));
                                b = Math.min(255, Math.round(35 * wave));
                            } else {
                                float wave = 0.82f + 0.18f * (float) Math.cos(fy * Math.PI * 3.0);
                                r = Math.min(255, Math.round(40 * wave));
                                g = Math.min(255, Math.round(190 * wave));
                                b = Math.min(255, Math.round(255 * wave));
                            }
                            if (Math.abs(fy - 0.5f) < 0.025f && Math.abs(fx - 0.5f) > 0.15f && Math.abs(fx - 0.5f) < 0.35f) {
                                r = 255; g = 255; b = 255;
                            }
                        } else {
                            // Warm 3000K architectural light panel with soft diffuser edge falloff.
                            float ex = Math.min(fx, 1f - fx);
                            float ey = Math.min(fy, 1f - fy);
                            float edge = Math.min(1f, Math.min(ex, ey) * 10f);
                            float lum = 0.85f + 0.15f * edge;
                            r = Math.round(255 * lum);
                            g = Math.round(228 * lum);
                            b = Math.round(186 * lum);
                        }
                        pixels.put((byte) r).put((byte) g).put((byte) b).put((byte) 255);
                    }
                }
                pixels.flip();
                GlStateManager._bindTexture(id);
                setFilter(true, true);
                if (width >= 1024 && GL.getCapabilities().GL_EXT_texture_filter_anisotropic) {
                    GlStateManager._texParameter(GL11.GL_TEXTURE_2D,
                            EXTTextureFilterAnisotropic.GL_TEXTURE_MAX_ANISOTROPY_EXT, 16f);
                }
                GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
                GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
                GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
                GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0,
                        GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
                GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
            } finally {
                MemoryUtil.memFree(pixels);
            }
        }
    }
}
