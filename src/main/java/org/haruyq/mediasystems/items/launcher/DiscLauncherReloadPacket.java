package org.haruyq.mediasystems.items.launcher;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import org.haruyq.mediasystems.MediaSystems;

import io.netty.buffer.ByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;

/** R-key request only: all item validation and ammo escrow are performed by the server. */
public record DiscLauncherReloadPacket() implements MsPacket {
    public static final DiscLauncherReloadPacket INSTANCE = new DiscLauncherReloadPacket();
    public static final PacketType<DiscLauncherReloadPacket> TYPE = PacketType.of(MediaSystems.id("disc_launcher_reload"), DiscLauncherReloadPacket.class);
    public static final PacketCodec<ByteBuf, DiscLauncherReloadPacket> CODEC = PacketCodec.unit(INSTANCE);

    @Override public PacketType<DiscLauncherReloadPacket> packetType() { return TYPE; }

    private static void onServer(ServerPlayer player) {
        ItemStack stack = player.getMainHandItem();
        if (!(stack.getItem() instanceof DiscLauncherItem)) return;
        boolean started = player.isShiftKeyDown()
                ? LauncherMagazine.eject(player, stack, player.level().getGameTime())
                : LauncherMagazine.reserve(player, stack, player.level().getGameTime());
        if (started) {
            player.level().playSound(null, player.getX(), player.getY(), player.getZ(),
                    LauncherFeature.DISC_LATCH_SOUND.get(), SoundSource.PLAYERS, .6f, 1.2f);
        } else if (!LauncherMagazine.reloading(stack) && LauncherMagazine.count(stack) == 0) player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable("media_systems.launcher.need_battery"), true);
    }

    public static void registerPayloads(MsNetwork.Registrar registrar) {
        registrar.playToServer(TYPE, CODEC, (payload, context) -> onServer((ServerPlayer) context.player()));
    }
}
