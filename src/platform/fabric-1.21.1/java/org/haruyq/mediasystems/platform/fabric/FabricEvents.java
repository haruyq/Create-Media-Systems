package org.haruyq.mediasystems.platform.fabric;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

import org.haruyq.mediasystems.items.launcher.DiscLauncherItem;
import org.haruyq.mediasystems.lighting.LightingLinkItem;
import org.haruyq.mediasystems.platform.MsEvents;
import org.jetbrains.annotations.Nullable;

import com.mojang.brigadier.CommandDispatcher;

import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** Fabric 1.21.1 implementation of {@link MsEvents.Backend}. */
public final class FabricEvents implements MsEvents.Backend {
    private record Prioritized<T>(MsEvents.Priority priority, T listener) {
    }

    private static final List<Prioritized<Consumer<MinecraftServer>>> SERVER_STARTING = new ArrayList<>();
    private static boolean serverStartingRegistered;

    static void registerBuiltinCallbacks() {
        // Equivalent of NeoForge DiscLauncherItem#onLeftClickEntity returning true.
        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) ->
                player.getMainHandItem().getItem() instanceof DiscLauncherItem
                        ? InteractionResult.FAIL : InteractionResult.PASS);
        // Equivalent of NeoForge LightingLinkItem#onItemUseFirst running before block interactions.
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            ItemStack stack = player.getItemInHand(hand);
            if (stack.getItem() instanceof LightingLinkItem linkItem) {
                return linkItem.onItemUseFirst(stack, new UseOnContext(world, player, hand, stack, hitResult));
            }
            return InteractionResult.PASS;
        });
    }

    @Override
    public void onServerAboutToStart(MsEvents.Priority priority, Consumer<MinecraftServer> listener) {
        synchronized (SERVER_STARTING) {
            SERVER_STARTING.add(new Prioritized<>(priority, listener));
            SERVER_STARTING.sort(Comparator.comparingInt(p -> p.priority().ordinal()));
            if (!serverStartingRegistered) {
                serverStartingRegistered = true;
                ServerLifecycleEvents.SERVER_STARTING.register(server -> {
                    List<Prioritized<Consumer<MinecraftServer>>> snapshot;
                    synchronized (SERVER_STARTING) {
                        snapshot = List.copyOf(SERVER_STARTING);
                    }
                    for (var entry : snapshot) {
                        entry.listener().accept(server);
                    }
                });
            }
        }
    }

    @Override
    public void onServerStopping(Consumer<MinecraftServer> listener) {
        ServerLifecycleEvents.SERVER_STOPPING.register(listener::accept);
    }

    @Override
    public void onServerStopped(Consumer<MinecraftServer> listener) {
        ServerLifecycleEvents.SERVER_STOPPED.register(listener::accept);
    }

    @Override
    public void onRegisterCommands(Consumer<CommandDispatcher<CommandSourceStack>> listener) {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                listener.accept(dispatcher));
    }

    @Override
    public void onServerTickPost(Consumer<MinecraftServer> listener) {
        ServerTickEvents.END_SERVER_TICK.register(listener::accept);
    }

    @Override
    public void onLevelTickPre(Consumer<Level> listener) {
        ServerTickEvents.START_WORLD_TICK.register(listener::accept);
    }

    @Override
    public void onLevelTickPost(Consumer<Level> listener) {
        ServerTickEvents.END_WORLD_TICK.register(listener::accept);
    }

    @Override
    public void onPlayerTickPost(Consumer<Player> listener) {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                listener.accept(player);
            }
        });
    }

    @Override
    public void onPlayerLoggedIn(Consumer<Player> listener) {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> listener.accept(handler.getPlayer()));
    }

    @Override
    public void onPlayerLoggedOut(Consumer<Player> listener) {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> listener.accept(handler.getPlayer()));
    }

    @Override
    public void onPlayerChangedDimension(Consumer<Player> listener) {
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) ->
                listener.accept(player));
    }

    @Override
    public void onPlayerStartTracking(BiConsumer<Player, Entity> listener) {
        EntityTrackingEvents.START_TRACKING.register((tracked, player) -> listener.accept(player, tracked));
    }

    @Override
    public void onEntityJoinLevel(BiPredicate<Entity, Level> cancelIfTrue) {
        ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            if (cancelIfTrue.test(entity, world)) {
                entity.discard();
            }
        });
    }

    @Override
    public void onEntityLeaveLevel(BiConsumer<Entity, Level> listener) {
        ServerEntityEvents.ENTITY_UNLOAD.register(listener::accept);
    }

    @Override
    public void onBlockPlaced(MsEvents.BlockPlaceListener listener) {
        FabricBridgeHooks.addBlockPlaced(listener);
    }

    @Override
    public void onNeighborNotify(MsEvents.NeighborNotifyListener listener) {
        FabricBridgeHooks.addNeighborNotify(listener);
    }

    @Override
    public boolean fireBlockBreak(ServerLevel level, BlockPos pos, BlockState state, @Nullable Player player) {
        if (player == null) {
            return false;
        }
        return !PlayerBlockBreakEvents.BEFORE.invoker()
                .beforeBlockBreak(level, player, pos, state, level.getBlockEntity(pos));
    }
}
