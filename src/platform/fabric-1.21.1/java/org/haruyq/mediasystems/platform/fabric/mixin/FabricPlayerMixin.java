package org.haruyq.mediasystems.platform.fabric.mixin;

import org.haruyq.mediasystems.lighting.LightingLinkItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

@Mixin(Player.class)
public abstract class FabricPlayerMixin {
    @Inject(method = "drop(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;",
            at = @At("HEAD"))
    private void mediaSystems$onDrop(ItemStack droppedItem, boolean dropAround, boolean includeThrowerName,
                                     CallbackInfoReturnable<ItemEntity> cir) {
        if (!droppedItem.isEmpty()) {
            LightingLinkItem.onDropped(droppedItem);
        }
    }
}
