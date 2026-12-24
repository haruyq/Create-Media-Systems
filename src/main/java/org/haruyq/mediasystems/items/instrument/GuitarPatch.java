package org.haruyq.mediasystems.items.instrument;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.core.GlobalPos;

/** Legacy component record kept so pre-pedalboard world saves load without errors. */
public record GuitarPatch(List<Link> links) {
    public static final int MAX_PEDALS = 4;
    public static final GuitarPatch EMPTY = new GuitarPatch(List.of());
    public static final Codec<GuitarPatch> CODEC = org.haruyq.mediasystems.platform.MsCompat
            .boundedListCodec(Link.CODEC, 0, MAX_PEDALS).xmap(GuitarPatch::new, GuitarPatch::links);
    public static final PacketCodec<ByteBuf, GuitarPatch> STREAM_CODEC = Link.STREAM_CODEC.apply(PacketCodecs.list(MAX_PEDALS))
            .map(GuitarPatch::new, GuitarPatch::links);

    public record Link(GlobalPos location, AutoEffect effect) {
        private static final Codec<Link> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                GlobalPos.CODEC.fieldOf("location").forGetter(Link::location),
                AutoEffect.CODEC.fieldOf("effect").forGetter(Link::effect)).apply(instance, Link::new));
        private static final PacketCodec<ByteBuf, Link> STREAM_CODEC = PacketCodec.composite(
                PacketCodecs.GLOBAL_POS, Link::location, PacketCodecs.fromCodec(AutoEffect.CODEC), Link::effect, Link::new);
    }

    public GuitarPatch {
        links = List.copyOf(links);
    }
}
