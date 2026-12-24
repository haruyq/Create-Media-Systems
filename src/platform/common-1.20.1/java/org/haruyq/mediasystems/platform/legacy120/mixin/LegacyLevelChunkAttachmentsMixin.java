package org.haruyq.mediasystems.platform.legacy120.mixin;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.haruyq.mediasystems.platform.legacy120.AttachmentHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import net.minecraft.world.level.chunk.LevelChunk;

@Mixin(LevelChunk.class)
public abstract class LegacyLevelChunkAttachmentsMixin implements AttachmentHolder {
    @Unique
    private final Map<String, Object> mediaSystems$attachments = new ConcurrentHashMap<>();

    @Override
    public Map<String, Object> mediaSystems$attachments() {
        return this.mediaSystems$attachments;
    }
}
