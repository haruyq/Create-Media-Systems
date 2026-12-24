package org.haruyq.createmediasystems.blocks.broadcast;

import java.util.List;

import com.simibubi.create.content.kinetics.base.KineticBlock;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.foundation.block.IBE;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class BroadcastBaseBlock extends KineticBlock implements IBE<BroadcastBaseBlock.Base> {
    public BroadcastBaseBlock(Properties properties) {
        super(properties);
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return Direction.Axis.Y;
    }

    @Override
    public boolean hasShaftTowards(LevelReader level, BlockPos pos, BlockState state, Direction face) {
        return face == Direction.DOWN;
    }

    @Override
    public Class<Base> getBlockEntityClass() {
        return Base.class;
    }

    @Override
    public BlockEntityType<? extends Base> getBlockEntityType() {
        return BroadcastFeature.BASE_ENTITY.get();
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return box(2, 0, 2, 14, 16, 14);
    }

    public static final class Base extends KineticBlockEntity {
        public static final int MIN_RPM = 16;
        private static final int STRESS = 8;

        public Base(BlockPos pos, BlockState state) {
            super(BroadcastFeature.BASE_ENTITY.get(), pos, state);
        }

        @Override
        public void addBehaviours(List<BlockEntityBehaviour> behaviours) {}

        public boolean powered() {
            return Math.abs(getSpeed()) >= MIN_RPM;
        }

        @Override
        public float calculateStressApplied() {
            return lastStressApplied = STRESS;
        }

        @Override
        public boolean addToGoggleTooltip(List<Component> tooltip, boolean sneaking) {
            super.addToGoggleTooltip(tooltip, sneaking);
            tooltip.add(Component.translatable("broadcast.base.power", MIN_RPM));
            return true;
        }
    }
}
