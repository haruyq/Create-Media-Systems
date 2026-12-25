package org.haruyq.mediasystems.platform.fabric.mixin;

import java.util.EnumMap;
import java.util.Map;

import org.haruyq.mediasystems.platform.MsClientEvents;
import org.haruyq.mediasystems.platform.fabric.FabricBridgeHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.sugar.Local;

import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.player.Player;

@Mixin(EntityRenderDispatcher.class)
public abstract class FabricEntityRenderDispatcherMixin {
    @Shadow
    private Map<PlayerSkin.Model, EntityRenderer<? extends Player>> playerRenderers;

    @SuppressWarnings("unchecked")
    @Inject(method = "onResourceManagerReload", at = @At("TAIL"))
    private void mediaSystems$addPlayerLayers(ResourceManager resourceManager, CallbackInfo ci,
                                              @Local EntityRendererProvider.Context context) {
        Map<MsClientEvents.SkinModel, EntityRenderer<? extends Player>> mapped = new EnumMap<>(MsClientEvents.SkinModel.class);
        for (Map.Entry<PlayerSkin.Model, EntityRenderer<? extends Player>> entry : this.playerRenderers.entrySet()) {
            mapped.put(entry.getKey() == PlayerSkin.Model.SLIM ? MsClientEvents.SkinModel.SLIM : MsClientEvents.SkinModel.WIDE,
                    entry.getValue());
        }
        FabricBridgeHooks.Client.fireAddPlayerLayers(mapped, context,
                (renderer, layer) -> ((FabricLivingEntityRendererAccessor<net.minecraft.client.player.AbstractClientPlayer,
                        net.minecraft.client.model.PlayerModel<net.minecraft.client.player.AbstractClientPlayer>>) (Object) renderer)
                        .mediaSystems$addLayer(layer));
    }
}
