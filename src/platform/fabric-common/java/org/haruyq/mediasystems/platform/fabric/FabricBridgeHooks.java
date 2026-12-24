package org.haruyq.mediasystems.platform.fabric;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoublePredicate;
import java.util.function.Predicate;

import org.haruyq.mediasystems.platform.MsClientEvents;
import org.haruyq.mediasystems.platform.MsEvents;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Shared listener registries bridging lightweight Fabric mixins to {@link MsEvents} and {@link MsClientEvents}.
 * Common hooks live directly here; client-only hooks live in nested {@link Client} so dedicated servers never load
 * client classes.
 */
public final class FabricBridgeHooks {
    private static final List<MsEvents.BlockPlaceListener> BLOCK_PLACED = new CopyOnWriteArrayList<>();
    private static final List<MsEvents.NeighborNotifyListener> NEIGHBOR_NOTIFY = new CopyOnWriteArrayList<>();

    private FabricBridgeHooks() {
    }

    public static void addBlockPlaced(MsEvents.BlockPlaceListener listener) {
        BLOCK_PLACED.add(listener);
    }

    public static void fireBlockPlaced(LevelAccessor level, BlockPos pos, BlockState state, @Nullable Entity entity) {
        for (MsEvents.BlockPlaceListener listener : BLOCK_PLACED) {
            listener.onPlace(level, pos, state, entity);
        }
    }

    public static void addNeighborNotify(MsEvents.NeighborNotifyListener listener) {
        NEIGHBOR_NOTIFY.add(listener);
    }

    public static void fireNeighborNotify(LevelAccessor level, BlockPos pos, BlockState state) {
        for (MsEvents.NeighborNotifyListener listener : NEIGHBOR_NOTIFY) {
            listener.onNotify(level, pos, state);
        }
    }

    /** Client-only mixin dispatch hooks. */
    public static final class Client {
        public record Prioritized<T>(MsEvents.Priority priority, T listener) {
        }

        public static final class InteractionResult {
            public boolean canceled;
            public boolean swingHand = true;
        }

        private static final List<DoublePredicate> MOUSE_SCROLL = new CopyOnWriteArrayList<>();
        private static final List<MsClientEvents.MouseButtonListener> MOUSE_BUTTON_PRE = new CopyOnWriteArrayList<>();
        private static final List<Consumer<MsClientEvents.InteractionTriggerContext>> INTERACTION = new CopyOnWriteArrayList<>();
        private static final List<Consumer<MsClientEvents.RenderHandContext>> RENDER_HAND = new CopyOnWriteArrayList<>();
        private static final List<Prioritized<BiConsumer<net.minecraft.world.entity.player.Player,
                net.minecraft.client.renderer.entity.player.PlayerRenderer>>> RENDER_PLAYER_PRE = new ArrayList<>();
        private static final List<Prioritized<BiConsumer<net.minecraft.world.entity.player.Player,
                net.minecraft.client.renderer.entity.player.PlayerRenderer>>> RENDER_PLAYER_POST = new ArrayList<>();
        private static final List<BooleanSupplier> HIDE_CROSSHAIR = new CopyOnWriteArrayList<>();
        private static final List<BiConsumer<net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>,
                net.minecraft.client.gui.GuiGraphics>> CONTAINER_FOREGROUND = new CopyOnWriteArrayList<>();
        private static final List<MsClientEvents.FovModifierListener> FOV_MODIFIER = new CopyOnWriteArrayList<>();
        private static final List<Runnable> SOUND_ENGINE_LOAD = new CopyOnWriteArrayList<>();
        private static final List<Predicate<net.minecraft.client.resources.sounds.SoundInstance>> PLAY_SOUND = new CopyOnWriteArrayList<>();
        private static final List<Consumer<MsClientEvents.PlayerLayerContext>> PLAYER_LAYERS = new CopyOnWriteArrayList<>();
        private static final Map<Item, MsClientEvents.HandTransform> HAND_TRANSFORMS = new HashMap<>();

        private Client() {
        }

