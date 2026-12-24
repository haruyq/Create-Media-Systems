package org.haruyq.mediasystems.platform.fabric.mixin;

import org.apache.commons.lang3.mutable.MutableObject;
import org.haruyq.mediasystems.platform.legacy120.Legacy120Attachments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;

@Mixin(ChunkMap.class)
public abstract class FabricChunkMapMixin {
    @Inject(method = "playerLoadedChunk", at = @At("TAIL"))
    private void mediaSystems$syncChunkAttachments(
            ServerPlayer player, MutableObject<ClientboundLevelChunkWithLightPacket> packetCache,
            LevelChunk chunk, CallbackInfo ci) {
        Legacy120Attachments.syncChunkToPlayer(player, chunk);
    }
}
