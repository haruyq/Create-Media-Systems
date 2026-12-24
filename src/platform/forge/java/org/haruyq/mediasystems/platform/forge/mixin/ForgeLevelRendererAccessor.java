package org.haruyq.mediasystems.platform.forge.mixin;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;

@Mixin(LevelRenderer.class)
public interface ForgeLevelRendererAccessor {
    @Accessor("capturedFrustum")
    @Nullable
    Frustum mediaSystems$getCapturedFrustum();

    @Accessor("cullingFrustum")
    @Nullable
    Frustum mediaSystems$getCullingFrustum();
}
