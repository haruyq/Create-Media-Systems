package org.haruyq.mediasystems.blocks.speaker.model301v;

import org.haruyq.mediasystems.advancement.CmsAdvancements;
import org.haruyq.mediasystems.advancement.CmsEvent;
import org.haruyq.mediasystems.blocks.audio.SpeakerBlock;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * The BOZE 301V: a bookshelf speaker with a bowed front, the one hung under the ceilings of karaoke rooms. It is
 * linked and heard as a speaker is. Placed against the block above, it hangs from a ceiling bracket; placed any
 * other way it stands on the floor of its block. It faces level ways only.
 *
 * A pair is two mirror images, one with its tweeter at the left end of its front and its port at the right end, the
 * other the reverse. A wrench on its front or back changes one into the other; on another side a wrench turns it.
 */
public final class Speaker301vBlock extends SpeakerBlock {
    public static final BooleanProperty HANGING = BlockStateProperties.HANGING;
    public static final BooleanProperty MIRRORED = BooleanProperty.create("mirrored");
//? if >=1.21 {
    private static final MapCodec<Speaker301vBlock> CODEC = simpleCodec(Speaker301vBlock::new);
//?}

    /** The cabinet in sixteenths, as tools/speaker_301v/gen_speaker_301v.py draws it; HUNG is its bottom as it hangs. */
    static final double SIDE = 0.5, FRONT = 2.75, HEIGHT = 9.5, HUNG = 3.5;
    private static final VoxelShape STANDING_Z = Block.box(SIDE, 0, FRONT, 16 - SIDE, HEIGHT, 16 - FRONT);
    private static final VoxelShape STANDING_X = Block.box(FRONT, 0, SIDE, 16 - FRONT, HEIGHT, 16 - SIDE);
    private static final VoxelShape HANGING_Z = Shapes.or(STANDING_Z.move(0, HUNG / 16, 0),
            Block.box(5.25, 14.5, 6.25, 10.75, 16, 9.75), Block.box(7.625, HUNG + HEIGHT, 7.625, 8.375, 14.5, 8.375));
    private static final VoxelShape HANGING_X = Shapes.or(STANDING_X.move(0, HUNG / 16, 0),
            Block.box(6.25, 14.5, 5.25, 9.75, 16, 10.75), Block.box(7.625, HUNG + HEIGHT, 7.625, 8.375, 14.5, 8.375));

    public Speaker301vBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(HANGING, false).setValue(MIRRORED, false));
    }

//? if >=1.21 {
    @Override
    protected MapCodec<Speaker301vBlock> codec() {
        return CODEC;
    }
//?}

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(HANGING, MIRRORED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(HANGING, context.getClickedFace() == Direction.DOWN);
    }

    @Override
    public BlockState getRotatedBlockState(BlockState state, Direction side) {
        Direction facing = state.getValue(FACING);
        return side.getAxis() == facing.getAxis() ? state.cycle(MIRRORED) : state.setValue(FACING, facing.getClockWise());
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        InteractionResult result = super.onWrenched(state, context);
        if (!context.getLevel().isClientSide && result.consumesAction() && state.getValue(HANGING)
                && context.getClickedFace().getAxis() == state.getValue(FACING).getAxis()) {
            CmsAdvancements.award(context.getPlayer(), CmsEvent.KARAOKE_BOX);
        }
        return result;
    }

    /** A mirror image of a 301V is the other one of its pair. */
    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        BlockState mirrored = super.mirror(state, mirror);
        return mirror == Mirror.NONE ? mirrored : mirrored.cycle(MIRRORED);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        boolean alongX = state.getValue(FACING).getAxis() == Direction.Axis.X;
        return state.getValue(HANGING) ? alongX ? HANGING_X : HANGING_Z : alongX ? STANDING_X : STANDING_Z;
    }

    /** The middle of the cabinet's front. */
    @Override
    public Vec3 mouth(BlockPos pos, BlockState state) {
        double height = ((state.getValue(HANGING) ? HUNG : 0) + HEIGHT / 2) / 16;
        return Vec3.atBottomCenterOf(pos).add(0, height, 0)
                .add(Vec3.atLowerCornerOf(state.getValue(FACING).getNormal()).scale(0.5 - FRONT / 16));
    }
}
