package org.haruyq.createmediasystems.blocks.audio;

import static org.haruyq.createmediasystems.CreateMediaSystems.id;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;
import net.neoforged.neoforge.registries.DeferredBlock;

/**
 * Client: the rows along the sides of speaker layers, half layers and cabinets drawn through from one block to the
 * next using NeoForge model wrapping and ModelData. Each row's sprite has a 4x4 tile sheet; which tile a side shows
 * is a 4-bit mask of which ends of each row {@link SpeakerCabinetBlock#joins} the next block.
 */
final class SpeakerSeams {
    private static final ResourceLocation ROW_A = id("block/audio/speaker_row_a");
    private static final ResourceLocation ROW_A_CONNECTED = id("block/audio/speaker_row_a_connected");
    private static final ResourceLocation ROW_B = id("block/audio/speaker_row_b");
    private static final ResourceLocation ROW_B_CONNECTED = id("block/audio/speaker_row_b_connected");
    private static final ModelProperty<Integer> TILE_INDEX = new ModelProperty<>();

    private SpeakerSeams() {
    }

    static void register(IEventBus modBus) {
        modBus.addListener((ModelEvent.ModifyBakingResult event) -> {
            Map<ModelResourceLocation, BakedModel> models = event.getModels();
            for (DeferredBlock<?> holder : List.of(AudioFeature.SPEAKER_LAYER, AudioFeature.SPEAKER_HALF_LAYER,
                    AudioFeature.SPEAKER_CABINET)) {
                for (BlockState state : holder.get().getStateDefinition().getPossibleStates()) {
                    ModelResourceLocation key = BlockModelShaper.stateToModelLocation(state);
                    BakedModel base = models.get(key);
                    if (base != null && !(base instanceof SeamModel)) {
                        models.put(key, new SeamModel(base));
                    }
                }
            }
        });
    }

    private static final class SeamModel extends BakedModelWrapper<BakedModel> {
        SeamModel(BakedModel original) {
            super(original);
        }

        @Override
        public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData) {
            if (!state.hasProperty(SpeakerBlock.FACING)) {
                return modelData;
            }
            int idx = (SpeakerCabinetBlock.joins(level, pos, state, false, true) ? 1 : 0)
                    | (SpeakerCabinetBlock.joins(level, pos, state, false, false) ? 2 : 0)
                    | (SpeakerCabinetBlock.joins(level, pos, state, true, true) ? 4 : 0)
                    | (SpeakerCabinetBlock.joins(level, pos, state, true, false) ? 8 : 0);
            return modelData.derive().with(TILE_INDEX, idx).build();
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand,
                                        ModelData extraData, @Nullable RenderType renderType) {
            List<BakedQuad> base = super.getQuads(state, side, rand, extraData, renderType);
            Integer tile = extraData.get(TILE_INDEX);
            if (tile == null || state == null || !state.hasProperty(SpeakerBlock.FACING) || base.isEmpty()) {
                return base;
            }
            Direction.Axis facingAxis = state.getValue(SpeakerBlock.FACING).getAxis();
            if (side != null && side.getAxis() == facingAxis) {
                return base;
            }
            var atlas = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS);
            TextureAtlasSprite rowA = atlas.apply(ROW_A);
            TextureAtlasSprite rowAConn = atlas.apply(ROW_A_CONNECTED);
            TextureAtlasSprite rowB = atlas.apply(ROW_B);
            TextureAtlasSprite rowBConn = atlas.apply(ROW_B_CONNECTED);

            int col = tile & 3;
            int row = (tile >>> 2) & 3;
            List<BakedQuad> remapped = null;
            for (int i = 0; i < base.size(); i++) {
                BakedQuad quad = base.get(i);
                if (quad.getDirection().getAxis() == facingAxis) {
                    if (remapped != null) remapped.add(quad);
                    continue;
                }
                TextureAtlasSprite src = quad.getSprite();
                TextureAtlasSprite dst = src == rowA ? rowAConn : src == rowB ? rowBConn : null;
                if (dst == null) {
                    if (remapped != null) remapped.add(quad);
                    continue;
                }
                if (remapped == null) {
                    remapped = new ArrayList<>(base.size());
                    for (int j = 0; j < i; j++) remapped.add(base.get(j));
                }
                remapped.add(remapQuad(quad, src, dst, col, row));
            }
            return remapped != null ? remapped : base;
        }

        private static BakedQuad remapQuad(BakedQuad quad, TextureAtlasSprite src, TextureAtlasSprite dst,
                                           int col, int row) {
            int[] vertices = quad.getVertices().clone();
            int stride = vertices.length / 4;
            float srcU0 = src.getU0(), srcUspan = src.getU1() - srcU0;
            float srcV0 = src.getV0(), srcVspan = src.getV1() - srcV0;
            float dstU0 = dst.getU0(), dstUspan = dst.getU1() - dstU0;
            float dstV0 = dst.getV0(), dstVspan = dst.getV1() - dstV0;
            for (int v = 0; v < 4; v++) {
                int uvOff = v * stride + 4;
                float u = Float.intBitsToFloat(vertices[uvOff]);
                float vv = Float.intBitsToFloat(vertices[uvOff + 1]);
                float nu = srcUspan == 0 ? 0 : (u - srcU0) / srcUspan;
                float nv = srcVspan == 0 ? 0 : (vv - srcV0) / srcVspan;
                float mappedU = dstU0 + ((col + nu) * 0.25f) * dstUspan;
                float mappedV = dstV0 + ((row + nv) * 0.25f) * dstVspan;
                vertices[uvOff] = Float.floatToRawIntBits(mappedU);
                vertices[uvOff + 1] = Float.floatToRawIntBits(mappedV);
            }
            return new BakedQuad(vertices, quad.getTintIndex(), quad.getDirection(), dst, quad.isShade());
        }
    }
}
