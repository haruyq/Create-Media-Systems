package org.haruyq.createmediasystems.lighting.scene;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import org.haruyq.createmediasystems.blocks.display.DisplayBlock;
import org.haruyq.createmediasystems.client.Workers;
import org.haruyq.createmediasystems.client.WorldEvents;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.common.Tags;

/**
 * One camera-centered 128^3 3D voxel + 4x4x4 sub-block shape + MapColor grid shared across ALL SceneLights
 * (alongside a 32^3 4x4x4 coarse empty-brick HDDA texture). Eliminates per-light 3D voxel duplication.
 */
final class SceneVoxels {
    static final int SIZE = 128;
    static final int COARSE_SHIFT = 2;
    static final int COARSE_SIZE = SIZE >> COARSE_SHIFT;
    private static final int RECENTER = 24;
    private static final int MENDS_PER_FRAME = 8;

    static final int VOXEL_UNIT = 3;
    static final int SHAPE_UNIT = 4;
    static final int COARSE_UNIT = 5;

    private static final Map<BlockState, Long> BLOCK_SHAPES = new ConcurrentHashMap<>();
    private static final long[] PALETTE = new long[255];
    private static int paletteCount = 1;
    private static boolean paletteDirty = true;

    private static int voxelsTex;
    private static int coarseTex;
    private static int shapesTex;
    private static BlockPos origin;
    private static long revision;
    private static long worldRevision;
    private static CompletableFuture<Built> building;
    private static final LongOpenHashSet changed = new LongOpenHashSet();
    private static final ByteBuffer SECTION = MemoryUtil.memAlloc(16 * 16 * 16 * 2);
    private static final ByteBuffer COARSE_SECTION = MemoryUtil.memAlloc(4 * 4 * 4);

    private record Built(Level level, BlockPos origin, ByteBuffer cells, ByteBuffer coarse) {}

    private SceneVoxels() {}

    static void register() {
        WorldEvents.onSectionChanged((x, y, z) -> changed.add(SectionPos.asLong(x, y, z)));
        WorldEvents.onChunkLoaded((x, z) -> {
            if (origin == null) return;
            for (int y = origin.getY() >> 4; y < (origin.getY() + SIZE) >> 4; y++) {
                changed.add(SectionPos.asLong(x, y, z));
            }
        });
        WorldEvents.onLevelChanged(SceneVoxels::forget);
    }

    static boolean ready() {
        return origin != null && voxelsTex != 0;
    }

    static BlockPos origin() {
        return origin;
    }

    static long revision() {
        return revision;
    }

    /** Increments only on initial upload, block mends, or level reset (not on camera-only recenters). */
    static long worldRevision() {
        return worldRevision;
    }

    /** Whether world point {@code p} lies within the currently uploaded 128^3 voxel grid. */
    static boolean containsPoint(double x, double y, double z) {
        if (origin == null || voxelsTex == 0) return false;
        return x >= origin.getX() && x < origin.getX() + SIZE
                && y >= origin.getY() && y < origin.getY() + SIZE
                && z >= origin.getZ() && z < origin.getZ() + SIZE;
    }

    /** Whether {@code section} lies inside the currently uploaded 128^3 voxel volume. */
    static boolean covers(SectionPos section) {
        if (origin == null || voxelsTex == 0) return false;
        int x = section.minBlockX() - origin.getX();
        int y = section.minBlockY() - origin.getY();
        int z = section.minBlockZ() - origin.getZ();
        return x >= 0 && y >= 0 && z >= 0 && x + 16 <= SIZE && y + 16 <= SIZE && z + 16 <= SIZE;
    }

    /** True while an async rebuild or pending section mend is still in flight. */
    static boolean busy() {
        return building != null || !changed.isEmpty();
    }

    /** Called once per frame while any SceneLights are active. */
    static void update() {
        Minecraft mc = Minecraft.getInstance();
        Level current = mc.level;
        if (current == null) return;
        if (building != null && building.isDone()) {
            Built built = building.getNow(null);
            building = null;
            if (built != null && built.level == current) {
                upload(built);
            } else if (built != null) {
                MemoryUtil.memFree(built.cells);
                MemoryUtil.memFree(built.coarse);
            }
        }
        BlockPos cam = BlockPos.containing(mc.gameRenderer.getMainCamera().getPosition());
        BlockPos wanted = new BlockPos((cam.getX() >> 4 << 4) - SIZE / 2,
                (cam.getY() >> 4 << 4) - SIZE / 2, (cam.getZ() >> 4 << 4) - SIZE / 2);
        if (building == null && (origin == null
                || Math.abs(cam.getX() - origin.getX() - SIZE / 2) > RECENTER
                || Math.abs(cam.getY() - origin.getY() - SIZE / 2) > RECENTER
                || Math.abs(cam.getZ() - origin.getZ() - SIZE / 2) > RECENTER)) {
            changed.clear();
            building = CompletableFuture.supplyAsync(() -> build(current, wanted), Workers.LIGHT)
                    .exceptionally(err -> {
                        LogUtils.getLogger().warn("SceneLights couldn't map voxels around camera", err);
                        return null;
                    });
        }
        if (origin != null && !changed.isEmpty()) {
            int mended = 0;
            for (var it = changed.iterator(); it.hasNext() && mended < MENDS_PER_FRAME; mended++) {
                mend(current, it.nextLong());
                it.remove();
            }
        }
        if (paletteDirty && shapesTex != 0) {
            uploadPalette();
        }
    }

