package org.haruyq.mediasystems.platform.forge;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoublePredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.haruyq.mediasystems.client.WorldEvents;
import org.haruyq.mediasystems.platform.ClientPlatformServices;
import org.haruyq.mediasystems.platform.MsClientEvents;
import org.haruyq.mediasystems.platform.MsEvents;
import org.haruyq.mediasystems.platform.MsModels;
import org.haruyq.mediasystems.platform.forge.mixin.ForgeItemRendererAccessor;
import org.haruyq.mediasystems.platform.forge.mixin.ForgeLevelRendererAccessor;
import org.haruyq.mediasystems.platform.forge.mixin.ForgeLivingEntityRendererAccessor;
import org.haruyq.mediasystems.platform.forge.mixin.ForgeSpriteContentsAccessor;
import org.haruyq.mediasystems.platform.legacy120.Legacy120DynamicLights;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import com.google.common.base.Suppliers;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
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
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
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
import net.minecraftforge.client.ForgeHooksClient;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ComputeFovModifierEvent;
import net.minecraftforge.client.event.ContainerScreenEvent;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.ModelEvent;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.client.event.RegisterClientReloadListenersEvent;
import net.minecraftforge.client.event.RegisterColorHandlersEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;
import net.minecraftforge.client.event.RenderHandEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.client.event.RenderTooltipEvent;
import net.minecraftforge.client.event.sound.PlaySoundEvent;
import net.minecraftforge.client.event.sound.SoundEngineLoadEvent;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.client.gui.overlay.VanillaGuiOverlay;
import net.minecraftforge.client.model.BakedModelWrapper;
import net.minecraftforge.client.model.CompositeModel;
import net.minecraftforge.client.model.data.ModelData;
import net.minecraftforge.client.model.data.ModelProperty;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/** Forge 1.20.1 implementation of {@link ClientPlatformServices}. */
public final class ForgeClientPlatformServices implements ClientPlatformServices {
    private static final Map<Item, IClientItemExtensions> CUSTOM_ITEM_EXTENSIONS = new ConcurrentHashMap<>();
    private static final List<ModelResourceLocation> STANDALONE_MODELS = new ArrayList<>();
    private static final List<Consumer<Map<ModelResourceLocation, BakedModel>>> MODIFY_BAKING = new ArrayList<>();
    private static boolean clientBuiltinsRegistered;

    @Nullable
    public static IClientItemExtensions itemExtensionFor(Item item) {
        return CUSTOM_ITEM_EXTENSIONS.get(item);
    }

