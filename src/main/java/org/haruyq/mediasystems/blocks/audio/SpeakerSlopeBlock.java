package org.haruyq.mediasystems.blocks.audio;

import java.util.Map;
import java.util.function.UnaryOperator;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A wedge of speaker whose front slopes at 45 degrees: on the floor ({@link Half#BOTTOM}) it faces up and forward,
 * as a stage monitor does; under a ceiling ({@link Half#TOP}) down and forward, as the lowest of a hung array. It
 * sounds the way its slope faces. Its facing is always level.
 */
public final class SpeakerSlopeBlock extends SpeakerShapeBlock {
    public static final EnumProperty<Half> HALF = BlockStateProperties.HALF;
//? if >=1.21 {
    private static final MapCodec<SpeakerSlopeBlock> CODEC = simpleCodec(SpeakerSlopeBlock::new);
//?}
    private final Map<BlockState, VoxelShape> shapes;

    public SpeakerSlopeBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(HALF, Half.BOTTOM));
        shapes = getShapeForEachState(state -> {
            // Eight steps under the slope.
            VoxelShape shape = Shapes.empty();
            for (int step = 0; step < 8; step++) {
                int from = state.getValue(HALF) == Half.BOTTOM ? 2 * step : 14 - 2 * step;
                shape = Shapes.or(shape, against(state.getValue(FACING), 16 - 2 * step, Direction.Axis.Y, from, from + 2));
            }
            return shape;
        });
    }

//? if >=1.21 {
    @Override
    protected MapCodec<SpeakerSlopeBlock> codec() {
        return CODEC;
    }
//?}

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(HALF);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes.get(state);
    }

    /** The way its slope faces, up or down. */
    private static Direction rise(BlockState state) {
        return state.getValue(HALF) == Half.BOTTOM ? Direction.UP : Direction.DOWN;
    }

    /** The middle of its slope. */
    @Override
    public Vec3 mouth(BlockPos pos, BlockState state) {
        return pos.getCenter();
    }

    @Override
    public Vec3 aim(BlockState state) {
        return Vec3.atLowerCornerOf(state.getValue(FACING).getNormal().offset(rise(state).getNormal())).normalize();
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction side = context.getClickedFace();
        boolean top = side == Direction.DOWN
                || side != Direction.UP && context.getClickLocation().y - context.getClickedPos().getY() > 0.5;
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(HALF, top ? Half.TOP : Half.BOTTOM);
    }

    /** Turned so that its slope would stand upright (there is no such slope), it stays as it is. */
    @Override
    protected BlockState turned(BlockState state, UnaryOperator<Direction> turn) {
        Direction a = turn.apply(state.getValue(FACING));
        Direction b = turn.apply(rise(state));
        if (a.getAxis().isVertical() == b.getAxis().isVertical()) {
            return state;
        }
        Direction level = a.getAxis().isVertical() ? b : a;
        Direction rise = a.getAxis().isVertical() ? a : b;
        return state.setValue(FACING, level).setValue(HALF, rise == Direction.UP ? Half.BOTTOM : Half.TOP);
    }
}
