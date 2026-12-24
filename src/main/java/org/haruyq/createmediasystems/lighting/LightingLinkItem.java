package org.haruyq.createmediasystems.lighting;


import org.haruyq.createmediasystems.SableCompat;
import org.haruyq.createmediasystems.Wrenchable;
import org.haruyq.createmediasystems.advancement.CmsAdvancements;
import org.haruyq.createmediasystems.advancement.CmsEvent;
import org.haruyq.createmediasystems.blocks.display.DisplayFeature;
import org.haruyq.createmediasystems.blocks.display.DisplayWrench;
import org.haruyq.createmediasystems.blocks.radio.RadioLink;
import org.haruyq.createmediasystems.stream.Link;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public class LightingLinkItem extends Item {
    public LightingLinkItem(Properties properties) {
        super(properties);
    }

    public static LightingConsoleBlock.Entity selected(Player player) {
        GlobalPos target = player.getMainHandItem().get(LightingFeature.LIGHTING_TARGET.get());
        if (target == null || !target.dimension().equals(player.level().dimension())) {
            return null;
        }
        BlockPos pos = Link.follow(player.level(), player.getMainHandItem(), LightingFeature.LIGHTING_TARGET.get(),
                LightingFeature.LIGHTING_SOURCE.get());
        return pos == null ? null : LightingConsoleBlock.find(player.level(), pos);
    }

    /** Does what {@code player}'s right-click on {@code pos} does (see LinkAction), on the server. */
    public static boolean link(Player player, BlockPos pos) {
        Level level = player.level();
        if (RadioLink.perform(player, pos) || DisplayWrench.perform(player, pos)) {
            return true;
        }
        if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof LightingConsoleBlock.Entity part && !part.formed) {
            part.updateStructure();
        }
        LinkAction action = LinkAction.resolve(player, pos);
        if (action.kind() == LinkAction.Kind.NOTHING) {
            if (!(level.isLoaded(pos) && level.getBlockState(pos).getBlock() instanceof Wrenchable)) {
                DisplayWrench.clearSelected(player);
            }
            return false;
        }
        action.perform(player);
        return true;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || context.getHand() != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (RadioLink.targets(player, pos) || DisplayWrench.targets(player, pos)
                || LinkAction.resolve(player, pos).kind() != LinkAction.Kind.NOTHING
                || level.getBlockState(pos).getBlock() instanceof Wrenchable) {
            return useOn(context);
        }
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!level.isClientSide && link(player, pos)) {
            return InteractionResult.CONSUME;
        }
        if (level.isClientSide && (RadioLink.targets(player, pos) || DisplayWrench.targets(player, pos)
                || LinkAction.resolve(player, pos).kind() != LinkAction.Kind.NOTHING)) {
            return InteractionResult.SUCCESS;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof Wrenchable wrenchable && player.mayBuild()
                && SableCompat.mayInteract(level, player, pos)) {
            InteractionResult result = player.isShiftKeyDown()
                    ? wrenchable.onSneakWrenched(state, context)
                    : wrenchable.onWrenched(state, context);
            if (result.consumesAction()) {
                return result;
            }
        }
        if (!level.isClientSide) {
            DisplayWrench.clearSelected(player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(target instanceof Player)) {
            return InteractionResult.PASS;
        }
        if (!player.level().isClientSide) {
            follow(player, target);
        }
        return InteractionResult.sidedSuccess(player.level().isClientSide);
    }

    private static void follow(Player player, LivingEntity target) {
        LightingConsoleBlock.Entity console = selected(player);
        if (console != null && player.mayBuild() && SableCompat.mayInteract(player.level(), player, console.getBlockPos())
                && player.distanceToSqr(SableCompat.toWorld(player.level(), console.getBlockPos().getCenter()))
                        < Link.MAX_DISTANCE * Link.MAX_DISTANCE) {
            LightingSettings.Group group = console.settings.groups[console.settings.selectedGroup];
            group.target = target.getUUID();
            group.motion = LightingSettings.Motion.TRACK;
            console.changed();
            if (target == player) {
                CmsAdvancements.award(player, CmsEvent.LOOK_AT_ME);
            }
            player.displayClientMessage(LightingText.message(LightingText.ON, "following", target.getName().copy()), true);
        }
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        if (!level.isClientSide && hand == InteractionHand.MAIN_HAND) {
            if (!DisplayWrench.clearSelected(player) && player.isShiftKeyDown()) {
                follow(player, player);
            }
        }
        return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        DisplayWrench.tickSelected(stack, level, entity, isSelected);
    }

    @Override
    public boolean onDroppedByPlayer(ItemStack item, Player player) {
        item.remove(DisplayFeature.DISPLAY_TARGET.get());
        return super.onDroppedByPlayer(item, player);
    }

    @Override
    public boolean shouldCauseReequipAnimation(ItemStack oldStack, ItemStack newStack, boolean slotChanged) {
        return slotChanged || !ItemStack.isSameItem(oldStack, newStack);
    }
}
