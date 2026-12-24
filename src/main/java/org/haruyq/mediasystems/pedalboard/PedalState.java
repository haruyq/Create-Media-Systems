package org.haruyq.mediasystems.pedalboard;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.MsMath;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.Arrays;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import org.haruyq.mediasystems.MediaSystems;

/**
 * Immutable parameter & bypass snapshot for any pedal instance (floor block, board slot, or held item).
 */
public final class PedalState {
    public static final Codec<PedalState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("id").forGetter(PedalState::pedalId),
            Codec.BOOL.optionalFieldOf("enabled", true).forGetter(PedalState::enabled),
            Codec.INT.listOf().optionalFieldOf("controls", List.of()).forGetter(PedalState::valuesList)
    ).apply(instance, PedalState::fromList));

    public static final PacketCodec<ByteBuf, PedalState> STREAM_CODEC = PacketCodec.composite(
            PacketCodecs.RESOURCE_LOCATION, PedalState::pedalId,
            PacketCodecs.BOOL, PedalState::enabled,
            PacketCodecs.VAR_INT.apply(PacketCodecs.list(32)), PedalState::valuesList,
            PedalState::fromList);

    private final ResourceLocation pedalId;
    private final boolean enabled;
    private final int[] values;

    public PedalState(ResourceLocation pedalId, boolean enabled, int[] values) {
        this.pedalId = MediaSystems.normalizeId(pedalId);
        this.enabled = enabled;
        PedalSpec spec = PedalRegistry.get(this.pedalId);
        if (spec != null) {
            int n = spec.controls.size();
            this.values = new int[n];
            for (int i = 0; i < n; i++) {
                int raw = i < values.length ? values[i] : spec.controls.get(i).defaultValue();
                this.values[i] = spec.controls.get(i).clamp(raw);
            }
        } else {
            this.values = values.clone();
        }
    }

    private static PedalState fromList(ResourceLocation id, boolean enabled, List<Integer> list) {
        int[] arr = new int[list.size()];
        for (int i = 0; i < list.size(); i++) arr[i] = list.get(i);
        return new PedalState(id, enabled, arr);
    }

    public ResourceLocation pedalId() {
        return pedalId;
    }

    public boolean enabled() {
        return enabled;
    }

    public int count() {
        return values.length;
    }

    public int value(int index) {
        if (index < 0 || index >= values.length) return 50;
        return values[index];
    }

    public List<Integer> valuesList() {
        Integer[] boxed = new Integer[values.length];
        for (int i = 0; i < values.length; i++) boxed[i] = values[i];
        return List.of(boxed);
    }

    public PedalState withEnabled(boolean next) {
        return next == enabled ? this : new PedalState(pedalId, next, values);
    }

    public PedalState toggle() {
        return withEnabled(!enabled);
    }

    public PedalState withValue(int index, int value) {
        if (index < 0 || index >= values.length) return this;
        PedalSpec spec = PedalRegistry.get(pedalId);
        int clamped = spec != null && index < spec.controls.size()
                ? spec.controls.get(index).clamp(value) : MsMath.clamp(value, 0, 100);
        if (values[index] == clamped) return this;
        int[] copy = values.clone();
        copy[index] = clamped;
        return new PedalState(pedalId, enabled, copy);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", pedalId.toString());
        tag.putBoolean("Enabled", enabled);
        tag.putIntArray("Controls", values);
        return tag;
    }

    public static PedalState load(CompoundTag tag, ResourceLocation fallbackId) {
        ResourceLocation id = tag.contains("Id", Tag.TAG_STRING)
                ? ResourceLocation.tryParse(tag.getString("Id")) : fallbackId;
        if (id == null) id = fallbackId;
        PedalSpec spec = PedalRegistry.get(id);
        boolean defaultOn = spec == null || spec.defaultState().enabled();
        boolean enabled = tag.contains("Enabled") ? tag.getBoolean("Enabled") : defaultOn;
        int[] values = tag.contains("Controls", Tag.TAG_INT_ARRAY)
                ? tag.getIntArray("Controls")
                : (spec != null ? spec.defaultValues() : new int[0]);
        return new PedalState(id, enabled, values);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PedalState other)) return false;
        return enabled == other.enabled && pedalId.equals(other.pedalId) && Arrays.equals(values, other.values);
    }

    @Override
    public int hashCode() {
        int h = pedalId.hashCode();
        h = 31 * h + Boolean.hashCode(enabled);
        h = 31 * h + Arrays.hashCode(values);
        return h;
    }
}
