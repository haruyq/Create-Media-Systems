package org.haruyq.mediasystems.amp;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.haruyq.mediasystems.MediaSystems;

/** Client -> Server network packets for live amplifier control changes. */
public final class AmpPackets {
    private AmpPackets() {
    }

    public static void register(MsNetwork.Registrar registrar) {
        registrar.playToServer(SetAmpControl.TYPE, SetAmpControl.STREAM_CODEC, SetAmpControl::handle);
    }

    private static boolean canReach(ServerPlayer player, BlockPos pos) {
        return player.level().isLoaded(pos)
                && player.position().distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 100.0;
    }

    public record SetAmpControl(BlockPos pos, int controlIndex, int value) implements MsPacket {
        public static final PacketType<SetAmpControl> TYPE = PacketType.of(MediaSystems.id("amp_set_control"), SetAmpControl.class);
        public static final PacketCodec<ByteBuf, SetAmpControl> STREAM_CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, SetAmpControl::pos,
                PacketCodecs.VAR_INT, SetAmpControl::controlIndex,
                PacketCodecs.VAR_INT, SetAmpControl::value,
                SetAmpControl::new);

        @Override
        public PacketType<SetAmpControl> packetType() {
            return TYPE;
        }

        void handle(MsNetwork.ServerContext ctx) {
            ServerPlayer player = ctx.player();
            if (!canReach(player, pos)) return;
            if (player.level().getBlockEntity(pos) instanceof AmpBlockEntity be) {
                be.setControl(controlIndex, value);
            }
        }
    }
}
