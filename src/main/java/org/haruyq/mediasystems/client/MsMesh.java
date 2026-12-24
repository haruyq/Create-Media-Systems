package org.haruyq.mediasystems.client;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
//? if >=1.21 {
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
//? }
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.renderer.MultiBufferSource;

/**
 * Version-neutral mesh builder over MC 1.21's {@code ByteBufferBuilder}/{@code MeshData}
 * and MC 1.20.1's {@code BufferBuilder}/{@code BufferBuilder.RenderedBuffer}.
 */
public final class MsMesh {
    private MsMesh() {
    }

    public static MultiBufferSource.BufferSource immediate(int capacity) {
        //? if >=1.21 {
        return MultiBufferSource.immediate(new ByteBufferBuilder(capacity));
        //? } else {
        /*return MultiBufferSource.immediate(new BufferBuilder(capacity));
        *///? }
    }

    public static final class Builder implements AutoCloseable {
        //? if >=1.21 {
        private final ByteBufferBuilder bytes;
        private final BufferBuilder buffer;

        private Builder(int capacity, VertexFormat.Mode mode, VertexFormat format) {
            this.bytes = new ByteBufferBuilder(capacity);
            this.buffer = new BufferBuilder(this.bytes, mode, format);
        }

        @Nullable
        public Built build() {
            MeshData data = buffer.build();
            return data == null ? null : new Built(data);
        }

        @Override
        public void close() {
            bytes.close();
        }
        //? } else {
        /*private final BufferBuilder buffer;

        private Builder(int capacity, VertexFormat.Mode mode, VertexFormat format) {
            this.buffer = new BufferBuilder(capacity);
            this.buffer.begin(mode, format);
        }

        @Nullable
        public Built build() {
            BufferBuilder.RenderedBuffer data = buffer.endOrDiscardIfEmpty();
            return data == null ? null : new Built(data);
        }

        @Override
        public void close() {
            if (buffer.building()) {
                buffer.discard();
            }
        }
        *///? }

        public static Builder begin(int capacity, VertexFormat.Mode mode, VertexFormat format) {
            return new Builder(capacity, mode, format);
        }

        public BufferBuilder buffer() {
            return buffer;
        }
    }

    public static final class Built implements AutoCloseable {
        //? if >=1.21 {
        private final MeshData data;

        public Built(MeshData data) {
            this.data = data;
        }

        public int vertexCount() {
            return data.drawState().vertexCount();
        }

        public void uploadTo(VertexBuffer target) {
            target.upload(data);
        }

        public void drawWithShader() {
            BufferUploader.drawWithShader(data);
        }

        @Override
        public void close() {
            data.close();
        }
        //? } else {
        /*private final BufferBuilder.RenderedBuffer data;

        public Built(BufferBuilder.RenderedBuffer data) {
            this.data = data;
        }

        public int vertexCount() {
            return data.drawState().vertexCount();
        }

        public void uploadTo(VertexBuffer target) {
            target.upload(data);
        }

        public void drawWithShader() {
            BufferUploader.drawWithShader(data);
        }

        @Override
        public void close() {
            data.release();
        }
        *///? }
    }

    /** Writes a {@link SurfaceLight#FORMAT} vertex with float color components. */
    public static void surfaceVertex(BufferBuilder out, float x, float y, float z, float u, float v,
                                     float r, float g, float b, float a, float nx, float ny, float nz) {
        //? if >=1.21 {
        out.addVertex(x, y, z).setUv(u, v).setColor(r, g, b, a).setNormal(nx, ny, nz);
        //? } else {
        /*out.vertex(x, y, z).uv(u, v).color(r, g, b, a).normal(nx, ny, nz).endVertex();
        *///? }
    }

    /** Writes a {@link SurfaceLight#FORMAT} vertex with 0..255 color components. */
    public static void surfaceVertex(BufferBuilder out, float x, float y, float z, float u, float v,
                                     int r, int g, int b, int a, float nx, float ny, float nz) {
        //? if >=1.21 {
        out.addVertex(x, y, z).setUv(u, v).setColor(r, g, b, a).setNormal(nx, ny, nz);
        //? } else {
        /*out.vertex(x, y, z).uv(u, v).color(r, g, b, a).normal(nx, ny, nz).endVertex();
        *///? }
    }

    /** Unpacks pre-packed {@link SurfaceLight#FORMAT} bytes (28 bytes/vertex) into {@code out}. */
    public static void putPackedSurfaceVertices(BufferBuilder out, byte[] packed) {
        ByteBuffer buf = ByteBuffer.wrap(packed).order(ByteOrder.nativeOrder());
        int count = packed.length / 28;
        for (int i = 0; i < count; i++) {
            float x = buf.getFloat();
            float y = buf.getFloat();
            float z = buf.getFloat();
            float u = buf.getFloat();
            float v = buf.getFloat();
            int r = buf.get() & 0xFF;
            int g = buf.get() & 0xFF;
            int b = buf.get() & 0xFF;
            int a = buf.get() & 0xFF;
            float nx = buf.get() / 127.0f;
            float ny = buf.get() / 127.0f;
            float nz = buf.get() / 127.0f;
            buf.get(); // padding byte
            surfaceVertex(out, x, y, z, u, v, r, g, b, a, nx, ny, nz);
        }
    }
}
