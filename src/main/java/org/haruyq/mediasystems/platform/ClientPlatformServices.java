package org.haruyq.mediasystems.platform;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoublePredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.color.block.BlockColor;
import net.minecraft.client.color.item.ItemColor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Client-only loader backend discovered via {@link java.util.ServiceLoader}.
 * Kept separate from {@link PlatformServices} so dedicated servers never load client classes.
 */
public interface ClientPlatformServices {
    void onClientSetup(Runnable listener);

    void onClientTickPre(Runnable listener);

    void onClientTickPost(Runnable listener);

    void onClientLoggingOut(Runnable listener);

    void onClientChunkUnload(Consumer<ChunkPos> listener);

    void onRegisterRenderers(Consumer<MsClientEvents.RendererRegistrar> listener);

    void onAddPlayerLayers(Consumer<MsClientEvents.PlayerLayerContext> listener);

    void onRegisterAdditionalModels(Consumer<Consumer<ModelResourceLocation>> listener);

    void onModifyBakingResult(Consumer<Map<ModelResourceLocation, BakedModel>> listener);

    void onRegisterShaders(Consumer<MsClientEvents.ShaderRegistrar> listener);

    void onRegisterKeyMappings(Consumer<Consumer<KeyMapping>> listener);

    KeyMapping createInGameKeyMapping(String name, InputConstants.Type type, int keyCode, String category);

    void onRegisterBlockColors(Consumer<MsClientEvents.BlockColorRegistrar> listener);

    void onRegisterItemColors(Consumer<MsClientEvents.ItemColorRegistrar> listener);

    void onRegisterClientReloadListeners(Consumer<Consumer<PreparableReloadListener>> listener);

    void onRegisterClientCommands(Consumer<CommandDispatcher<CommandSourceStack>> listener);

    void onRegisterGuiLayers(Consumer<MsClientEvents.GuiLayerRegistrar> listener);

    void onHideCrosshair(BooleanSupplier hideIfTrue);

    void onRenderLevelStage(MsEvents.Priority priority, MsClientEvents.RenderStage stage,
                            Consumer<MsClientEvents.LevelRenderContext> listener);

    void onRenderHand(Consumer<MsClientEvents.RenderHandContext> listener);

    void onRenderPlayerPre(MsEvents.Priority priority, BiConsumer<Player, PlayerRenderer> listener);

    void onRenderPlayerPost(MsEvents.Priority priority, BiConsumer<Player, PlayerRenderer> listener);

    void onRenderContainerForeground(BiConsumer<AbstractContainerScreen<?>, GuiGraphics> listener);

    void onMouseScroll(DoublePredicate cancelIfHandled);

    void onMouseButtonPre(MsClientEvents.MouseButtonListener listener);

    void onInteractionKeyMapping(Consumer<MsClientEvents.InteractionTriggerContext> listener);

    void onComputeFovModifier(MsClientEvents.FovModifierListener listener);

    void onSoundEngineLoad(Runnable listener);

    void onPlaySound(Predicate<SoundInstance> muteIfTrue);

    void onRegisterItemRenderers(Consumer<MsClientEvents.ItemRendererRegistrar> listener);

    List<ClientTooltipComponent> gatherTooltipComponents(ItemStack stack, List<? extends FormattedText> textLines,
                                                         int mouseX, int screenWidth, int screenHeight, Font font);

    @Nullable
    MsClientEvents.TooltipPreResult postTooltipPre(ItemStack stack, GuiGraphics graphics, int mouseX, int mouseY,
                                                   int screenWidth, int screenHeight, Font font,
                                                   List<ClientTooltipComponent> components);

    MsClientEvents.TooltipColorResult postTooltipColor(ItemStack stack, GuiGraphics graphics, int x, int y, Font font,
                                                       int background, int borderStart, int borderEnd,
                                                       List<ClientTooltipComponent> components);

    // ---- Models ----

    List<BakedQuad> getQuads(BakedModel model, @Nullable BlockState state, @Nullable Direction side, RandomSource random);

    void renderModel(PoseStack.Pose pose, VertexConsumer consumer, @Nullable BlockState state, BakedModel model,
                     float r, float g, float b, int light, int overlay);

    TextureAtlasSprite getParticleIcon(BakedModel model);

    @Nullable
    BakedModel getCompositePart(BakedModel model, String partName);

    BakedModel wrapWithIntData(BakedModel base, MsModels.IntDataProvider dataProvider, MsModels.IntQuadRemapper remapper);

    boolean isTranslucent(BlockState state);

    ModelResourceLocation standaloneModel(ResourceLocation id);

    void renderModelLists(BakedModel model, ItemStack stack, int light, int overlay,
                          PoseStack pose, VertexConsumer consumer);

    @Nullable
    Frustum currentFrustum();

    boolean isStencilEnabled(RenderTarget target);

    void enableStencil(RenderTarget target);

    NativeImage getOriginalImage(SpriteContents contents);
}
