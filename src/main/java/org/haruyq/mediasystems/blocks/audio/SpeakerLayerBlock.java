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
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * One to eight layers of speaker, each two sixteenths thick, against the side of the block behind its front. Its item
 * used on its front adds a layer; a sneaking wrench takes one. A wrench on its front or back changes its grille: the
 * cloth in the speaker's frame, or the cloth panel of {@link CubeSpeakerBlock}. A layer has no cone to go without one.
 */
public final class SpeakerLayerBlock extends SpeakerShapeBlock {
    public static final IntegerProperty LAYERS = BlockStateProperties.LAYERS;
    public static final EnumProperty<CubeSpeakerBlock.Grille> GRILLE = EnumProperty.create("grille",
            CubeSpeakerBlock.Grille.class, CubeSpeakerBlock.Grille.FRAMED, CubeSpeakerBlock.Grille.PANEL);
//? if >=1.21 {
    private static final MapCodec<SpeakerLayerBlock> CODEC = simpleCodec(SpeakerLayerBlock::new);
//?}
    private final Map<BlockState, VoxelShape> shapes;

    public SpeakerLayerBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(LAYERS, 1).setValue(GRILLE, CubeSpeakerBlock.Grille.FRAMED));
        shapes = getShapeForEachState(state -> against(state.getValue(FACING), 2 * state.getValue(LAYERS), null, 0, 16));
    }

//? if >=1.21 {
    @Override
    protected MapCodec<SpeakerLayerBlock> codec() {
        return CODEC;
    }
//?}

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LAYERS, GRILLE);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shapes.get(state);
    }

    @Override
    public Vec3 mouth(BlockPos pos, BlockState state) {
        return pos.getCenter().add(Vec3.atLowerCornerOf(state.getValue(FACING).getNormal())
                .scale(state.getValue(LAYERS) / 8.0 - 0.5));
    }

    @Override
    public boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
        return context.getItemInHand().is(asItem()) && state.getValue(LAYERS) < 8
                && context.getClickedFace() == state.getValue(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState there = context.getLevel().getBlockState(context.getClickedPos());
        return there.is(this) ? there.setValue(LAYERS, Math.min(8, there.getValue(LAYERS) + 1))
                : super.getStateForPlacement(context);
    }

    @Override
    protected BlockState turned(BlockState state, UnaryOperator<Direction> turn) {
        return state.setValue(FACING, turn.apply(state.getValue(FACING)));
    }

    @Override
    public BlockState getRotatedBlockState(BlockState state, Direction side) {
        return side.getAxis() == state.getValue(FACING).getAxis() ? state.cycle(GRILLE)
                : super.getRotatedBlockState(state, side);
    }

    @Override
    public InteractionResult onSneakWrenched(BlockState state, UseOnContext context) {
        int layers = state.getValue(LAYERS);
        return layers > 1 ? takeLayer(context, state, state.setValue(LAYERS, layers - 1))
                : super.onSneakWrenched(state, context);
    }
}
