package org.haruyq.mediasystems.blocks.audio;

import java.util.Map;
import java.util.function.UnaryOperator;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Two stacks of speaker layers side by side in one block, each half the block wide and none to eight layers deep,
 * against the side of the block behind their front. {@link #SPLIT} is the axis they lie along, across the front: one
 * on its low half ({@link #NEGATIVE}), one on its high half ({@link #POSITIVE}). Its item adds a layer to the stack
 * clicked, on its front or on the step between the two; a sneaking wrench takes one.
 */
public final class SpeakerHalfLayerBlock extends SpeakerShapeBlock {
    public static final EnumProperty<Direction.Axis> SPLIT = EnumProperty.create("split", Direction.Axis.class);
    public static final IntegerProperty NEGATIVE = IntegerProperty.create("negative_layers", 0, 8);
    public static final IntegerProperty POSITIVE = IntegerProperty.create("positive_layers", 0, 8);
//? if >=1.21 {
    private static final MapCodec<SpeakerHalfLayerBlock> CODEC = simpleCodec(SpeakerHalfLayerBlock::new);
//?}
    private final Map<BlockState, VoxelShape> shapes;

    public SpeakerHalfLayerBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(SPLIT, Direction.Axis.Y).setValue(NEGATIVE, 1)
                .setValue(POSITIVE, 0));
        shapes = getShapeForEachState(state -> {
            Direction facing = state.getValue(FACING);
            Direction.Axis split = state.getValue(SPLIT);
            // Its halves never lie along the way it faces: such a state is never placed.
            if (split == facing.getAxis()) {
                return Shapes.empty();
            }
            int low = state.getValue(NEGATIVE);
            int high = state.getValue(POSITIVE);
            return Shapes.or(low == 0 ? Shapes.empty() : against(facing, 2 * low, split, 0, 8),
                    high == 0 ? Shapes.empty() : against(facing, 2 * high, split, 8, 16));
        });
    }

//? if >=1.21 {
    @Override
    protected MapCodec<SpeakerHalfLayerBlock> codec() {
        return CODEC;
    }
//?}

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(SPLIT, NEGATIVE, POSITIVE);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes.get(state);
    }

    /** The front of its deeper stack, in the middle of the block's side. */
    @Override
    public Vec3 mouth(BlockPos pos, BlockState state) {
        int layers = Math.max(state.getValue(NEGATIVE), state.getValue(POSITIVE));
        return pos.getCenter().add(Vec3.atLowerCornerOf(state.getValue(FACING).getNormal()).scale(layers / 8.0 - 0.5));
    }

    /** Where in the block at {@code pos} a click on {@code side} at {@code at} lands, {@code nudge} blocks out of that side. */
    private static Vec3 within(BlockPos pos, Vec3 at, Direction side, double nudge) {
        return at.add(Vec3.atLowerCornerOf(side.getNormal()).scale(nudge)).subtract(Vec3.atLowerCornerOf(pos));
    }

    private static IntegerProperty stack(Direction.Axis split, Vec3 within) {
        return within.get(split) < 0.5 ? NEGATIVE : POSITIVE;
    }

    /**
     * On its front (or, where a stack is empty, on the block behind it), and on the step between its stacks. Its
     * other sides place a block beside it, as a stack of them is built.
     */
    @Override
    public boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
        if (!context.getItemInHand().is(asItem())) {
            return false;
        }
        Direction side = context.getClickedFace();
        Direction.Axis split = state.getValue(SPLIT);
        BlockPos pos = context.getClickedPos();
        boolean step = context.replacingClickedOnBlock() && side.getAxis() == split
                && Math.abs(within(pos, context.getClickLocation(), side, 0).get(split) - 0.5) < 1e-3;
        return (side == state.getValue(FACING) || step)
                && state.getValue(stack(split, within(pos, context.getClickLocation(), side, 1 / 16.0))) < 8;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        Vec3 within = within(pos, context.getClickLocation(), context.getClickedFace(), 1 / 16.0);
        BlockState there = context.getLevel().getBlockState(pos);
        if (there.is(this)) {
            IntegerProperty stack = stack(there.getValue(SPLIT), within);
            return there.setValue(stack, Math.min(8, there.getValue(stack) + 1));
        }
        // Its first stack is on the half of the block clicked, towards whichever edge of its front is nearer.
        Direction facing = context.getNearestLookingDirection().getOpposite();
        Direction.Axis split = null;
        for (Direction.Axis axis : Direction.Axis.values()) {
            if (axis != facing.getAxis() && (split == null
                    || Math.abs(within.get(axis) - 0.5) > Math.abs(within.get(split) - 0.5))) {
                split = axis;
            }
        }
        return defaultBlockState().setValue(FACING, facing).setValue(SPLIT, split).setValue(NEGATIVE, 0)
                .setValue(stack(split, within), 1);
    }

    @Override
    protected BlockState turned(BlockState state, UnaryOperator<Direction> turn) {
        Direction high = turn.apply(Direction.fromAxisAndDirection(state.getValue(SPLIT), Direction.AxisDirection.POSITIVE));
        boolean swap = high.getAxisDirection() == Direction.AxisDirection.NEGATIVE;
        return state.setValue(FACING, turn.apply(state.getValue(FACING))).setValue(SPLIT, high.getAxis())
                .setValue(NEGATIVE, state.getValue(swap ? POSITIVE : NEGATIVE))
                .setValue(POSITIVE, state.getValue(swap ? NEGATIVE : POSITIVE));
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        if (state.getValue(NEGATIVE) + state.getValue(POSITIVE) <= 1) {
            return super.onSneakWrenched(state, context);
        }
        IntegerProperty stack = stack(state.getValue(SPLIT),
                within(context.getClickedPos(), context.getClickLocation(), context.getClickedFace(), -1 / 16.0));
        if (state.getValue(stack) == 0) {
            stack = stack == NEGATIVE ? POSITIVE : NEGATIVE;
        }
        return takeLayer(context, state, state.setValue(stack, state.getValue(stack) - 1));
    }
}
