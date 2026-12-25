package org.haruyq.mediasystems.platform.legacy120.mixin;

import org.haruyq.mediasystems.platform.legacy120.Legacy120Attachments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;

@Mixin(ChunkSerializer.class)
public abstract class LegacyChunkSerializerMixin {
    @Inject(method = "write", at = @At("RETURN"))
    private static void mediaSystems$writeChunkAttachments(ServerLevel level, ChunkAccess chunk,
                                                           CallbackInfoReturnable<CompoundTag> cir) {
        if (chunk instanceof LevelChunk levelChunk) {
            Legacy120Attachments.saveToTag(levelChunk, cir.getReturnValue());
        }
    }

    @Inject(method = "read", at = @At("RETURN"))
    private static void mediaSystems$readChunkAttachments(ServerLevel level, PoiManager poiManager, ChunkPos pos,
                                                          CompoundTag tag, CallbackInfoReturnable<ProtoChunk> cir) {
        ProtoChunk result = cir.getReturnValue();
        if (result instanceof ImposterProtoChunk imposter) {
            Legacy120Attachments.loadFromTag(imposter.getWrapped(), tag);
        }
    }
}
