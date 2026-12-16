package org.haruyq.createmediasystems.lighting.scene;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.api.lighting.client.SceneLights;
import org.haruyq.createmediasystems.client.IrisCompat;
import org.haruyq.createmediasystems.client.ScreenLight;
import org.haruyq.createmediasystems.client.SurfaceLight;
import org.haruyq.createmediasystems.client.Workers;
import org.haruyq.createmediasystems.client.WorldEvents;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.logging.LogUtils;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.Tags;

/**
 * Chunk-section GPU Surface Cache lighting engine backing {@link SceneLights}.
 *
 * <p>All {@code STATIC} and {@code STATIONARY} lights affecting a 16x16x16 chunk section are merged linearly in HDR
 * into shared 4x4 texel tiles in {@link SceneLightmapAtlas} using {@link SceneVoxels}' shared 128^3 2-level HDDA grid.
 * Runtime shading renders each visible chunk section in ONE draw call regardless of light count (10, 48, 100+ lights),
 * plus a lightweight specular/water reflection pass on glossy faces only and a clustered real-time pass for DYNAMIC lights.
 */
public final class SceneLightEngine {
    private static final int LIGHT_UNIT = 6;
    private static final int LIGHT_TEX_WIDTH = 6;
    private static final int MAX_BATCH_LIGHTS = 64;
    private static final int MAX_SECTION_SPOTS = 16;
    private static final int MAX_SPECULAR_LIGHTS = 8;
    private static final int MAX_DYNAMIC_LIGHTS = 16;
    private static final int MAX_BAKE_QUADS_PER_FRAME = 2048;
    private static final int MAX_CONCURRENT_MESH_BUILDS = 4;
    private static final float EXPOSURE = 12.0f;

    private static final AtomicLong NEXT_ID = new AtomicLong(1L);
    private static final Map<Long, Entry> LIGHTS = new ConcurrentHashMap<>();
    private static final Long2ObjectOpenHashMap<List<Entry>> SECTION_LIGHTS = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<LitSection> SECTIONS = new Long2ObjectOpenHashMap<>();
    private static final Map<Block, float[]> MATERIALS = new ConcurrentHashMap<>();
    private static final float[] MATTE_MATERIAL = {1.0f, 0.04f};

    private static ShaderInstance bakeShader;
    private static ShaderInstance surfaceShader;
    private static ShaderInstance glossyShader;
    private static int lightDataTex;
    private static final FloatBuffer LIGHT_BUF = MemoryUtil.memAllocFloat(MAX_BATCH_LIGHTS * LIGHT_TEX_WIDTH * 4);
    private static final List<Runnable> WATER_PASS = new ArrayList<>();
    private static int inFlightMeshBuilds;
    private static long lastVoxelRevision = -1L;

    public record Stats(
            int activeLights,
            int sections,
            int settledSections,
            int dirtyBakeSections,
            int totalTiles,
            int surfaceVertices,
            int glossyVertices,
            int waterVertices,
            boolean voxelsReady
    ) {
        public boolean allSettled() {
            return voxelsReady && (activeLights == 0 || (sections > 0 && settledSections == sections && dirtyBakeSections == 0));
        }
    }

    private static final class Entry implements SceneLights.Handle {
        final long id;
        final Level level;
        SceneLights.Spec spec;
        AABB bounds;
        final LongArrayList sections = new LongArrayList();
        boolean removed;

        Entry(long id, Level level, SceneLights.Spec spec) {
            this.id = id;
            this.level = level;
            this.spec = spec;
            this.bounds = computeBounds(spec);
        }

        @Override
        public void update(SceneLights.Spec newSpec) {
            Objects.requireNonNull(newSpec, "spec");
            if (removed) return;
            boolean boundsChanged = !spec.origin().equals(newSpec.origin())
                    || !spec.direction().equals(newSpec.direction())
                    || !spec.right().equals(newSpec.right())
                    || !spec.up().equals(newSpec.up())
                    || spec.paramA() != newSpec.paramA()
                    || spec.paramB() != newSpec.paramB()
                    || spec.range() != newSpec.range()
                    || spec.kind() != newSpec.kind();
            boolean wasBaked = spec.mobility() != SceneLights.Mobility.DYNAMIC;
            boolean nowBaked = newSpec.mobility() != SceneLights.Mobility.DYNAMIC;
            this.spec = newSpec;
            if (boundsChanged) {
                if (wasBaked) markEntrySectionsBakeDirty(this);
                unregisterFromSections(this);
                this.bounds = computeBounds(newSpec);
                registerInSections(this);
                if (nowBaked) markEntrySectionsBakeDirty(this);
            } else if (wasBaked || nowBaked) {
                markEntrySectionsBakeDirty(this);
            }
        }

        @Override
        public void setColorAndStrength(int color, float strength) {
            if (removed) return;
            update(spec.withColorAndStrength(color, strength));
        }

        @Override
        public void setEnabled(boolean enabled) {
            if (removed || spec.enabled() == enabled) return;
            update(spec.withEnabled(enabled));
        }

        @Override
        public SceneLights.Spec spec() {
            return spec;
        }

        @Override
        public void remove() {
            if (removed) return;
            removed = true;
            LIGHTS.remove(id);
            SceneSpotShadowAtlas.release(id);
            boolean wasBaked = spec.mobility() != SceneLights.Mobility.DYNAMIC;
            if (wasBaked) {
                markEntrySectionsBakeDirty(this);
            }
            unregisterFromSections(this);
        }
    }

    private record BuiltSection(
            Level level,
            @Nullable ByteBufferBuilder surfaceBytes, @Nullable MeshData surfaceMesh, int surfaceQuads,
            @Nullable ByteBufferBuilder glossyBytes, @Nullable MeshData glossyMesh, int glossyQuads,
            @Nullable ByteBufferBuilder waterBytes, @Nullable MeshData waterMesh, int waterQuads
    ) {
        void closeUnuploaded() {
            if (surfaceMesh != null) surfaceMesh.close();
            if (surfaceBytes != null) surfaceBytes.close();
            if (glossyMesh != null) glossyMesh.close();
            if (glossyBytes != null) glossyBytes.close();
            if (waterMesh != null) waterMesh.close();
            if (waterBytes != null) waterBytes.close();
        }
    }

    private static final class LitSection {
        final long key;
        final SectionPos pos;
        final BlockPos origin;
        final AABB aabb;
        boolean meshDirty = true;
        boolean bakeDirty = true;
        boolean baked;
        boolean hasBakedLight;
        boolean closed;
        @Nullable CompletableFuture<BuiltSection> building;
        @Nullable VertexBuffer surfaceVbo;
        @Nullable VertexBuffer glossyVbo;
        @Nullable VertexBuffer waterVbo;
        int surfaceQuads;
        int glossyQuads;
        int waterQuads;
        @Nullable SceneLightmapAtlas.Range tileRange;

