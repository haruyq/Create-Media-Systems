package org.haruyq.createmediasystems.blocks.audio;

import java.util.List;
import java.util.concurrent.CompletionException;

import org.haruyq.createmediasystems.ApiHttp;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.client.TextPromptScreen;
import org.haruyq.createmediasystems.stream.DiscKind;
import org.haruyq.createmediasystems.stream.MediaItem;
import org.haruyq.createmediasystems.stream.StreamPackets;
import org.haruyq.createmediasystems.stream.Streams;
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
        if (title != null) {
            tooltip.add(Component.literal(title).withStyle(ChatFormatting.WHITE));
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
     * Writes {@code url} onto the custom disc in the player's hand once the API confirms it is playable (its metadata
     * exists). If the API refuses it, the disc is left as it was and the player is told why. If the API can't be
     * asked, the link is written unchecked and without a title: its listeners play it from yt-dlp (see
     * NativeMediaResolver).
     */
    static void writeDisc(ServerPlayer player, String url) {
        if (!player.getMainHandItem().is(AudioFeature.CUSTOM_DISC.get())) {
            return;
        }
        if (!UrlPolicy.isAllowed(url)) {
            player.displayClientMessage(Component.translatable("create_media_systems.url.rejected").withStyle(ChatFormatting.RED), true);
            return;
        }
        player.displayClientMessage(Component.translatable("create_media_systems.url.checking"), true);
        Streams.info(url).whenComplete((info, error) -> player.server.execute(() -> {
            Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
            if (cause instanceof Streams.Refused) {
                player.displayClientMessage(Component.translatable("create_media_systems.url.not_found", ApiHttp.reason(error))
                        .withStyle(ChatFormatting.RED), false);
                return;
            }
            ItemStack held = player.getMainHandItem();
            if (!held.is(AudioFeature.CUSTOM_DISC.get())) {
                return; // switched items while the API was checking
            }
            held.set(AudioFeature.URL.get(), url);
            if (error != null) {
                held.remove(AudioFeature.TITLE.get());
                player.displayClientMessage(Component.translatable("create_media_systems.url.saved_unchecked", url)
                        .withStyle(ChatFormatting.YELLOW), false);
                return;
            }
            if (info.title() == null) {
                held.remove(AudioFeature.TITLE.get());
            } else {
                held.set(AudioFeature.TITLE.get(), info.title());
            }
            player.displayClientMessage(Component.translatable("create_media_systems.url.saved",
                    info.title() == null ? url : info.title()).withStyle(ChatFormatting.GREEN), true);
        }));
    }

    public static void registerPayloads(PayloadRegistrar registrar) {
        registrar.playToServer(SetDiscUrl.TYPE, SetDiscUrl.CODEC,
                (payload, context) -> writeDisc((ServerPlayer) context.player(), payload.url().trim()));
    }
}
