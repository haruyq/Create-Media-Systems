package org.haruyq.createmediasystems.blocks.audio;

import static org.haruyq.createmediasystems.CreateMediaSystems.id;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.CreateClient;
import com.simibubi.create.foundation.block.connected.CTModel;
import com.simibubi.create.foundation.block.connected.CTSpriteShiftEntry;
import com.simibubi.create.foundation.block.connected.CTSpriteShifter;
import com.simibubi.create.foundation.block.connected.CTType;
import com.simibubi.create.foundation.block.connected.ConnectedTextureBehaviour;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.registries.DeferredBlock;

/**
 * Client: the rows along the sides of speaker layers, half layers and cabinets drawn through from one block to the
 * next, with Create's connected textures. Each row's sprite has a sheet of four by four tiles (written by
 * tools/speaker_shapes/gen_speaker_shapes.py); which tile a side shows is four bits, one for each end of each row
 * that {@link SpeakerCabinetBlock#joins} the next block.
 */
final class SpeakerSeams extends ConnectedTextureBehaviour implements CTType {
    private final CTSpriteShiftEntry low = CTSpriteShifter.getCT(this, id("block/audio/speaker_row_a"),
            id("block/audio/speaker_row_a_connected"));
    private final CTSpriteShiftEntry high = CTSpriteShifter.getCT(this, id("block/audio/speaker_row_b"),
            id("block/audio/speaker_row_b_connected"));

    /** Called while the mod is made: Create reads these once, when models are first baked. */
    static void register() {
        SpeakerSeams seams = new SpeakerSeams();
        for (DeferredBlock<?> block : List.of(AudioFeature.SPEAKER_LAYER, AudioFeature.SPEAKER_HALF_LAYER,
                AudioFeature.SPEAKER_CABINET)) {
            CreateClient.MODEL_SWAPPER.getCustomBlockModels().register(block.getId(), model -> new CTModel(model, seams));
        }
    }

    @Override
    @Nullable
    public CTSpriteShiftEntry getShift(BlockState state, Direction direction, TextureAtlasSprite sprite) {
        return sprite == low.getOriginal() ? low : sprite == high.getOriginal() ? high : null;
    }

    /** The sides along its depth; its front and back have no rows. */
    @Override
    @Nullable
    public CTType getDataType(BlockAndTintGetter level, BlockPos pos, BlockState state, Direction side) {
        return side.getAxis() == state.getValue(SpeakerBlock.FACING).getAxis() ? null : this;
    }

    /** The step between a half layer's stacks is drawn whatever stands against the block's side. */
    @Override
    public boolean buildContextForOccludedDirections() {
        return true;
    }

    @Override
    public CTContext buildContext(BlockAndTintGetter level, BlockPos pos, BlockState state, Direction side,
                                  ContextRequirement requirement) {
        CTContext context = new CTContext();
        context.up = SpeakerCabinetBlock.joins(level, pos, state, false, true);
        context.down = SpeakerCabinetBlock.joins(level, pos, state, false, false);
        context.left = SpeakerCabinetBlock.joins(level, pos, state, true, true);
        context.right = SpeakerCabinetBlock.joins(level, pos, state, true, false);
        return context;
    }

    @Override
    public ResourceLocation getId() {
        return id("speaker_rows");
    }

    @Override
    public int getSheetSize() {
        return 4;
    }

    @Override
    public ContextRequirement getContextRequirement() {
        return ContextRequirement.builder().build();
    }

    /** The tile's column is the low row's ends, its row the high row's: 1 for a front joined, 2 for a back. */
    @Override
    public int getTextureIndex(CTContext context) {
        return (context.up ? 1 : 0) | (context.down ? 2 : 0) | (context.left ? 4 : 0) | (context.right ? 8 : 0);
    }
}
