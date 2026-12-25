package org.haruyq.mediasystems.amp;

import org.haruyq.mediasystems.Wrenchable;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.haruyq.mediasystems.pedalboard.PedalNetworkData;
import org.jetbrains.annotations.Nullable;

/**
 * Physical 3D block for real-world Guitar Amplifiers (Combos & Heads) and 4x12 Speaker Cabinets.
 * Preserves all knob/channel/NAM/IR settings when picked up and cleans up attached shield/speaker cables on break.
 */
public final class AmpBlock extends Block implements EntityBlock, Wrenchable {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;

    private final ResourceLocation ampId;

    public AmpBlock(ResourceLocation ampId, Properties properties) {
        super(properties);
        this.ampId = ampId;
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.SOUTH));
    }

    public ResourceLocation ampId() {
        return ampId;
    }

    @Nullable
    public AmpSpec spec() {
        return AmpRegistry.get(ampId);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        AmpSpec spec = spec();
        return spec != null ? spec.shape(state.getValue(FACING)) : super.getShape(state, level, pos, context);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof AmpBlockEntity be) {
            be.setAmpState(AmpItem.stateOf(stack, ampId));
        }
    }

    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        List<ItemStack> drops = super.getDrops(state, builder);
        if (builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof AmpBlockEntity be) {
            for (ItemStack drop : drops) {
                if (drop.is(asItem())) {
                    AmpItem.withState(drop, be.ampState());
                }
            }
        }
        return drops;
    }

    @Override
    //? if >=1.21 {
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
    //? } else {
    /*public ItemStack getCloneItemStack(BlockGetter level, BlockPos pos, BlockState state) {
    *///? }
        ItemStack stack = super.getCloneItemStack(level, pos, state);
        if (level.getBlockEntity(pos) instanceof AmpBlockEntity be) {
            AmpItem.withState(stack, be.ampState());
        }
        return stack;
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState replacement, boolean moved) {
        if (!state.is(replacement.getBlock()) && level instanceof ServerLevel serverLevel) {
            PedalNetworkData.get(serverLevel).onBlockRemoved(serverLevel, pos);
        }
        super.onRemove(state, level, pos, replacement, moved);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AmpBlockEntity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || type != AmpFeature.AMP_ENTITY.get() ? null
                : (l, p, s, be) -> ((AmpBlockEntity) be).serverTick((ServerLevel) l);
    }
}
