package org.haruyq.mediasystems.blocks.audio;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import org.haruyq.mediasystems.platform.MsItemData;

import java.util.List;
import java.util.Optional;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.client.TextPromptScreen;
import org.haruyq.mediasystems.stream.DiscKind;
import org.haruyq.mediasystems.stream.MediaItem;
import org.haruyq.mediasystems.stream.MediaKind;
import org.haruyq.mediasystems.stream.StreamPackets;
import org.haruyq.mediasystems.stream.Streams;
import org.haruyq.mediasystems.stream.TitleCache;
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

//? if >=1.21 {
public class CustomDiscItem extends Item implements MediaItem {
    public CustomDiscItem(Properties properties) {
        super(properties);
    }
//?} else {
/*public class CustomDiscItem extends net.minecraft.world.item.RecordItem implements MediaItem {
    public CustomDiscItem(Properties properties) {
        super(1, AudioFeature.CUSTOM_DISC_SOUND.get(), properties, 60 * 60 * 24);
    }*/
//?}

    @Override
    public DiscKind kind() {
        return DiscKind.CUSTOM_DISC;
    }

    @Override
    public List<String> links(ItemStack stack) {
        String url = MsItemData.get(stack, AudioFeature.URL);
        return url == null ? List.of() : List.of(url);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResultHolder.pass(stack);
        }
        if (level.isClientSide) {
            TextPromptScreen.open("media_systems.screen.url", MsItemData.getOrDefault(stack, AudioFeature.URL, ""),
                    UrlPolicy.MAX_LENGTH, value -> MsNetwork.sendToServer(new SetDiscUrl(value)));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    //? if >=1.21 {
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
    //?} else {
    /*public void appendHoverText(ItemStack stack, @org.jetbrains.annotations.Nullable Level level, List<Component> tooltip, TooltipFlag flag) {*/
    //?}
        String url = MsItemData.get(stack, AudioFeature.URL);
        String title = MsItemData.get(stack, AudioFeature.TITLE);
        if (title != null && !title.isBlank()) {
            tooltip.add(Component.literal(title).withStyle(ChatFormatting.WHITE));
        } else if (url != null) {
            Component cached = Streams.title(url);
            if (cached != null) {
                tooltip.add(cached.copy().withStyle(ChatFormatting.WHITE));
            }
        }
        tooltip.add(url == null
                ? Component.translatable("media_systems.url.unset").withStyle(ChatFormatting.DARK_GRAY)
                : Component.literal(url).withStyle(ChatFormatting.GRAY));
    }

    /** Client → server: write {@code url} onto the custom disc in the main hand. */
    public record SetDiscUrl(String url) implements MsPacket {
        public static final PacketType<SetDiscUrl> TYPE = PacketType.of(MediaSystems.id("set_disc_url"), SetDiscUrl.class);
        public static final PacketCodec<ByteBuf, SetDiscUrl> CODEC =
                StreamPackets.URL.map(SetDiscUrl::new, SetDiscUrl::url);

        @Override
        public PacketType<SetDiscUrl> packetType() {
            return TYPE;
        }
    }

    /**
     * Writes {@code url} onto the custom disc in the player's main hand, populating its title from the server's SQLite
     * {@link TitleCache} when available or prompting the writing client to resolve and cache it locally.
     */
    static void writeDisc(ServerPlayer player, String url) {
        ItemStack held = player.getMainHandItem();
        if (!held.is(AudioFeature.CUSTOM_DISC.get())) {
            return;
        }
        MediaKind kind = MediaKind.of(url);
        if (kind == null || !UrlPolicy.isAllowed(url) || !MediaKind.writableBy(url, player.getUUID())) {
            player.displayClientMessage(Component.translatable("media_systems.url.rejected").withStyle(ChatFormatting.RED), true);
            return;
        }
        MsItemData.set(held, AudioFeature.URL, url);
        if (kind.title != null) {
            MsItemData.set(held, AudioFeature.TITLE, kind.title);
            player.displayClientMessage(Component.translatable("media_systems.url.saved", kind.title)
                    .withStyle(ChatFormatting.GREEN), true);
            return;
        }
        Optional<TitleCache.Entry> cached = TitleCache.get(url);
        if (cached.isPresent()) {
            String title = cached.get().title();
            MsItemData.set(held, AudioFeature.TITLE, title);
            player.displayClientMessage(Component.translatable("media_systems.url.saved", title)
                    .withStyle(ChatFormatting.GREEN), true);
            return;
        }
        MsItemData.remove(held, AudioFeature.TITLE);
        player.displayClientMessage(Component.translatable("media_systems.url.saved", url)
                .withStyle(ChatFormatting.GREEN), true);
        if (kind == MediaKind.WEB) {
            // Ask the writing client to resolve metadata locally and populate the server SQLite cache.
            MsNetwork.sendToPlayer(player, new TitleCache.Response(url, "", false, true));
        }
    }

    /** Backfills {@link AudioFeature#TITLE} if {@code player} is still holding the disc they just resolved a title for. */
    static void onTitleCached(ServerPlayer player, String url, String title) {
        ItemStack held = player.getMainHandItem();
        if (!held.is(AudioFeature.CUSTOM_DISC.get()) || MsItemData.get(held, AudioFeature.TITLE) != null) {
            return;
        }
        String current = MsItemData.get(held, AudioFeature.URL);
        if (current != null && TitleCache.key(current).equals(TitleCache.key(url))) {
            MsItemData.set(held, AudioFeature.TITLE, title);
        }
    }

    public static void registerPayloads(MsNetwork.Registrar registrar) {
        registrar.playToServer(SetDiscUrl.TYPE, SetDiscUrl.CODEC,
                (payload, context) -> writeDisc((ServerPlayer) context.player(), payload.url().trim()));
    }
}