        public static void addMouseScroll(DoublePredicate listener) { MOUSE_SCROLL.add(listener); }
        public static void addMouseButtonPre(MsClientEvents.MouseButtonListener listener) { MOUSE_BUTTON_PRE.add(listener); }
        public static void addInteraction(Consumer<MsClientEvents.InteractionTriggerContext> listener) { INTERACTION.add(listener); }
        public static void addRenderHand(Consumer<MsClientEvents.RenderHandContext> listener) { RENDER_HAND.add(listener); }
        public static void addHideCrosshair(BooleanSupplier listener) { HIDE_CROSSHAIR.add(listener); }
        public static void addContainerForeground(BiConsumer<net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>,
                net.minecraft.client.gui.GuiGraphics> listener) { CONTAINER_FOREGROUND.add(listener); }
        public static void addFovModifier(MsClientEvents.FovModifierListener listener) { FOV_MODIFIER.add(listener); }
        public static void addSoundEngineLoad(Runnable listener) { SOUND_ENGINE_LOAD.add(listener); }
        public static void addPlaySound(Predicate<net.minecraft.client.resources.sounds.SoundInstance> listener) { PLAY_SOUND.add(listener); }
        public static void addPlayerLayers(Consumer<MsClientEvents.PlayerLayerContext> listener) { PLAYER_LAYERS.add(listener); }
        public static void registerHandTransform(Item item, MsClientEvents.HandTransform transform) { HAND_TRANSFORMS.put(item, transform); }

        public static void addRenderPlayerPre(MsEvents.Priority priority,
                                              BiConsumer<net.minecraft.world.entity.player.Player,
                                                      net.minecraft.client.renderer.entity.player.PlayerRenderer> listener) {
            RENDER_PLAYER_PRE.add(new Prioritized<>(priority, listener));
            RENDER_PLAYER_PRE.sort(Comparator.comparingInt(p -> p.priority().ordinal()));
        }

        public static void addRenderPlayerPost(MsEvents.Priority priority,
                                               BiConsumer<net.minecraft.world.entity.player.Player,
                                                       net.minecraft.client.renderer.entity.player.PlayerRenderer> listener) {
            RENDER_PLAYER_POST.add(new Prioritized<>(priority, listener));
            RENDER_PLAYER_POST.sort(Comparator.comparingInt(p -> p.priority().ordinal()));
        }

        public static boolean fireMouseScroll(double deltaY) {
            for (DoublePredicate listener : MOUSE_SCROLL) {
                if (listener.test(deltaY)) {
                    return true;
                }
            }
            return false;
        }

        public static boolean fireMouseButtonPre(int button, int action, int modifiers) {
            for (MsClientEvents.MouseButtonListener listener : MOUSE_BUTTON_PRE) {
                if (listener.onMouseButton(button, action, modifiers)) {
                    return true;
                }
            }
            return false;
        }

        public static InteractionResult fireInteraction(boolean attack, boolean useItem) {
            InteractionResult result = new InteractionResult();
            MsClientEvents.InteractionTriggerContext ctx = new MsClientEvents.InteractionTriggerContext() {
                @Override public boolean isAttack() { return attack; }
                @Override public boolean isUseItem() { return useItem; }
                @Override public void cancel(boolean swingHand) {
                    result.canceled = true;
                    if (!swingHand) {
                        result.swingHand = false;
                    }
                }
            };
            for (Consumer<MsClientEvents.InteractionTriggerContext> listener : INTERACTION) {
                listener.accept(ctx);
                if (result.canceled) {
                    break;
                }
            }
            return result;
        }

        public static boolean fireRenderHand(net.minecraft.world.InteractionHand hand,
                                             net.minecraft.world.item.ItemStack stack,
                                             com.mojang.blaze3d.vertex.PoseStack pose,
                                             net.minecraft.client.renderer.MultiBufferSource buffers,
                                             int packedLight, float partialTick) {
            boolean[] canceled = {false};
            MsClientEvents.RenderHandContext ctx = new MsClientEvents.RenderHandContext() {
                @Override public net.minecraft.world.InteractionHand hand() { return hand; }
                @Override public net.minecraft.world.item.ItemStack itemStack() { return stack; }
                @Override public com.mojang.blaze3d.vertex.PoseStack poseStack() { return pose; }
                @Override public net.minecraft.client.renderer.MultiBufferSource buffers() { return buffers; }
                @Override public int packedLight() { return packedLight; }
                @Override public float partialTick() { return partialTick; }
                @Override public void cancel() { canceled[0] = true; }
            };
            for (Consumer<MsClientEvents.RenderHandContext> listener : RENDER_HAND) {
                listener.accept(ctx);
                if (canceled[0]) {
                    return true;
                }
            }
            return false;
        }