    private static synchronized void ensureClientBuiltins() {
        if (clientBuiltinsRegistered) {
            return;
        }
        clientBuiltinsRegistered = true;
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) ->
                Legacy120DynamicLights.clear());
        MinecraftForge.EVENT_BUS.addListener((ChunkEvent.Load event) -> {
            if (event.getLevel().isClientSide()) {
                ChunkPos pos = event.getChunk().getPos();
                WorldEvents.chunkLoaded(pos.x, pos.z);
            }
        });
        ForgePlatformServices.modBus().addListener((ModelEvent.ModifyBakingResult event) -> {
            Map<ResourceLocation, BakedModel> raw = event.getModels();
            // Alias standalone models (registered as plain ResourceLocations) under their ModelResourceLocation keys.
            for (ModelResourceLocation mrl : STANDALONE_MODELS) {
                ResourceLocation plain = new ResourceLocation(mrl.getNamespace(), mrl.getPath());
                BakedModel baked = raw.get(plain);
                if (baked != null) {
                    raw.put(mrl, baked);
                }
            }
            if (!MODIFY_BAKING.isEmpty()) {
                Map<ModelResourceLocation, BakedModel> view = new ModelMapView(raw);
                for (Consumer<Map<ModelResourceLocation, BakedModel>> modifier : MODIFY_BAKING) {
                    modifier.accept(view);
                }
                // Keep plain-id alias in sync if any modifier wrapped a standalone model.
                for (ModelResourceLocation mrl : STANDALONE_MODELS) {
                    BakedModel updated = raw.get(mrl);
                    if (updated != null) {
                        raw.put(new ResourceLocation(mrl.getNamespace(), mrl.getPath()), updated);
                    }
                }
            }
        });
    }

    private static RenderLevelStageEvent.Stage toForgeStage(MsClientEvents.RenderStage stage) {
        return switch (stage) {
            case AFTER_ENTITIES -> RenderLevelStageEvent.Stage.AFTER_ENTITIES;
            case AFTER_BLOCK_ENTITIES -> RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES;
            case AFTER_TRANSLUCENT_BLOCKS -> RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS;
            case AFTER_LEVEL -> RenderLevelStageEvent.Stage.AFTER_LEVEL;
        };
    }

    @Override
    public void onClientSetup(Runnable listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((FMLClientSetupEvent event) -> event.enqueueWork(listener));
    }

    @Override
    public void onClientTickPre(Runnable listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase == TickEvent.Phase.START) {
                listener.run();
            }
        });
    }

    @Override
    public void onClientTickPost(Runnable listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) {
                listener.run();
            }
        });
    }

    @Override
    public void onClientLoggingOut(Runnable listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> listener.run());
    }

    @Override
    public void onClientChunkUnload(Consumer<ChunkPos> listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((ChunkEvent.Unload event) -> {
            if (event.getLevel().isClientSide()) {
                listener.accept(event.getChunk().getPos());
            }
        });
    }

    @Override
    public void onRegisterRenderers(Consumer<MsClientEvents.RendererRegistrar> listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((EntityRenderersEvent.RegisterRenderers event) ->
                listener.accept(new MsClientEvents.RendererRegistrar() {
                    @Override
                    public <T extends Entity> void registerEntity(EntityType<? extends T> type,
                                                                  EntityRendererProvider<T> provider) {
                        event.registerEntityRenderer(type, provider);
                    }

                    @Override
                    public <T extends BlockEntity> void registerBlockEntity(BlockEntityType<? extends T> type,
                                                                            BlockEntityRendererProvider<T> provider) {
                        event.registerBlockEntityRenderer(type, provider);
                    }
                }));
    }

    @Override
    @SuppressWarnings("unchecked")
    public void onAddPlayerLayers(Consumer<MsClientEvents.PlayerLayerContext> listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((EntityRenderersEvent.AddLayers event) ->
                listener.accept(new MsClientEvents.PlayerLayerContext() {
                    @Override
                    public Set<MsClientEvents.SkinModel> skins() {
                        Set<MsClientEvents.SkinModel> out = EnumSet.noneOf(MsClientEvents.SkinModel.class);
                        for (String name : event.getSkins()) {
                            out.add("slim".equals(name) ? MsClientEvents.SkinModel.SLIM : MsClientEvents.SkinModel.WIDE);
                        }
                        return out;
                    }

                    @Override
                    @Nullable
                    public PlayerRenderer skin(MsClientEvents.SkinModel skin) {
                        Object raw = event.getSkin(skin == MsClientEvents.SkinModel.SLIM ? "slim" : "default");
                        return raw instanceof PlayerRenderer pr ? pr : null;
                    }

                    @Override
                    public void addLayer(PlayerRenderer renderer,
                                         RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> layer) {
                        ((ForgeLivingEntityRendererAccessor<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>>) (Object) renderer)
                                .mediaSystems$addLayer(layer);
                    }

                    @Override
                    public EntityRendererProvider.Context context() {
                        return event.getContext();
                    }
                }));
    }

    @Override
    public void onRegisterAdditionalModels(Consumer<Consumer<ModelResourceLocation>> listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((ModelEvent.RegisterAdditional event) ->
                listener.accept(mrl -> {
                    if ("standalone".equals(mrl.getVariant())) {
                        STANDALONE_MODELS.add(mrl);
                        event.register(new ResourceLocation(mrl.getNamespace(), mrl.getPath()));
                    } else {
                        event.register(mrl);
                    }
                }));
    }

    @Override
    public void onModifyBakingResult(Consumer<Map<ModelResourceLocation, BakedModel>> listener) {
        ensureClientBuiltins();
        MODIFY_BAKING.add(listener);
    }

    @Override
    public void onRegisterShaders(Consumer<MsClientEvents.ShaderRegistrar> listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((RegisterShadersEvent event) ->
                listener.accept((id, format, onLoaded) -> {
                    try {
                        event.registerShader(new ShaderInstance(event.getResourceProvider(), id, format), onLoaded);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }));
    }

    @Override
    public void onRegisterKeyMappings(Consumer<Consumer<KeyMapping>> listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((RegisterKeyMappingsEvent event) ->
                listener.accept(event::register));
    }

    @Override
    public KeyMapping createInGameKeyMapping(String name, InputConstants.Type type, int keyCode, String category) {
        return new KeyMapping(name, KeyConflictContext.IN_GAME, type, keyCode, category);
    }

    @Override
    public void onRegisterBlockColors(Consumer<MsClientEvents.BlockColorRegistrar> listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((RegisterColorHandlersEvent.Block event) ->
                listener.accept((BlockColor color, Block... blocks) -> event.register(color, blocks)));
    }

    @Override
    public void onRegisterItemColors(Consumer<MsClientEvents.ItemColorRegistrar> listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((RegisterColorHandlersEvent.Item event) ->
                listener.accept((ItemColor color, ItemLike... items) -> event.register(color, items)));
    }

    @Override
    public void onRegisterClientReloadListeners(Consumer<Consumer<PreparableReloadListener>> listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((RegisterClientReloadListenersEvent event) ->
                listener.accept(event::registerReloadListener));
    }

    @Override
    public void onRegisterClientCommands(Consumer<CommandDispatcher<CommandSourceStack>> listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((RegisterClientCommandsEvent event) ->
                listener.accept(event.getDispatcher()));
    }

    @Override
    public void onRegisterGuiLayers(Consumer<MsClientEvents.GuiLayerRegistrar> listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((RegisterGuiOverlaysEvent event) ->
                listener.accept(new MsClientEvents.GuiLayerRegistrar() {
                    @Override
                    public void registerAboveCrosshair(ResourceLocation id, MsClientEvents.GuiLayer layer) {
                        event.registerAbove(VanillaGuiOverlay.CROSSHAIR.id(), id.getPath(),
                                (gui, graphics, partialTick, width, height) ->
                                        layer.render(graphics, runsNormally -> partialTick));
                    }

                    @Override
                    public void registerAboveAll(ResourceLocation id, MsClientEvents.GuiLayer layer) {
                        event.registerAboveAll(id.getPath(),
                                (gui, graphics, partialTick, width, height) ->
                                        layer.render(graphics, runsNormally -> partialTick));
                    }
                }));
    }

    @Override
    public void onHideCrosshair(BooleanSupplier hideIfTrue) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((RenderGuiOverlayEvent.Pre event) -> {
            if (event.getOverlay() == VanillaGuiOverlay.CROSSHAIR.type() && hideIfTrue.getAsBoolean()) {
                event.setCanceled(true);
            }
        });
    }

    @Override
    public void onRenderLevelStage(MsEvents.Priority priority, MsClientEvents.RenderStage stage,
                                   Consumer<MsClientEvents.LevelRenderContext> listener) {
        ensureClientBuiltins();
        RenderLevelStageEvent.Stage target = toForgeStage(stage);
        MinecraftForge.EVENT_BUS.addListener(ForgeEvents.toForge(priority), (RenderLevelStageEvent event) -> {
            if (event.getStage() != target) {
                return;
            }
            Matrix4f modelView = new Matrix4f(event.getPoseStack().last().pose());
            listener.accept(new MsClientEvents.LevelRenderContext() {
                @Override public MsClientEvents.RenderStage stage() { return stage; }
                @Override public PoseStack poseStack() { return event.getPoseStack(); }
                @Override public Matrix4f projectionMatrix() { return event.getProjectionMatrix(); }
                @Override public Matrix4f modelViewMatrix() { return modelView; }
                @Override public Camera camera() { return event.getCamera(); }
                @Override public float partialTick(boolean runsNormally) { return event.getPartialTick(); }
            });
        });
    }

    @Override
    public void onRenderHand(Consumer<MsClientEvents.RenderHandContext> listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((RenderHandEvent event) ->
                listener.accept(new MsClientEvents.RenderHandContext() {
                    @Override public InteractionHand hand() { return event.getHand(); }
                    @Override public ItemStack itemStack() { return event.getItemStack(); }
                    @Override public PoseStack poseStack() { return event.getPoseStack(); }
                    @Override public MultiBufferSource buffers() { return event.getMultiBufferSource(); }
                    @Override public int packedLight() { return event.getPackedLight(); }
                    @Override public float partialTick() { return event.getPartialTick(); }
                    @Override public void cancel() { event.setCanceled(true); }
                }));
    }

    @Override
    public void onRenderPlayerPre(MsEvents.Priority priority, BiConsumer<Player, PlayerRenderer> listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener(ForgeEvents.toForge(priority), (RenderPlayerEvent.Pre event) ->
                listener.accept(event.getEntity(), event.getRenderer()));
    }

    @Override
    public void onRenderPlayerPost(MsEvents.Priority priority, BiConsumer<Player, PlayerRenderer> listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener(ForgeEvents.toForge(priority), (RenderPlayerEvent.Post event) ->
                listener.accept(event.getEntity(), event.getRenderer()));
    }

    @Override
    public void onRenderContainerForeground(BiConsumer<AbstractContainerScreen<?>, GuiGraphics> listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((ContainerScreenEvent.Render.Foreground event) ->
                listener.accept(event.getContainerScreen(), event.getGuiGraphics()));
    }

    @Override
    public void onMouseScroll(DoublePredicate cancelIfHandled) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((InputEvent.MouseScrollingEvent event) -> {
            if (cancelIfHandled.test(event.getScrollDelta())) {
                event.setCanceled(true);
            }
        });
    }

    @Override
    public void onMouseButtonPre(MsClientEvents.MouseButtonListener listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((InputEvent.MouseButton.Pre event) -> {
            if (listener.onMouseButton(event.getButton(), event.getAction(), event.getModifiers())) {
                event.setCanceled(true);
            }
        });
    }

    @Override
    public void onInteractionKeyMapping(Consumer<MsClientEvents.InteractionTriggerContext> listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((InputEvent.InteractionKeyMappingTriggered event) ->
                listener.accept(new MsClientEvents.InteractionTriggerContext() {
                    @Override public boolean isAttack() { return event.isAttack(); }
                    @Override public boolean isUseItem() { return event.isUseItem(); }
                    @Override public void cancel(boolean swingHand) {
                        event.setCanceled(true);
                        event.setSwingHand(swingHand);
                    }
                }));
    }

    @Override
    public void onComputeFovModifier(MsClientEvents.FovModifierListener listener) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((ComputeFovModifierEvent event) ->
                event.setNewFovModifier(listener.modify(event.getPlayer(), event.getNewFovModifier())));
    }

    @Override
    public void onSoundEngineLoad(Runnable listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((SoundEngineLoadEvent event) -> listener.run());
    }

    @Override
    public void onPlaySound(Predicate<SoundInstance> muteIfTrue) {
        ensureClientBuiltins();
        MinecraftForge.EVENT_BUS.addListener((PlaySoundEvent event) -> {
            if (muteIfTrue.test(event.getSound())) {
                event.setSound(null);
            }
        });
    }

    @Override
    public void onRegisterItemRenderers(Consumer<MsClientEvents.ItemRendererRegistrar> listener) {
        ensureClientBuiltins();
        ForgePlatformServices.modBus().addListener((FMLClientSetupEvent event) -> event.enqueueWork(() ->
                listener.accept(new MsClientEvents.ItemRendererRegistrar() {
                    @Override
                    public void register(Supplier<? extends BlockEntityWithoutLevelRenderer> renderer, Item... items) {
                        Supplier<? extends BlockEntityWithoutLevelRenderer> made = Suppliers.memoize(renderer::get);
                        IClientItemExtensions ext = new IClientItemExtensions() {
                            @Override
                            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                                return made.get();
                            }
                        };
                        for (Item item : items) {
                            CUSTOM_ITEM_EXTENSIONS.put(item, ext);
                        }
                    }

                    @Override
                    public void registerWithHandTransform(Supplier<? extends BlockEntityWithoutLevelRenderer> renderer,
                                                          MsClientEvents.HandTransform transform, Item... items) {
                        Supplier<? extends BlockEntityWithoutLevelRenderer> made = Suppliers.memoize(renderer::get);
                        IClientItemExtensions ext = new IClientItemExtensions() {
                            @Override
                            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                                return made.get();
                            }

                            @Override
                            public boolean applyForgeHandTransform(PoseStack pose, LocalPlayer player, HumanoidArm arm,
                                                                   ItemStack held, float partial, float equip,
                                                                   float swing) {
                                return transform.apply(pose, player, arm, held, partial, equip, swing);
                            }
                        };
                        for (Item item : items) {
                            CUSTOM_ITEM_EXTENSIONS.put(item, ext);
                        }
                    }
                })));
    }

    @Override
    public List<ClientTooltipComponent> gatherTooltipComponents(ItemStack stack, List<? extends FormattedText> textLines,
                                                                int mouseX, int screenWidth, int screenHeight,
                                                                Font font) {
        return ForgeHooksClient.gatherTooltipComponents(stack, textLines, stack.getTooltipImage(), mouseX, screenWidth,
                screenHeight, font);
    }

    @Override
    @Nullable
    public MsClientEvents.TooltipPreResult postTooltipPre(ItemStack stack, GuiGraphics graphics, int mouseX, int mouseY,
                                                          int screenWidth, int screenHeight, Font font,
                                                          List<ClientTooltipComponent> components) {
        RenderTooltipEvent.Pre event = new RenderTooltipEvent.Pre(
                stack, graphics, mouseX, mouseY, screenWidth, screenHeight, font, components, null);
        if (MinecraftForge.EVENT_BUS.post(event)) {
            return null;
        }
        return new MsClientEvents.TooltipPreResult(
                event.getX(), event.getY(), event.getScreenWidth(), event.getScreenHeight(), event.getFont());
    }

    @Override
    public MsClientEvents.TooltipColorResult postTooltipColor(ItemStack stack, GuiGraphics graphics, int x, int y,
                                                              Font font, int background, int borderStart,
                                                              int borderEnd, List<ClientTooltipComponent> components) {
        RenderTooltipEvent.Color event = new RenderTooltipEvent.Color(
                stack, graphics, x, y, font, background, borderStart, borderEnd, components);
        MinecraftForge.EVENT_BUS.post(event);
        return new MsClientEvents.TooltipColorResult(
                event.getBackgroundStart(), event.getBorderStart(), event.getBorderEnd());
    }

    @Override
    public List<BakedQuad> getQuads(BakedModel model, @Nullable BlockState state, @Nullable Direction side,
                                    RandomSource random) {
        return model.getQuads(state, side, random, ModelData.EMPTY, null);
    }

    @Override
    public void renderModel(PoseStack.Pose pose, VertexConsumer consumer, @Nullable BlockState state, BakedModel model,
                            float r, float g, float b, int light, int overlay) {
        Minecraft.getInstance().getBlockRenderer().getModelRenderer().renderModel(
                pose, consumer, state, model, r, g, b, light, overlay, ModelData.EMPTY, null);
    }

    @Override
    public TextureAtlasSprite getParticleIcon(BakedModel model) {
        return model.getParticleIcon(ModelData.EMPTY);
    }

    @Override
    @Nullable
    public BakedModel getCompositePart(BakedModel model, String partName) {
        return model instanceof CompositeModel.Baked parts ? parts.getPart(partName) : null;
    }

    @Override
    public BakedModel wrapWithIntData(BakedModel base, MsModels.IntDataProvider dataProvider,
                                      MsModels.IntQuadRemapper remapper) {
        return new IntDataModel(base, dataProvider, remapper);
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean isTranslucent(BlockState state) {
        return ItemBlockRenderTypes.getRenderLayers(state).contains(RenderType.translucent());
    }

    @Override
    public ModelResourceLocation standaloneModel(ResourceLocation id) {
        return new ModelResourceLocation(id, "standalone");
    }

    @Override
    public void renderModelLists(BakedModel model, ItemStack stack, int light, int overlay,
                                 PoseStack pose, VertexConsumer consumer) {
        ((ForgeItemRendererAccessor) Minecraft.getInstance().getItemRenderer())
                .mediaSystems$renderModelLists(model, stack, light, overlay, pose, consumer);
    }

    @Override
    @Nullable
    public Frustum currentFrustum() {
        if (Minecraft.getInstance().levelRenderer instanceof ForgeLevelRendererAccessor accessor) {
            Frustum f = accessor.mediaSystems$getCapturedFrustum();
            return f != null ? f : accessor.mediaSystems$getCullingFrustum();
        }
        return null;
    }

    @Override
    public boolean isStencilEnabled(RenderTarget target) {
        return target.isStencilEnabled();
    }

    @Override
    public void enableStencil(RenderTarget target) {
        target.enableStencil();
    }

    @Override
    public NativeImage getOriginalImage(SpriteContents contents) {
        return ((ForgeSpriteContentsAccessor) contents).mediaSystems$getOriginalImage();
    }

    private static final class ModelMapView extends AbstractMap<ModelResourceLocation, BakedModel> {
        private final Map<ResourceLocation, BakedModel> backing;

        ModelMapView(Map<ResourceLocation, BakedModel> backing) {
            this.backing = backing;
        }

        @Override
        public BakedModel get(Object key) {
            return backing.get(key);
        }

        @Override
        public BakedModel put(ModelResourceLocation key, BakedModel value) {
            return backing.put(key, value);
        }

        @Override
        public Set<Entry<ModelResourceLocation, BakedModel>> entrySet() {
            Map<ModelResourceLocation, BakedModel> filtered = new HashMap<>();
            for (var e : backing.entrySet()) {
                if (e.getKey() instanceof ModelResourceLocation mrl) {
                    filtered.put(mrl, e.getValue());
                }
            }
            return filtered.entrySet();
        }
    }

    private static final class IntDataModel extends BakedModelWrapper<BakedModel> {
        private final ModelProperty<Integer> property = new ModelProperty<>();
        private final MsModels.IntDataProvider dataProvider;
        private final MsModels.IntQuadRemapper remapper;

        IntDataModel(BakedModel original, MsModels.IntDataProvider dataProvider, MsModels.IntQuadRemapper remapper) {
            super(original);
            this.dataProvider = dataProvider;
            this.remapper = remapper;
        }

        @Override
        public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData modelData) {
            Integer value = dataProvider.compute(level, pos, state);
            return value == null ? modelData : modelData.derive().with(property, value).build();
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand,
                                        ModelData extraData, @Nullable RenderType renderType) {
            List<BakedQuad> base = super.getQuads(state, side, rand, extraData, renderType);
            Integer value = extraData.get(property);
            if (value == null || base.isEmpty()) {
                return base;
            }
            return remapper.remap(state, side, rand, value, base);
        }
    }
}
