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

/**
 * Immutable persisted & network-synced state of one guitar amplifier or cabinet:
 * front-panel knob/switch values, optional custom user {@code .nam} override, optional custom {@code .wav} IR override,
 * and cabinet IR bypass flag (useful when loading full-rig NAM captures that already include a cab).
 */
public record AmpState(
        ResourceLocation ampId,
        int[] values,
        String customNam,
        String customIr,
        boolean cabBypass) {

    public static final Codec<AmpState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.fieldOf("id").forGetter(AmpState::ampId),
            Codec.INT.listOf().optionalFieldOf("values", List.of()).forGetter(s -> IntStream.of(s.values).boxed().toList()),
            Codec.STRING.optionalFieldOf("custom_nam", "").forGetter(AmpState::customNam),
            Codec.STRING.optionalFieldOf("custom_ir", "").forGetter(AmpState::customIr),
            Codec.BOOL.optionalFieldOf("cab_bypass", false).forGetter(AmpState::cabBypass)
    ).apply(instance, (id, vals, nam, ir, byp) -> new AmpState(id, vals.stream().mapToInt(Integer::intValue).toArray(), nam, ir, byp)));

    public static final StreamCodec<ByteBuf, AmpState> STREAM_CODEC = StreamCodec.composite(
            ResourceLocation.STREAM_CODEC, AmpState::ampId,
            ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list(32)), s -> IntStream.of(s.values).boxed().toList(),
            ByteBufCodecs.STRING_UTF8, AmpState::customNam,
            ByteBufCodecs.STRING_UTF8, AmpState::customIr,
            ByteBufCodecs.BOOL, AmpState::cabBypass,
            (id, vals, nam, ir, byp) -> new AmpState(id, vals.stream().mapToInt(Integer::intValue).toArray(), nam, ir, byp));

    public AmpState {
        values = values == null ? new int[0] : values.clone();
        customNam = customNam == null ? "" : customNam;
        customIr = customIr == null ? "" : customIr;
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
        return new AmpState(ampId, copy, customNam, customIr, cabBypass);
    }

    public AmpState withCustomNam(String nam) {
        return new AmpState(ampId, values, nam == null ? "" : nam, customIr, cabBypass);
    }

    public AmpState withCustomIr(String ir) {
        return new AmpState(ampId, values, customNam, ir == null ? "" : ir, cabBypass);
    }

    public AmpState withCabBypass(boolean bypass) {
        return new AmpState(ampId, values, customNam, customIr, bypass);
    }

    public AmpState normalized(AmpSpec spec) {
        int n = spec.controls.size();
        int[] copy = new int[n];
        for (int i = 0; i < n; i++) {
            var ctrl = spec.controls.get(i);
            copy[i] = i < values.length ? ctrl.clamp(values[i]) : ctrl.defaultValue();
        }
        return new AmpState(spec.id, copy, customNam, customIr, cabBypass);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("Id", ampId.toString());
        tag.putIntArray("Values", values);
        if (!customNam.isEmpty()) tag.putString("CustomNam", customNam);
        if (!customIr.isEmpty()) tag.putString("CustomIr", customIr);
        if (cabBypass) tag.putBoolean("CabBypass", true);
        return tag;
    }

    public static AmpState load(CompoundTag tag, ResourceLocation fallbackId) {
        ResourceLocation id = tag.contains("Id") ? ResourceLocation.tryParse(tag.getString("Id")) : fallbackId;
        if (id == null) id = fallbackId;
        AmpSpec spec = AmpRegistry.get(id);
        int[] raw = tag.getIntArray("Values");
        AmpState base = new AmpState(id, raw, tag.getString("CustomNam"), tag.getString("CustomIr"), tag.getBoolean("CabBypass"));
        return spec != null ? base.normalized(spec) : base;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof AmpState o)) return false;
        return cabBypass == o.cabBypass
                && ampId.equals(o.ampId)
                && Arrays.equals(values, o.values)
                && customNam.equals(o.customNam)
                && customIr.equals(o.customIr);
    }

    @Override
    public int hashCode() {
        int h = ampId.hashCode();
        h = 31 * h + Arrays.hashCode(values);
        h = 31 * h + customNam.hashCode();
        h = 31 * h + customIr.hashCode();
        h = 31 * h + Boolean.hashCode(cabBypass);
        return h;
    }
}
