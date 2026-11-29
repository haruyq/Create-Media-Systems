package org.haruyq.createmediasystems.blocks.audio;

import java.util.function.UnaryOperator;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;
import com.simibubi.create.api.contraption.transformable.TransformableBlock;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * The body behind the layers of a speaker built of {@link SpeakerLayerBlock}s and {@link SpeakerHalfLayerBlock}s: a
 * block that makes no sound, with their sides. It faces as they do, and is split as a half layer is ({@link #SPLIT}
 * across its front) or, split along the way it faces, is one row as a layer is. Placed, it takes both from the layer
 * or cabinet it is put against or next to; a wrench on its front or back splits it another way.
 *
 * <p>The rows of the three run on from block to block: see {@link #joins}.
 */
public final class SpeakerCabinetBlock extends DirectionalBlock implements IWrenchable, TransformableBlock {
    public static final EnumProperty<Direction.Axis> SPLIT = SpeakerHalfLayerBlock.SPLIT;
    private static final MapCodec<SpeakerCabinetBlock> CODEC = simpleCodec(SpeakerCabinetBlock::new);

    public SpeakerCabinetBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(SPLIT, Direction.Axis.Z));
    }

    @Override
    protected MapCodec<SpeakerCabinetBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SPLIT);
    }

    /** Whether {@code state} has rows that run on into the next block's: a layer, a half layer or a cabinet. */
    public static boolean hasRows(BlockState state) {
        Block block = state.getBlock();
        return block instanceof SpeakerLayerBlock || block instanceof SpeakerHalfLayerBlock
                || block instanceof SpeakerCabinetBlock;
    }

    /** The axis the two rows of {@code state} lie along, or null where it is one row. */
    @Nullable
    private static Direction.Axis split(BlockState state) {
        Direction.Axis split = state.getOptionalValue(SPLIT).orElse(null);
        return split == state.getValue(FACING).getAxis() ? null : split;
    }

    /** How many layers deep, from its back, the low row of {@code state} is, or its high row; its only row for either. */
    private static int depth(BlockState state, boolean high) {
        if (state.getBlock() instanceof SpeakerHalfLayerBlock) {
            return state.getValue(high ? SpeakerHalfLayerBlock.POSITIVE : SpeakerHalfLayerBlock.NEGATIVE);
        }
        return state.getOptionalValue(SpeakerLayerBlock.LAYERS).orElse(8);
    }

    /**
     * Whether the low row of {@code state} at {@code pos} (or its only one), or its {@code high} row, runs on into
     * the block before it ({@code front}) or behind it, so that no line is drawn across that end: where it reaches
     * that side of its block, and the block there faces the same way, is split the same way and has that row reach
     * the side between them.
     */
    public static boolean joins(BlockGetter level, BlockPos pos, BlockState state, boolean high, boolean front) {
        int depth = depth(state, high);
        if (depth < (front ? 8 : 1)) {
            return false;
        }
        Direction facing = state.getValue(FACING);
        BlockState other = level.getBlockState(pos.relative(front ? facing : facing.getOpposite()));
        return hasRows(other) && other.getValue(FACING) == facing && split(other) == split(state)
                && depth(other, high) >= (front ? 1 : 8);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        Direction against = context.getClickedFace().getOpposite();
        // The block it is put against, or else one next to it.
        BlockState like = context.getLevel().getBlockState(pos.relative(against));
        for (Direction side : Direction.values()) {
            if (hasRows(like)) {
                break;
            }
            like = context.getLevel().getBlockState(pos.relative(side));
        }
        if (!hasRows(like)) {
            Direction facing = context.getNearestLookingDirection().getOpposite();
            return defaultBlockState().setValue(FACING, facing).setValue(SPLIT, facing.getAxis());
        }
        Direction facing = like.getValue(FACING);
        return defaultBlockState().setValue(FACING, facing).setValue(SPLIT, like.getOptionalValue(SPLIT).orElse(facing.getAxis()));
    }

    private static BlockState turned(BlockState state, UnaryOperator<Direction> turn) {
        return state.setValue(FACING, turn.apply(state.getValue(FACING)))
                .setValue(SPLIT, turn.apply(Direction.fromAxisAndDirection(state.getValue(SPLIT),
                        Direction.AxisDirection.POSITIVE)).getAxis());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return turned(state, rotation::rotate);
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return turned(state, mirror::mirror);
    }

    @Override
    public BlockState transform(BlockState state, StructureTransform transform) {
        return turned(state, direction -> transform.rotateFacing(transform.mirrorFacing(direction)));
    }

    /** A wrench on its front or back splits it another way; on another side, turns it about that side. */
    @Override
    public BlockState getRotatedBlockState(BlockState state, Direction side) {
        Direction.Axis axis = side.getAxis();
        if (axis == state.getValue(FACING).getAxis()) {
            return state.cycle(SPLIT);
        }
        return turned(state, direction -> direction.getAxis() == axis ? direction : direction.getClockWise(axis));
    }
}
