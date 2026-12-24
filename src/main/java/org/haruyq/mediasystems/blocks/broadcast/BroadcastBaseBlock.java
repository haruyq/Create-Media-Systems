package org.haruyq.mediasystems.blocks.broadcast;

import java.util.List;

import org.haruyq.mediasystems.DeviceInfo;
import org.haruyq.mediasystems.Wrenchable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class BroadcastBaseBlock extends Block implements EntityBlock, Wrenchable {
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

    public BroadcastBaseBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(POWERED, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(POWERED);
    }

    @Override
    //? if >=1.21 {
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
    //?} else {
    /*public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {*/
    //?}
        if (!level.isClientSide) {
            boolean next = !state.getValue(POWERED);
            level.setBlock(pos, state.setValue(POWERED, next), UPDATE_ALL);
            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f, next ? 0.6f : 0.5f);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Base(pos, state);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return box(2, 0, 2, 14, 16, 14);
    }

    public static final class Base extends org.haruyq.mediasystems.CompatBlockEntity implements DeviceInfo {
        public Base(BlockPos pos, BlockState state) {
            super(BroadcastFeature.BASE_ENTITY.get(), pos, state);
        }

        public boolean powered() {
            return getBlockState().getValue(POWERED);
        }

        @Override
        public boolean addToDeviceTooltip(List<Component> tooltip, boolean sneaking) {
            tooltip.add(Component.literal("    ").append(getBlockState().getBlock().getName()));
            tooltip.add(Component.literal("     ").append(Component.translatable(powered() ? "broadcast.base.power_on" : "broadcast.base.power_off"))
                    .withStyle(powered() ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            return true;
        }
    }
}
