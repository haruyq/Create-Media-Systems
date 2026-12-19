package org.haruyq.createmediasystems.blocks.audio;

import java.util.List;
import java.util.Optional;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.client.TextPromptScreen;
import org.haruyq.createmediasystems.stream.DiscKind;
import org.haruyq.createmediasystems.stream.MediaItem;
import org.haruyq.createmediasystems.stream.MediaKind;
import org.haruyq.createmediasystems.stream.StreamPackets;
import org.haruyq.createmediasystems.stream.Streams;
import org.haruyq.createmediasystems.stream.TitleCache;
import org.haruyq.createmediasystems.stream.UrlPolicy;

import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public class CustomDiscItem extends Item implements MediaItem {
    public CustomDiscItem(Properties properties) {
        super(properties);
    }

    @Override
    public DiscKind kind() {
        return DiscKind.CUSTOM_DISC;
    }

    @Override
    public List<String> links(ItemStack stack) {
        String url = stack.get(AudioFeature.URL.get());
        return url == null ? List.of() : List.of(url);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResultHolder.pass(stack);
        }
        if (level.isClientSide) {
            TextPromptScreen.open("create_media_systems.screen.url", stack.getOrDefault(AudioFeature.URL.get(), ""),
                    UrlPolicy.MAX_LENGTH, value -> PacketDistributor.sendToServer(new SetDiscUrl(value)));
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        String url = stack.get(AudioFeature.URL.get());
        String title = stack.get(AudioFeature.TITLE.get());
        if (title != null && !title.isBlank()) {
            tooltip.add(Component.literal(title).withStyle(ChatFormatting.WHITE));
        } else if (url != null) {
            Component cached = Streams.title(url);
            if (cached != null) {
                tooltip.add(cached.copy().withStyle(ChatFormatting.WHITE));
            }
        }
        tooltip.add(url == null
                ? Component.translatable("create_media_systems.url.unset").withStyle(ChatFormatting.DARK_GRAY)
                : Component.literal(url).withStyle(ChatFormatting.GRAY));
    }

    /** Client → server: write {@code url} onto the custom disc in the main hand. */
    public record SetDiscUrl(String url) implements CustomPacketPayload {
        public static final Type<SetDiscUrl> TYPE = new Type<>(CreateMediaSystems.id("set_disc_url"));
        public static final StreamCodec<ByteBuf, SetDiscUrl> CODEC =
                StreamPackets.URL.map(SetDiscUrl::new, SetDiscUrl::url);

        @Override
        public Type<SetDiscUrl> type() {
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
            player.displayClientMessage(Component.translatable("create_media_systems.url.rejected").withStyle(ChatFormatting.RED), true);
            return;
        }
        held.set(AudioFeature.URL.get(), url);
        if (kind.title != null) {
            held.set(AudioFeature.TITLE.get(), kind.title);
            player.displayClientMessage(Component.translatable("create_media_systems.url.saved", kind.title)
                    .withStyle(ChatFormatting.GREEN), true);
            return;
        }
        Optional<TitleCache.Entry> cached = TitleCache.get(url);
        if (cached.isPresent()) {
            String title = cached.get().title();
            held.set(AudioFeature.TITLE.get(), title);
            player.displayClientMessage(Component.translatable("create_media_systems.url.saved", title)
                    .withStyle(ChatFormatting.GREEN), true);
            return;
        }
        held.remove(AudioFeature.TITLE.get());
        player.displayClientMessage(Component.translatable("create_media_systems.url.saved", url)
                .withStyle(ChatFormatting.GREEN), true);
        if (kind == MediaKind.WEB) {
            // Ask the writing client to resolve metadata locally and populate the server SQLite cache.
            PacketDistributor.sendToPlayer(player, new TitleCache.Response(url, "", false, true));
        }
    }

    /** Backfills {@link AudioFeature#TITLE} if {@code player} is still holding the disc they just resolved a title for. */
    static void onTitleCached(ServerPlayer player, String url, String title) {
        ItemStack held = player.getMainHandItem();
        if (!held.is(AudioFeature.CUSTOM_DISC.get()) || held.get(AudioFeature.TITLE.get()) != null) {
            return;
        }
        String current = held.get(AudioFeature.URL.get());
        if (current != null && TitleCache.key(current).equals(TitleCache.key(url))) {
            held.set(AudioFeature.TITLE.get(), title);
        }
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToServer(SetDiscUrl.TYPE, SetDiscUrl.CODEC,
                (payload, context) -> writeDisc((ServerPlayer) context.player(), payload.url().trim()));
    }
}
