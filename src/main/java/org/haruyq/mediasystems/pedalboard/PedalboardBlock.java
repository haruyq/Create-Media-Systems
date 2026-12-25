package org.haruyq.mediasystems.pedalboard;

import org.haruyq.mediasystems.ProxyDeviceInfo;
import org.haruyq.mediasystems.Wrenchable;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.haruyq.mediasystems.SableCompat;
import org.jetbrains.annotations.Nullable;

/**
 * Multi-block pedalboard (S 1x1, M 2x1, L 3x1, XL 2x2).
 * Only the front-left block (PART_X=0, PART_Z=0) holds the {@link PedalboardBlockEntity},
 * allowing pedals & cables to cross block boundaries freely and preserving the whole board on pickup.
 */
public final class PedalboardBlock extends Block implements EntityBlock, Wrenchable,
        ProxyDeviceInfo, SableCompat.SilentAssemblyRemoval {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    /** Offset along right (+right) from root block: 0..2. */
    public static final IntegerProperty PART_X = IntegerProperty.create("part_x", 0, 2);
    /** Offset backward (-facing) from root block: 0..1. */
    public static final IntegerProperty PART_Z = IntegerProperty.create("part_z", 0, 1);

    private static final VoxelShape PART_SHAPE = box(0, 0, 0, 16, 4.5, 16);
    private static final VoxelShape PART_COLLISION = box(0, 0, 0, 16, 2.5, 16);

    private final BoardSize size;

    public PedalboardBlock(BoardSize size, Properties properties) {
        super(properties);
        this.size = size;
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.SOUTH)
                .setValue(PART_X, 0)
                .setValue(PART_Z, 0));
    }

    public BoardSize size() {
        return size;
    }

    public static Direction right(BlockState state) {
        return state.getValue(FACING).getCounterClockWise();
    }

    public static boolean isRoot(BlockState state) {
        return state.getValue(PART_X) == 0 && state.getValue(PART_Z) == 0;
    }

    public static BlockPos root(BlockPos pos, BlockState state) {
        int px = state.getValue(PART_X);
        int pz = state.getValue(PART_Z);
        if (px == 0 && pz == 0) return pos;
        Direction facing = state.getValue(FACING);
        Direction right = facing.getCounterClockWise();
        return pos.relative(right, -px).relative(facing, pz);
    }

    public static BlockPos partPos(BlockPos rootPos, Direction facing, int px, int pz) {
        Direction right = facing.getCounterClockWise();
        return rootPos.relative(right, px).relative(facing.getOpposite(), pz);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PART_X, PART_Z);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return PART_SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return PART_COLLISION;
    }

    @Override
    public BlockPos getInformationSource(Level level, BlockPos pos, BlockState state) {
        return root(pos, state);
    }

    @Override
    @Nullable
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction facing = context.getHorizontalDirection().getOpposite();
        BlockPos root = context.getClickedPos();
        Level level = context.getLevel();
        for (int px = 0; px < size.widthBlocks; px++) {
            for (int pz = 0; pz < size.depthBlocks; pz++) {
                BlockPos at = partPos(root, facing, px, pz);
                if (!level.getWorldBorder().isWithinBounds(at) || !level.getBlockState(at).canBeReplaced(context)) {
                    return null;
                }
            }
        }
        return defaultBlockState().setValue(FACING, facing).setValue(PART_X, 0).setValue(PART_Z, 0);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide) {
            Direction facing = state.getValue(FACING);
            for (int px = 0; px < size.widthBlocks; px++) {
                for (int pz = 0; pz < size.depthBlocks; pz++) {
                    if (px == 0 && pz == 0) continue;
                    BlockPos at = partPos(pos, facing, px, pz);
                    level.setBlock(at, state.setValue(PART_X, px).setValue(PART_Z, pz), Block.UPDATE_ALL);
                }
            }
            if (level.getBlockEntity(pos) instanceof PedalboardBlockEntity board) {
                board.loadContents(PedalboardItem.contentsOf(stack));
            }
        }
    }

    //? if >=1.21 {
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide && !isRoot(state)) {
            BlockPos rootPos = root(pos, state);
            BlockState rootState = level.getBlockState(rootPos);
            if (rootState.is(this)) {
                level.destroyBlock(rootPos, !player.isCreative(), player);
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
    //? } else {
    /*@Override
    public void playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide && !isRoot(state)) {
            BlockPos rootPos = root(pos, state);
            BlockState rootState = level.getBlockState(rootPos);
            if (rootState.is(this)) {
                level.destroyBlock(rootPos, !player.isCreative(), player);
            }
        }
        super.playerWillDestroy(level, pos, state, player);
    }
    *///? }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!level.isClientSide && !moved && !next.is(this)) {
            BlockPos rootPos = root(pos, state);
            Direction facing = state.getValue(FACING);
            if (isRoot(state) && level instanceof ServerLevel serverLevel) {
                PedalNetworkData.get(serverLevel).onBlockRemoved(serverLevel, rootPos);
            }
            for (int px = 0; px < size.widthBlocks; px++) {
                for (int pz = 0; pz < size.depthBlocks; pz++) {
                    BlockPos at = partPos(rootPos, facing, px, pz);
                    if (!at.equals(pos) && level.getBlockState(at).is(this)) {
                        level.removeBlock(at, false);
                    }
                }
            }
        }
        super.onRemove(state, level, pos, next, moved);
    }

    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        if (!isRoot(state)) return List.of();
        ItemStack drop = new ItemStack(this);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof PedalboardBlockEntity board) {
            PedalboardItem.withContents(drop, board.snapshot());
        }
        return List.of(drop);
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        Level level = context.getLevel();
        BlockPos rootPos = root(context.getClickedPos(), state);
        if (!level.isClientSide) {
            if (!player.isCreative() && level.getBlockEntity(rootPos) instanceof PedalboardBlockEntity board) {
                ItemStack drop = PedalboardItem.withContents(new ItemStack(this), board.snapshot());
                player.getInventory().placeItemBackInInventory(drop);
            }
            level.removeBlock(rootPos, false);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    //? if >=1.21 {
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
    //? } else {
    /*public ItemStack getCloneItemStack(BlockGetter level, BlockPos pos, BlockState state) {
    *///? }
        ItemStack stack = new ItemStack(this);
        BlockPos rootPos = root(pos, state);
        if (level.getBlockEntity(rootPos) instanceof PedalboardBlockEntity board) {
            PedalboardItem.withContents(stack, board.snapshot());
        }
        return stack;
    }

    @Override
    @Nullable
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return isRoot(state) ? new PedalboardBlockEntity(pos, state) : null;
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || !isRoot(state) || type != PedalboardFeature.PEDALBOARD_ENTITY.get() ? null
                : (l, p, s, be) -> ((PedalboardBlockEntity) be).serverTick((ServerLevel) l);
    }
}
