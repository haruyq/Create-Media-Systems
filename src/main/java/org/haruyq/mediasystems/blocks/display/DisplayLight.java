package org.haruyq.mediasystems.blocks.display;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

import com.mojang.blaze3d.shaders.AbstractUniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;

import org.haruyq.mediasystems.SableCompat;
import org.haruyq.mediasystems.client.MsMesh;
import org.haruyq.mediasystems.client.ScreenLight;
import org.haruyq.mediasystems.client.SurfaceLight;
import org.haruyq.mediasystems.client.IrisCompat;
import org.haruyq.mediasystems.client.Workers;
import org.haruyq.mediasystems.client.WorldEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.haruyq.mediasystems.platform.MsClientEvents;
import org.haruyq.mediasystems.platform.MsModels;
import org.haruyq.mediasystems.platform.MsTags;

/**
 * A playing display lights the room in front of it as a cinema screen does: an area light the size of the screen, its
 * colours the video's (shaders/core/display_light). Each block face it reaches is drawn again, added to what's there:
 * lit by every part of the picture, each in its colour and the nearer the more, shaded softly by what stands between
 * and by the mobs and players in it, in their models' shapes, and by the screen's light off the faces about it, in
 * their colours; and, if
 * glossy (glass, ice, polished stone, metal, water), mirroring the picture, blurred by its roughness. Under a shader pack, no reflections (the pack draws its own), and the light is
 * added once the pack has finished the frame.
 * The faces are found in the background when blocks change and kept in a vertex buffer, drawn each frame.
 */
public final class DisplayLight {
    /** How far from the picture, in blocks, the light is drawn at least; a big screen's is further (see range). */
    private static final float MIN_RANGE = 16;
    private static final float MAX_RANGE = 64;
    /** Its brightness at a display's 100% ambient lighting. */
    static final float STRENGTH = 0.7f;
    /** The mobs and players whose shadows a light draws, at most (display_light.fsh's Bodies). */
    private static final int BODIES = 8;
    /** The boxes those are made of, at most, between them (display_light.fsh's Parts). */
    private static final int PARTS = 64;
    /** Largest model boxes kept per entity for soft area shadows (head, torso, limbs). */
    private static final int MAX_PARTS_PER_BODY = 6;
    /** Lights found before, kept per display for when its blocks are again as they were: a door shut again. */
    // ponytail: four, two doors' worth of states; more if rooms with more that open and shut are slow to relight.
    private static final int KEPT = 4;
    /** Ticks between looks at which faces the light reaches, at least. */
    private static final int REFRESH_TICKS = 4;
    /** Ticks between lights found anew, at least. One kept from before is shown as soon as a look asks for it. */
    private static final int ANEW_TICKS = 20;
    /** Frames a display may go undrawn before its buffers are freed. */
    private static final int FORGET_FRAMES = 600;
    /*
     * Per vertex, in the display's block space: x, y, z; atlas u, v; as its colour, roughness, F0, which way its
     * face's middle is (Lighting.add), whether a block's face (1) or a water surface (0); its normal in the screen's
     * space.
     */
    private static ShaderInstance shader;
    private static int shaderVersion;
    private static AbstractUniform uBandHeight;
    private static AbstractUniform uToScreen;
    private static AbstractUniform uCameraPos;
    private static AbstractUniform uPictureSize;
    private static AbstractUniform uRange;
    private static AbstractUniform uStrength;
    private static AbstractUniform uBodyCount;
    private static AbstractUniform uSpecular;
    private static AbstractUniform uVisibilityOffset;
    private static int uBodies = -1;
    private static int uParts = -1;
    private static int uPartEnds = -1;
    private static int uSources = -1;
    private static final Matrix4f SCRATCH_INV = new Matrix4f();
    private static final Matrix4f SCRATCH_TO_LIGHT = new Matrix4f();
    private static final Matrix4f SCRATCH_PART = new Matrix4f();
    private static final Vector3f SCRATCH_V3 = new Vector3f();
    private static final Vector4f SCRATCH_V4 = new Vector4f();
    private static final List<LivingEntity> SCRATCH_ENTITIES = new ArrayList<>();
    private static final Map<DisplayBlock.Entity, Lit> LIT = new HashMap<>();
    /** Water surfaces lit this frame, drawn once the water itself is (see stage). */
    private static final List<Runnable> WATER = new ArrayList<>();
    private static final Map<Block, float[]> MATERIALS = new ConcurrentHashMap<>();
    private static final float[] MATTE_MATERIAL = {1, 0.04f};
    private static final Map<BlockState, Long> SHAPES = new ConcurrentHashMap<>();
    private static volatile boolean warned;
    private static boolean shapeWarned;
    /** The boxes of each body in a light this frame, in the world as the camera draws it: none if it has no such. */
    private static final Map<LivingEntity, List<Matrix4f>> SHAPES_DRAWN = new HashMap<>();

    /**
     * What a mob's or a player's renderer is handed in place of a buffer to draw into: the boxes its model is made
     * of, as posed, are kept (ModelCubeMixin), and nothing is drawn. One for each buffer asked for, as an enchanted
     * item is drawn into two at once, which may not be the same.
     */
    public static final class Shape implements VertexConsumer {
        /** Each box: the unit cube to where it stands. */
        private final List<Matrix4f> parts;
        private final Vector3f middle = new Vector3f();
        private final Vector3f other = new Vector3f();

        Shape(List<Matrix4f> parts) {
            this.parts = parts;
        }

        /** A box of a model: from {@code min} to {@code max}, sixteenths of a block, as {@code pose} places them. */
        public void add(Matrix4f pose, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
            // No thinner than half a sixteenth: a fin or a wing is a box of no depth.
            Matrix4f part = new Matrix4f(pose).translate(minX / 16, minY / 16, minZ / 16).scale(
                    Math.max(maxX - minX, 0.5f) / 16, Math.max(maxY - minY, 0.5f) / 16, Math.max(maxZ - minZ, 0.5f) / 16);
            part.transformPosition(0.5f, 0.5f, 0.5f, middle);
            // A box about the same middle as one before is that one again, a little larger or smaller (armour, a
            // sleeve, eyes that glow): the larger stands for both.
            for (int i = 0; i < parts.size(); i++) {
                if (parts.get(i).transformPosition(0.5f, 0.5f, 0.5f, other).distanceSquared(middle) < 1e-4f) {
                    if (Math.abs(part.determinant3x3()) > Math.abs(parts.get(i).determinant3x3())) {
                        parts.set(i, part);
                    }
                    return;
                }
            }
            parts.add(part);
        }

        //? if >=1.21 {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            return this;
        }

