package org.haruyq.createmediasystems.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import org.haruyq.createmediasystems.SableCompat;
import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

/**
 * Per-{@link BlockEntity} GPU VBO mesh cache for complex procedural BlockEntityRenderers (grand piano, MIDI
 * keyboards, lighting console, line mixer, turntable). Records all emitted {@link RenderType} layers once in
 * block-local space whenever the block's visual state hash or packed light changes, collapsing hundreds of
 * interleaved immediate-mode flushes into 1-4 static {@link VertexBuffer} draw calls with bit-identical visuals.
 *
 * <p>Automatically bypasses caching under shader packs (Iris), shadow passes, Ponder scenes, Sable moving
 * sub-levels, or custom offscreen {@link MultiBufferSource} captures.</p>
 */
public final class BlockMeshCache {
    /** Frames an entry may go undrawn before its GPU buffers are released. */
    private static final int FORGET_FRAMES = 600;
    private static final long FNV_OFFSET = 0xcbf29ce484222325L;
    private static final long FNV_PRIME = 0x100000001b3L;

    private static final Map<BlockEntity, Entry> ENTRIES = new HashMap<>();
    private static final Matrix4f SCRATCH_MV = new Matrix4f();
    private static int generation;

    private record Layer(RenderType type, VertexBuffer buffer) implements AutoCloseable {
        @Override
        public void close() {
            buffer.close();
        }
    }

    private static final class Entry implements AutoCloseable {
        final int slot;
        final long stateHash;
        final int generation;
        final Layer[] layers;
        long lastFrame;
        Entry next;

        Entry(int slot, long stateHash, int generation, Layer[] layers, Entry next) {
            this.slot = slot;
            this.stateHash = stateHash;
            this.generation = generation;
            this.layers = layers;
            this.next = next;
        }

        @Override
        public void close() {
            for (Layer layer : layers) {
                layer.close();
            }
        }

        void closeChain() {
            for (Entry cur = this; cur != null; cur = cur.next) {
                cur.close();
            }
        }
    }

    private static final class Recording implements AutoCloseable {
        final ByteBufferBuilder bytes;
        final BufferBuilder builder;

        Recording(RenderType type) {
            this.bytes = new ByteBufferBuilder(Math.max(4096, type.bufferSize()));
            this.builder = new BufferBuilder(bytes, type.mode(), type.format());
        }

        @Override
        public void close() {
            bytes.close();
        }
    }

    private static final class Recorder implements MultiBufferSource, AutoCloseable {
        final Map<RenderType, Recording> map = new LinkedHashMap<>();

        @Override
        public VertexConsumer getBuffer(RenderType type) {
            return map.computeIfAbsent(type, Recording::new).builder;
        }

        @Override
        public void close() {
            for (Recording rec : map.values()) {
                rec.close();
            }
            map.clear();
        }
    }

