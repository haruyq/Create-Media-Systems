package org.haruyq.mediasystems.blocks.video;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import org.haruyq.mediasystems.platform.MsItemData;

import java.util.List;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.SableCompat;
import org.haruyq.mediasystems.advancement.CmsAdvancements;
import org.haruyq.mediasystems.advancement.CmsEvent;
import org.haruyq.mediasystems.stream.Remotable;
import org.haruyq.mediasystems.stream.Link;

import org.jetbrains.annotations.Nullable;

import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/** Controls one paired device from afar, within the server's {@code remoteRange}. */
public class RemoteItem extends Item {
    public RemoteItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.isShiftKeyDown()
                || !(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof Remotable)) {
            return InteractionResult.PASS;
        }
        if (!context.getLevel().isClientSide) {
            Link link = Link.to(context.getLevel(), context.getClickedPos());
            MsItemData.set(context.getItemInHand(), VideoFeature.REMOTE_TARGET, GlobalPos.of(context.getLevel().dimension(), link.pos()));
            MsItemData.set(context.getItemInHand(), VideoFeature.REMOTE_SOURCE, link.id());
            MsItemData.remove(context.getItemInHand(), VideoFeature.REMOTE_ENTITY);
            CmsAdvancements.award(player, CmsEvent.PAIR_REMOTE);
            player.displayClientMessage(Component.translatable("media_systems.remote.paired"), true);
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    /** Where the player {@code stack} is paired with is now (the stack follows it); null if unpaired or it is gone. */
    @Nullable
    public static GlobalPos target(Level level, ItemStack stack) {
        GlobalPos target = MsItemData.get(stack, VideoFeature.REMOTE_TARGET);
        if (target == null || level.isClientSide) {
            return target;
        }
        Level targetLevel = level.getServer().getLevel(target.dimension());
        BlockPos pos = targetLevel == null ? null
                : Link.follow(targetLevel, stack, VideoFeature.REMOTE_TARGET, VideoFeature.REMOTE_SOURCE);
        return pos == null ? null : GlobalPos.of(target.dimension(), pos);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        if (!level.isClientSide && MsItemData.has(stack, VideoFeature.REMOTE_ENTITY)) {
            // Paired with a PartyBox, which no longer takes a remote: the remote is unpaired.
            MsItemData.remove(stack, VideoFeature.REMOTE_ENTITY);
            MsItemData.remove(stack, VideoFeature.REMOTE_TARGET);
        }
        if (!level.isClientSide && level.getGameTime() % 10 == 0) {
            target(level, stack);
        }
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        GlobalPos target = MsItemData.get(stack, VideoFeature.REMOTE_TARGET);
        if (level.isClientSide) {
            if (target == null) {
                player.displayClientMessage(Component.translatable("media_systems.remote.unpaired"), true);
            } else {
                RemoteScreen.open(target, hand);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    //? if >=1.21 {
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
    //?} else {
    /*public void appendHoverText(ItemStack stack, @org.jetbrains.annotations.Nullable Level level, List<Component> tooltip, TooltipFlag flag) {*/
    //?}
        GlobalPos target = MsItemData.get(stack, VideoFeature.REMOTE_TARGET);
        if (target != null) {
            tooltip.add(Component.translatable("media_systems.remote.target", target.pos().getX(), target.pos().getY(),
                    target.pos().getZ()).withStyle(ChatFormatting.GRAY));
        }
    }

    /** Client → server: a remote's button for what it is paired with. */
    public record RemoteControl(InteractionHand hand, Remotable.Action action, int value) implements MsPacket {
        public static final PacketType<RemoteControl> TYPE = PacketType.of(MediaSystems.id("remote_control"), RemoteControl.class);
        public static final PacketCodec<ByteBuf, RemoteControl> CODEC = PacketCodec.composite(
                PacketCodecs.idMapper(id -> id == 0 ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND,
                        InteractionHand::ordinal), RemoteControl::hand,
                Remotable.Action.CODEC, RemoteControl::action,
                PacketCodecs.VAR_INT, RemoteControl::value,
                RemoteControl::new);

        @Override
        public PacketType<RemoteControl> packetType() {
            return TYPE;
        }
    }

    static void remoteControl(ServerPlayer player, RemoteControl payload) {
        if (player.isSpectator()) return;
        ItemStack remote = player.getItemInHand(payload.hand());
        if (!remote.is(VideoFeature.REMOTE.get())) return;
        GlobalPos target = RemoteItem.target(player.level(), remote);
        if (target == null) {
            if (MsItemData.has(remote, VideoFeature.REMOTE_TARGET)) {
                player.displayClientMessage(Component.translatable("media_systems.remote.missing"), true);
            }
            return;
        }
        if (target.dimension() != player.level().dimension()) {
            tooFar(player);
            return;
        }
        BlockPos pos = target.pos();
        if (SableCompat.distance(player.level(), pos, player.blockPosition()) > VideoFeature.REMOTE_RANGE.get()) {
            tooFar(player);
            return;
        }
        if (!player.level().isLoaded(pos) || !(player.level().getBlockEntity(pos) instanceof Remotable videoPlayer)) {
            player.displayClientMessage(Component.translatable("media_systems.remote.missing").withStyle(ChatFormatting.RED), true);
            return;
        }
        videoPlayer.control(payload.action(), payload.value(), player);
    }

    private static void tooFar(ServerPlayer player) {
        player.displayClientMessage(Component.translatable("media_systems.remote.too_far", VideoFeature.REMOTE_RANGE.get())
                .withStyle(ChatFormatting.RED), true);
    }

    public static void registerPayloads(MsNetwork.Registrar registrar) {
        registrar.playToServer(RemoteControl.TYPE, RemoteControl.CODEC,
                (payload, context) -> remoteControl((ServerPlayer) context.player(), payload));
    }
}
