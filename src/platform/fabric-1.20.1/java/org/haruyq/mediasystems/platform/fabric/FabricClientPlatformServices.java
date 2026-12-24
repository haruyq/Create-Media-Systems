package org.haruyq.mediasystems.platform.fabric;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoublePredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.client.WorldEvents;
import org.haruyq.mediasystems.platform.ClientPlatformServices;
import org.haruyq.mediasystems.platform.MsClientEvents;
import org.haruyq.mediasystems.platform.MsEvents;
import org.haruyq.mediasystems.platform.MsModels;
import org.haruyq.mediasystems.platform.fabric.mixin.FabricItemRendererAccessor;
import org.haruyq.mediasystems.platform.fabric.mixin.FabricLevelRendererAccessor;
import org.haruyq.mediasystems.platform.fabric.mixin.FabricSpriteContentsAccessor;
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
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.CommandContextBuilder;
import com.mojang.brigadier.context.ParsedArgument;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.BuiltinItemRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.CoreShaderRegistrationCallback;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.client.Camera;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColor;
import net.minecraft.client.color.item.ItemColor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.RandomSource;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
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

/** Fabric 1.20.1 implementation of {@link ClientPlatformServices}. */
public final class FabricClientPlatformServices implements ClientPlatformServices {
    private static final List<Runnable> CLIENT_SETUP = new ArrayList<>();
    private static final List<Consumer<Consumer<ModelResourceLocation>>> ADDITIONAL_MODELS = new ArrayList<>();
    private static final List<Consumer<Map<ModelResourceLocation, BakedModel>>> MODIFY_BAKING = new ArrayList<>();
    private static final List<Consumer<MsClientEvents.ShaderRegistrar>> SHADERS = new ArrayList<>();
    private static final List<MsClientEvents.GuiLayer> HUD_CROSSHAIR = new ArrayList<>();
    private static final List<MsClientEvents.GuiLayer> HUD_TOP = new ArrayList<>();
    private static final Map<MsClientEvents.RenderStage, List<FabricBridgeHooks.Client.Prioritized<Consumer<MsClientEvents.LevelRenderContext>>>>
            STAGE_LISTENERS = new EnumMap<>(MsClientEvents.RenderStage.class);
    private static final AtomicInteger RELOAD_LISTENER_ID = new AtomicInteger();

    static {
        for (MsClientEvents.RenderStage s : MsClientEvents.RenderStage.values()) {
            STAGE_LISTENERS.put(s, new ArrayList<>());
        }
    }

