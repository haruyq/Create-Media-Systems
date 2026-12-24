package org.haruyq.mediasystems.platform.neoforge;

import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

import org.haruyq.mediasystems.platform.MsEvents;
import org.jetbrains.annotations.Nullable;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** NeoForge 1.21.1 implementation of {@link MsEvents.Backend}. */
public final class NeoForgeEvents implements MsEvents.Backend {
    static EventPriority toNeoForge(MsEvents.Priority priority) {
        return switch (priority) {
            case HIGHEST -> EventPriority.HIGHEST;
            case HIGH -> EventPriority.HIGH;
            case NORMAL -> EventPriority.NORMAL;
            case LOW -> EventPriority.LOW;
            case LOWEST -> EventPriority.LOWEST;
        };
    }

    @Override
    public void onServerAboutToStart(MsEvents.Priority priority, Consumer<MinecraftServer> listener) {
        NeoForge.EVENT_BUS.addListener(toNeoForge(priority),
                (ServerAboutToStartEvent event) -> listener.accept(event.getServer()));
    }

    @Override
    public void onServerStopping(Consumer<MinecraftServer> listener) {
        NeoForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> listener.accept(event.getServer()));
    }

    @Override
    public void onServerStopped(Consumer<MinecraftServer> listener) {
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> listener.accept(event.getServer()));
    }

    @Override
    public void onRegisterCommands(Consumer<CommandDispatcher<CommandSourceStack>> listener) {
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> listener.accept(event.getDispatcher()));
    }

    @Override
    public void onServerTickPost(Consumer<MinecraftServer> listener) {
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> listener.accept(event.getServer()));
    }

    @Override
    public void onLevelTickPre(Consumer<Level> listener) {
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Pre event) -> listener.accept(event.getLevel()));
    }

    @Override
    public void onLevelTickPost(Consumer<Level> listener) {
        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> listener.accept(event.getLevel()));
    }

    @Override
    public void onPlayerTickPost(Consumer<Player> listener) {
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post event) -> listener.accept(event.getEntity()));
    }

    @Override
    public void onPlayerLoggedIn(Consumer<Player> listener) {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> listener.accept(event.getEntity()));
    }

    @Override
    public void onPlayerLoggedOut(Consumer<Player> listener) {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> listener.accept(event.getEntity()));
    }

    @Override
    public void onPlayerChangedDimension(Consumer<Player> listener) {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) ->
                listener.accept(event.getEntity()));
    }

    @Override
    public void onPlayerStartTracking(BiConsumer<Player, Entity> listener) {
        NeoForge.EVENT_BUS.addListener((PlayerEvent.StartTracking event) ->
                listener.accept(event.getEntity(), event.getTarget()));
    }

    @Override
    public void onEntityJoinLevel(BiPredicate<Entity, Level> cancelIfTrue) {
        NeoForge.EVENT_BUS.addListener((EntityJoinLevelEvent event) -> {
            if (cancelIfTrue.test(event.getEntity(), event.getLevel())) {
                event.setCanceled(true);
            }
        });
    }

    @Override
    public void onEntityLeaveLevel(BiConsumer<Entity, Level> listener) {
        NeoForge.EVENT_BUS.addListener((EntityLeaveLevelEvent event) ->
                listener.accept(event.getEntity(), event.getLevel()));
    }

    @Override
    public void onBlockPlaced(MsEvents.BlockPlaceListener listener) {
        NeoForge.EVENT_BUS.addListener((BlockEvent.EntityPlaceEvent event) ->
                listener.onPlace(event.getLevel(), event.getPos(), event.getPlacedBlock(), event.getEntity()));
    }

    @Override
    public void onNeighborNotify(MsEvents.NeighborNotifyListener listener) {
        NeoForge.EVENT_BUS.addListener((BlockEvent.NeighborNotifyEvent event) ->
                listener.onNotify(event.getLevel(), event.getPos(), event.getState()));
    }

    @Override
    public boolean fireBlockBreak(ServerLevel level, BlockPos pos, BlockState state, @Nullable Player player) {
        BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(level, pos, state, player);
        NeoForge.EVENT_BUS.post(event);
        return event.isCanceled();
    }
}
