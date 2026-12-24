package org.haruyq.createmediasystems.amp;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.haruyq.createmediasystems.CreateMediaSystems;

/**
 * Immutable persisted & network-synced state of one guitar amplifier or cabinet
 * (front-panel knob/switch/channel values).
 */
public record AmpState(ResourceLocation ampId, int[] values) {

    public static final Codec<AmpState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("id").forGetter(AmpState::ampId),
            Codec.INT.listOf().optionalFieldOf("values", List.of()).forGetter(s -> IntStream.of(s.values).boxed().toList())
    ).apply(instance, (id, vals) -> new AmpState(id, vals.stream().mapToInt(Integer::intValue).toArray())));

    public static final StreamCodec<ByteBuf, AmpState> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, AmpState::ampId,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(32)), s -> IntStream.of(s.values).boxed().toList(),
            (id, vals) -> new AmpState(id, vals.stream().mapToInt(Integer::intValue).toArray()));

    public AmpState {
        ampId = CreateMediaSystems.normalizeId(ampId);
        values = values == null ? new int[0] : values.clone();
    }

    public int value(int index) {
        if (index < 0 || index >= values.length) return 0;
        return values[index];
    }

    public AmpState withValue(int index, int next) {
        AmpSpec spec = AmpRegistry.get(ampId);
        int size = spec != null ? Math.max(spec.controls.size(), values.length) : Math.max(index + 1, values.length);
        int[] copy = Arrays.copyOf(values, size);
        int clamped = (spec != null && index >= 0 && index < spec.controls.size())
                ? spec.controls.get(index).clamp(next) : next;
        if (index >= 0 && index < copy.length) {
            copy[index] = clamped;
        }
        return new AmpState(ampId, copy);
    }

    public AmpState normalized(AmpSpec spec) {
        int n = spec.controls.size();
        int[] copy = new int[n];
        for (int i = 0; i < n; i++) {
            var ctrl = spec.controls.get(i);
            copy[i] = i < values.length ? ctrl.clamp(values[i]) : ctrl.defaultValue();
        }
        return new AmpState(spec.id, copy);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", ampId.toString());
        tag.putIntArray("Values", values);
        return tag;
    }

    public static AmpState load(CompoundTag tag, ResourceLocation fallbackId) {
        ResourceLocation id = tag.contains("Id") ? ResourceLocation.tryParse(tag.getString("Id")) : fallbackId;
        if (id == null) id = fallbackId;
        AmpSpec spec = AmpRegistry.get(id);
        int[] raw = tag.getIntArray("Values");
        AmpState base = new AmpState(id, raw);
        return spec != null ? base.normalized(spec) : base;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof AmpState o)) return false;
        return ampId.equals(o.ampId) && Arrays.equals(values, o.values);
    }

    @Override
    public int hashCode() {
        return 31 * ampId.hashCode() + Arrays.hashCode(values);
    }
}