    static void initializeClient() {
        FabricClientNetwork.flushClientReceivers();

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> Legacy120DynamicLights.clear());
        ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> {
            ChunkPos pos = chunk.getPos();
            WorldEvents.chunkLoaded(pos.x, pos.z);
        });

        ModelLoadingPlugin.register(ctx -> {
            for (var listener : ADDITIONAL_MODELS) {
                listener.accept(mrl -> ctx.addModels(new ResourceLocation(mrl.getNamespace(), mrl.getPath())));
            }
            ctx.resolveModel().register(resolverCtx -> FabricObjModelLoader.tryResolve(resolverCtx.id()));
            ctx.modifyModelAfterBake().register((model, bakeCtx) -> {
                ResourceLocation id = bakeCtx.id();
                if (!(id instanceof ModelResourceLocation top)
                        || !MediaSystems.MOD_ID.equals(top.getNamespace())
                        || MODIFY_BAKING.isEmpty()) {
                    return model;
                }
                Map<ModelResourceLocation, BakedModel> single = new HashMap<>(2);
                single.put(top, model);
                for (var modifier : MODIFY_BAKING) {
                    modifier.accept(single);
                }
                return single.getOrDefault(top, model);
            });
        });

        CoreShaderRegistrationCallback.EVENT.register(ctx -> {
            MsClientEvents.ShaderRegistrar reg = (id, format, onLoaded) -> {
                try {
                    ctx.register(id, format, onLoaded);
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            };
            for (var listener : SHADERS) {
                listener.accept(reg);
            }
        });

        HudRenderCallback.EVENT.register((graphics, tickDelta) -> {
            MsClientEvents.Delta msDelta = runsNormally -> tickDelta;
            for (var layer : HUD_CROSSHAIR) {
                layer.render(graphics, msDelta);
            }
            for (var layer : HUD_TOP) {
                layer.render(graphics, msDelta);
            }
        });

        WorldRenderEvents.AFTER_ENTITIES.register(ctx -> {
            dispatchStage(MsClientEvents.RenderStage.AFTER_ENTITIES, ctx);
            dispatchStage(MsClientEvents.RenderStage.AFTER_BLOCK_ENTITIES, ctx);
        });
        WorldRenderEvents.AFTER_TRANSLUCENT.register(ctx ->
                dispatchStage(MsClientEvents.RenderStage.AFTER_TRANSLUCENT_BLOCKS, ctx));
        WorldRenderEvents.END.register(ctx ->
                dispatchStage(MsClientEvents.RenderStage.AFTER_LEVEL, ctx));

        for (Runnable task : CLIENT_SETUP) {
            task.run();
        }
    }

    private static void dispatchStage(MsClientEvents.RenderStage stage, WorldRenderContext ctx) {
        List<FabricBridgeHooks.Client.Prioritized<Consumer<MsClientEvents.LevelRenderContext>>> list =
                STAGE_LISTENERS.get(stage);
        if (list.isEmpty()) {
            return;
        }
        Matrix4f modelView = new Matrix4f(ctx.matrixStack().last().pose());
        MsClientEvents.LevelRenderContext msCtx = new MsClientEvents.LevelRenderContext() {
            @Override public MsClientEvents.RenderStage stage() { return stage; }
            @Override public PoseStack poseStack() { return ctx.matrixStack(); }
            @Override public Matrix4f projectionMatrix() { return ctx.projectionMatrix(); }
            @Override public Matrix4f modelViewMatrix() { return modelView; }
            @Override public Camera camera() { return ctx.camera(); }
            @Override public float partialTick(boolean runsNormally) { return ctx.tickDelta(); }
        };
        for (var entry : list) {
            entry.listener().accept(msCtx);
        }
    }

    @Override
    public void onClientSetup(Runnable listener) {
        CLIENT_SETUP.add(listener);
    }

    @Override
    public void onClientTickPre(Runnable listener) {
        ClientTickEvents.START_CLIENT_TICK.register(client -> listener.run());
    }

    @Override
    public void onClientTickPost(Runnable listener) {
        ClientTickEvents.END_CLIENT_TICK.register(client -> listener.run());
    }

    @Override
    public void onClientLoggingOut(Runnable listener) {
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> listener.run());
    }

    @Override
    public void onClientChunkUnload(Consumer<ChunkPos> listener) {
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) -> listener.accept(chunk.getPos()));
    }

    @Override
    public void onRegisterRenderers(Consumer<MsClientEvents.RendererRegistrar> listener) {
        listener.accept(new MsClientEvents.RendererRegistrar() {
            @Override
            public <T extends Entity> void registerEntity(EntityType<? extends T> type,
                                                          EntityRendererProvider<T> provider) {
                EntityRendererRegistry.register(type, provider);
            }

            @Override
            public <T extends BlockEntity> void registerBlockEntity(BlockEntityType<? extends T> type,
                                                                    BlockEntityRendererProvider<T> provider) {
                BlockEntityRenderers.register(type, provider);
            }
        });
    }

    @Override
    public void onAddPlayerLayers(Consumer<MsClientEvents.PlayerLayerContext> listener) {
        FabricBridgeHooks.Client.addPlayerLayers(listener);
    }

    @Override
    public void onRegisterAdditionalModels(Consumer<Consumer<ModelResourceLocation>> listener) {
        ADDITIONAL_MODELS.add(listener);
    }

    @Override
    public void onModifyBakingResult(Consumer<Map<ModelResourceLocation, BakedModel>> listener) {
        MODIFY_BAKING.add(listener);
    }

    @Override
    public void onRegisterShaders(Consumer<MsClientEvents.ShaderRegistrar> listener) {
        SHADERS.add(listener);
    }

    @Override
    public void onRegisterKeyMappings(Consumer<Consumer<KeyMapping>> listener) {
        listener.accept(KeyBindingHelper::registerKeyBinding);
    }

    @Override
    public KeyMapping createInGameKeyMapping(String name, InputConstants.Type type, int keyCode, String category) {
        return new KeyMapping(name, type, keyCode, category);
    }

    @Override
    public void onRegisterBlockColors(Consumer<MsClientEvents.BlockColorRegistrar> listener) {
        listener.accept((BlockColor color, Block... blocks) -> ColorProviderRegistry.BLOCK.register(color, blocks));
    }

    @Override
    public void onRegisterItemColors(Consumer<MsClientEvents.ItemColorRegistrar> listener) {
        listener.accept((ItemColor color, ItemLike... items) -> ColorProviderRegistry.ITEM.register(color, items));
    }

    @Override
    public void onRegisterClientReloadListeners(Consumer<Consumer<PreparableReloadListener>> listener) {
        listener.accept(reloadListener -> {
            ResourceLocation id = MediaSystems.id("client_reload_" + RELOAD_LISTENER_ID.getAndIncrement());
            ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                    new IdentifiableResourceReloadListener() {
                        @Override
                        public ResourceLocation getFabricId() {
                            return id;
                        }

                        @Override
                        public CompletableFuture<Void> reload(PreparationBarrier barrier, ResourceManager manager,
                                                              ProfilerFiller prepareProfiler,
                                                              ProfilerFiller applyProfiler,
                                                              Executor backgroundExecutor, Executor gameExecutor) {
                            return reloadListener.reload(barrier, manager, prepareProfiler, applyProfiler,
                                    backgroundExecutor, gameExecutor);
                        }
                    });
        });
    }

    @Override
    public void onRegisterClientCommands(Consumer<CommandDispatcher<CommandSourceStack>> listener) {
        ClientCommandRegistrationCallback.EVENT.register((fabricDispatcher, registryAccess) -> {
            CommandDispatcher<CommandSourceStack> temp = new CommandDispatcher<>();
            listener.accept(temp);
            for (CommandNode<CommandSourceStack> child : temp.getRoot().getChildren()) {
                if (child instanceof LiteralCommandNode<CommandSourceStack> lit) {
                    fabricDispatcher.register(adaptLiteral(lit));
                }
            }
        });
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> adaptLiteral(
            LiteralCommandNode<CommandSourceStack> node) {
        LiteralArgumentBuilder<FabricClientCommandSource> builder = ClientCommandManager.literal(node.getLiteral());
        adaptCommon(node, builder);
        return builder;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void adaptCommon(CommandNode<CommandSourceStack> source,
                                    ArgumentBuilder<FabricClientCommandSource, ?> target) {
        if (source.getCommand() != null) {
            target.executes(ctx -> {
                CommandContext<CommandSourceStack> adapted = adaptContext(ctx);
                return source.getCommand().run(adapted);
            });
        }
        for (CommandNode<CommandSourceStack> child : source.getChildren()) {
            if (child instanceof LiteralCommandNode<CommandSourceStack> lit) {
                target.then(adaptLiteral(lit));
            } else if (child instanceof ArgumentCommandNode<CommandSourceStack, ?> arg) {
                RequiredArgumentBuilder<FabricClientCommandSource, Object> ab =
                        ClientCommandManager.argument(arg.getName(), (com.mojang.brigadier.arguments.ArgumentType) arg.getType());
                if (arg.getCustomSuggestions() != null) {
                    ab.suggests((ctx, suggestionsBuilder) ->
                            arg.getCustomSuggestions().getSuggestions(adaptContext(ctx), suggestionsBuilder));
                }
                adaptCommon(arg, ab);
                target.then(ab);
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static CommandContext<CommandSourceStack> adaptContext(CommandContext<FabricClientCommandSource> ctx) {
        CommandContextBuilder<CommandSourceStack> builder = new CommandContextBuilder<>(
                new CommandDispatcher<>(), null, null, 0);
        try {
            var field = CommandContext.class.getDeclaredField("arguments");
            field.setAccessible(true);
            Map<String, ParsedArgument<FabricClientCommandSource, ?>> args =
                    (Map<String, ParsedArgument<FabricClientCommandSource, ?>>) field.get(ctx);
            for (var e : args.entrySet()) {
                builder.withArgument(e.getKey(), (ParsedArgument) e.getValue());
            }
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
        return builder.build(ctx.getInput());
    }

    @Override
    public void onRegisterGuiLayers(Consumer<MsClientEvents.GuiLayerRegistrar> listener) {
        listener.accept(new MsClientEvents.GuiLayerRegistrar() {
            @Override
            public void registerAboveCrosshair(ResourceLocation id, MsClientEvents.GuiLayer layer) {
                HUD_CROSSHAIR.add(layer);
            }

            @Override
            public void registerAboveAll(ResourceLocation id, MsClientEvents.GuiLayer layer) {
                HUD_TOP.add(layer);
            }
        });
    }

    @Override
    public void onHideCrosshair(BooleanSupplier hideIfTrue) {
        FabricBridgeHooks.Client.addHideCrosshair(hideIfTrue);
    }

    @Override
    public void onRenderLevelStage(MsEvents.Priority priority, MsClientEvents.RenderStage stage,
                                   Consumer<MsClientEvents.LevelRenderContext> listener) {
        List<FabricBridgeHooks.Client.Prioritized<Consumer<MsClientEvents.LevelRenderContext>>> list =
                STAGE_LISTENERS.get(stage);
        list.add(new FabricBridgeHooks.Client.Prioritized<>(priority, listener));
        list.sort(Comparator.comparingInt(p -> p.priority().ordinal()));
    }

    @Override
    public void onRenderHand(Consumer<MsClientEvents.RenderHandContext> listener) {
        FabricBridgeHooks.Client.addRenderHand(listener);
    }

    @Override
    public void onRenderPlayerPre(MsEvents.Priority priority, BiConsumer<Player, PlayerRenderer> listener) {
        FabricBridgeHooks.Client.addRenderPlayerPre(priority, listener);
    }

    @Override
    public void onRenderPlayerPost(MsEvents.Priority priority, BiConsumer<Player, PlayerRenderer> listener) {
        FabricBridgeHooks.Client.addRenderPlayerPost(priority, listener);
    }

    @Override
    public void onRenderContainerForeground(BiConsumer<AbstractContainerScreen<?>, GuiGraphics> listener) {
        FabricBridgeHooks.Client.addContainerForeground(listener);
    }

    @Override
    public void onMouseScroll(DoublePredicate cancelIfHandled) {
        FabricBridgeHooks.Client.addMouseScroll(cancelIfHandled);
    }

    @Override
    public void onMouseButtonPre(MsClientEvents.MouseButtonListener listener) {
        FabricBridgeHooks.Client.addMouseButtonPre(listener);
    }

    @Override
    public void onInteractionKeyMapping(Consumer<MsClientEvents.InteractionTriggerContext> listener) {
        FabricBridgeHooks.Client.addInteraction(listener);
    }

    @Override
    public void onComputeFovModifier(MsClientEvents.FovModifierListener listener) {
        FabricBridgeHooks.Client.addFovModifier(listener);
    }

    @Override
    public void onSoundEngineLoad(Runnable listener) {
        FabricBridgeHooks.Client.addSoundEngineLoad(listener);
    }

    @Override
    public void onPlaySound(Predicate<SoundInstance> muteIfTrue) {
        FabricBridgeHooks.Client.addPlaySound(muteIfTrue);
    }

    @Override
    public void onRegisterItemRenderers(Consumer<MsClientEvents.ItemRendererRegistrar> listener) {
        listener.accept(new MsClientEvents.ItemRendererRegistrar() {
            @Override
            public void register(Supplier<? extends BlockEntityWithoutLevelRenderer> renderer, Item... items) {
                Supplier<? extends BlockEntityWithoutLevelRenderer> made = Suppliers.memoize(renderer::get);
                BuiltinItemRendererRegistry.DynamicItemRenderer dynamic = (stack, mode, pose, buffers, light, overlay) ->
                        made.get().renderByItem(stack, mode, pose, buffers, light, overlay);
                for (Item item : items) {
                    BuiltinItemRendererRegistry.INSTANCE.register(item, dynamic);
                }
            }

            @Override
            public void registerWithHandTransform(Supplier<? extends BlockEntityWithoutLevelRenderer> renderer,
                                                  MsClientEvents.HandTransform transform, Item... items) {
                register(renderer, items);
                for (Item item : items) {
                    FabricBridgeHooks.Client.registerHandTransform(item, transform);
                }
            }
        });
    }

    @Override
    public List<ClientTooltipComponent> gatherTooltipComponents(ItemStack stack, List<? extends FormattedText> textLines,
                                                                int mouseX, int screenWidth, int screenHeight,
                                                                Font font) {
        List<ClientTooltipComponent> out = new ArrayList<>(textLines.size());
        Language lang = Language.getInstance();
        for (FormattedText line : textLines) {
            out.add(ClientTooltipComponent.create(lang.getVisualOrder(line)));
        }
        return out;
    }

    @Override
    public MsClientEvents.TooltipPreResult postTooltipPre(ItemStack stack, GuiGraphics graphics, int mouseX, int mouseY,
                                                          int screenWidth, int screenHeight, Font font,
                                                          List<ClientTooltipComponent> components) {
        return new MsClientEvents.TooltipPreResult(mouseX, mouseY, screenWidth, screenHeight, font);
    }

    @Override
    public MsClientEvents.TooltipColorResult postTooltipColor(ItemStack stack, GuiGraphics graphics, int x, int y,
                                                              Font font, int background, int borderStart,
                                                              int borderEnd, List<ClientTooltipComponent> components) {
        return new MsClientEvents.TooltipColorResult(background, borderStart, borderEnd);
    }

    @Override
    public List<BakedQuad> getQuads(BakedModel model, @Nullable BlockState state, @Nullable Direction side,
                                    RandomSource random) {
        return model.getQuads(state, side, random);
    }

    @Override
    public void renderModel(PoseStack.Pose pose, VertexConsumer consumer, @Nullable BlockState state, BakedModel model,
                            float r, float g, float b, int light, int overlay) {
        Minecraft.getInstance().getBlockRenderer().getModelRenderer()
                .renderModel(pose, consumer, state, model, r, g, b, light, overlay);
    }

    @Override
    public TextureAtlasSprite getParticleIcon(BakedModel model) {
        return model.getParticleIcon();
    }

    @Override
    @Nullable
    public BakedModel getCompositePart(BakedModel model, String partName) {
        return model instanceof FabricObjModelLoader.CompositeBakedModel composite ? composite.getPart(partName) : null;
    }

    @Override
    public BakedModel wrapWithIntData(BakedModel base, MsModels.IntDataProvider dataProvider,
                                      MsModels.IntQuadRemapper remapper) {
        return new IntDataModel(base, dataProvider, remapper);
    }

    @Override
    public boolean isTranslucent(BlockState state) {
        return ItemBlockRenderTypes.getChunkRenderType(state) == RenderType.translucent();
    }

    @Override
    public ModelResourceLocation standaloneModel(ResourceLocation id) {
        return new ModelResourceLocation(id, "standalone");
    }

    @Override
    public void renderModelLists(BakedModel model, ItemStack stack, int light, int overlay,
                                 PoseStack pose, VertexConsumer consumer) {
        ((FabricItemRendererAccessor) Minecraft.getInstance().getItemRenderer())
                .mediaSystems$renderModelLists(model, stack, light, overlay, pose, consumer);
    }

    @Override
    @Nullable
    public Frustum currentFrustum() {
        if (Minecraft.getInstance().levelRenderer instanceof FabricLevelRendererAccessor accessor) {
            Frustum f = accessor.mediaSystems$getCapturedFrustum();
            return f != null ? f : accessor.mediaSystems$getCullingFrustum();
        }
        return null;
    }

    @Override
    public boolean isStencilEnabled(RenderTarget target) {
        return false;
    }

    @Override
    public void enableStencil(RenderTarget target) {
    }

    @Override
    public NativeImage getOriginalImage(SpriteContents contents) {
        return ((FabricSpriteContentsAccessor) contents).mediaSystems$getOriginalImage();
    }

    private static final class IntDataModel extends ForwardingBakedModel {
        private final MsModels.IntDataProvider dataProvider;
        private final MsModels.IntQuadRemapper remapper;

        IntDataModel(BakedModel original, MsModels.IntDataProvider dataProvider, MsModels.IntQuadRemapper remapper) {
            this.wrapped = original;
            this.dataProvider = dataProvider;
            this.remapper = remapper;
        }

        @Override
        public boolean isVanillaAdapter() {
            return false;
        }

        @Override
        public void emitBlockQuads(BlockAndTintGetter blockView, BlockState state, BlockPos pos,
                                   Supplier<RandomSource> randomSupplier, RenderContext context) {
            Integer data = dataProvider.compute(blockView, pos, state);
            if (data == null) {
                super.emitBlockQuads(blockView, state, pos, randomSupplier, context);
                return;
            }
            var emitter = context.getEmitter();
            RandomSource rand = randomSupplier.get();
            for (Direction side : Direction.values()) {
                List<BakedQuad> base = wrapped.getQuads(state, side, rand);
                if (!base.isEmpty()) {
                    for (BakedQuad quad : remapper.remap(state, side, rand, data, base)) {
                        emitter.fromVanilla(quad, null, side);
                        emitter.emit();
                    }
                }
            }
            List<BakedQuad> general = wrapped.getQuads(state, null, rand);
            if (!general.isEmpty()) {
                for (BakedQuad quad : remapper.remap(state, null, rand, data, general)) {
                    emitter.fromVanilla(quad, null, null);
                    emitter.emit();
                }
            }
        }
    }
}
