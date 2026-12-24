package org.haruyq.mediasystems.platform;

import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoublePredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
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
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** Static facade over the active loader's {@link ClientPlatformServices} implementation. */
public final class MsClientEvents {
    private static final class Holder {
        static final ClientPlatformServices SERVICES =
                ServiceLoader.load(ClientPlatformServices.class, ClientPlatformServices.class.getClassLoader())
                        .findFirst()
                        .orElseThrow(() -> new IllegalStateException("No ClientPlatformServices provider registered"));
    }

    public enum RenderStage {
        AFTER_ENTITIES,
        AFTER_BLOCK_ENTITIES,
        AFTER_TRANSLUCENT_BLOCKS,
        AFTER_LEVEL
    }

    @FunctionalInterface
    public interface Delta {
        float partialTick(boolean runsNormally);
    }

    public interface LevelRenderContext {
        RenderStage stage();

        PoseStack poseStack();

        Matrix4f projectionMatrix();

        Matrix4f modelViewMatrix();

        Camera camera();

        float partialTick(boolean runsNormally);
    }

    public interface RenderHandContext {
        InteractionHand hand();

        ItemStack itemStack();

        PoseStack poseStack();

        MultiBufferSource buffers();

        int packedLight();

        float partialTick();

        void cancel();
    }

    public interface InteractionTriggerContext {
        boolean isAttack();

        boolean isUseItem();

        void cancel(boolean swingHand);
    }

    public interface RendererRegistrar {
        <T extends Entity> void registerEntity(EntityType<? extends T> type, EntityRendererProvider<T> provider);

        <T extends BlockEntity> void registerBlockEntity(BlockEntityType<? extends T> type,
                                                         BlockEntityRendererProvider<T> provider);
    }

    public interface PlayerLayerContext {
        Set<PlayerSkin.Model> skins();

        @Nullable
        PlayerRenderer skin(PlayerSkin.Model skin);

        void addLayer(PlayerRenderer renderer,
                      RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> layer);

        EntityRendererProvider.Context context();
    }

    @FunctionalInterface
    public interface ShaderRegistrar {
        void register(ResourceLocation id, VertexFormat format, Consumer<ShaderInstance> onLoaded);
    }

    @FunctionalInterface
    public interface GuiLayer {
        void render(GuiGraphics graphics, Delta delta);
    }

    public interface GuiLayerRegistrar {
        void registerAboveCrosshair(ResourceLocation id, GuiLayer layer);

        void registerAboveAll(ResourceLocation id, GuiLayer layer);
    }

    @FunctionalInterface
    public interface BlockColorRegistrar {
        void register(BlockColor color, Block... blocks);
    }

    @FunctionalInterface
    public interface ItemColorRegistrar {
        void register(ItemColor color, ItemLike... items);
    }

    @FunctionalInterface
    public interface HandTransform {
        boolean apply(PoseStack pose, LocalPlayer player, HumanoidArm arm, ItemStack held,
                      float partial, float equip, float swing);
    }

    public interface ItemRendererRegistrar {
        void register(Supplier<? extends BlockEntityWithoutLevelRenderer> renderer, Item... items);

        void registerWithHandTransform(Supplier<? extends BlockEntityWithoutLevelRenderer> renderer,
                                       HandTransform transform, Item... items);
    }

    @FunctionalInterface
    public interface MouseButtonListener {
        /** Returns {@code true} to cancel the mouse button event. */
        boolean onMouseButton(int button, int action, int modifiers);
    }

    @FunctionalInterface
    public interface FovModifierListener {
        float modify(Player player, float currentFovModifier);
    }

    public record TooltipPreResult(int x, int y, int screenWidth, int screenHeight, Font font) {
    }

    public record TooltipColorResult(int backgroundStart, int borderStart, int borderEnd) {
    }

    private MsClientEvents() {
    }

    static ClientPlatformServices services() {
        return Holder.SERVICES;
    }

    public static void onClientSetup(Runnable listener) {
        services().onClientSetup(listener);
    }

    public static void onClientTickPre(Runnable listener) {
        services().onClientTickPre(listener);
    }

    public static void onClientTickPost(Runnable listener) {
        services().onClientTickPost(listener);
    }

    public static void onClientLoggingOut(Runnable listener) {
        services().onClientLoggingOut(listener);
    }

    public static void onClientChunkUnload(Consumer<ChunkPos> listener) {
        services().onClientChunkUnload(listener);
    }

    public static void onRegisterRenderers(Consumer<RendererRegistrar> listener) {
        services().onRegisterRenderers(listener);
    }

    public static void onAddPlayerLayers(Consumer<PlayerLayerContext> listener) {
        services().onAddPlayerLayers(listener);
    }