        public static void fireRenderPlayerPre(net.minecraft.world.entity.player.Player player,
                                               net.minecraft.client.renderer.entity.player.PlayerRenderer renderer) {
            for (var p : RENDER_PLAYER_PRE) {
                p.listener().accept(player, renderer);
            }
        }

        public static void fireRenderPlayerPost(net.minecraft.world.entity.player.Player player,
                                                net.minecraft.client.renderer.entity.player.PlayerRenderer renderer) {
            for (var p : RENDER_PLAYER_POST) {
                p.listener().accept(player, renderer);
            }
        }

        public static boolean shouldHideCrosshair() {
            for (BooleanSupplier predicate : HIDE_CROSSHAIR) {
                if (predicate.getAsBoolean()) {
                    return true;
                }
            }
            return false;
        }

        public static void fireContainerForeground(net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?> screen,
                                                   net.minecraft.client.gui.GuiGraphics graphics) {
            for (var listener : CONTAINER_FOREGROUND) {
                listener.accept(screen, graphics);
            }
        }

        public static float applyFovModifier(net.minecraft.world.entity.player.Player player, float fov) {
            float current = fov;
            for (MsClientEvents.FovModifierListener listener : FOV_MODIFIER) {
                current = listener.modify(player, current);
            }
            return current;
        }

        public static void fireSoundEngineLoad() {
            for (Runnable listener : SOUND_ENGINE_LOAD) {
                listener.run();
            }
        }

        public static boolean shouldMuteSound(net.minecraft.client.resources.sounds.SoundInstance sound) {
            for (var predicate : PLAY_SOUND) {
                if (predicate.test(sound)) {
                    return true;
                }
            }
            return false;
        }

        public static boolean hasHandTransform(net.minecraft.world.item.ItemStack stack) {
            return !stack.isEmpty() && HAND_TRANSFORMS.containsKey(stack.getItem());
        }

        public static boolean applyHandTransform(com.mojang.blaze3d.vertex.PoseStack pose,
                                                 net.minecraft.client.player.LocalPlayer player,
                                                 net.minecraft.world.entity.HumanoidArm arm,
                                                 net.minecraft.world.item.ItemStack stack,
                                                 float partial, float equip, float swing) {
            MsClientEvents.HandTransform transform = HAND_TRANSFORMS.get(stack.getItem());
            return transform != null && transform.apply(pose, player, arm, stack, partial, equip, swing);
        }

        public static void fireAddPlayerLayers(
                Map<net.minecraft.client.resources.PlayerSkin.Model, net.minecraft.client.renderer.entity.EntityRenderer<? extends net.minecraft.world.entity.player.Player>> renderers,
                net.minecraft.client.renderer.entity.EntityRendererProvider.Context context,
                BiConsumer<net.minecraft.client.renderer.entity.player.PlayerRenderer,
                        net.minecraft.client.renderer.entity.layers.RenderLayer<net.minecraft.client.player.AbstractClientPlayer,
                                net.minecraft.client.model.PlayerModel<net.minecraft.client.player.AbstractClientPlayer>>> layerAdder) {
            MsClientEvents.PlayerLayerContext ctx = new MsClientEvents.PlayerLayerContext() {
                @Override
                public Set<net.minecraft.client.resources.PlayerSkin.Model> skins() {
                    return renderers.keySet();
                }

                @Override
                @Nullable
                public net.minecraft.client.renderer.entity.player.PlayerRenderer skin(
                        net.minecraft.client.resources.PlayerSkin.Model skin) {
                    var r = renderers.get(skin);
                    return r instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer pr ? pr : null;
                }

                @Override
                public void addLayer(net.minecraft.client.renderer.entity.player.PlayerRenderer renderer,
                                     net.minecraft.client.renderer.entity.layers.RenderLayer<
                                             net.minecraft.client.player.AbstractClientPlayer,
                                             net.minecraft.client.model.PlayerModel<net.minecraft.client.player.AbstractClientPlayer>> layer) {
                    layerAdder.accept(renderer, layer);
                }

                @Override
                public net.minecraft.client.renderer.entity.EntityRendererProvider.Context context() {
                    return context;
                }
            };
            for (Consumer<MsClientEvents.PlayerLayerContext> listener : PLAYER_LAYERS) {
                listener.accept(ctx);
            }
        }
    }
}
