package org.haruyq.mediasystems.disc;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import org.haruyq.mediasystems.platform.MsItemData;

import java.util.List;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.stream.DiscKind;
import org.haruyq.mediasystems.stream.MediaItem;
import org.haruyq.mediasystems.stream.MediaKind;
import org.haruyq.mediasystems.stream.StreamPackets;
import org.haruyq.mediasystems.stream.Streams;
import org.haruyq.mediasystems.stream.UrlPolicy;

import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

public class PlaylistItem extends Item implements MediaItem {
    /** Most links any disc holds (the network's limit). */
    public static final int MAX_ENTRIES = 64;
    private static final int SHOWN_ENTRIES = 5;

    private final DiscKind kind;

    public PlaylistItem(Properties properties, DiscKind kind) {
        super(properties);
        if (kind.entries > MAX_ENTRIES) {
            throw new IllegalArgumentException("A disc holds at most " + MAX_ENTRIES + " links");
        }
        this.kind = kind;
    }

    @Override
    public DiscKind kind() {
        return kind;
    }

    @Override
    public List<String> links(ItemStack stack) {
        return MsItemData.getOrDefault(stack, DiscFeature.PLAYLIST, List.of());
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResultHolder.pass(stack);
        }
        if (level.isClientSide) {
            PlaylistScreen.open(links(stack), kind.entries);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    //? if >=1.21 {
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
    //?} else {
    /*public void appendHoverText(ItemStack stack, @org.jetbrains.annotations.Nullable Level level, List<Component> tooltip, TooltipFlag flag) {*/
    //?}
        List<String> playlist = links(stack);
        if (playlist.isEmpty()) {
            tooltip.add(Component.translatable("media_systems.url.unset").withStyle(ChatFormatting.DARK_GRAY));
            return;
        }
        tooltip.add(Component.translatable(kind.hasPicture() ? "media_systems.disc.entries" : "media_systems.disc.tracks", playlist.size()).withStyle(ChatFormatting.GOLD));
        for (int i = 0; i < Math.min(playlist.size(), SHOWN_ENTRIES); i++) {
            Component title = Streams.title(playlist.get(i));
            tooltip.add(Component.literal((i + 1) + ". ").append(title == null ? Component.literal(playlist.get(i)) : title)
                    .withStyle(ChatFormatting.GRAY));
        }
        if (playlist.size() > SHOWN_ENTRIES) {
            tooltip.add(Component.literal("…").withStyle(ChatFormatting.DARK_GRAY));
        }
    }

    /** Client → server: write {@code urls} onto the disc in the main hand, as its playlist. */
    public record SetPlaylist(List<String> urls) implements MsPacket {
        public static final PacketType<SetPlaylist> TYPE = PacketType.of(MediaSystems.id("set_playlist"), SetPlaylist.class);
        public static final PacketCodec<ByteBuf, SetPlaylist> CODEC = StreamPackets.URL
                .apply(PacketCodecs.list(PlaylistItem.MAX_ENTRIES)).map(SetPlaylist::new, SetPlaylist::urls);

        @Override
        public PacketType<SetPlaylist> packetType() {
            return TYPE;
        }
    }

    /**
     * Writes {@code urls} onto the disc in the player's hand, all of them or (if any isn't allowed) none, and says which
     * entry was refused.
     */
    static void writePlaylist(ServerPlayer player, List<String> urls) {
        ItemStack held = player.getMainHandItem();
        if (!(held.getItem() instanceof PlaylistItem disc)) {
            return;
        }
        List<String> playlist = urls.stream().map(String::trim).filter(url -> !url.isEmpty())
                .limit(disc.kind.entries).toList();
        for (int i = 0; i < playlist.size(); i++) {
            String url = playlist.get(i);
            if (!UrlPolicy.isAllowed(url) || !MediaKind.writableBy(url, player.getUUID()) && !disc.links(held).contains(url)) {
                player.displayClientMessage(Component.translatable(disc.kind.hasPicture() ? "media_systems.disc.rejected"
                        : "media_systems.disc.rejected_track", i + 1)
                        .withStyle(ChatFormatting.RED), true);
                return;
            }
        }
        if (playlist.isEmpty()) {
            MsItemData.remove(held, DiscFeature.PLAYLIST);
        } else {
            MsItemData.set(held, DiscFeature.PLAYLIST, playlist);
        }
        player.displayClientMessage(Component.translatable(disc.kind.hasPicture() ? "media_systems.disc.saved"
                : "media_systems.disc.saved_tracks", playlist.size())
                .withStyle(ChatFormatting.GREEN), true);
    }

    public static void registerPayloads(MsNetwork.Registrar registrar) {
        registrar.playToServer(SetPlaylist.TYPE, SetPlaylist.CODEC,
                (payload, context) -> writePlaylist((ServerPlayer) context.player(), payload.urls()));
    }
}
