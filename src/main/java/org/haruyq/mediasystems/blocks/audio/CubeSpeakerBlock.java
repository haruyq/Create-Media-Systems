package org.haruyq.mediasystems.blocks.audio;

import java.util.Locale;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.Direction;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * The speaker itself, a whole block. A wrench on its front or back changes its grille: none, a cloth in the speaker's
 * frame, or a cloth panel that stands before its front. On another side a wrench turns it, as it does any speaker.
 */
public final class CubeSpeakerBlock extends SpeakerBlock {
    public enum Grille implements StringRepresentable {
        NONE, FRAMED, PANEL;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final EnumProperty<Grille> GRILLE = EnumProperty.create("grille", Grille.class);
//? if >=1.21 {
    private static final MapCodec<CubeSpeakerBlock> CODEC = simpleCodec(CubeSpeakerBlock::new);
//?}

    public CubeSpeakerBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(GRILLE, Grille.NONE));
    }

//? if >=1.21 {
    @Override
    protected MapCodec<CubeSpeakerBlock> codec() {
        return CODEC;
    }
//?}

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(GRILLE);
    }

    @Override
    public BlockState getRotatedBlockState(BlockState state, Direction side) {
        return side.getAxis() == state.getValue(FACING).getAxis() ? state.cycle(GRILLE)
                : super.getRotatedBlockState(state, side);
    }
}
