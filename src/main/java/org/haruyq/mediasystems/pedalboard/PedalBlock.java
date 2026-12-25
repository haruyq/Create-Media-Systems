package org.haruyq.mediasystems.pedalboard;

import org.haruyq.mediasystems.Wrenchable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
//? if >=1.21 {
import net.minecraft.world.ItemInteractionResult;
//?}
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
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import java.util.List;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Unified floor-placed 1.0x block for all pedals and board-mountable utilities.
 * Floor placement keeps full 1.0x visibility and standalone power; mounting on a pedalboard scales to ~0.48x.
 */
public final class PedalBlock extends Block implements EntityBlock, Wrenchable {
    public static final DirectionProperty FACING = HorizontalDirectionalBlock.FACING;
    private final ResourceLocation pedalId;

    public PedalBlock(ResourceLocation pedalId, Properties properties) {
        super(properties);
        this.pedalId = pedalId;
        PedalSpec spec = PedalRegistry.get(pedalId);
        boolean defaultLit = spec == null || spec.defaultState().enabled();
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.SOUTH)
                .setValue(BlockStateProperties.LIT, defaultLit));
    }

    public ResourceLocation pedalId() {
        return pedalId;
    }

    @Nullable
    public PedalSpec spec() {
        return PedalRegistry.get(pedalId);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, BlockStateProperties.LIT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        PedalState itemState = PedalItem.stateOf(context.getItemInHand(), pedalId);
        return defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(BlockStateProperties.LIT, itemState.enabled());
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.getBlockEntity(pos) instanceof PedalBlockEntity be) {
            be.applyState(PedalItem.stateOf(stack, pedalId));
        }
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        PedalSpec spec = spec();
        // OBJ-modeled hardware (MT-2, all BOSS-compact pedals, Tuner, and Isolated Power Supplies) uses baked chunk geometry.
        return spec != null && switch (spec.visuals.style()) {
            case METAL_ZONE_OBJ, BOSS_COMPACT, TUNER, POWER_SUPPLY -> true;
            default -> false;
        } ? RenderShape.MODEL : RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        PedalSpec spec = spec();
        return spec != null ? spec.floorShape(state.getValue(FACING)) : box(4, 0, 1, 12, 4, 15);
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return rotate(state, mirror.getRotation(state.getValue(FACING)));
    }

    //? if >=1.21 {
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.isEmpty() && player.getOffhandItem().isEmpty()) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
    //?} else {
    /*@Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {*/
    //?}
        if (!player.getMainHandItem().isEmpty()) return InteractionResult.PASS;
        PedalSpec spec = spec();
        if (spec == null || !spec.hasFootSwitch()) return InteractionResult.PASS;
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof PedalBlockEntity be) {
            boolean next = !be.pedalState().enabled();
            be.setEnabled(next);
            level.blockEvent(pos, this, PedalBlockEntity.PRESS_EVENT, 0);
            level.playSound(null, pos, next ? SoundEvents.STONE_BUTTON_CLICK_ON : SoundEvents.STONE_BUTTON_CLICK_OFF,
                    SoundSource.BLOCKS, .30f, 1.15f);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public boolean triggerEvent(BlockState state, Level level, BlockPos pos, int id, int value) {
        return level.getBlockEntity(pos) instanceof PedalBlockEntity be && be.triggerEvent(id, value);
    }

    @Override
    public List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        ItemStack drop = new ItemStack(this);
        if (params.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof PedalBlockEntity be) {
            PedalItem.withState(drop, be.pedalState());
        }
        return List.of(drop);
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) return InteractionResult.PASS;
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        if (!level.isClientSide) {
            if (!player.isCreative()) {
                ItemStack drop = new ItemStack(this);
                if (level.getBlockEntity(pos) instanceof PedalBlockEntity be) {
                    PedalItem.withState(drop, be.pedalState());
                }
                player.getInventory().placeItemBackInInventory(drop);
            }
            level.removeBlock(pos, false);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!level.isClientSide && !movedByPiston && !state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel) {
            PedalNetworkData.get(serverLevel).onBlockRemoved(serverLevel, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    //? if >=1.21 {
    public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
    //? } else {
    /*public ItemStack getCloneItemStack(BlockGetter level, BlockPos pos, BlockState state) {
    *///? }
        ItemStack stack = new ItemStack(this);
        if (level.getBlockEntity(pos) instanceof PedalBlockEntity be) {
            PedalItem.withState(stack, be.pedalState());
        }
        return stack;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PedalBlockEntity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || type != PedalboardFeature.PEDAL_ENTITY.get() ? null
                : (l, p, s, be) -> ((PedalBlockEntity) be).serverTick((ServerLevel) l);
    }
}
