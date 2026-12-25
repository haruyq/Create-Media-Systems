package org.haruyq.mediasystems.platform.fabric.mixin;

import org.haruyq.mediasystems.items.NoReequipAnimationItem;
import org.haruyq.mediasystems.platform.fabric.FabricBridgeHooks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

@Mixin(ItemInHandRenderer.class)
public abstract class FabricItemInHandRendererMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private ItemStack mainHandItem;

    @Shadow
    private ItemStack offHandItem;

    @Shadow
    public abstract void renderItem(LivingEntity entity, ItemStack stack, ItemDisplayContext context,
                                    boolean leftHand, PoseStack poseStack, MultiBufferSource buffer, int seed);

    @Unique
    private int mediaSystems$lastSelectedSlot = -1;

    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void mediaSystems$onRenderArmWithItem(AbstractClientPlayer player, float partialTicks, float pitch,
                                                  InteractionHand hand, float swingProgress, ItemStack stack,
                                                  float equippedProgress, PoseStack poseStack,
                                                  MultiBufferSource buffer, int combinedLight, CallbackInfo ci) {
        if (FabricBridgeHooks.Client.fireRenderHand(hand, stack, poseStack, buffer, combinedLight, partialTicks)) {
            ci.cancel();
            return;
        }
        boolean usingThisHand = player.isUsingItem() && player.getUseItemRemainingTicks() > 0
                && player.getUsedItemHand() == hand;
        if (!player.isScoping() && !usingThisHand && player instanceof LocalPlayer local
                && FabricBridgeHooks.Client.hasHandTransform(stack)) {
            poseStack.pushPose();
            HumanoidArm arm = hand == InteractionHand.MAIN_HAND
                    ? player.getMainArm() : player.getMainArm().getOpposite();
            boolean right = arm == HumanoidArm.RIGHT;
            if (FabricBridgeHooks.Client.applyHandTransform(
                    poseStack, local, arm, stack, partialTicks, equippedProgress, swingProgress)) {
                this.renderItem(player, stack,
                        right ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND,
                        !right, poseStack, buffer, combinedLight);
                poseStack.popPose();
                ci.cancel();
                return;
            }
            poseStack.popPose();
        }
    }

    @Inject(method = "tick", at = @At("HEAD"))
    private void mediaSystems$suppressReequip(CallbackInfo ci) {
        LocalPlayer player = this.minecraft.player;
        if (player == null) {
            this.mediaSystems$lastSelectedSlot = -1;
            return;
        }
        int selected = player.getInventory().selected;
        ItemStack currentMain = player.getMainHandItem();
        if (selected == this.mediaSystems$lastSelectedSlot
                && this.mainHandItem.getItem() instanceof NoReequipAnimationItem
                && this.mainHandItem.getItem() == currentMain.getItem()) {
            this.mainHandItem = currentMain;
        }
        this.mediaSystems$lastSelectedSlot = selected;

        ItemStack currentOff = player.getOffhandItem();
        if (this.offHandItem.getItem() instanceof NoReequipAnimationItem
                && this.offHandItem.getItem() == currentOff.getItem()) {
            this.offHandItem = currentOff;
        }
    }
}
