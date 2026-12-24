package org.haruyq.mediasystems.platform;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/** Loader-agnostic client model helpers (abstracting ModelData, BakedModelWrapper, and CompositeModel). */
public final class MsModels {
    @FunctionalInterface
    public interface IntDataProvider {
        /** Returns a per-block integer tag (e.g. tile mask), or {@code null} if unmodified. */
        @Nullable
        Integer compute(BlockAndTintGetter level, BlockPos pos, BlockState state);
    }

    @FunctionalInterface
    public interface IntQuadRemapper {
        List<BakedQuad> remap(@Nullable BlockState state, @Nullable Direction side, RandomSource random,
                              int data, List<BakedQuad> baseQuads);
    }

    private MsModels() {
    }

    public static List<BakedQuad> getQuads(BakedModel model, @Nullable BlockState state, @Nullable Direction side,
                                           RandomSource random) {
        return MsClientEvents.services().getQuads(model, state, side, random);
    }

    public static void renderModel(PoseStack.Pose pose, VertexConsumer consumer, @Nullable BlockState state,
                                   BakedModel model, float r, float g, float b, int light, int overlay) {
        MsClientEvents.services().renderModel(pose, consumer, state, model, r, g, b, light, overlay);
    }

    public static TextureAtlasSprite getParticleIcon(BakedModel model) {
        return MsClientEvents.services().getParticleIcon(model);
    }

    @Nullable
    public static BakedModel getCompositePart(BakedModel model, String partName) {
        return MsClientEvents.services().getCompositePart(model, partName);
    }

    public static BakedModel wrapWithIntData(BakedModel base, IntDataProvider dataProvider, IntQuadRemapper remapper) {
        return MsClientEvents.services().wrapWithIntData(base, dataProvider, remapper);
    }

    public static boolean isTranslucent(BlockState state) {
        return MsClientEvents.services().isTranslucent(state);
    }
}