    public static void onRegisterAdditionalModels(Consumer<Consumer<ModelResourceLocation>> listener) {
        services().onRegisterAdditionalModels(listener);
    }

    public static void onModifyBakingResult(Consumer<Map<ModelResourceLocation, BakedModel>> listener) {
        services().onModifyBakingResult(listener);
    }

    public static void onRegisterShaders(Consumer<ShaderRegistrar> listener) {
        services().onRegisterShaders(listener);
    }

    public static void onRegisterKeyMappings(Consumer<Consumer<KeyMapping>> listener) {
        services().onRegisterKeyMappings(listener);
    }

    public static KeyMapping createInGameKeyMapping(String name, InputConstants.Type type, int keyCode, String category) {
        return services().createInGameKeyMapping(name, type, keyCode, category);
    }

    public static void onRegisterBlockColors(Consumer<BlockColorRegistrar> listener) {
        services().onRegisterBlockColors(listener);
    }

    public static void onRegisterItemColors(Consumer<ItemColorRegistrar> listener) {
        services().onRegisterItemColors(listener);
    }

    public static void onRegisterClientReloadListeners(Consumer<Consumer<PreparableReloadListener>> listener) {
        services().onRegisterClientReloadListeners(listener);
    }

    public static void onRegisterClientCommands(Consumer<CommandDispatcher<CommandSourceStack>> listener) {
        services().onRegisterClientCommands(listener);
    }

    public static void onRegisterGuiLayers(Consumer<GuiLayerRegistrar> listener) {
        services().onRegisterGuiLayers(listener);
    }

    public static void onHideCrosshair(BooleanSupplier hideIfTrue) {
        services().onHideCrosshair(hideIfTrue);
    }

    public static void onRenderLevelStage(RenderStage stage, Consumer<LevelRenderContext> listener) {
        onRenderLevelStage(MsEvents.Priority.NORMAL, stage, listener);
    }

    public static void onRenderLevelStage(MsEvents.Priority priority, RenderStage stage,
                                          Consumer<LevelRenderContext> listener) {
        services().onRenderLevelStage(priority, stage, listener);
    }

    public static void onRenderHand(Consumer<RenderHandContext> listener) {
        services().onRenderHand(listener);
    }

    public static void onRenderPlayerPre(MsEvents.Priority priority, BiConsumer<Player, PlayerRenderer> listener) {
        services().onRenderPlayerPre(priority, listener);
    }

    public static void onRenderPlayerPost(MsEvents.Priority priority, BiConsumer<Player, PlayerRenderer> listener) {
        services().onRenderPlayerPost(priority, listener);
    }

    public static void onRenderContainerForeground(BiConsumer<AbstractContainerScreen<?>, GuiGraphics> listener) {
        services().onRenderContainerForeground(listener);
    }

    public static void onMouseScroll(DoublePredicate cancelIfHandled) {
        services().onMouseScroll(cancelIfHandled);
    }

    public static void onMouseButtonPre(MouseButtonListener listener) {
        services().onMouseButtonPre(listener);
    }

    public static void onInteractionKeyMapping(Consumer<InteractionTriggerContext> listener) {
        services().onInteractionKeyMapping(listener);
    }

    public static void onComputeFovModifier(FovModifierListener listener) {
        services().onComputeFovModifier(listener);
    }

    public static void onSoundEngineLoad(Runnable listener) {
        services().onSoundEngineLoad(listener);
    }

    public static void onPlaySound(Predicate<SoundInstance> muteIfTrue) {
        services().onPlaySound(muteIfTrue);
    }

    public static void onRegisterItemRenderers(Consumer<ItemRendererRegistrar> listener) {
        services().onRegisterItemRenderers(listener);
    }

    public static List<ClientTooltipComponent> gatherTooltipComponents(ItemStack stack,
                                                                       List<? extends FormattedText> textLines,
                                                                       int mouseX, int screenWidth, int screenHeight,
                                                                       Font font) {
        return services().gatherTooltipComponents(stack, textLines, mouseX, screenWidth, screenHeight, font);
    }

    @Nullable
    public static TooltipPreResult postTooltipPre(ItemStack stack, GuiGraphics graphics, int mouseX, int mouseY,
                                                  int screenWidth, int screenHeight, Font font,
                                                  List<ClientTooltipComponent> components) {
        return services().postTooltipPre(stack, graphics, mouseX, mouseY, screenWidth, screenHeight, font, components);
    }

    public static TooltipColorResult postTooltipColor(ItemStack stack, GuiGraphics graphics, int x, int y, Font font,
                                                      int background, int borderStart, int borderEnd,
                                                      List<ClientTooltipComponent> components) {
        return services().postTooltipColor(stack, graphics, x, y, font, background, borderStart, borderEnd, components);
    }
}
