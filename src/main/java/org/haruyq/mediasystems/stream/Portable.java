package org.haruyq.mediasystems.stream;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import java.util.UUID;

import org.haruyq.mediasystems.MediaSystems;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerPlayer;

/**
 * A source that plays wherever it is carried or flies (a launched disc, a PartyBox), on a clock of its own
 * (see PlaybackClock): its listeners' clients find it and play it themselves, and tell it its track's length as their
 * player sees it (see Length), for a track the server can't tell the length of.
 */
public interface Portable {
    /** Its clock's revision: a length told for another was for what it played before. */
    int revision();

    /** Whether it takes its track's length from {@code player}'s client. */
    boolean takesLengthFrom(ServerPlayer player);

    /** Takes {@code seconds} as its track's length while it knows none (see PlaybackClock#learn). */
    void learnLength(double seconds);

    /**
     * Client → server: the portable known by {@code id} (an entity's UUID) plays a track
     * {@code seconds} long, as of {@code revision} of its clock.
     */
    record Length(UUID id, int revision, double seconds) implements MsPacket {
        public static final PacketType<Length> TYPE = PacketType.of(MediaSystems.id("portable_length"), Length.class);
        public static final PacketCodec<ByteBuf, Length> CODEC = PacketCodec.composite(
                PacketCodecs.UUID, Length::id,
                PacketCodecs.VAR_INT, Length::revision,
                PacketCodecs.DOUBLE, Length::seconds,
                Length::new);

        @Override
        public PacketType<Length> packetType() {
            return TYPE;
        }

        static void register(MsNetwork.Registrar registrar) {
            registrar.playToServer(TYPE, CODEC, (payload, context) -> payload.tell((ServerPlayer) context.player()));
        }

        private void tell(ServerPlayer player) {
            if (player.serverLevel().getEntity(id) instanceof Portable portable
                    && portable.revision() == revision && portable.takesLengthFrom(player)) {
                portable.learnLength(seconds);
            }
        }
    }
}
