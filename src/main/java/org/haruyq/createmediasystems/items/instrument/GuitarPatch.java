package org.haruyq.createmediasystems.items.instrument;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/** Legacy component record kept so pre-pedalboard world saves load without errors. */
public record GuitarPatch(List<Link> links) {
    public static final int MAX_PEDALS = 4;
    public static final GuitarPatch EMPTY = new GuitarPatch(List.of());
    public static final Codec<GuitarPatch> CODEC = Link.CODEC.listOf(0, MAX_PEDALS).xmap(GuitarPatch::new, GuitarPatch::links);
    public static final StreamCodec<ByteBuf, GuitarPatch> STREAM_CODEC = Link.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_PEDALS))
            .map(GuitarPatch::new, GuitarPatch::links);

    public record Link(GlobalPos location, AutoEffect effect) {
        private static final Codec<Link> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                GlobalPos.CODEC.fieldOf("location").forGetter(Link::location),
                AutoEffect.CODEC.fieldOf("effect").forGetter(Link::effect)).apply(instance, Link::new));
        private static final StreamCodec<ByteBuf, Link> STREAM_CODEC = StreamCodec.composite(
                GlobalPos.STREAM_CODEC, Link::location, ByteBufCodecs.fromCodec(AutoEffect.CODEC), Link::effect, Link::new);
    }

    public GuitarPatch {
        links = List.copyOf(links);
    }
}