        LitSection(long key) {
            this.key = key;
            this.pos = SectionPos.of(key);
            this.origin = pos.origin();
            this.aabb = new AABB(origin.getX(), origin.getY(), origin.getZ(),
                    origin.getX() + 16, origin.getY() + 16, origin.getZ() + 16);
        }

        void close() {
            closed = true;
            if (building != null) {
                building.thenAccept(built -> {
                    if (built != null) built.closeUnuploaded();
                });
                building = null;
            }
            closeBuffers();
            if (tileRange != null) {
                SceneLightmapAtlas.free(tileRange);
                tileRange = null;
            }
        }

        void closeBuffers() {
            if (surfaceVbo != null) {
                surfaceVbo.close();
                surfaceVbo = null;
            }
            if (glossyVbo != null) {
                glossyVbo.close();
                glossyVbo = null;
            }
            if (waterVbo != null) {
                waterVbo.close();
                waterVbo = null;
            }
            surfaceQuads = 0;
            glossyQuads = 0;
            waterQuads = 0;
        }
    }

    private SceneLightEngine() {}

    public static void register(IEventBus modBus) {
        SceneVoxels.register();
        WorldEvents.onSectionChanged(SceneLightEngine::onSectionChanged);
        WorldEvents.onChunkLoaded(SceneLightEngine::onChunkLoaded);
        WorldEvents.onLevelChanged(SceneLightEngine::forgetAll);
        WorldEvents.onFrameEnded(WATER_PASS::clear);

        modBus.addListener((RegisterShadersEvent event) -> {
            try {
                event.registerShader(new ShaderInstance(event.getResourceProvider(),
                        CreateMediaSystems.id("scene_bake"), SurfaceLight.FORMAT), s -> bakeShader = s);
                event.registerShader(new ShaderInstance(event.getResourceProvider(),
                        CreateMediaSystems.id("scene_surface"), SurfaceLight.FORMAT), s -> surfaceShader = s);
                event.registerShader(new ShaderInstance(event.getResourceProvider(),
                        CreateMediaSystems.id("scene_glossy"), SurfaceLight.FORMAT), s -> glossyShader = s);
                event.registerShader(new ShaderInstance(event.getResourceProvider(),
                        CreateMediaSystems.id("scene_spot_shadow"), DefaultVertexFormat.POSITION),
                        SceneSpotShadowAtlas::setShader);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });

        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (RenderLevelStageEvent event) -> {
            if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
                renderOpaqueStage(event);
            } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
                if (!WATER_PASS.isEmpty()) {
                    WATER_PASS.forEach(Runnable::run);
                    WATER_PASS.clear();
                }
            }
        });
    }

    public static SceneLights.Handle add(Level level, SceneLights.Spec spec) {
        Entry entry = new Entry(NEXT_ID.getAndIncrement(), level, spec);
        LIGHTS.put(entry.id, entry);
        registerInSections(entry);
        if (spec.mobility() != SceneLights.Mobility.DYNAMIC) {
            markEntrySectionsBakeDirty(entry);
        }
        return entry;
    }

    public static int activeCount() {
        return LIGHTS.size();
    }

    public static Stats stats() {
        int sections = SECTIONS.size();
        int settled = 0;
        int dirtyBake = 0;
        int tiles = 0;
        int sVerts = 0;
        int gVerts = 0;
        int wVerts = 0;
        for (LitSection sec : SECTIONS.values()) {
            if (!sec.meshDirty && sec.building == null && (!sec.bakeDirty || sec.surfaceQuads == 0)) {
                settled++;
            }
            if (sec.bakeDirty && sec.surfaceQuads > 0) {
                dirtyBake++;
            }
            if (sec.tileRange != null) tiles += sec.tileRange.count;
            sVerts += sec.surfaceQuads * 4;
            gVerts += sec.glossyQuads * 4;
            wVerts += sec.waterQuads * 4;
        }
        return new Stats(LIGHTS.size(), sections, settled, dirtyBake, tiles, sVerts, gVerts, wVerts,
                SceneVoxels.ready() && !SceneVoxels.busy());
    }

    /** Fast spatial entity lighting contribution called by {@code LightingIllumination.light(Entity, ...)}. */
    public static float entityIntensity(Entity entity, float partialTick) {
        if (LIGHTS.isEmpty()) return 0f;
        Vec3 pos = entity.getPosition(partialTick).add(0, entity.getBbHeight() * 0.5, 0);
        long key = SectionPos.asLong(Mth.floor(pos.x) >> 4, Mth.floor(pos.y) >> 4, Mth.floor(pos.z) >> 4);
        List<Entry> list = SECTION_LIGHTS.get(key);
        if (list == null || list.isEmpty()) return 0f;
        float sum = 0f;
        for (int i = 0; i < list.size(); i++) {
            Entry e = list.get(i);
            SceneLights.Spec s = e.spec;
            if (!s.enabled() || s.strength() <= 0f) continue;
            Vec3 o = s.origin();
            float range = s.range();
            float peak = Math.max((s.color() >> 16) & 255, Math.max((s.color() >> 8) & 255, s.color() & 255)) / 255f;
            float str = s.strength() * peak;
            switch (s.kind()) {
                case AREA_RECT -> {
                    Vec3 rel = pos.subtract(o);
                    double pz = rel.dot(s.direction());
                    if (pz <= 0) continue;
                    double px = Mth.clamp(rel.dot(s.right()), 0, s.paramA());
                    double py = Mth.clamp(rel.dot(s.up()), 0, s.paramB());
                    Vec3 nearest = o.add(s.right().scale(px)).add(s.up().scale(py));
                    double dist = pos.distanceTo(nearest);
                    if (dist < range) {
                        float reach = 1f - smoothstep(0.6f, 1f, (float) (dist / range));
                        sum += (float) (str * s.paramA() * s.paramB() * 0.22 / (dist * dist + 1.0)) * reach;
                    }
                }
                case SPOT -> {
                    Vec3 off = pos.subtract(o);
                    double along = off.dot(s.direction());
                    if (along <= 0 || along >= range) continue;
                    double rad = Math.max(0.08, along * s.paramA());
                    double radial = Math.sqrt(Math.max(0.0, off.lengthSqr() - along * along)) / rad;
                    double edge = Mth.clamp((1.0 - radial) / s.paramB(), 0.0, 1.0);
                    double reach = Mth.clamp((range - along) / Math.max(1.0, range * 0.2), 0.0, 1.0);
                    sum += (float) (edge * edge * (3.0 - 2.0 * edge) * reach * str * 0.8);
                }
                case POINT -> {
                    double dist = pos.distanceTo(o);
                    if (dist < range) {
                        float reach = 1f - smoothstep(0.6f, 1f, (float) (dist / range));
                        sum += (float) (str * 0.8 / (dist * dist * 0.22 + 0.85)) * reach;
                    }
                }
                case STRIP -> {
                    double proj = Mth.clamp(pos.subtract(o).dot(s.right()), 0, s.paramB());
                    Vec3 closest = o.add(s.right().scale(proj));
                    double dist = pos.distanceTo(closest);
                    if (dist < range) {
                        float reach = 1f - smoothstep(0.6f, 1f, (float) (dist / range));
                        sum += (float) (str * s.paramA() * s.paramB() * 0.18 / (dist * dist + 0.8)) * reach;
                    }
                }
            }
        }
        return sum;
    }

    private static float smoothstep(float e0, float e1, float x) {
        float t = Mth.clamp((x - e0) / (e1 - e0), 0f, 1f);
        return t * t * (3f - 2f * t);
    }

    // ==================== SPATIAL REGISTRATION & INVALIDATION ====================

    private static AABB computeBounds(SceneLights.Spec s) {
        Vec3 o = s.origin();
        float r = s.range();
        return switch (s.kind()) {
            case AREA_RECT -> {
                Vec3 c1 = o.add(s.right().scale(s.paramA()));
                Vec3 c2 = o.add(s.up().scale(s.paramB()));
                Vec3 c3 = c1.add(s.up().scale(s.paramB()));
                AABB box = new AABB(o, c1).minmax(new AABB(c2, c3));
                yield box.inflate(r);
            }
            case SPOT -> {
                Vec3 tip = o.add(s.direction().scale(r));
                double spread = r * s.paramA() + 1.5;
                yield new AABB(o, tip).inflate(spread);
            }
            case POINT -> new AABB(o, o).inflate(r);
            case STRIP -> {
                Vec3 end = o.add(s.right().scale(s.paramB()));
                yield new AABB(o, end).inflate(r);
            }
        };
    }

    private static void registerInSections(Entry entry) {
        entry.sections.clear();
        int minSx = Mth.floor(entry.bounds.minX) >> 4;
        int maxSx = Mth.floor(entry.bounds.maxX) >> 4;
        int minSy = Mth.floor(entry.bounds.minY) >> 4;
        int maxSy = Mth.floor(entry.bounds.maxY) >> 4;
        int minSz = Mth.floor(entry.bounds.minZ) >> 4;
        int maxSz = Mth.floor(entry.bounds.maxZ) >> 4;
        int minWorldSy = entry.level.getMinBuildHeight() >> 4;
        int maxWorldSy = (entry.level.getMaxBuildHeight() - 1) >> 4;
        minSy = Math.max(minSy, minWorldSy);
        maxSy = Math.min(maxSy, maxWorldSy);
        for (int sx = minSx; sx <= maxSx; sx++) {
            for (int sy = minSy; sy <= maxSy; sy++) {
                for (int sz = minSz; sz <= maxSz; sz++) {
                    long key = SectionPos.asLong(sx, sy, sz);
                    entry.sections.add(key);
                    SECTION_LIGHTS.computeIfAbsent(key, ignored -> new ArrayList<>()).add(entry);
                    SECTIONS.computeIfAbsent(key, LitSection::new);
                }
            }
        }
    }

    private static void unregisterFromSections(Entry entry) {
        for (int i = 0; i < entry.sections.size(); i++) {
            long key = entry.sections.getLong(i);
            List<Entry> list = SECTION_LIGHTS.get(key);
            if (list != null) {
                list.remove(entry);
                if (list.isEmpty()) {
                    SECTION_LIGHTS.remove(key);
                    LitSection sec = SECTIONS.remove(key);
                    if (sec != null) sec.close();
                }
            }
        }
        entry.sections.clear();
    }

    private static void markEntrySectionsBakeDirty(Entry entry) {
        for (int i = 0; i < entry.sections.size(); i++) {
            LitSection sec = SECTIONS.get(entry.sections.getLong(i));
            if (sec != null) {
                sec.bakeDirty = true;
            }
        }
    }

    private static void onSectionChanged(int sx, int sy, int sz) {
        if (SECTIONS.isEmpty()) return;
        long key = SectionPos.asLong(sx, sy, sz);
        LitSection direct = SECTIONS.get(key);
        if (direct != null) {
            direct.meshDirty = true;
            direct.bakeDirty = true;
        }
        // Any nearby lit section within 2 chunk sections may have changed shadows or bounce GI.
        for (LitSection sec : SECTIONS.values()) {
            if (Math.abs(sec.pos.x() - sx) <= 2 && Math.abs(sec.pos.y() - sy) <= 2 && Math.abs(sec.pos.z() - sz) <= 2) {
                sec.bakeDirty = true;
            }
        }
    }

    private static void onChunkLoaded(int cx, int cz) {
        if (SECTIONS.isEmpty()) return;
        for (LitSection sec : SECTIONS.values()) {
            if (sec.pos.x() == cx && sec.pos.z() == cz) {
                sec.meshDirty = true;
                sec.bakeDirty = true;
            } else if (Math.abs(sec.pos.x() - cx) <= 2 && Math.abs(sec.pos.z() - cz) <= 2) {
                sec.bakeDirty = true;
            }
        }
    }

    // ==================== RENDER STAGE & BAKING ====================

    private static void renderOpaqueStage(RenderLevelStageEvent event) {
        if (LIGHTS.isEmpty() || IrisCompat.shadowPass()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null || surfaceShader == null || bakeShader == null || glossyShader == null) {
            return;
        }

        SceneVoxels.update();
        if (SceneVoxels.ready() && SceneVoxels.revision() != lastVoxelRevision) {
            boolean firstUpload = (lastVoxelRevision == -1L);
            lastVoxelRevision = SceneVoxels.revision();
            // Mark any unbaked section now covered by the voxel grid (avoid invalidating already-baked sections on camera recenter).
            for (LitSection sec : SECTIONS.values()) {
                if (firstUpload || !sec.baked) {
                    sec.bakeDirty = true;
                }
            }
        }

        pollAndStartMeshBuilds(level, event.getCamera().getPosition());
        bakeDirtySections(event.getCamera().getPosition());

        Matrix4f projection = new Matrix4f(event.getProjectionMatrix());
        Matrix4f modelView = new Matrix4f(event.getModelViewMatrix());
        Vec3 cam = event.getCamera().getPosition();
        Frustum frustum = mc.levelRenderer.getFrustum();

        if (ScreenLight.afterPack(() -> drawAllSections(projection, modelView, cam, frustum, true))) {
            return;
        }
        mc.renderBuffers().bufferSource().endLastBatch();
        drawAllSections(projection, modelView, cam, frustum, false);
    }

    private static void pollAndStartMeshBuilds(Level level, Vec3 cam) {
        List<LitSection> needMesh = null;
        for (LitSection sec : SECTIONS.values()) {
            if (sec.building != null && sec.building.isDone()) {
                BuiltSection built = sec.building.getNow(null);
                sec.building = null;
                inFlightMeshBuilds = Math.max(0, inFlightMeshBuilds - 1);
                if (built != null) {
                    if (sec.closed || built.level != level) {
                        built.closeUnuploaded();
                    } else {
                        uploadSection(sec, built);
                    }
                }
            }
            if (sec.meshDirty && sec.building == null) {
                if (needMesh == null) needMesh = new ArrayList<>();
                needMesh.add(sec);
            }
        }
        if (needMesh != null && inFlightMeshBuilds < MAX_CONCURRENT_MESH_BUILDS) {
            needMesh.sort(Comparator.comparingDouble(s -> s.aabb.getCenter().distanceToSqr(cam)));
            for (LitSection sec : needMesh) {
                if (inFlightMeshBuilds >= MAX_CONCURRENT_MESH_BUILDS) break;
                if (!(level.getChunkSource().getChunk(sec.pos.x(), sec.pos.z(), ChunkStatus.FULL, false) instanceof LevelChunk)) {
                    continue;
                }
                sec.meshDirty = false;
                inFlightMeshBuilds++;
                SectionPos sp = sec.pos;
                sec.building = CompletableFuture.supplyAsync(() -> buildSectionMesh(level, sp), Workers.LIGHT)
                        .exceptionally(err -> {
                            LogUtils.getLogger().warn("SceneLights couldn't mesh section {}", sp, err);
                            return null;
                        });
            }
        }
    }

    private static void uploadSection(LitSection sec, BuiltSection built) {
        sec.closeBuffers();
        if (sec.tileRange != null) {
            SceneLightmapAtlas.free(sec.tileRange);
            sec.tileRange = null;
        }
        try {
            if (built.surfaceMesh != null && built.surfaceQuads > 0) {
                sec.surfaceVbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
                sec.surfaceVbo.bind();
                sec.surfaceVbo.upload(built.surfaceMesh);
                sec.surfaceQuads = built.surfaceQuads;
                sec.tileRange = SceneLightmapAtlas.allocate(built.surfaceQuads);
            }
            if (built.glossyMesh != null && built.glossyQuads > 0) {
                sec.glossyVbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
                sec.glossyVbo.bind();
                sec.glossyVbo.upload(built.glossyMesh);
                sec.glossyQuads = built.glossyQuads;
            }
            if (built.waterMesh != null && built.waterQuads > 0) {
                sec.waterVbo = new VertexBuffer(VertexBuffer.Usage.STATIC);
                sec.waterVbo.bind();
                sec.waterVbo.upload(built.waterMesh);
                sec.waterQuads = built.waterQuads;
            }
            VertexBuffer.unbind();
        } finally {
            if (built.surfaceBytes != null) built.surfaceBytes.close();
            if (built.glossyBytes != null) built.glossyBytes.close();
            if (built.waterBytes != null) built.waterBytes.close();
        }
        sec.baked = false;
        sec.bakeDirty = true;
    }

    private static void bakeDirtySections(Vec3 cam) {
        if (!SceneVoxels.ready() || !SceneLightmapAtlas.ensureReady() || bakeShader == null) {
            return;
        }
        List<LitSection> dirty = null;
        for (LitSection sec : SECTIONS.values()) {
            if (!sec.bakeDirty) continue;
            if (sec.meshDirty || sec.building != null) continue;
            if (sec.surfaceQuads == 0) {
                sec.hasBakedLight = false;
                sec.baked = true;
                sec.bakeDirty = false;
                continue;
            }
            if (sec.surfaceVbo == null || sec.tileRange == null) continue;
            if (!SceneVoxels.covers(sec.pos)) continue;
            if (dirty == null) dirty = new ArrayList<>();
            dirty.add(sec);
        }
        if (dirty == null || dirty.isEmpty()) return;

        dirty.sort(Comparator.comparingDouble(s -> s.aabb.getCenter().distanceToSqr(cam)));
        ensureLightDataTex();

        try (MemoryStack stack = MemoryStack.stackPush()) {
            var viewport = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            int prevDrawFbo = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
            int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
            int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
            boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
            boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
            boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
            boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            var colorMask = stack.malloc(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, colorMask);

            try {
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, SceneLightmapAtlas.fbo());
                RenderSystem.viewport(0, 0, SceneLightmapAtlas.ATLAS_SIZE, SceneLightmapAtlas.ATLAS_SIZE);
                GL11.glDisable(GL11.GL_DEPTH_TEST);
                GL11.glDisable(GL11.GL_CULL_FACE);
                GL11.glDisable(GL11.GL_SCISSOR_TEST);
                GL11.glColorMask(true, true, true, true);

                List<Entry> bakedLights = new ArrayList<>();
                int quadsBudget = MAX_BAKE_QUADS_PER_FRAME;
                int bakedCount = 0;

                for (LitSection sec : dirty) {
                    if (bakedCount > 0 && sec.surfaceQuads > quadsBudget) {
                        break;
                    }
                    bakedLights.clear();
                    List<Entry> sectionEntries = SECTION_LIGHTS.get(sec.key);
                    if (sectionEntries != null) {
                        for (int i = 0; i < sectionEntries.size(); i++) {
                            Entry e = sectionEntries.get(i);
                            if (!e.spec.enabled() || e.spec.strength() <= 0f
                                    || e.spec.mobility() == SceneLights.Mobility.DYNAMIC) {
                                continue;
                            }
                            // SPOT direct lighting is evaluated per-pixel in scene_surface; only include SPOT here for bounce GI.
                            if (e.spec.kind() == SceneLights.Kind.SPOT && !e.spec.bounceGi()) {
                                continue;
                            }
                            bakedLights.add(e);
                        }
                    }
                    if (bakedLights.isEmpty()) {
                        sec.hasBakedLight = false;
                        sec.baked = true;
                        sec.bakeDirty = false;
                        continue;
                    }

                    SceneVoxels.bind(bakeShader, sec.origin);
                    bakeShader.safeGetUniform("TileStart").set(sec.tileRange.start);
                    bakeShader.safeGetUniform("AtlasSize").set((float) SceneLightmapAtlas.ATLAS_SIZE);
                    bakeShader.safeGetUniform("Lights").set(LIGHT_UNIT);

                    sec.surfaceVbo.bind();
                    RenderSystem.AutoStorageIndexBuffer auto = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
                    auto.bind(sec.surfaceQuads * 6);

                    for (int offset = 0; offset < bakedLights.size(); offset += MAX_BATCH_LIGHTS) {
                        int batch = Math.min(MAX_BATCH_LIGHTS, bakedLights.size() - offset);
                        uploadLightBatch(bakedLights, offset, batch, sec.origin);
                        bakeShader.safeGetUniform("LightCount").set(batch);
                        if (offset == 0) {
                            GL11.glDisable(GL11.GL_BLEND);
                        } else {
                            GL11.glEnable(GL11.GL_BLEND);
                            GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE);
                        }
                        bakeShader.apply();
                        GL11.glDrawElements(GL11.GL_TRIANGLES, sec.surfaceQuads * 6, auto.type().asGLType, 0L);
                        bakeShader.clear();
                    }

                    sec.hasBakedLight = true;
                    sec.baked = true;
                    sec.bakeDirty = false;
                    quadsBudget -= sec.surfaceQuads;
                    bakedCount++;
                }
            } finally {
                VertexBuffer.unbind();
                RenderSystem.activeTexture(prevActive);
                if (depth) GL11.glEnable(GL11.GL_DEPTH_TEST); else GL11.glDisable(GL11.GL_DEPTH_TEST);
                if (blend) GL11.glEnable(GL11.GL_BLEND); else GL11.glDisable(GL11.GL_BLEND);
                if (cull) GL11.glEnable(GL11.GL_CULL_FACE); else GL11.glDisable(GL11.GL_CULL_FACE);
                if (scissor) GL11.glEnable(GL11.GL_SCISSOR_TEST); else GL11.glDisable(GL11.GL_SCISSOR_TEST);
                GL11.glColorMask(colorMask.get(0) != 0, colorMask.get(1) != 0, colorMask.get(2) != 0, colorMask.get(3) != 0);
                RenderSystem.defaultBlendFunc();
                GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
                GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
                RenderSystem.viewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
            }
        }
    }

    private static void drawAllSections(Matrix4f projection, Matrix4f baseModelView, Vec3 cam,
                                        @Nullable Frustum frustum, boolean packActive) {
        if (SECTIONS.isEmpty()) return;

        List<LitSection> visible = new ArrayList<>();
        for (LitSection sec : SECTIONS.values()) {
            if (sec.surfaceQuads == 0 && sec.glossyQuads == 0 && sec.waterQuads == 0) continue;
            if (frustum != null && !frustum.isVisible(sec.aabb)) continue;
            visible.add(sec);
        }
        if (visible.isEmpty()) return;

        // Prepare cached 256x256 spotlight shadow tiles once (0 GPU cost on steady frames).
        long frame = WorldEvents.frame();
        LongOpenHashSet preparedSpots = null;
        for (int i = 0; i < visible.size(); i++) {
            List<Entry> entries = SECTION_LIGHTS.get(visible.get(i).key);
            if (entries == null) continue;
            for (int j = 0; j < entries.size(); j++) {
                Entry e = entries.get(j);
                if (e.spec.kind() == SceneLights.Kind.SPOT && e.spec.enabled() && e.spec.strength() > 0f
                        && e.spec.mobility() != SceneLights.Mobility.DYNAMIC) {
                    if (preparedSpots == null) preparedSpots = new LongOpenHashSet();
                    if (preparedSpots.add(e.id)) {
                        SceneSpotShadowAtlas.prepare(e.id, e.spec, frame);
                    }
                }
            }
        }

        Minecraft.getInstance().getTextureManager().getTexture(InventoryMenu.BLOCK_ATLAS).setFilter(false, true);
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.polygonOffset(-1.0f, -10.0f);
        RenderSystem.enablePolygonOffset();
        RenderSystem.colorMask(true, true, true, true);

        Matrix4f mv = new Matrix4f();
        try {
            // PASS 1: Single-pass GPU Surface Cache (AREA_RECT/POINT/STRIP/GI) + razor-sharp per-pixel analytic SPOTs!
            RenderSystem.setShaderTexture(0, InventoryMenu.BLOCK_ATLAS);
            RenderSystem.setShaderTexture(1, SceneLightmapAtlas.texture());
            SceneSpotShadowAtlas.bindAtlasTexture();
            surfaceShader.safeGetUniform("AtlasSize").set((float) SceneLightmapAtlas.ATLAS_SIZE);
            surfaceShader.safeGetUniform("Exposure").set(EXPOSURE);
            surfaceShader.safeGetUniform("Lights").set(LIGHT_UNIT);
            surfaceShader.safeGetUniform("SpotShadowAtlas").set(SceneSpotShadowAtlas.SHADOW_UNIT);

            List<Entry> sectionSpots = new ArrayList<>();
            for (int i = 0; i < visible.size(); i++) {
                LitSection sec = visible.get(i);
                if (sec.surfaceVbo == null || sec.surfaceQuads == 0) continue;
                boolean hasBaked = SceneLightmapAtlas.texture() != 0
                        && sec.baked && sec.hasBakedLight && sec.tileRange != null;
                sectionSpots.clear();
                collectSectionSpots(sec, sectionSpots);
                if (!hasBaked && sectionSpots.isEmpty()) continue;

                if (!sectionSpots.isEmpty()) {
                    ensureLightDataTex();
                    uploadSpotBatch(sectionSpots, sec.origin);
                }
                mv.set(baseModelView).translate(
                        (float) (sec.origin.getX() - cam.x),
                        (float) (sec.origin.getY() - cam.y),
                        (float) (sec.origin.getZ() - cam.z));
                surfaceShader.safeGetUniform("HasBaked").set(hasBaked ? 1 : 0);
                surfaceShader.safeGetUniform("TileStart").set(hasBaked ? sec.tileRange.start : 0);
                surfaceShader.safeGetUniform("SpotCount").set(sectionSpots.size());
                sec.surfaceVbo.bind();
                sec.surfaceVbo.drawWithShader(mv, projection, surfaceShader);
            }
            VertexBuffer.unbind();

            // PASS 2: View-dependent Fresnel glossy reflections (skipped under shader packs which draw their own)
            if (!packActive && SceneVoxels.ready()) {
                ensureLightDataTex();
                RenderSystem.setShaderTexture(0, InventoryMenu.BLOCK_ATLAS);
                glossyShader.safeGetUniform("PassMode").set(0);
                glossyShader.safeGetUniform("Exposure").set(EXPOSURE);
                glossyShader.safeGetUniform("GameTime").set(RenderSystem.getShaderGameTime());
                glossyShader.safeGetUniform("Lights").set(LIGHT_UNIT);

                List<Entry> specLights = new ArrayList<>();
                for (int i = 0; i < visible.size(); i++) {
                    LitSection sec = visible.get(i);
                    boolean wantGlossy = sec.glossyVbo != null && sec.glossyQuads > 0;
                    boolean wantWater = sec.waterVbo != null && sec.waterQuads > 0;
                    if (!wantGlossy && !wantWater) continue;

                    specLights.clear();
                    collectSpecularLights(sec, specLights);
                    if (specLights.isEmpty()) continue;

                    if (wantGlossy) {
                        uploadLightBatch(specLights, 0, specLights.size(), sec.origin);
                        SceneVoxels.bind(glossyShader, sec.origin);
                        glossyShader.safeGetUniform("LightCount").set(specLights.size());
                        glossyShader.safeGetUniform("CameraPos").set(
                                (float) (cam.x - sec.origin.getX()),
                                (float) (cam.y - sec.origin.getY()),
                                (float) (cam.z - sec.origin.getZ()));
                        mv.set(baseModelView).translate(
                                (float) (sec.origin.getX() - cam.x),
                                (float) (sec.origin.getY() - cam.y),
                                (float) (sec.origin.getZ() - cam.z));
                        sec.glossyVbo.bind();
                        sec.glossyVbo.drawWithShader(mv, projection, glossyShader);
                    }
                    if (wantWater) {
                        List<Entry> frozen = List.copyOf(specLights);
                        Matrix4f waterMv = new Matrix4f(baseModelView).translate(
                                (float) (sec.origin.getX() - cam.x),
                                (float) (sec.origin.getY() - cam.y),
                                (float) (sec.origin.getZ() - cam.z));
                        WATER_PASS.add(() -> drawWaterSection(sec, frozen, waterMv, projection, cam));
                    }
                }
                VertexBuffer.unbind();
            }

            // PASS 3: Clustered real-time DYNAMIC lights (only when DYNAMIC lights exist in a section)
            if (SceneVoxels.ready()) {
                List<Entry> dynLights = null;
                for (int i = 0; i < visible.size(); i++) {
                    LitSection sec = visible.get(i);
                    if (sec.surfaceVbo == null || sec.surfaceQuads == 0) continue;
                    List<Entry> entries = SECTION_LIGHTS.get(sec.key);
                    if (entries == null) continue;
                    if (dynLights == null) dynLights = new ArrayList<>();
                    dynLights.clear();
                    for (int j = 0; j < entries.size(); j++) {
                        Entry e = entries.get(j);
                        if (e.spec.enabled() && e.spec.strength() > 0f
                                && e.spec.mobility() == SceneLights.Mobility.DYNAMIC) {
                            dynLights.add(e);
                            if (dynLights.size() >= MAX_DYNAMIC_LIGHTS) break;
                        }
                    }
                    if (dynLights.isEmpty()) continue;

                    ensureLightDataTex();
                    RenderSystem.setShaderTexture(0, InventoryMenu.BLOCK_ATLAS);
                    uploadLightBatch(dynLights, 0, dynLights.size(), sec.origin);
                    SceneVoxels.bind(glossyShader, sec.origin);
                    glossyShader.safeGetUniform("PassMode").set(1);
                    glossyShader.safeGetUniform("Exposure").set(EXPOSURE);
                    glossyShader.safeGetUniform("Lights").set(LIGHT_UNIT);
                    glossyShader.safeGetUniform("LightCount").set(dynLights.size());
                    glossyShader.safeGetUniform("CameraPos").set(
                            (float) (cam.x - sec.origin.getX()),
                            (float) (cam.y - sec.origin.getY()),
                            (float) (cam.z - sec.origin.getZ()));
                    mv.set(baseModelView).translate(
                            (float) (sec.origin.getX() - cam.x),
                            (float) (sec.origin.getY() - cam.y),
                            (float) (sec.origin.getZ() - cam.z));
                    sec.surfaceVbo.bind();
                    sec.surfaceVbo.drawWithShader(mv, projection, glossyShader);
                }
                VertexBuffer.unbind();
            }
        } finally {
            RenderSystem.polygonOffset(0.0f, 0.0f);
            RenderSystem.disablePolygonOffset();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private static void drawWaterSection(LitSection sec, List<Entry> specLights,
                                         Matrix4f mv, Matrix4f projection, Vec3 cam) {
        if (sec.closed || sec.waterVbo == null || !SceneVoxels.ready() || glossyShader == null) return;
        ensureLightDataTex();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
        RenderSystem.polygonOffset(-1.0f, -10.0f);
        RenderSystem.enablePolygonOffset();
        try {
            RenderSystem.setShaderTexture(0, InventoryMenu.BLOCK_ATLAS);
            uploadLightBatch(specLights, 0, specLights.size(), sec.origin);
            SceneVoxels.bind(glossyShader, sec.origin);
            glossyShader.safeGetUniform("PassMode").set(0);
            glossyShader.safeGetUniform("Exposure").set(EXPOSURE);
            glossyShader.safeGetUniform("GameTime").set(RenderSystem.getShaderGameTime());
            glossyShader.safeGetUniform("Lights").set(LIGHT_UNIT);
            glossyShader.safeGetUniform("LightCount").set(specLights.size());
            glossyShader.safeGetUniform("CameraPos").set(
                    (float) (cam.x - sec.origin.getX()),
                    (float) (cam.y - sec.origin.getY()),
                    (float) (cam.z - sec.origin.getZ()));
            sec.waterVbo.bind();
            sec.waterVbo.drawWithShader(mv, projection, glossyShader);
            VertexBuffer.unbind();
        } finally {
            RenderSystem.polygonOffset(0.0f, 0.0f);
            RenderSystem.disablePolygonOffset();
            RenderSystem.depthMask(true);
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }

    private static void collectSectionSpots(LitSection sec, List<Entry> out) {
        List<Entry> entries = SECTION_LIGHTS.get(sec.key);
        if (entries == null || entries.isEmpty()) return;
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.spec.kind() == SceneLights.Kind.SPOT && e.spec.enabled() && e.spec.strength() > 0f
                    && e.spec.mobility() != SceneLights.Mobility.DYNAMIC) {
                out.add(e);
            }
        }
        if (out.size() > MAX_SECTION_SPOTS) {
            Vec3 center = sec.aabb.getCenter();
            out.sort((a, b) -> {
                double sa = a.spec.strength() / (a.spec.origin().distanceToSqr(center) + 4.0);
                double sb = b.spec.strength() / (b.spec.origin().distanceToSqr(center) + 4.0);
                return Double.compare(sb, sa);
            });
            out.subList(MAX_SECTION_SPOTS, out.size()).clear();
        }
    }

    private static void collectSpecularLights(LitSection sec, List<Entry> out) {
        List<Entry> entries = SECTION_LIGHTS.get(sec.key);
        if (entries == null || entries.isEmpty()) return;
        Vec3 center = sec.aabb.getCenter();
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (e.spec.enabled() && e.spec.specular() && e.spec.strength() > 0f) {
                out.add(e);
            }
        }
        if (out.size() > MAX_SPECULAR_LIGHTS) {
            out.sort((a, b) -> {
                double sa = specularScore(a.spec, center);
                double sb = specularScore(b.spec, center);
                return Double.compare(sb, sa);
            });
            out.subList(MAX_SPECULAR_LIGHTS, out.size()).clear();
        }
    }

    private static double specularScore(SceneLights.Spec s, Vec3 center) {
        double areaBoost = s.kind() == SceneLights.Kind.AREA_RECT ? (1.0 + s.paramA() * s.paramB() * 0.25) : 1.0;
        double d2 = s.origin().distanceToSqr(center) + 4.0;
        return s.strength() * areaBoost / d2;
    }

    // ==================== LIGHT DATA TEXTURE (6 x 64 RGBA32F) ====================

    private static void ensureLightDataTex() {
        if (lightDataTex != 0) return;
        int prev2d = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        lightDataTex = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, lightDataTex);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA32F, LIGHT_TEX_WIDTH, MAX_BATCH_LIGHTS, 0,
                GL11.GL_RGBA, GL11.GL_FLOAT, (FloatBuffer) null);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev2d);
    }

    private static void uploadSpotBatch(List<Entry> spots, BlockPos origin) {
        int count = Math.min(spots.size(), MAX_SECTION_SPOTS);
        LIGHT_BUF.clear();
        double ox = origin.getX();
        double oy = origin.getY();
        double oz = origin.getZ();
        for (int i = 0; i < count; i++) {
            Entry e = spots.get(i);
            SceneLights.Spec s = e.spec;
            SceneSpotShadowAtlas.Slot slot = SceneSpotShadowAtlas.getReady(e.id);
            // Texel 0: local origin + shadow tile U (-1 if unavailable)
            LIGHT_BUF.put((float) (s.origin().x - ox))
                    .put((float) (s.origin().y - oy))
                    .put((float) (s.origin().z - oz))
                    .put(slot != null ? slot.u0 : -1.0f);
            // Texel 1: direction + range
            LIGHT_BUF.put((float) s.direction().x)
                    .put((float) s.direction().y)
                    .put((float) s.direction().z)
                    .put(s.range());
            // Texel 2: shadow right + tanHalf
            LIGHT_BUF.put(slot != null ? slot.right.x : 1.0f)
                    .put(slot != null ? slot.right.y : 0.0f)
                    .put(slot != null ? slot.right.z : 0.0f)
                    .put(s.paramA());
            // Texel 3: shadow up + softness
            LIGHT_BUF.put(slot != null ? slot.up.x : 0.0f)
                    .put(slot != null ? slot.up.y : 0.0f)
                    .put(slot != null ? slot.up.z : 1.0f)
                    .put(s.paramB());
            // Texel 4: rgb * strength + frustumTan
            float r = ((s.color() >> 16) & 255) / 255f * s.strength();
            float g = ((s.color() >> 8) & 255) / 255f * s.strength();
            float b = (s.color() & 255) / 255f * s.strength();
            LIGHT_BUF.put(r).put(g).put(b).put(slot != null ? slot.frustumTan : 1.0f);
            // Texel 5: shadow tile V + scale
            LIGHT_BUF.put(slot != null ? slot.v0 : 0.0f)
                    .put(slot != null ? slot.scale : 0.0f)
                    .put(0.0f).put(0.0f);
        }
        LIGHT_BUF.flip();

        int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + LIGHT_UNIT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, lightDataTex);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
        GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, LIGHT_TEX_WIDTH, count, GL11.GL_RGBA, GL11.GL_FLOAT, LIGHT_BUF);
        RenderSystem.activeTexture(prevActive);
    }

    private static void uploadLightBatch(List<Entry> list, int offset, int count, BlockPos origin) {
        LIGHT_BUF.clear();
        double ox = origin.getX();
        double oy = origin.getY();
        double oz = origin.getZ();
        for (int i = 0; i < count; i++) {
            SceneLights.Spec s = list.get(offset + i).spec;
            // Texel 0: local origin + kind
            LIGHT_BUF.put((float) (s.origin().x - ox))
                    .put((float) (s.origin().y - oy))
                    .put((float) (s.origin().z - oz))
                    .put((float) s.kind().ordinal());
            // Texel 1: direction + range
            LIGHT_BUF.put((float) s.direction().x)
                    .put((float) s.direction().y)
                    .put((float) s.direction().z)
                    .put(s.range());
            // Texel 2: right + paramA
            LIGHT_BUF.put((float) s.right().x)
                    .put((float) s.right().y)
                    .put((float) s.right().z)
                    .put(s.paramA());
            // Texel 3: up + paramB
            LIGHT_BUF.put((float) s.up().x)
                    .put((float) s.up().y)
                    .put((float) s.up().z)
                    .put(s.paramB());
            // Texel 4: rgb * strength + flags (1 = bounceGi)
            float r = ((s.color() >> 16) & 255) / 255f * s.strength();
            float g = ((s.color() >> 8) & 255) / 255f * s.strength();
            float b = (s.color() & 255) / 255f * s.strength();
            LIGHT_BUF.put(r).put(g).put(b).put(s.bounceGi() ? 1.0f : 0.0f);
        }
        LIGHT_BUF.flip();

        int prevActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + LIGHT_UNIT);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, lightDataTex);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
        GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 5, count, GL11.GL_RGBA, GL11.GL_FLOAT, LIGHT_BUF);
        RenderSystem.activeTexture(prevActive);
    }

    // ==================== ASYNC SECTION MESHING ====================

    private static BuiltSection buildSectionMesh(Level level, SectionPos sp) {
        if (!(level.getChunkSource().getChunk(sp.x(), sp.z(), ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
            return new BuiltSection(level, null, null, 0, null, null, 0, null, null, 0);
        }
        int sectionIdx = level.getSectionIndexFromSectionY(sp.y());
        if (sectionIdx < 0 || sectionIdx >= chunk.getSections().length) {
            return new BuiltSection(level, null, null, 0, null, null, 0, null, null, 0);
        }
        LevelChunkSection section = chunk.getSections()[sectionIdx];
        if (section == null || section.hasOnlyAir()) {
            return new BuiltSection(level, null, null, 0, null, null, 0, null, null, 0);
        }

        ByteBufferBuilder surfaceBytes = new ByteBufferBuilder(1024 * SurfaceLight.FORMAT.getVertexSize());
        ByteBufferBuilder glossyBytes = new ByteBufferBuilder(256 * SurfaceLight.FORMAT.getVertexSize());
        ByteBufferBuilder waterBytes = new ByteBufferBuilder(128 * SurfaceLight.FORMAT.getVertexSize());
        BufferBuilder surfaceOut = new BufferBuilder(surfaceBytes, VertexFormat.Mode.QUADS, SurfaceLight.FORMAT);
        BufferBuilder glossyOut = new BufferBuilder(glossyBytes, VertexFormat.Mode.QUADS, SurfaceLight.FORMAT);
        BufferBuilder waterOut = new BufferBuilder(waterBytes, VertexFormat.Mode.QUADS, SurfaceLight.FORMAT);
        int[] counts = new int[3]; // 0 = surface, 1 = glossy, 2 = water

        try {
            RandomSource random = RandomSource.create(42);
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            BlockPos.MutableBlockPos above = new BlockPos.MutableBlockPos();
            int baseX = sp.minBlockX(), baseY = sp.minBlockY(), baseZ = sp.minBlockZ();
            Vec3[] corners = new Vec3[4];
            float[] uv = new float[8];
            var blockColors = Minecraft.getInstance().getBlockColors();

            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        if (state.isAir()) continue;
                        pos.set(baseX + x, baseY + y, baseZ + z);
                        FluidState fluid = state.getFluidState();
                        if (fluid.is(FluidTags.WATER)) {
                            above.set(baseX + x, baseY + y + 1, baseZ + z);
                            if (!level.getFluidState(above).is(FluidTags.WATER)) {
                                float top = fluid.getHeight(level, pos);
                                waterOut.addVertex(x, y + top, z).setUv(0, 0).setColor(0.04f, 0.02f, 0f, 1f).setNormal(0, 1, 0);
                                waterOut.addVertex(x, y + top, z + 1).setUv(0, 1).setColor(0.04f, 0.02f, 0f, 1f).setNormal(0, 1, 0);
                                waterOut.addVertex(x + 1, y + top, z + 1).setUv(1, 1).setColor(0.04f, 0.02f, 0f, 1f).setNormal(0, 1, 0);
                                waterOut.addVertex(x + 1, y + top, z).setUv(1, 0).setColor(0.04f, 0.02f, 0f, 1f).setNormal(0, 1, 0);
                                counts[2]++;
                            }
                            continue;
                        }
                        float[] mat = material(state);
                        boolean glossy = mat[0] < 0.75f;
                        Vec3 localOff = new Vec3(x, y, z).add(state.getOffset(level, pos));
                        SurfaceLight.forEachQuad(level, pos, state, random, quad -> {
                            SurfaceLight.read(quad, localOff, corners, uv);
                            Direction dir = quad.getDirection();
                            float nx = dir.getStepX(), ny = dir.getStepY(), nz = dir.getStepZ();
                            int tint = quad.isTinted() ? blockColors.getColor(state, level, pos, quad.getTintIndex()) : 0xFFFFFF;
                            int tr = (tint >> 16) & 255, tg = (tint >> 8) & 255, tb = tint & 255;
                            for (int k = 0; k < 4; k++) {
                                Vec3 p = corners[k];
                                surfaceOut.addVertex((float) p.x, (float) p.y, (float) p.z)
                                        .setUv(uv[2 * k], uv[2 * k + 1])
                                        .setColor(tr, tg, tb, 255)
                                        .setNormal(nx, ny, nz);
                            }
                            counts[0]++;
                            if (glossy) {
                                for (int k = 0; k < 4; k++) {
                                    Vec3 p = corners[k];
                                    glossyOut.addVertex((float) p.x, (float) p.y, (float) p.z)
                                            .setUv(uv[2 * k], uv[2 * k + 1])
                                            .setColor(mat[0], mat[1], 1.0f, 1.0f)
                                            .setNormal(nx, ny, nz);
                                }
                                counts[1]++;
                            }
                        });
                    }
                }
            }
            MeshData surfaceMesh = counts[0] > 0 ? surfaceOut.build() : null;
            MeshData glossyMesh = counts[1] > 0 ? glossyOut.build() : null;
            MeshData waterMesh = counts[2] > 0 ? waterOut.build() : null;
            if (surfaceMesh == null) { surfaceBytes.close(); surfaceBytes = null; }
            if (glossyMesh == null) { glossyBytes.close(); glossyBytes = null; }
            if (waterMesh == null) { waterBytes.close(); waterBytes = null; }
            return new BuiltSection(level, surfaceBytes, surfaceMesh, counts[0],
                    glossyBytes, glossyMesh, counts[1], waterBytes, waterMesh, counts[2]);
        } catch (Throwable err) {
            surfaceBytes.close();
            glossyBytes.close();
            waterBytes.close();
            throw err;
        }
    }

    private static float[] material(BlockState state) {
        return MATERIALS.computeIfAbsent(state.getBlock(), block -> {
            String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
            if (state.is(Tags.Blocks.GLASS_BLOCKS) || state.is(Tags.Blocks.GLASS_PANES)) {
                return new float[] {0.02f, 0.04f};
            }
            if (block == Blocks.ICE || block == Blocks.BLUE_ICE) {
                return new float[] {0.06f, 0.02f};
            }
            if (state.is(BlockTags.ICE)) {
                return new float[] {0.15f, 0.02f};
            }
            boolean aged = name.contains("exposed") || name.contains("weathered") || name.contains("oxidized");
            if (state.is(Tags.Blocks.STORAGE_BLOCKS_IRON) || state.is(Tags.Blocks.STORAGE_BLOCKS_GOLD)
                    || state.is(Tags.Blocks.STORAGE_BLOCKS_NETHERITE)
                    || (name.contains("copper") && !aged && !name.contains("ore"))) {
                return new float[] {0.3f, 1.0f};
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

    // ==================== CLEANUP ====================

    public static void forgetAll() {
        for (Entry e : LIGHTS.values()) {
            e.removed = true;
        }
        LIGHTS.clear();
        SECTION_LIGHTS.clear();
        for (LitSection sec : SECTIONS.values()) {
            sec.close();
        }
        SECTIONS.clear();
        WATER_PASS.clear();
        inFlightMeshBuilds = 0;
        lastVoxelRevision = -1L;
        if (lightDataTex != 0) {
            GL11.glDeleteTextures(lightDataTex);
            lightDataTex = 0;
        }
        SceneLightmapAtlas.close();
        SceneSpotShadowAtlas.close();
    }
}
