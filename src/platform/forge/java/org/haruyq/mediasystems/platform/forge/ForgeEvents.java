package org.haruyq.mediasystems.platform.forge;

import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

import org.haruyq.mediasystems.platform.MsEvents;
import org.haruyq.mediasystems.platform.legacy120.Legacy120Attachments;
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
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkWatchEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/** Forge 1.20.1 implementation of {@link MsEvents.Backend}. */
public final class ForgeEvents implements MsEvents.Backend {
    private static boolean builtinsRegistered;

    static synchronized void registerBuiltinCallbacks() {
        if (builtinsRegistered) {
            return;
        }
        builtinsRegistered = true;
        MinecraftForge.EVENT_BUS.addListener((ChunkWatchEvent.Watch event) ->
                Legacy120Attachments.syncChunkToPlayer(event.getPlayer(), event.getChunk()));
    }

    static EventPriority toForge(MsEvents.Priority priority) {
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
        MinecraftForge.EVENT_BUS.addListener(toForge(priority),
                (ServerAboutToStartEvent event) -> listener.accept(event.getServer()));
    }

    @Override
    public void onServerStopping(Consumer<MinecraftServer> listener) {
        MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent event) -> listener.accept(event.getServer()));
    }

    @Override
    public void onServerStopped(Consumer<MinecraftServer> listener) {
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> listener.accept(event.getServer()));
    }

    @Override
    public void onRegisterCommands(Consumer<CommandDispatcher<CommandSourceStack>> listener) {
        MinecraftForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> listener.accept(event.getDispatcher()));
    }

    @Override
    public void onServerTickPost(Consumer<MinecraftServer> listener) {
        MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) {
                listener.accept(event.getServer());
            }
        });
    }

    @Override
    public void onLevelTickPre(Consumer<Level> listener) {
        MinecraftForge.EVENT_BUS.addListener((TickEvent.LevelTickEvent event) -> {
            if (event.phase == TickEvent.Phase.START) {
                listener.accept(event.level);
            }
        });
    }

    @Override
    public void onLevelTickPost(Consumer<Level> listener) {
        MinecraftForge.EVENT_BUS.addListener((TickEvent.LevelTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) {
                listener.accept(event.level);
            }
        });
    }

    @Override
    public void onPlayerTickPost(Consumer<Player> listener) {
        MinecraftForge.EVENT_BUS.addListener((TickEvent.PlayerTickEvent event) -> {
            if (event.phase == TickEvent.Phase.END) {
                listener.accept(event.player);
            }
        });
    }

    @Override
    public void onPlayerLoggedIn(Consumer<Player> listener) {
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> listener.accept(event.getEntity()));
    }

    @Override
    public void onPlayerLoggedOut(Consumer<Player> listener) {
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> listener.accept(event.getEntity()));
    }

    @Override
    public void onPlayerChangedDimension(Consumer<Player> listener) {
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) ->
                listener.accept(event.getEntity()));
    }

    @Override
    public void onPlayerStartTracking(BiConsumer<Player, Entity> listener) {
        MinecraftForge.EVENT_BUS.addListener((PlayerEvent.StartTracking event) ->
                listener.accept(event.getEntity(), event.getTarget()));
    }

    @Override
    public void onEntityJoinLevel(BiPredicate<Entity, Level> cancelIfTrue) {
        MinecraftForge.EVENT_BUS.addListener((EntityJoinLevelEvent event) -> {
            if (cancelIfTrue.test(event.getEntity(), event.getLevel())) {
                event.setCanceled(true);
            }
        });
    }

    @Override
    public void onEntityLeaveLevel(BiConsumer<Entity, Level> listener) {
        MinecraftForge.EVENT_BUS.addListener((EntityLeaveLevelEvent event) ->
                listener.accept(event.getEntity(), event.getLevel()));
    }

    @Override
    public void onBlockPlaced(MsEvents.BlockPlaceListener listener) {
        MinecraftForge.EVENT_BUS.addListener((BlockEvent.EntityPlaceEvent event) ->
                listener.onPlace(event.getLevel(), event.getPos(), event.getPlacedBlock(), event.getEntity()));
    }

    @Override
    public void onNeighborNotify(MsEvents.NeighborNotifyListener listener) {
        MinecraftForge.EVENT_BUS.addListener((BlockEvent.NeighborNotifyEvent event) ->
                listener.onNotify(event.getLevel(), event.getPos(), event.getState()));
    }

    @Override
    public boolean fireBlockBreak(ServerLevel level, BlockPos pos, BlockState state, @Nullable Player player) {
        BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(level, pos, state, player);
        MinecraftForge.EVENT_BUS.post(event);
        return event.isCanceled();
    }
}