    static void bind(ShaderInstance shader, BlockPos referenceOrigin) {
        if (paletteDirty && shapesTex != 0) {
            uploadPalette();
        }
        int active = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + VOXEL_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, voxelsTex);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + SHAPE_UNIT);
        RenderSystem.bindTexture(shapesTex);
        RenderSystem.activeTexture(GL13.GL_TEXTURE0 + COARSE_UNIT);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, coarseTex);
        RenderSystem.activeTexture(active);
        shader.safeGetUniform("Voxels").set(VOXEL_UNIT);
        shader.safeGetUniform("Shapes").set(SHAPE_UNIT);
        shader.safeGetUniform("CoarseVoxels").set(COARSE_UNIT);
        shader.safeGetUniform("VoxelMin").set(
                (float) (origin.getX() - referenceOrigin.getX()),
                (float) (origin.getY() - referenceOrigin.getY()),
                (float) (origin.getZ() - referenceOrigin.getZ()));
    }

    static long blockShape(Level level, BlockPos pos, BlockState state) {
        if (state.isAir()) return 0L;
        Long known = BLOCK_SHAPES.get(state);
        if (known != null) return known;
        long[] bits = new long[1];
        if (!(state.getBlock() instanceof DisplayBlock) && state.getRenderShape() != RenderShape.INVISIBLE
                && !state.is(Tags.Blocks.GLASS_BLOCKS) && !state.is(Tags.Blocks.GLASS_PANES)
                && !ItemBlockRenderTypes.getRenderLayers(state).contains(RenderType.translucent())) {
            state.getCollisionShape(level, pos).forAllBoxes((x0, y0, z0, x1, y1, z1) ->
                    bits[0] |= quarterCells(x0, y0, z0, x1, y1, z1));
        }
        BLOCK_SHAPES.put(state, bits[0]);
        return bits[0];
    }

    static long quarterCells(double x0, double y0, double z0, double x1, double y1, double z1) {
        long bits = 0L;
        for (int i = 0; i < 64; i++) {
            double x = ((i & 3) + 0.5) / 4.0, y = ((i >> 2 & 3) + 0.5) / 4.0, z = ((i >> 4) + 0.5) / 4.0;
            if (x >= x0 && x < x1 && y >= y0 && y < y1 && z >= z0 && z < z1) {
                bits |= 1L << i;
            }
        }
        return bits;
    }

    private static synchronized int paletteKind(long shape) {
        if (shape == 0L) return 0;
        if (shape == -1L) return 255;
        for (int i = 1; i < paletteCount; i++) {
            if (PALETTE[i] == shape) return i;
        }
        if (paletteCount < PALETTE.length) {
            int idx = paletteCount++;
            PALETTE[idx] = shape;
            paletteDirty = true;
            return idx;
        }
        return 255;
    }

    private static Built build(Level level, BlockPos orig) {
        ByteBuffer cells = MemoryUtil.memCalloc(SIZE * SIZE * SIZE * 2);
        ByteBuffer coarse = MemoryUtil.memCalloc(COARSE_SIZE * COARSE_SIZE * COARSE_SIZE);
        for (int sx = 0; sx < SIZE / 16; sx++) {
            for (int sz = 0; sz < SIZE / 16; sz++) {
                for (int sy = 0; sy < SIZE / 16; sy++) {
                    readSection(level, SectionPos.of(orig.offset(sx * 16, sy * 16, sz * 16)),
                            cells, orig, SIZE, coarse, COARSE_SIZE);
                }
            }
        }
        return new Built(level, orig, cells, coarse);
    }

    private static void readSection(Level level, SectionPos at, ByteBuffer out, BlockPos corner, int size,
                                    ByteBuffer coarse, int coarseSize) {
        if (!(level.getChunkSource().getChunk(at.x(), at.z(), ChunkStatus.FULL, false) instanceof LevelChunk chunk)) {
            return;
        }
        int index = level.getSectionIndexFromSectionY(at.y());
        if (index < 0 || index >= chunk.getSections().length) return;
        LevelChunkSection section = chunk.getSections()[index];
        if (section == null || section.hasOnlyAir()) return;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state = section.getBlockState(x, y, z);
                    if (state.isAir()) continue;
                    pos.set(at.minBlockX() + x, at.minBlockY() + y, at.minBlockZ() + z);
                    long shape = blockShape(level, pos, state);
                    if (shape == 0L) continue;
                    int kind = paletteKind(shape);
                    int col = state.getMapColor(level, pos).id;
                    int gx = pos.getX() - corner.getX();
                    int gy = pos.getY() - corner.getY();
                    int gz = pos.getZ() - corner.getZ();
                    int idx = 2 * (gx + size * (gy + size * gz));
                    out.put(idx, (byte) kind).put(idx + 1, (byte) col);
                    int cx = gx >> COARSE_SHIFT, cy = gy >> COARSE_SHIFT, cz = gz >> COARSE_SHIFT;
                    coarse.put(cx + coarseSize * (cy + coarseSize * cz), (byte) 1);
                }
            }
        }
    }

    private static void upload(Built built) {
        RenderSystem.assertOnRenderThread();
        int prev3d = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
        unpackPlainly();
        if (voxelsTex == 0) {
            voxelsTex = GL11.glGenTextures();
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, voxelsTex);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL12.glTexImage3D(GL12.GL_TEXTURE_3D, 0, GL30.GL_RG8UI, SIZE, SIZE, SIZE, 0,
                    GL30.GL_RG_INTEGER, GL11.GL_UNSIGNED_BYTE, built.cells);

            coarseTex = GL11.glGenTextures();
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, coarseTex);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL12.GL_TEXTURE_3D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL12.glTexImage3D(GL12.GL_TEXTURE_3D, 0, GL30.GL_R8UI, COARSE_SIZE, COARSE_SIZE, COARSE_SIZE, 0,
                    GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_BYTE, built.coarse);

            shapesTex = TextureUtil.generateTextureId();
            uploadPalette();
        } else {
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, voxelsTex);
            GL12.glTexSubImage3D(GL12.GL_TEXTURE_3D, 0, 0, 0, 0, SIZE, SIZE, SIZE,
                    GL30.GL_RG_INTEGER, GL11.GL_UNSIGNED_BYTE, built.cells);
            GL11.glBindTexture(GL12.GL_TEXTURE_3D, coarseTex);
            GL12.glTexSubImage3D(GL12.GL_TEXTURE_3D, 0, 0, 0, 0, COARSE_SIZE, COARSE_SIZE, COARSE_SIZE,
                    GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_BYTE, built.coarse);
            if (paletteDirty) uploadPalette();
        }
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, prev3d);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
        MemoryUtil.memFree(built.cells);
        MemoryUtil.memFree(built.coarse);
        boolean first = (origin == null);
        origin = built.origin;
        revision++;
        if (first) {
            worldRevision++;
        }
    }

    private static void uploadPalette() {
        long[] copy;
        synchronized (SceneVoxels.class) {
            copy = PALETTE.clone();
            paletteDirty = false;
        }
        int prev2d = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, shapesTex);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        unpackPlainly();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer bits = stack.calloc(2 * 256 * Long.BYTES);
            bits.asLongBuffer().put(copy);
            for (int id = 0; id < 64; id++) {
                bits.putLong((256 + id) * Long.BYTES, MapColor.byId(id).col);
            }
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RG32UI, 256, 2, 0,
                    GL30.GL_RG_INTEGER, GL11.GL_UNSIGNED_INT, bits);
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, prev2d);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
    }

    private static void mend(Level level, long key) {
        SectionPos at = SectionPos.of(key);
        int gx = at.minBlockX() - origin.getX();
        int gy = at.minBlockY() - origin.getY();
        int gz = at.minBlockZ() - origin.getZ();
        if (gx < 0 || gy < 0 || gz < 0 || gx >= SIZE || gy >= SIZE || gz >= SIZE) return;
        MemoryUtil.memSet(SECTION, 0);
        MemoryUtil.memSet(COARSE_SECTION, 0);
        readSection(level, at, SECTION, at.origin(), 16, COARSE_SECTION, 4);
        int prev3d = GL11.glGetInteger(GL12.GL_TEXTURE_BINDING_3D);
        unpackPlainly();
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, voxelsTex);
        GL12.glTexSubImage3D(GL12.GL_TEXTURE_3D, 0, gx, gy, gz, 16, 16, 16,
                GL30.GL_RG_INTEGER, GL11.GL_UNSIGNED_BYTE, SECTION);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, coarseTex);
        GL12.glTexSubImage3D(GL12.GL_TEXTURE_3D, 0, gx >> COARSE_SHIFT, gy >> COARSE_SHIFT, gz >> COARSE_SHIFT,
                4, 4, 4, GL30.GL_RED_INTEGER, GL11.GL_UNSIGNED_BYTE, COARSE_SECTION);
        GL11.glBindTexture(GL12.GL_TEXTURE_3D, prev3d);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
        revision++;
        worldRevision++;
    }

    private static void unpackPlainly() {
        GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glPixelStorei(GL12.GL_UNPACK_IMAGE_HEIGHT, 0);
        GL11.glPixelStorei(GL12.GL_UNPACK_SKIP_IMAGES, 0);
    }

    static void forget() {
        if (building != null) {
            building.thenAccept(built -> {
                if (built != null) {
                    MemoryUtil.memFree(built.cells);
                    MemoryUtil.memFree(built.coarse);
                }
            });
            building = null;
        }
        origin = null;
        revision++;
        worldRevision++;
        changed.clear();
        BLOCK_SHAPES.clear();
        synchronized (SceneVoxels.class) {
            paletteCount = 1;
            paletteDirty = true;
        }
    }
}
