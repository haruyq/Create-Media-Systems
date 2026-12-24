package org.haruyq.mediasystems.platform.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.renderer.texture.SpriteContents;

@Mixin(SpriteContents.class)
public interface ForgeSpriteContentsAccessor {
    @Accessor("originalImage")
    NativeImage mediaSystems$getOriginalImage();
}
