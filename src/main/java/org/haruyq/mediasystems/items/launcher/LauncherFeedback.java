package org.haruyq.mediasystems.items.launcher;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import io.netty.buffer.ByteBuf;
import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.items.launcher.client.LauncherClient;

/** The server's shot and hit updates for the shooter. */
public final class LauncherFeedback {
    private LauncherFeedback() {}
    public record Shot(long tick) implements MsPacket {
        public static final PacketType<Shot> TYPE = PacketType.of(MediaSystems.id("launcher_shot"), Shot.class);
        public static final PacketCodec<ByteBuf,Shot> CODEC=PacketCodec.of((b,p)->b.writeLong(p.tick),b->new Shot(b.readLong()));
        @Override public PacketType<Shot> packetType(){return TYPE;}
    }
    public record Hit(int target,boolean headshot,boolean killed,float health,float shield,boolean shieldBroken,double x,double y,double z) implements MsPacket {
        public float damage(){return health+shield;}
        public static final PacketType<Hit> TYPE = PacketType.of(MediaSystems.id("launcher_hit"), Hit.class);
        public static final PacketCodec<ByteBuf,Hit> CODEC=PacketCodec.of(
                (b,p)->{b.writeInt(p.target);b.writeBoolean(p.headshot);b.writeBoolean(p.killed);b.writeFloat(p.health);b.writeFloat(p.shield);b.writeBoolean(p.shieldBroken);b.writeDouble(p.x);b.writeDouble(p.y);b.writeDouble(p.z);},
                b->new Hit(b.readInt(),b.readBoolean(),b.readBoolean(),b.readFloat(),b.readFloat(),b.readBoolean(),b.readDouble(),b.readDouble(),b.readDouble()));
        @Override public PacketType<Hit> packetType(){return TYPE;}
    }

    public static void register(MsNetwork.Registrar r) {
        r.playToClient(Shot.TYPE,Shot.CODEC,(p,c)->LauncherClient.shot(p));
        r.playToClient(Hit.TYPE,Hit.CODEC,(p,c)->LauncherClient.hit(p));
    }
}
