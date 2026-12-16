package org.haruyq.createmediasystems.blocks.audio;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

import org.haruyq.createmediasystems.stream.Link;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.api.contraption.transformable.TransformableBlock;
import com.simibubi.create.content.contraptions.StructureTransform;
import com.simibubi.create.content.equipment.wrench.IWrenchable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * A speaker that fills part of its block, to build a speaker of any outline from: layers, half layers and slopes.
 * However much of a block is filled, it is one speaker: one link, one volume, heard once. Placed against a linked
 * speaker, or against the cabinet behind one, it plays what that one plays, as loud, so that a stack is linked once.
 */
public abstract class SpeakerShapeBlock extends SpeakerBlock implements TransformableBlock {
    protected SpeakerShapeBlock(Properties properties) {
        super(properties);
    }

    /** {@code state} once every direction {@code d} of the block has become {@code turn.apply(d)}. */
    protected abstract BlockState turned(BlockState state, UnaryOperator<Direction> turn);

    /**
     * A box {@code thick} sixteenths deep against the side of the block opposite {@code facing}; over all of that
     * side, or with {@code along}, from {@code from} to {@code to} sixteenths along it.
     */
    protected static VoxelShape against(Direction facing, double thick, @Nullable Direction.Axis along, double from,
                                        double to) {
        double[] min = {0, 0, 0};
        double[] max = {16, 16, 16};
        int depth = facing.getAxis().ordinal();
        if (facing.getAxisDirection() == Direction.AxisDirection.POSITIVE) {
            max[depth] = thick;
        } else {
            min[depth] = 16 - thick;
        }
        if (along != null) {
            min[along.ordinal()] = from;
            max[along.ordinal()] = to;
        }
        return Block.box(min[0], min[1], min[2], max[0], max[1], max[2]);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return turned(state, rotation::rotate);
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return turned(state, mirror::mirror);
    }

    /** Create's contraptions turn about any axis: without this only the facing would follow. */
    @Override
    public BlockState transform(BlockState state, StructureTransform transform) {
        return turned(state, direction -> transform.rotateFacing(transform.mirrorFacing(direction)));
    }

    /** A wrench turns it about the side clicked. */
    @Override
    public BlockState getRotatedBlockState(BlockState state, Direction side) {
        Direction.Axis axis = side.getAxis();
        return turned(state, direction -> direction.getAxis() == axis ? direction : direction.getClockWise(axis));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level instanceof ServerLevel server) || !(level.getBlockEntity(pos) instanceof Entity speaker)
                || speaker.source().isPresent()) {
            return;
        }
        // The blocks next to it, then those next to a cabinet next to it: a cabinet is the body of the speaker before it.
        List<BlockPos> near = new ArrayList<>();
        for (Direction side : Direction.values()) {
            near.add(pos.relative(side));
        }
        for (BlockPos beside : List.copyOf(near)) {
            if (level.getBlockState(beside).getBlock() instanceof SpeakerCabinetBlock) {
                for (Direction side : Direction.values()) {
                    near.add(beside.relative(side));
                }
            }
        }
        for (BlockPos other : near) {
            // A plain speaker or a shape; not a speaker that stands by itself (a 301V, a hi-fi speaker) nor a
            // broadcast tower.
            if (level.getBlockEntity(other) instanceof Entity linked
                    && (linked.getBlockState().getBlock() instanceof CubeSpeakerBlock
                            || linked.getBlockState().getBlock() instanceof SpeakerShapeBlock)
                    && linked.source().filter(source -> Link.inReach(level, source, pos)).isPresent()) {
                speaker.configure(server, linked.source().get(), linked.volume(), linked.channel());
                return;
            }
        }
    }

    /** A sneaking wrench took one layer of it: {@code less} is left, and the layer goes to the player. */
    protected InteractionResult takeLayer(UseOnContext context, BlockState state, BlockState less) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        if (!(level instanceof ServerLevel)) {
            return InteractionResult.SUCCESS;
        }
        BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(level, pos, state, player);
        NeoForge.EVENT_BUS.post(event);
        if (event.isCanceled()) {
            return InteractionResult.SUCCESS;
        }
        if (player != null && !player.isCreative()) {
            player.getInventory().placeItemBackInInventory(new ItemStack(this));
        }
        level.setBlockAndUpdate(pos, less);
        IWrenchable.playRemoveSound(level, pos);
        return InteractionResult.SUCCESS;
    }
}
