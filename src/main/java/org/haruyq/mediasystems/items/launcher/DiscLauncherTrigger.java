package org.haruyq.mediasystems.items.launcher;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import io.netty.buffer.ByteBuf;
import net.minecraft.server.level.ServerPlayer;
import org.haruyq.mediasystems.platform.MsEvents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.haruyq.mediasystems.MediaSystems;

/** The server meters automatic fire; input packets cannot increase fire rate or invent ammunition. */
public final class DiscLauncherTrigger {
    private record Held(ItemStack weapon,long updated,float yaw,float pitch) {}
    private static final Map<UUID,Held> HELD=new HashMap<>();
    private DiscLauncherTrigger() {}
    public record Input(boolean pressed,float yaw,float pitch) implements MsPacket {
        public static final PacketType<Input> TYPE = PacketType.of(MediaSystems.id("launcher_trigger"), Input.class);
        public static final PacketCodec<ByteBuf,Input> CODEC=PacketCodec.of(
                (b,p)->{b.writeBoolean(p.pressed);b.writeFloat(p.yaw);b.writeFloat(p.pitch);},
                b->new Input(b.readBoolean(),b.readFloat(),b.readFloat()));
        @Override public PacketType<Input> packetType(){return TYPE;}
    }
    public static void input(ServerPlayer p,Input input) {
        if(!input.pressed || !Float.isFinite(input.yaw) || !Float.isFinite(input.pitch)
                || Math.abs(input.pitch)>90 || !p.isAlive() || p.isSpectator()
                || !(p.getMainHandItem().getItem() instanceof DiscLauncherItem)) {
            HELD.remove(p.getUUID());return;
        }
        HELD.put(p.getUUID(),new Held(p.getMainHandItem(),p.level().getGameTime(),input.yaw,input.pitch));
        DiscLauncherItem.fire(p,input.yaw,input.pitch);
    }
    static void registerEvents() {
        MsEvents.onPlayerTickPost(DiscLauncherTrigger::tick);
        MsEvents.onPlayerLoggedOut(DiscLauncherTrigger::logout);
    }
    public static void tick(Player player) {
        if(!(player instanceof ServerPlayer p))return;
        var held=HELD.get(p.getUUID());if(held==null)return;
        if(p.level().getGameTime()-held.updated>6 || !p.isAlive() || p.isSpectator() || p.getMainHandItem()!=held.weapon) {
            HELD.remove(p.getUUID());return;
        }
        DiscLauncherItem.fire(p,held.yaw,held.pitch);
    }
    public static void logout(Player player){HELD.remove(player.getUUID());}
    public static void register(MsNetwork.Registrar r){r.playToServer(Input.TYPE,Input.CODEC,(p,c)->input((ServerPlayer)c.player(),p));}
}
