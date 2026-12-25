package org.haruyq.mediasystems.platform.legacy120.mixin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.haruyq.mediasystems.platform.legacy120.AttachmentHolder;
import org.haruyq.mediasystems.platform.legacy120.Legacy120Attachments;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;

@Mixin(BlockEntity.class)
public abstract class LegacyBlockEntityAttachmentsMixin implements AttachmentHolder {
    @Unique
    private final Map<String, Object> mediaSystems$attachments = new ConcurrentHashMap<>();

    @Override
    public Map<String, Object> mediaSystems$attachments() {
        return this.mediaSystems$attachments;
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void mediaSystems$saveAttachments(CompoundTag tag, CallbackInfo ci) {
        Legacy120Attachments.saveToTag(this, tag);
    }

    @Inject(method = "load", at = @At("TAIL"))
    private void mediaSystems$loadAttachments(CompoundTag tag, CallbackInfo ci) {
        Legacy120Attachments.loadFromTag(this, tag);
    }
}
