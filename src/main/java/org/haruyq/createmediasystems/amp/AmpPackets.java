package org.haruyq.createmediasystems.amp;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.haruyq.createmediasystems.CreateMediaSystems;

/** Client -> Server network packets for live amplifier/cabinet control changes and NAM/IR selection. */
public final class AmpPackets {
    private AmpPackets() {
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(SetAmpControl.TYPE, SetAmpControl.STREAM_CODEC, SetAmpControl::handle);
        registrar.playToServer(SetAmpAssets.TYPE, SetAmpAssets.STREAM_CODEC, SetAmpAssets::handle);
    }

    private static boolean canReach(ServerPlayer player, BlockPos pos) {
        return player.level().isLoaded(pos)
                && player.position().distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 100.0;
    }

    public record SetAmpControl(BlockPos pos, int controlIndex, int value) implements CustomPacketPayload {
        public static final Type<SetAmpControl> TYPE = new Type<>(CreateMediaSystems.id("amp_set_control"));
        public static final StreamCodec<ByteBuf, SetAmpControl> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, SetAmpControl::pos,
                ByteBufCodecs.VAR_INT, SetAmpControl::controlIndex,
                ByteBufCodecs.VAR_INT, SetAmpControl::value,
                SetAmpControl::new);

        @Override
        public Type<SetAmpControl> type() {
            return TYPE;
        }

        void handle(IPayloadContext ctx) {
            if (!(ctx.player() instanceof ServerPlayer player) || !canReach(player, pos)) return;
            if (player.level().getBlockEntity(pos) instanceof AmpBlockEntity be) {
                be.setControl(controlIndex, value);
            }
        }
    }

    public record SetAmpAssets(BlockPos pos, String customNam, String customIr, boolean cabBypass) implements CustomPacketPayload {
        public static final Type<SetAmpAssets> TYPE = new Type<>(CreateMediaSystems.id("amp_set_assets"));
        public static final StreamCodec<ByteBuf, SetAmpAssets> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, SetAmpAssets::pos,
                ByteBufCodecs.stringUtf8(160), SetAmpAssets::customNam,
                ByteBufCodecs.stringUtf8(160), SetAmpAssets::customIr,
                ByteBufCodecs.BOOL, SetAmpAssets::cabBypass,
                SetAmpAssets::new);

        @Override
        public Type<SetAmpAssets> type() {
            return TYPE;
        }

        void handle(IPayloadContext ctx) {
            if (!(ctx.player() instanceof ServerPlayer player) || !canReach(player, pos)) return;
            if (player.level().getBlockEntity(pos) instanceof AmpBlockEntity be) {
                be.setAssets(customNam, customIr, cabBypass);
            }
        }
    }
}
