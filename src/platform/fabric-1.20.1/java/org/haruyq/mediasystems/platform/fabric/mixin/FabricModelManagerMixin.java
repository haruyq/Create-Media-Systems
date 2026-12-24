package org.haruyq.mediasystems.platform.fabric.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.fabricmc.fabric.api.client.model.loading.v1.FabricBakedModelManager;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;

@Mixin(ModelManager.class)
public abstract class FabricModelManagerMixin {
    @Inject(method = "getModel(Lnet/minecraft/client/resources/model/ModelResourceLocation;)Lnet/minecraft/client/resources/model/BakedModel;",
            at = @At("HEAD"), cancellable = true)
    private void mediaSystems$resolveStandalone(ModelResourceLocation location,
                                                CallbackInfoReturnable<BakedModel> cir) {
        if ("standalone".equals(location.getVariant())) {
            ResourceLocation plain = new ResourceLocation(location.getNamespace(), location.getPath());
            BakedModel extra = ((FabricBakedModelManager) this).getModel(plain);
            if (extra != null) {
                cir.setReturnValue(extra);
            }
        }
    }
}