        @Override
        public VertexConsumer setColor(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            return this;
        }
        //? } else {
        /*@Override
        public VertexConsumer vertex(double x, double y, double z) {
            return this;
        }

        @Override
        public VertexConsumer color(int red, int green, int blue, int alpha) {
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v) {
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v) {
            return this;
        }

        @Override
        public VertexConsumer normal(float x, float y, float z) {
            return this;
        }

        @Override
        public void endVertex() {
        }

        @Override
        public void defaultColor(int red, int green, int blue, int alpha) {
        }

        @Override
        public void unsetDefaultColor() {
        }
        *///? }
    }

    static final class Refresh {
        private long last = -REFRESH_TICKS;
        private boolean dirty = true;
        private boolean busy;

        synchronized void invalidate() {
            dirty = true;
        }

        synchronized boolean begin(long now) {
            if (busy || !dirty || now >= last && now - last < REFRESH_TICKS) {
                return false;
            }
            dirty = false;
            busy = true;
            last = now;
            return true;
        }

        synchronized void finish(boolean success) {
            busy = false;
            dirty |= !success;
        }
    }

    record Bounds(BlockPos min, BlockPos max) {
        boolean intersects(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            return min.getX() <= maxX && max.getX() >= minX && min.getY() <= maxY && max.getY() >= minY
                    && min.getZ() <= maxZ && max.getZ() >= minZ;
        }
    }

    private static final class Lit {
        final Refresh refresh = new Refresh();
        Bounds bounds;
        BlockPos at;
        Direction facing;
        /** Found on the background thread, not yet uploaded (faces, water). Guarded by this. */
        @Nullable
        private Found found;
        /** Freed: what's found for it from now is freed too. Guarded by this. */
        private volatile boolean closed;
        @Nullable
        private Surface current;
        @Nullable
        private Surface pending;
        /** Those drawn before, the latest last. */
        private final List<Surface> kept = new ArrayList<>();
        /** When the last was found anew. */
        private long anew = -ANEW_TICKS;
        long drawn;
        /** As drawn this frame. */
        final Matrix4f toScreen = new Matrix4f();
        final Vector3f camera = new Vector3f();
        float width;
        float height;
        float range;
        float strength;
        /** The bodies in the light, each's bounds in the screen's space: its least corner, then its greatest. */
        final float[] bodies = new float[BODIES * 6];
        /** The boxes they are made of: the screen's space to each's unit cube, three rows of four. */
        final float[] parts = new float[PARTS * 12];
        /** Each body's boxes end before this one of parts. */
        final int[] partEnds = new int[BODIES];
        /** Where on the screen each body's light comes from, taken together: what its shadow lies away from. */
        final float[] sources = new float[BODIES * 2];
        int bodyCount;
        boolean specular;
        ResourceLocation video;
        final RenderType type = SurfaceLight.type("media_systems_display_light", () -> shader, this::setup);
        private boolean[] sliceVis = new boolean[0];

        private void setup() {
            Minecraft.getInstance().getTextureManager().getTexture(InventoryMenu.BLOCK_ATLAS).setFilter(false, true);
            RenderSystem.setShaderTexture(0, InventoryMenu.BLOCK_ATLAS);
            RenderSystem.setShaderTexture(1, video);
            RenderSystem.setShaderTexture(2, current.shadows.texture());
            uBandHeight.set(current.shadows.bandHeight());
            uToScreen.set(toScreen);
            uCameraPos.set(camera.x, camera.y, camera.z);
            uPictureSize.set(width, height);
            uRange.set(range);
            uStrength.set(strength);
            uBodyCount.set(bodyCount);
            uSpecular.set(specular ? 1f : 0f);
        }

        /** Found on the background thread: kept for the next upload, or freed if this light is gone. */
        synchronized void found(Found next) {
            if (closed) {
                next.close();
                return;
            }
            if (found != null) {
                found.close();
            }
            found = next;
        }

        void upload(long now) {
            if (pending != null) {
                return;
            }
            Found next;
            synchronized (this) {
                next = found;
                found = null;
            }
            if (next == null) {
                return;
            }
            if (current != null && current.matches(next)) {
                next.close();
                return;
            }
            for (Surface before : kept) {
                if (before.matches(next)) {
                    kept.remove(before);
                    show(before);
                    next.close();
                    return;
                }
            }
            if (now >= anew && now - anew < ANEW_TICKS) {
                // Too soon after the last: it waits, unless a later look has found another meanwhile.
                synchronized (this) {
                    if (found == null && !closed) {
                        found = next;
                        return;
                    }
                }
                next.close();
                return;
            }
            anew = now;
            try (next) {
                pending = new Surface(next);
            }
        }

        /** {@code next} in place of what's drawn, which is kept for when the blocks are as they were again. */
        private void show(Surface next) {
            if (current != null) {
                kept.add(current);
                if (kept.size() > KEPT) {
                    kept.remove(0).close();
                }
            }
            current = next;
        }

        boolean inFrustum(boolean canFrustumCull) {
            if (!canFrustumCull || current == null || current.buffers[0] == null || current.totalWorldBox == null) {
                return true;
            }
            var frustum = MsModels.currentFrustum();
            return frustum == null || frustum.isVisible(current.totalWorldBox);
        }

        void draw(int part, Matrix4f modelView, Matrix4f projection, boolean canFrustumCull) {
            if (closed || shader == null) {
                return;
            }
            if (part == 0 && pending != null
                    && pending.shadows.advance(WorldEvents.frame(), pending.buffers, pending.counts)) {
                show(pending);
                pending = null;
            }
            if (current == null || current.buffers[part] == null) {
                return;
            }
            var frustum = canFrustumCull ? MsModels.currentFrustum() : null;
            if (part == 0 && frustum != null && current.totalWorldBox != null && !frustum.isVisible(current.totalWorldBox)) {
                return;
            }
            Slice[] slices = part == 0 ? current.slices : null;
            boolean cullSlices = frustum != null && slices != null && slices.length > 2;
            if (cullSlices) {
                int count = slices.length;
                if (sliceVis.length < count) {
                    sliceVis = new boolean[count];
                }
                int visibleQuads = 0;
                int runs = 0;
                boolean inRun = false;
                for (int i = 0; i < count; i++) {
                    boolean vis = frustum.isVisible(slices[i].worldBox);
                    sliceVis[i] = vis;
                    if (vis) {
                        visibleQuads += slices[i].quadCount;
                        if (!inRun) {
                            runs++;
                            inRun = true;
                        }
                    } else {
                        inRun = false;
                    }
                }
                if (visibleQuads == 0) {
                    return;
                }
                // Fall back to a single VBO draw whenever most quads are visible or runs are fragmented.
                int totalQuads = current.counts[0] / 4;
                if (visibleQuads * 4 >= totalQuads * 3 || runs > 8) {
                    cullSlices = false;
                }
            }
            type.setupRenderState();
            uVisibilityOffset.set(part == 0 ? 0 : current.counts[0]);
            current.buffers[part].bind();
            // As VertexBuffer.drawWithShader, but for Bodies: an array, which a shader's JSON can't declare.
            org.haruyq.mediasystems.client.MsClientCompat.setShaderDefaultUniforms(shader, VertexFormat.Mode.QUADS, modelView, projection);
            shader.apply();
            if (bodyCount > 0) {
                if (uBodies >= 0) GL20.glUniform3fv(uBodies, bodies);
                if (uParts >= 0) GL20.glUniform4fv(uParts, parts);
                if (uPartEnds >= 0) GL20.glUniform1iv(uPartEnds, partEnds);
                if (uSources >= 0) GL20.glUniform2fv(uSources, sources);
            }
            if (cullSlices) {
                int totalQuads = current.counts[0] / 4;
                RenderSystem.AutoStorageIndexBuffer auto = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
                auto.bind(totalQuads * 6);
                int indexType = auto.type().asGLType;
                long indexBytes = auto.type().bytes;
                int runStart = -1;
                int runCount = 0;
                for (int i = 0; i < slices.length; i++) {
                    if (sliceVis[i]) {
                        Slice slice = slices[i];
                        if (runStart < 0) {
                            runStart = slice.firstQuad;
                            runCount = slice.quadCount;
                        } else if (runStart + runCount == slice.firstQuad) {
                            runCount += slice.quadCount;
                        } else {
                            GL11.glDrawElements(GL11.GL_TRIANGLES, runCount * 6, indexType,
                                    (long) runStart * 6L * indexBytes);
                            runStart = slice.firstQuad;
                            runCount = slice.quadCount;
                        }
                    } else if (runStart >= 0) {
                        GL11.glDrawElements(GL11.GL_TRIANGLES, runCount * 6, indexType,
                                (long) runStart * 6L * indexBytes);
                        runStart = -1;
                        runCount = 0;
                    }
                }
                if (runStart >= 0) {
                    GL11.glDrawElements(GL11.GL_TRIANGLES, runCount * 6, indexType,
                            (long) runStart * 6L * indexBytes);
                }
            } else {
                current.buffers[part].draw();
            }
            shader.clear();
            VertexBuffer.unbind();
            type.clearRenderState();
        }

        void close() {
            synchronized (this) {
                closed = true;
                if (found != null) {
                    found.close();
                    found = null;
                }
            }
            if (current != null) {
                current.close();
            }
            if (pending != null) {
                pending.close();
            }
            kept.forEach(Surface::close);
            kept.clear();
        }
    }

    /** Contiguous quad range for one 16x16 chunk column inside the static VBO, for CPU frustum culling. */
    private record Slice(int firstQuad, int quadCount, AABB worldBox) {
    }

    private record Found(Mesh[] meshes, Slice[] slices, @Nullable AABB totalWorldBox, DisplayShadows.Grid grid,
                         DisplayBlock.Screen screen, float width, float height, int hash) implements AutoCloseable {
        @Override
        public void close() {
            Mesh.close(meshes);
            grid.close();
        }
    }

    private static final class Surface implements AutoCloseable {
        final VertexBuffer[] buffers = new VertexBuffer[2];
        final int[] counts = new int[2];
        final Slice[] slices;
        @Nullable
        final AABB totalWorldBox;
        final int hash;
        final int version = shaderVersion;
        DisplayShadows shadows;

        /** Whether this is {@code found}'s, as the shader now loaded draws it. */
        boolean matches(Found found) {
            return hash == found.hash && version == shaderVersion && counts[0] == found.meshes[0].count()
                    && counts[1] == found.meshes[1].count();
        }

        Surface(Found found) {
            hash = found.hash;
            slices = found.slices;
            totalWorldBox = found.totalWorldBox;
            try {
                for (int i = 0; i < buffers.length; i++) {
                    MsMesh.Built data = found.meshes[i].data;
                    if (data != null) {
                        counts[i] = data.vertexCount();
                        buffers[i] = new VertexBuffer(VertexBuffer.Usage.STATIC);
                        buffers[i].bind();
                        data.uploadTo(buffers[i]);
                    }
                }
                shadows = new DisplayShadows(found.grid, found.screen, found.width, found.height,
                        counts[0] + counts[1]);
            } catch (Throwable error) {
                close();
                throw error;
            } finally {
                VertexBuffer.unbind();
            }
        }

        @Override
        public void close() {
            for (VertexBuffer buffer : buffers) {
                if (buffer != null) {
                    buffer.close();
                }
            }
            if (shadows != null) {
                shadows.close();
            }
        }
    }

    /** Vertices built off the render thread, in native memory (no large arrays for the GC), till uploaded. */
    private record Mesh(MsMesh.Builder bytes, @Nullable MsMesh.Built data, int hash) implements AutoCloseable {
        int count() {
            return data == null ? 0 : data.vertexCount();
        }

        static void close(Mesh[] meshes) {
            for (Mesh mesh : meshes) {
                mesh.close();
            }
        }

        @Override
        public void close() {
            if (data != null) {
                data.close();
            }
            bytes.close();
        }
    }

    private DisplayLight() {
    }

    static void setShader(ShaderInstance loaded) {
        shader = loaded;
        shaderVersion++;
        if (loaded != null) {
            uBandHeight = loaded.safeGetUniform("BandHeight");
            uToScreen = loaded.safeGetUniform("ToScreen");
            uCameraPos = loaded.safeGetUniform("CameraPos");
            uPictureSize = loaded.safeGetUniform("PictureSize");
            uRange = loaded.safeGetUniform("Range");
            uStrength = loaded.safeGetUniform("Strength");
            uBodyCount = loaded.safeGetUniform("BodyCount");
            uSpecular = loaded.safeGetUniform("Specular");
            uVisibilityOffset = loaded.safeGetUniform("VisibilityOffset");
            int id = loaded.getId();
            uBodies = GL20.glGetUniformLocation(id, "Bodies");
            uParts = GL20.glGetUniformLocation(id, "Parts");
            uPartEnds = GL20.glGetUniformLocation(id, "PartEnds");
            uSources = GL20.glGetUniformLocation(id, "Sources");
        } else {
            uBandHeight = uToScreen = uCameraPos = uPictureSize = uRange = uStrength = uBodyCount = uSpecular = uVisibilityOffset = null;
            uBodies = uParts = uPartEnds = uSources = -1;
        }
        MATERIALS.clear();
        for (Lit lit : LIT.values()) {
            lit.refresh.invalidate();
            if (lit.pending != null) {
                lit.pending.close();
                lit.pending = null;
            }
            lit.kept.forEach(Surface::close);
            lit.kept.clear();
        }
    }

    static void register() {
        MsClientEvents.onRenderLevelStage(MsClientEvents.RenderStage.AFTER_TRANSLUCENT_BLOCKS, DisplayLight::stage);
        WorldEvents.onBlocksChanged(DisplayLight::blocksChanged);
        WorldEvents.onChunkLoaded(DisplayLight::chunkChanged);
        WorldEvents.onChunkUnloaded(DisplayLight::chunkChanged);
        WorldEvents.onLevelChanged(DisplayLight::forgetAll);
        WorldEvents.onFrameEnded(DisplayLight::frameEnded);
    }

    private static void forgetAll() {
        WATER.clear();
        SHAPES_DRAWN.clear();
        for (Lit lit : LIT.values()) {
            lit.close();
        }
        LIT.clear();
    }

    private static void blocksChanged(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        for (Lit lit : LIT.values()) {
            if (lit.bounds != null && lit.bounds.intersects(minX, minY, minZ, maxX, maxY, maxZ)) {
                lit.refresh.invalidate();
            }
        }
    }

    private static void chunkChanged(int x, int z) {
        blocksChanged(x << 4, Integer.MIN_VALUE, z << 4, (x << 4) + 15, Integer.MAX_VALUE, (z << 4) + 15);
    }

    /**
     * How far a screen {@code width} × {@code height} blocks is drawn lighting: to where its light, falling off with
     * the square of the distance and growing with its area, is too little to see (display_light.fsh's reach).
     */
    static float range(double width, double height) {
        return Mth.clamp((float) Math.sqrt(width * height) * 6, MIN_RANGE, MAX_RANGE);
    }

    static void render(DisplayBlock.Entity display, DisplayBlock.Screen screen, float width, float height,
                       Matrix4f matrix, ResourceLocation video, float strength) {
        Level level = display.getLevel();
        if (level == null) {
            return;
        }
        float range = range(width, height);
        long now = level.getGameTime();
        Lit lit = LIT.computeIfAbsent(display, d -> new Lit());
        long frame = WorldEvents.frame();
        if (!display.getBlockPos().equals(lit.at) || lit.width != width || lit.height != height || lit.facing != display.facing()
                || (lit.current == null && lit.pending == null && frame - lit.drawn > 1)) {
            lit.at = display.getBlockPos().immutable();
            lit.bounds = bounds(display.getBlockPos(), screen, width, height, range);
            lit.facing = display.facing();
            lit.refresh.invalidate();
        }
        lit.drawn = frame;
        lit.upload(now);
        if (lit.refresh.begin(now)) {
            BlockPos at = display.getBlockPos();
            Bounds bounds = lit.bounds;
            CompletableFuture.supplyAsync(() -> lit.closed ? null
                            : faces(level, at, bounds, screen, width, height, range), Workers.LIGHT)
                    .handle((found, error) -> {
                        if (found != null) {
                            lit.found(found);
                        } else if (error != null && !warned) {
                            // Once: a chunk changing mid-read can throw now and then, and only skips that look.
                            warned = true;
                            LogUtils.getLogger().warn("A display's light couldn't find the faces it reaches", error);
                        }
                        lit.refresh.finish(error == null);
                        return null;
                    });
        }
        // The display's block space to the screen's own: x across the picture, y up, z out of it.
        Vec3 o = screen.origin();
        Vec3 r = screen.right();
        Vec3 n = screen.out();
        lit.toScreen.identity()
                .setRow(0, SCRATCH_V4.set((float) r.x, (float) r.y, (float) r.z, (float) -r.dot(o)))
                .setRow(1, SCRATCH_V4.set(0, 1, 0, (float) -o.y))
                .setRow(2, SCRATCH_V4.set((float) n.x, (float) n.y, (float) n.z, (float) -n.dot(o)));
        // The camera, at the origin of where it draws from (the display's pose, a Sable sub-level's included).
        SCRATCH_TO_LIGHT.set(lit.toScreen).mul(SCRATCH_INV.set(matrix).invert());
        SCRATCH_TO_LIGHT.transformPosition(0, 0, 0, lit.camera);
        lit.width = width;
        lit.height = height;
        lit.range = range;
        lit.strength = strength;
        boolean canCull = WorldEvents.isClientWorld(level) && SableCompat.containing(level, display.getBlockPos()) == null;
        boolean hasWater = !IrisCompat.shaderPackInUse() && lit.current != null && lit.current.buffers[1] != null;
        if (lit.pending == null && !hasWater && !lit.inFrustum(canCull)) {
            return;
        }
        lit.bodyCount = bodies(level, SCRATCH_TO_LIGHT, matrix, range, lit.bodies, lit.parts, lit.partEnds);
        for (int i = 0; i < lit.bodyCount; i++) {
            source(lit.bodies, i, width, height, lit.sources);
        }
        // Under a shader pack, its reflections are the pack's to draw.
        lit.specular = !IrisCompat.shaderPackInUse();
        lit.video = video;
        Matrix4f modelView = new Matrix4f(RenderSystem.getModelViewMatrix()).mul(matrix);
        Matrix4f projection = new Matrix4f(RenderSystem.getProjectionMatrix());
        if (!WorldEvents.isClientWorld(level) || !ScreenLight.afterPack(() -> lit.draw(0, modelView, projection, canCull))) {
            lit.draw(0, modelView, projection, canCull);
        }
        if (hasWater) {
            WATER.add(() -> lit.draw(1, modelView, projection, false));
        }
    }

    /**
     * The mobs and players the light reaches, for their shadows: each's bounds, in the screen's space, into
     * {@code out}, and the boxes its model is made of into {@code parts}, to where {@code ends} says; the nearest to
     * the display, if more than fit. None in a world that isn't the client's (a Ponder scene).
     */
    private static int bodies(Level level, Matrix4f toLight, Matrix4f matrix, float range, float[] out,
                              float[] parts, int[] ends) {
        if (!WorldEvents.isClientWorld(level)) {
            return 0;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Vec3 camera = minecraft.gameRenderer.getMainCamera().getPosition();
        float partial = org.haruyq.mediasystems.client.MsClientCompat.partialTick(minecraft, true);
        matrix.transformPosition(SCRATCH_V3.set(0, 0, 0));
        double dispX = camera.x + SCRATCH_V3.x;
        double dispY = camera.y + SCRATCH_V3.y;
        double dispZ = camera.z + SCRATCH_V3.z;
        double minX = dispX - range, minY = dispY - range, minZ = dispZ - range;
        double maxX = dispX + range, maxY = dispY + range, maxZ = dispZ + range;
        List<LivingEntity> found;
        if (level instanceof ClientLevel clientLevel && clientLevel.getEntityCount() <= 64) {
            SCRATCH_ENTITIES.clear();
            for (Entity entity : clientLevel.entitiesForRendering()) {
                if (entity instanceof LivingEntity living && !living.isSpectator() && !living.isInvisible()) {
                    AABB bb = living.getBoundingBox();
                    if (bb.maxX >= minX && bb.minX <= maxX && bb.maxY >= minY && bb.minY <= maxY
                            && bb.maxZ >= minZ && bb.minZ <= maxZ) {
                        SCRATCH_ENTITIES.add(living);
                    }
                }
            }
            found = SCRATCH_ENTITIES;
        } else {
            found = level.getEntitiesOfClass(LivingEntity.class,
                    new AABB(minX, minY, minZ, maxX, maxY, maxZ), body -> !body.isSpectator() && !body.isInvisible());
        }
        if (found.isEmpty()) {
            return 0;
        }
        if (found.size() > 1) {
            found.sort(Comparator.comparingDouble(body -> body.distanceToSqr(dispX, dispY, dispZ)));
        }
        int count = 0;
        int used = 0;
        Vector3f corner = SCRATCH_V3;
        Vector4f row = SCRATCH_V4;
        for (int i = 0; i < found.size() && count < BODIES; i++) {
            LivingEntity body = found.get(i);
            // Quick reject: skip entities whose bounding box sits completely behind the screen (maxZ <= 0) or past range.
            Vec3 at = body.getPosition(partial).subtract(camera);
            AABB worldBox = body.getBoundingBox().move(body.position().reverse()).move(at);
            float boxMinZ = Float.MAX_VALUE;
            float boxMaxZ = -Float.MAX_VALUE;
            for (int c = 0; c < 8; c++) {
                float cx = (float) ((c & 1) == 0 ? worldBox.minX : worldBox.maxX);
                float cy = (float) ((c & 2) == 0 ? worldBox.minY : worldBox.maxY);
                float cz = (float) ((c & 4) == 0 ? worldBox.minZ : worldBox.maxZ);
                toLight.transformPosition(cx, cy, cz, corner);
                if (corner.z < boxMinZ) boxMinZ = corner.z;
                if (corner.z > boxMaxZ) boxMaxZ = corner.z;
            }
            if (boxMaxZ <= 0.0f || boxMinZ >= range) {
                continue;
            }
            List<Matrix4f> shape = SHAPES_DRAWN.computeIfAbsent(body, drawn -> shape(drawn, at, partial));
            // ponytail: one whose model isn't of such boxes (or is of more than fit) shades as its bounding box.
            int remaining = Math.min(found.size() - 1 - i, BODIES - 1 - count);
            if (shape.isEmpty() || used + shape.size() > PARTS - remaining) {
                shape = List.of(new Matrix4f().translate((float) worldBox.minX, (float) worldBox.minY, (float) worldBox.minZ)
                        .scale((float) worldBox.getXsize(), (float) worldBox.getYsize(), (float) worldBox.getZsize()));
            }
            Arrays.fill(out, 6 * count, 6 * count + 3, Float.MAX_VALUE);
            Arrays.fill(out, 6 * count + 3, 6 * count + 6, -Float.MAX_VALUE);
            for (Matrix4f drawn : shape) {
                Matrix4f part = SCRATCH_PART.set(toLight).mul(drawn);
                for (int c = 0; c < 8; c++) {
                    part.transformPosition(c & 1, c >> 1 & 1, c >> 2, corner);
                    for (int k = 0; k < 3; k++) {
                        out[6 * count + k] = Math.min(out[6 * count + k], corner.get(k));
                        out[6 * count + 3 + k] = Math.max(out[6 * count + 3 + k], corner.get(k));
                    }
                }
                part.invertAffine();
                for (int k = 0; k < 3; k++) {
                    part.getRow(k, row);
                    parts[12 * used + 4 * k] = row.x;
                    parts[12 * used + 4 * k + 1] = row.y;
                    parts[12 * used + 4 * k + 2] = row.z;
                    parts[12 * used + 4 * k + 3] = row.w;
                }
                used++;
            }
            ends[count] = used;
            count++;
        }
        return count;
    }

    /**
     * Where on a {@code width} by {@code height} screen the light on body {@code i} of {@code bodies} comes from, taken
     * together, into {@code out}. Along the screen, the mean of its points, each weighing as it lights the body's
     * middle (over its distance to the fourth power: squared for the distance, and for the two angles): a body before
     * the screen's left has it left of the screen's middle, and its shadow lies as the whole screen's would. In
     * height, the screen's middle: the mean is about as high as a body that stands near the screen, whose shadow
     * would then have no end, and every face behind it would be in it.
     */
    static void source(float[] bodies, int i, float width, float height, float[] out) {
        float x = (bodies[6 * i] + bodies[6 * i + 3]) / 2;
        float y = (bodies[6 * i + 1] + bodies[6 * i + 4]) / 2;
        // No nearer than a body is thick: one against the screen is lit by more than the point behind it.
        float z = Math.max((bodies[6 * i + 2] + bodies[6 * i + 5]) / 2, 0.25f);
        float sumX = 0;
        float sum = 0;
        for (int u = 0; u < 16; u++) {
            for (int v = 0; v < 16; v++) {
                float px = (u + 0.5f) / 16 * width;
                float py = (v + 0.5f) / 16 * height;
                float r2 = (px - x) * (px - x) + (py - y) * (py - y) + z * z;
                float weight = 1 / (r2 * r2);
                sumX += weight * px;
                sum += weight;
            }
        }
        out[2 * i] = sumX / sum;
        out[2 * i + 1] = height / 2;
    }

    /**
     * The boxes {@code body}'s model is made of, as it is posed this frame, drawn {@code at} from the camera: its
     * renderer draws it into Shapes, which keep them. None if it draws no such boxes.
     */
    private static List<Matrix4f> shape(LivingEntity body, Vec3 at, float partial) {
        List<Matrix4f> parts = new ArrayList<>();
        try {
            var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(body);
            PoseStack pose = new PoseStack();
            Vec3 drawn = at.add(renderer.getRenderOffset(body, partial));
            pose.translate(drawn.x, drawn.y, drawn.z);
            renderer.render(body, Mth.lerp(partial, body.yRotO, body.getYRot()), partial, pose,
                    type -> new Shape(parts), 0);
            if (parts.size() > MAX_PARTS_PER_BODY) {
                parts.sort((a, b) -> Float.compare(Math.abs(b.determinant3x3()), Math.abs(a.determinant3x3())));
                parts.subList(MAX_PARTS_PER_BODY, parts.size()).clear();
            }
        } catch (RuntimeException error) {
            parts.clear();
            if (!shapeWarned) {
                // Once: its shadow is its box's.
                shapeWarned = true;
                LogUtils.getLogger().warn("A display's light couldn't find the shape of {}", body, error);
            }
        }
        return parts;
    }

    /**
     * Water is drawn after block entities, see-through over what's beneath it: a reflection on it drawn with them
     * would be mostly covered. (With Fabulous graphics, water still covers it some.)
     */
    private static void stage(MsClientEvents.LevelRenderContext event) {
        WATER.forEach(Runnable::run);
        WATER.clear();
    }

    private static void frameEnded() {
        WATER.clear();
        SHAPES_DRAWN.clear();
        long frame = WorldEvents.frame();
        for (Iterator<Map.Entry<DisplayBlock.Entity, Lit>> it = LIT.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<DisplayBlock.Entity, Lit> entry = it.next();
            if (entry.getKey().isRemoved() || frame - entry.getValue().drawn > FORGET_FRAMES) {
                entry.getValue().close();
                it.remove();
            }
        }
    }

    static Bounds bounds(BlockPos at, DisplayBlock.Screen screen, float width, float height, float range) {
        Vec3 lo = screen.at(-range, -range, -(float) DisplayBlock.DEPTH);
        Vec3 hi = screen.at(width + range, height + range, range);
        BlockPos min = at.offset(Mth.floor(Math.min(lo.x, hi.x)), Mth.floor(Math.min(lo.y, hi.y)),
                Mth.floor(Math.min(lo.z, hi.z)));
        BlockPos max = at.offset(Mth.floor(Math.max(lo.x, hi.x)), Mth.floor(Math.max(lo.y, hi.y)),
                Mth.floor(Math.max(lo.z, hi.z)));
        return new Bounds(min, max);
    }

    // shortcut: a chunk changing during the background read can fail the scan; the next render retries it.
    private static Found faces(Level level, BlockPos at, Bounds bounds, DisplayBlock.Screen screen, float width,
                                float height, float range) {
        RandomSource random = RandomSource.create();
        Lighting faces = new Lighting(screen, width, height, range);
        Lighting water = new Lighting(screen, width, height, range);
        DisplayShadows.Grid grid = null;
        try {
            int minX = bounds.min.getX(), maxX = bounds.max.getX();
            int minY = Math.max(bounds.min.getY(), level.getMinBuildHeight());
            int maxY = Math.min(bounds.max.getY(), level.getMaxBuildHeight() - 1);
            int minZ = bounds.min.getZ(), maxZ = bounds.max.getZ();

            // Chunk lookup cache (small 2D array covering only chunks in [minX..maxX] x [minZ..maxZ])
            // Also cap BFS height to the highest filled chunk section (+ screen top + 2) to avoid flooding empty sky.
            int minCx = minX >> 4, maxCx = maxX >> 4;
            int minCz = minZ >> 4, maxCz = maxZ >> 4;
            int cStride = maxCx - minCx + 1;
            LevelChunk[] chunks = new LevelChunk[cStride * (maxCz - minCz + 1)];
            int highestFilledY = at.getY() + Mth.ceil(height) + 2;
            for (int cz = minCz; cz <= maxCz; cz++) {
                for (int cx = minCx; cx <= maxCx; cx++) {
                    LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, false);
                    chunks[(cx - minCx) + (cz - minCz) * cStride] = chunk;
                    if (chunk != null) {
                        int hiSec = chunk.getHighestFilledSectionIndex();
                        if (hiSec >= 0) {
                            int topY = (chunk.getMinSection() + hiSec) * 16 + 16;
                            if (topY > highestFilledY) {
                                highestFilledY = topY;
                            }
                        }
                    }
                }
            }
            maxY = Math.max(minY, Math.min(maxY, highestFilledY));

            int sx = maxX - minX + 1, sy = maxY - minY + 1, sz = maxZ - minZ + 1;
            int volume = Math.multiplyExact(Math.multiplyExact(sx, sy), sz);

            // 3D BFS flood-fill from blocks directly in front of the screen through non-full-solid blocks.
            // visit: 0 = unreachable (sealed behind solid walls), 1 = reachable interior/passable, 2 = solid wall boundary.
            byte[] visit = new byte[volume];
            long[] cachedShapes = new long[volume];
            int[] queue = new int[volume];
            int head = 0, tail = 0;

            int reachMinX = Integer.MAX_VALUE, reachMinY = Integer.MAX_VALUE, reachMinZ = Integer.MAX_VALUE;
            int reachMaxX = Integer.MIN_VALUE, reachMaxY = Integer.MIN_VALUE, reachMaxZ = Integer.MIN_VALUE;

            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            int stepsU = Math.max(1, Mth.ceil(width));
            int stepsV = Math.max(1, Mth.ceil(height));
            float[] lifts = {0.05f, 0.55f, 1.05f};
            for (int iu = 0; iu <= stepsU; iu++) {
                float u = Math.min(iu, Math.max(0f, width - 0.01f));
                for (int iv = 0; iv <= stepsV; iv++) {
                    float v = Math.min(iv, Math.max(0f, height - 0.01f));
                    for (float lift : lifts) {
                        Vec3 p = screen.at(u, v, lift);
                        int bx = at.getX() + Mth.floor(p.x);
                        int by = at.getY() + Mth.floor(p.y);
                        int bz = at.getZ() + Mth.floor(p.z);
                        if (bx < minX || bx > maxX || by < minY || by > maxY || bz < minZ || bz > maxZ) continue;
                        int idx = (bx - minX) + sx * ((by - minY) + sy * (bz - minZ));
                        if (visit[idx] != 0) continue;
                        LevelChunk chunk = chunks[((bx >> 4) - minCx) + ((bz >> 4) - minCz) * cStride];
                        if (chunk == null) continue;
                        pos.set(bx, by, bz);
                        BlockState st = chunk.getBlockState(pos);
                        long sh = shape(level, pos, st);
                        cachedShapes[idx] = sh;
                        if (sh == -1L) {
                            visit[idx] = 2;
                        } else {
                            visit[idx] = 1;
                            queue[tail++] = idx;
                        }
                        if (bx < reachMinX) reachMinX = bx;
                        if (by < reachMinY) reachMinY = by;
                        if (bz < reachMinZ) reachMinZ = bz;
                        if (bx > reachMaxX) reachMaxX = bx;
                        if (by > reachMaxY) reachMaxY = by;
                        if (bz > reachMaxZ) reachMaxZ = bz;
                    }
                }
            }

            int[] ddx = {1, -1, 0, 0, 0, 0};
            int[] ddy = {0, 0, 1, -1, 0, 0};
            int[] ddz = {0, 0, 0, 0, 1, -1};
            while (head < tail) {
                int cur = queue[head++];
                int lx = cur % sx;
                int ly = (cur / sx) % sy;
                int lz = cur / (sx * sy);
                int bx = minX + lx, by = minY + ly, bz = minZ + lz;
                for (int dir = 0; dir < 6; dir++) {
                    int nx = lx + ddx[dir], ny = ly + ddy[dir], nz = lz + ddz[dir];
                    if (nx < 0 || ny < 0 || nz < 0 || nx >= sx || ny >= sy || nz >= sz) continue;
                    int nIdx = nx + sx * (ny + sy * nz);
                    if (visit[nIdx] != 0) continue;
                    int wbx = bx + ddx[dir], wby = by + ddy[dir], wbz = bz + ddz[dir];
                    LevelChunk chunk = chunks[((wbx >> 4) - minCx) + ((wbz >> 4) - minCz) * cStride];
                    if (chunk == null) continue;
                    pos.set(wbx, wby, wbz);
                    BlockState st = chunk.getBlockState(pos);
                    long sh = shape(level, pos, st);
                    cachedShapes[nIdx] = sh;
                    if (sh == -1L) {
                        visit[nIdx] = 2;
                    } else {
                        visit[nIdx] = 1;
                        queue[tail++] = nIdx;
                    }
                    if (wbx < reachMinX) reachMinX = wbx;
                    if (wby < reachMinY) reachMinY = wby;
                    if (wbz < reachMinZ) reachMinZ = wbz;
                    if (wbx > reachMaxX) reachMaxX = wbx;
                    if (wby > reachMaxY) reachMaxY = wby;
                    if (wbz > reachMaxZ) reachMaxZ = wbz;
                }
            }

            List<Slice> sliceList = new ArrayList<>();
            AABB totalWorldBox = null;
            if (reachMinX > reachMaxX) {
                grid = new DisplayShadows.Grid(BlockPos.ZERO, BlockPos.ZERO);
            } else {
                // Ensure the screen anchor itself is inside Grid bounds.
                reachMinX = Math.min(reachMinX, at.getX());
                reachMinY = Math.min(reachMinY, at.getY());
                reachMinZ = Math.min(reachMinZ, at.getZ());
                reachMaxX = Math.max(reachMaxX, at.getX());
                reachMaxY = Math.max(reachMaxY, at.getY());
                reachMaxZ = Math.max(reachMaxZ, at.getZ());
                grid = new DisplayShadows.Grid(
                        new BlockPos(reachMinX - at.getX(), reachMinY - at.getY(), reachMinZ - at.getZ()),
                        new BlockPos(reachMaxX - at.getX(), reachMaxY - at.getY(), reachMaxZ - at.getZ()));
                int allMinX = Integer.MAX_VALUE, allMinY = Integer.MAX_VALUE, allMinZ = Integer.MAX_VALUE;
                int allMaxX = Integer.MIN_VALUE, allMaxY = Integer.MIN_VALUE, allMaxZ = Integer.MIN_VALUE;
                // Emit quads grouped by 16x16 chunk column so frustum culling can skip off-screen columns cleanly.
                for (int cz = minCz; cz <= maxCz; cz++) {
                    int bz0 = Math.max(reachMinZ, cz << 4);
                    int bz1 = Math.min(reachMaxZ, (cz << 4) + 15);
                    if (bz0 > bz1) continue;
                    for (int cx = minCx; cx <= maxCx; cx++) {
                        int bx0 = Math.max(reachMinX, cx << 4);
                        int bx1 = Math.min(reachMaxX, (cx << 4) + 15);
                        if (bx0 > bx1) continue;
                        LevelChunk chunk = chunks[(cx - minCx) + (cz - minCz) * cStride];
                        if (chunk == null) continue;
                        int startQuad = faces.quads;
                        int colMinY = Integer.MAX_VALUE;
                        int colMaxY = Integer.MIN_VALUE;
                        for (int bz = bz0; bz <= bz1; bz++) {
                            int lz = bz - minZ;
                            for (int by = reachMinY; by <= reachMaxY; by++) {
                                int ly = by - minY;
                                int rowBase = sx * (ly + sy * lz);
                                for (int bx = bx0; bx <= bx1; bx++) {
                                    int lx = bx - minX;
                                    int idx = lx + rowBase;
                                    byte v = visit[idx];
                                    if (v == 0) continue;
                                    pos.set(bx, by, bz);
                                    if (pos.equals(at)) continue;
                                    int before = faces.quads;
                                    blockReachable(level, chunk, at, pos, random, faces, water, grid,
                                            cachedShapes[idx], v, visit, lx, ly, lz, sx, sy, sz);
                                    if (faces.quads > before) {
                                        if (by < colMinY) colMinY = by;
                                        if (by > colMaxY) colMaxY = by;
                                    }
                                }
                            }
                        }
                        int colQuads = faces.quads - startQuad;
                        if (colQuads > 0) {
                            sliceList.add(new Slice(startQuad, colQuads,
                                    new AABB(bx0, colMinY, bz0, bx1 + 1, colMaxY + 1, bz1 + 1)));
                            if (bx0 < allMinX) allMinX = bx0;
                            if (colMinY < allMinY) allMinY = colMinY;
                            if (bz0 < allMinZ) allMinZ = bz0;
                            if (bx1 > allMaxX) allMaxX = bx1;
                            if (colMaxY > allMaxY) allMaxY = colMaxY;
                            if (bz1 > allMaxZ) allMaxZ = bz1;
                        }
                    }
                }
                if (allMinX <= allMaxX) {
                    totalWorldBox = new AABB(allMinX, allMinY, allMinZ, allMaxX + 1, allMaxY + 1, allMaxZ + 1);
                }
            }
            Mesh found = faces.finish();
            try {
                Mesh wet = water.finish();
                int hash = Objects.hash(found.hash, wet.hash, grid.cells, Arrays.hashCode(grid.shapes), screen, width,
                        height);
                return new Found(new Mesh[] {found, wet}, sliceList.toArray(new Slice[0]), totalWorldBox, grid, screen, width, height, hash);
            } catch (Throwable failed) {
                found.close();
                throw failed;
            }
        } catch (Throwable failed) {
            faces.bytes.close();
            water.bytes.close();
            if (grid != null) {
                grid.close();
            }
            throw failed;
        }
    }

    private static void blockReachable(Level level, LevelChunk chunk, BlockPos at, BlockPos pos, RandomSource random,
                                       Lighting faces, Lighting water, DisplayShadows.Grid grid, long shape, byte visitKind,
                                       byte[] visit, int lx, int ly, int lz, int sx, int sy, int sz) {
        Vec3 offset = Vec3.atLowerCornerOf(pos.subtract(at));
        if (visitKind == 1) {
            FluidState fluid = chunk.getFluidState(pos);
            if (fluid.is(FluidTags.WATER) && !level.getFluidState(pos.above()).is(FluidTags.WATER)) {
                float top = fluid.getHeight(level, pos);
                Vec3[] corners = {offset.add(0, top, 0), offset.add(0, top, 1), offset.add(1, top, 1), offset.add(1, top, 0)};
                water.add(corners, new float[8], Direction.UP, 0, 0.04f, 0.02f);
            }
        }
        BlockState state = chunk.getBlockState(pos);
        if (shape != 0) {
            grid.block(pos.getX() - at.getX(), pos.getY() - at.getY(), pos.getZ() - at.getZ(), shape,
                    state.getMapColor(level, pos).id);
        }
        if (state.isAir()) {
            return;
        }
        float[] material = material(state);
        SurfaceLight.forEachQuad(level, pos, state, random, quad -> {
            Direction dir = quad.getDirection();
            if (visitKind == 2) {
                // Solid enclosing wall: only keep faces pointing into a reachable interior cell.
                int nx = lx + dir.getStepX(), ny = ly + dir.getStepY(), nz = lz + dir.getStepZ();
                if (nx < 0 || ny < 0 || nz < 0 || nx >= sx || ny >= sy || nz >= sz
                        || visit[nx + sx * (ny + sy * nz)] != 1) {
                    return;
                }
            }
            Vec3[] corners = new Vec3[4];
            float[] uv = new float[8];
            SurfaceLight.read(quad, offset, corners, uv);
            faces.add(corners, uv, dir, 1, material[0], material[1]);
        });
    }

    /**
     * What of a block stands in the light's way (DisplayShadows.cells): what one can't walk through, a door, a slab
     * or a fence as much as a whole block, unless it is seen through.
     */
    // ponytail: a state's shape where first met; one that differs by where it stands (bamboo) keeps that.
    private static long shape(Level level, BlockPos pos, BlockState state) {
        if (state.isAir()) {
            return 0;
        }
        Long known = SHAPES.get(state);
        if (known != null) {
            return known;
        }
        long[] bits = new long[1];
        if (!(state.getBlock() instanceof DisplayBlock) && state.getRenderShape() != RenderShape.INVISIBLE
                && !state.is(MsTags.Blocks.GLASS_BLOCKS) && !state.is(MsTags.Blocks.GLASS_PANES)
                && !MsModels.isTranslucent(state)) {
            state.getCollisionShape(level, pos).forAllBoxes((x0, y0, z0, x1, y1, z1) ->
                    bits[0] |= DisplayShadows.cells(x0, y0, z0, x1, y1, z1));
        }
        SHAPES.put(state, bits[0]);
        return bits[0];
    }

    /** The lit faces, whose shadows are computed from the block grid once uploaded. */
    private static final class Lighting {
        private final DisplayBlock.Screen screen;
        private final float width;
        private final float height;
        private final float range;
        final MsMesh.Builder bytes = MsMesh.Builder.begin(1024 * SurfaceLight.FORMAT.getVertexSize(),
                VertexFormat.Mode.QUADS, SurfaceLight.FORMAT);
        /** Of what the vertices are made from: not of their bytes, whose padding is whatever the memory held. */
        private int hash;
        int quads;

        Lighting(DisplayBlock.Screen screen, float width, float height, float range) {
            this.screen = screen;
            this.width = width;
            this.height = height;
            this.range = range;
        }

        /**
         * The quad through {@code corners}, if the light reaches it: in front of the screen and near enough. Turned
         * away, it still has the light bounced about the room.
         */
        void add(Vec3[] corners, float[] uv, Direction side, float kind, float roughness, float f0) {
            boolean reached = false;
            for (Vec3 p : corners) {
                Vec3 local = p.subtract(screen.origin());
                double x = local.dot(screen.right());
                double z = local.dot(screen.out());
                Vec3 nearest = screen.at((float) Mth.clamp(x, 0, width), (float) Mth.clamp(local.y, 0, height), 0);
                reached |= z > 0 && p.distanceTo(nearest) < range;
            }
            if (!reached) {
                return;
            }
            Vec3 normal = Vec3.atLowerCornerOf(side.getNormal());
            Vec3 n = new Vec3(normal.dot(screen.right()), normal.y, normal.dot(screen.out()));
            Vec3 middle = corners[0].add(corners[1]).add(corners[2]).add(corners[3]).scale(0.25);
            for (int k = 0; k < 4; k++) {
                Vec3 p = corners[k];
                // Which way the face's middle is from here, a third of a byte per axis: a corner's shadow is looked
                // for from just inside its face (display_shadow.vsh), as on the corner itself, where blocks meet,
                // which of them a ray starts in is a toss-up.
                int inward = side(middle.x - p.x) + 3 * side(middle.y - p.y) + 9 * side(middle.z - p.z);
                hash = 31 * hash + Arrays.hashCode(new float[] {(float) p.x, (float) p.y, (float) p.z, uv[2 * k],
                        uv[2 * k + 1], roughness, f0, inward, kind, side.ordinal()});
                MsMesh.surfaceVertex(bytes.buffer(), (float) p.x, (float) p.y, (float) p.z,
                        uv[2 * k], uv[2 * k + 1], roughness, f0, (inward + 0.5f) / 255, kind,
                        (float) n.x, (float) n.y, (float) n.z);
            }
            quads++;
        }

        /** 0, 1 or 2: {@code d} below, about or above zero. */
        private static int side(double d) {
            return d < -1e-4 ? 0 : d > 1e-4 ? 2 : 1;
        }

        Mesh finish() {
            MsMesh.Built mesh = bytes.build();
            return new Mesh(bytes, mesh, hash);
        }
    }

    /**
     * Roughness (0 a mirror, 1 matte) and reflectance head-on (F0; above 0.5, a metal, its reflection tinted by its
     * own colour) of a block's faces.
     */
    // ponytail: by tag and name (polished_, smooth_, ...); a block tag per material if packs want to tune it.
    private static float[] material(BlockState state) {
        return MATERIALS.computeIfAbsent(state.getBlock(), block -> {
            String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
            if (state.is(MsTags.Blocks.GLASS_BLOCKS) || state.is(MsTags.Blocks.GLASS_PANES)) {
                return new float[] {0.02f, 0.04f};
            }
            if (block == Blocks.ICE || block == Blocks.BLUE_ICE) {
                return new float[] {0.06f, 0.02f};
            }
            if (state.is(BlockTags.ICE)) {
                return new float[] {0.15f, 0.02f};
            }
            boolean aged = name.contains("exposed") || name.contains("weathered") || name.contains("oxidized");
            if (state.is(MsTags.Blocks.STORAGE_BLOCKS_IRON) || state.is(MsTags.Blocks.STORAGE_BLOCKS_GOLD)
                    || state.is(MsTags.Blocks.STORAGE_BLOCKS_NETHERITE)
                    || (name.contains("copper") && !aged && !name.contains("ore"))) {
                return new float[] {0.3f, 1};
            }
            if (name.startsWith("polished_") || name.contains("quartz") || name.contains("glazed_terracotta")
                    || name.contains("obsidian")) {
                return new float[] {0.3f, 0.04f};
            }
            if (name.startsWith("smooth_") || name.endsWith("_concrete") || name.contains("prismarine")) {
                return new float[] {0.5f, 0.04f};
            }
            return MATTE_MATERIAL;
        });
    }
}