    private BlockMeshCache() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterShadersEvent event) -> {
            generation++;
            clearAll();
        });
        WorldEvents.onLevelChanged(BlockMeshCache::clearAll);
        WorldEvents.onFrameEnded(BlockMeshCache::evictUnused);
    }

    public static boolean canCache(BlockEntity be, MultiBufferSource buffers) {
        Level level = be.getLevel();
        if (level == null || !WorldEvents.isClientWorld(level)) {
            return false;
        }
        if (IrisCompat.shaderPackInUse() || IrisCompat.shadowPass()) {
            return false;
        }
        if (buffers != Minecraft.getInstance().renderBuffers().bufferSource()) {
            return false;
        }
        return SableCompat.containing(level, be.getBlockPos()) == null;
    }

    /**
     * Renders {@code be} using cached static GPU VBOs when {@code stateHash} matches the last built frame;
     * rebuilds transparently whenever {@code stateHash} changes, or delegates directly when caching is bypassed.
     */
    public static void render(BlockEntity be, PoseStack pose, MultiBufferSource buffers, long stateHash,
                              BiConsumer<PoseStack, MultiBufferSource> drawer) {
        render(be, 0, pose, buffers, stateHash, drawer);
    }

    /**
     * Slot-keyed variant of {@link #render} for block entities with independent sub-parts (e.g. a static deck
     * in slot 0 and a rigid spinning disc in slot 1).
     */
    public static void render(BlockEntity be, int slot, PoseStack pose, MultiBufferSource buffers, long stateHash,
                              BiConsumer<PoseStack, MultiBufferSource> drawer) {
        if (!canCache(be, buffers)) {
            drawer.accept(pose, buffers);
            return;
        }
        Entry head = ENTRIES.get(be);
        Entry prev = null;
        Entry entry = head;
        while (entry != null && entry.slot != slot) {
            prev = entry;
            entry = entry.next;
        }
        if (entry == null || entry.stateHash != stateHash || entry.generation != generation) {
            Entry old = entry;
            Entry next = old != null ? old.next : null;
            entry = build(slot, stateHash, drawer, next);
            if (old != null) {
                old.close();
            }
            if (prev == null) {
                ENTRIES.put(be, entry);
            } else {
                prev.next = entry;
            }
        }
        entry.lastFrame = WorldEvents.frame();
        if (entry.layers.length == 0) {
            return;
        }
        draw(entry, pose.last().pose());
    }

    /** Removes and frees any cached entry for {@code be} (e.g. while an instrument is actively animating). */
    public static void invalidate(BlockEntity be) {
        Entry old = ENTRIES.remove(be);
        if (old != null) {
            old.closeChain();
        }
    }

    private static Entry build(int slot, long stateHash, BiConsumer<PoseStack, MultiBufferSource> drawer, Entry next) {
        PoseStack localPose = new PoseStack();
        List<Layer> layers = new ArrayList<>();
        try (Recorder recorder = new Recorder()) {
            drawer.accept(localPose, recorder);
            for (var e : recorder.map.entrySet()) {
                MeshData mesh = e.getValue().builder.build();
                if (mesh == null) {
                    continue;
                }
                VertexBuffer vb = new VertexBuffer(VertexBuffer.Usage.STATIC);
                try {
                    vb.bind();
                    vb.upload(mesh);
                    layers.add(new Layer(e.getKey(), vb));
                } catch (Throwable err) {
                    vb.close();
                    throw err;
                } finally {
                    VertexBuffer.unbind();
                }
            }
        } catch (Throwable err) {
            for (Layer layer : layers) {
                layer.close();
            }
            throw err;
        }
        return new Entry(slot, stateHash, generation, layers.toArray(new Layer[0]), next);
    }

    private static void draw(Entry entry, Matrix4f blockPose) {
        float tx = blockPose.m30(), ty = blockPose.m31(), tz = blockPose.m32();
        float dist = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
        float origFogStart = RenderSystem.getShaderFogStart();
        float origFogEnd = RenderSystem.getShaderFogEnd();
        RenderSystem.setShaderFogStart(origFogStart - dist);
        RenderSystem.setShaderFogEnd(origFogEnd - dist);
        SCRATCH_MV.set(RenderSystem.getModelViewMatrix()).mul(blockPose);
        Matrix4f proj = RenderSystem.getProjectionMatrix();
        try {
            for (Layer layer : entry.layers) {
                layer.type.setupRenderState();
                ShaderInstance shader = RenderSystem.getShader();
                if (shader != null) {
                    layer.buffer.bind();
                    layer.buffer.drawWithShader(SCRATCH_MV, proj, shader);
                    VertexBuffer.unbind();
                }
                layer.type.clearRenderState();
            }
        } finally {
            RenderSystem.setShaderFogStart(origFogStart);
            RenderSystem.setShaderFogEnd(origFogEnd);
        }
    }

    private static void evictUnused() {
        long frame = WorldEvents.frame();
        for (Iterator<Map.Entry<BlockEntity, Entry>> it = ENTRIES.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (e.getKey().isRemoved()) {
                e.getValue().closeChain();
                it.remove();
                continue;
            }
            Entry head = e.getValue();
            Entry prev = null;
            Entry cur = head;
            while (cur != null) {
                Entry next = cur.next;
                if (frame - cur.lastFrame > FORGET_FRAMES) {
                    cur.close();
                    if (prev == null) {
                        head = next;
                    } else {
                        prev.next = next;
                    }
                } else {
                    prev = cur;
                }
                cur = next;
            }
            if (head == null) {
                it.remove();
            } else if (head != e.getValue()) {
                e.setValue(head);
            }
        }
    }

    public static void clearAll() {
        for (Entry entry : ENTRIES.values()) {
            entry.closeChain();
        }
        ENTRIES.clear();
    }

    // ---- 64-bit FNV-1a hash helpers for zero-allocation state keys ----

    public static long hashInit() {
        return FNV_OFFSET;
    }

    public static long hashInt(long h, int v) {
        h ^= (v & 0xFFL); h *= FNV_PRIME;
        h ^= ((v >>> 8) & 0xFFL); h *= FNV_PRIME;
        h ^= ((v >>> 16) & 0xFFL); h *= FNV_PRIME;
        h ^= ((v >>> 24) & 0xFFL); h *= FNV_PRIME;
        return h;
    }

    public static long hashLong(long h, long v) {
        h = hashInt(h, (int) v);
        return hashInt(h, (int) (v >>> 32));
    }

    public static long hashFloat(long h, float v) {
        return hashInt(h, Float.floatToIntBits(v == 0.0f ? 0.0f : v));
    }

    public static long hashBool(long h, boolean v) {
        return hashInt(h, v ? 1 : 0);
    }
}
