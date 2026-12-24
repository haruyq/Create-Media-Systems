package org.haruyq.mediasystems.platform;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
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

    public static ModelResourceLocation standalone(ResourceLocation id) {
        return MsClientEvents.services().standaloneModel(id);
    }

    public static void renderModelLists(BakedModel model, ItemStack stack, int light, int overlay,
                                        PoseStack pose, VertexConsumer consumer) {
        MsClientEvents.services().renderModelLists(model, stack, light, overlay, pose, consumer);
    }

    @Nullable
    public static Frustum currentFrustum() {
        return MsClientEvents.services().currentFrustum();
    }

    public static boolean isStencilEnabled(RenderTarget target) {
        return MsClientEvents.services().isStencilEnabled(target);
    }

    public static void enableStencil(RenderTarget target) {
        MsClientEvents.services().enableStencil(target);
    }

    public static NativeImage getOriginalImage(SpriteContents contents) {
        return MsClientEvents.services().getOriginalImage(contents);
    }
}
