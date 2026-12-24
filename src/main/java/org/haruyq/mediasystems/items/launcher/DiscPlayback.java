package org.haruyq.mediasystems.items.launcher;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.MsItemData;

import java.util.UUID;

import org.haruyq.mediasystems.stream.MediaItem;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.level.Level;

/** The physical CD's identity and paused position. The server alone writes this component. */
public record DiscPlayback(UUID id, String source, long positionTicks) {
    public static final Codec<DiscPlayback> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            UUIDUtil.CODEC.fieldOf("id").forGetter(DiscPlayback::id),
            Codec.STRING.fieldOf("source").forGetter(DiscPlayback::source),
            Codec.LONG.fieldOf("positionTicks").forGetter(DiscPlayback::positionTicks)
    ).apply(instance, DiscPlayback::new));
    public static final PacketCodec<ByteBuf, DiscPlayback> STREAM_CODEC = PacketCodec.composite(
            PacketCodecs.UUID, DiscPlayback::id,
            PacketCodecs.STRING_UTF8, DiscPlayback::source,
            PacketCodecs.VAR_LONG, DiscPlayback::positionTicks, DiscPlayback::new);

    public DiscPlayback {
        positionTicks = Math.max(0, positionTicks);
    }

    public DiscPlayback at(long ticks) {
        return new DiscPlayback(id, source, ticks);
    }

    /** Changing the media starts that CD's new track at zero, keeping its physical identity. */
    static DiscPlayback prepare(Level level, ItemStack item) {
        String source = source(level, item);
        DiscPlayback previous = MsItemData.get(item, LauncherFeature.DISC_PLAYBACK);
        return previous == null ? new DiscPlayback(UUID.randomUUID(), source, 0)
                : previous.source.equals(source) ? previous : new DiscPlayback(previous.id, source, 0);
    }

    private static String source(Level level, ItemStack item) {
        String url = MediaItem.url(item);
        if (url != null) return "url:" + url;
        return JukeboxSong.fromStack(level.registryAccess(), item)
                .map(song -> "song:" + song.value().soundEvent().value().getLocation())
                .orElseGet(() -> "item:" + BuiltInRegistries.ITEM.getKey(item.getItem()));
    }
}
