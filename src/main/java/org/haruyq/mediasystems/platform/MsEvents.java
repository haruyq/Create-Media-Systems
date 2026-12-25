package org.haruyq.mediasystems.platform;

import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;

/** Loader-agnostic common/server event hooks. */
public final class MsEvents {
    public enum Priority {
        HIGHEST,
        HIGH,
        NORMAL,
        LOW,
        LOWEST
    }

    @FunctionalInterface
    public interface BlockPlaceListener {
        void onPlace(LevelAccessor level, BlockPos pos, BlockState state, @Nullable Entity entity);
    }

    @FunctionalInterface
    public interface NeighborNotifyListener {
        void onNotify(LevelAccessor level, BlockPos pos, BlockState state);
    }

    public interface Backend {
        void onServerAboutToStart(Priority priority, Consumer<MinecraftServer> listener);

        void onServerStopping(Consumer<MinecraftServer> listener);

        void onServerStopped(Consumer<MinecraftServer> listener);

        void onRegisterCommands(Consumer<CommandDispatcher<CommandSourceStack>> listener);

        void onServerTickPost(Consumer<MinecraftServer> listener);

        void onLevelTickPre(Consumer<Level> listener);

        void onLevelTickPost(Consumer<Level> listener);

        void onPlayerTickPost(Consumer<Player> listener);

        void onPlayerLoggedIn(Consumer<Player> listener);

        void onPlayerLoggedOut(Consumer<Player> listener);

        void onPlayerChangedDimension(Consumer<Player> listener);

        void onPlayerStartTracking(BiConsumer<Player, Entity> listener);

        void onEntityJoinLevel(BiPredicate<Entity, Level> cancelIfTrue);

        void onEntityLeaveLevel(BiConsumer<Entity, Level> listener);

        void onBlockPlaced(BlockPlaceListener listener);

        void onNeighborNotify(NeighborNotifyListener listener);

        /** Fires a block-break check event; returns {@code true} if canceled. */
        boolean fireBlockBreak(ServerLevel level, BlockPos pos, BlockState state, @Nullable Player player);
    }

    private MsEvents() {
    }

    private static Backend backend() {
        return MsPlatform.services().events();
    }

    public static void onServerAboutToStart(Consumer<MinecraftServer> listener) {
        onServerAboutToStart(Priority.NORMAL, listener);
    }

    public static void onServerAboutToStart(Priority priority, Consumer<MinecraftServer> listener) {
        backend().onServerAboutToStart(priority, listener);
    }

    public static void onServerStopping(Consumer<MinecraftServer> listener) {
        backend().onServerStopping(listener);
    }

    public static void onServerStopped(Consumer<MinecraftServer> listener) {
        backend().onServerStopped(listener);
    }

    public static void onRegisterCommands(Consumer<CommandDispatcher<CommandSourceStack>> listener) {
        backend().onRegisterCommands(listener);
    }

    public static void onServerTickPost(Consumer<MinecraftServer> listener) {
        backend().onServerTickPost(listener);
    }

    public static void onLevelTickPre(Consumer<Level> listener) {
        backend().onLevelTickPre(listener);
    }

    public static void onLevelTickPost(Consumer<Level> listener) {
        backend().onLevelTickPost(listener);
    }

    public static void onPlayerTickPost(Consumer<Player> listener) {
        backend().onPlayerTickPost(listener);
    }

    public static void onPlayerLoggedIn(Consumer<Player> listener) {
        backend().onPlayerLoggedIn(listener);
    }

    public static void onPlayerLoggedOut(Consumer<Player> listener) {
        backend().onPlayerLoggedOut(listener);
    }

    public static void onPlayerChangedDimension(Consumer<Player> listener) {
        backend().onPlayerChangedDimension(listener);
    }

    public static void onPlayerStartTracking(BiConsumer<Player, Entity> listener) {
        backend().onPlayerStartTracking(listener);
    }

    /** Listener returns {@code true} to cancel the entity joining the level. */
    public static void onEntityJoinLevel(BiPredicate<Entity, Level> cancelIfTrue) {
        backend().onEntityJoinLevel(cancelIfTrue);
    }

    public static void onEntityLeaveLevel(BiConsumer<Entity, Level> listener) {
        backend().onEntityLeaveLevel(listener);
    }

    public static void onBlockPlaced(BlockPlaceListener listener) {
        backend().onBlockPlaced(listener);
    }

    public static void onNeighborNotify(NeighborNotifyListener listener) {
        backend().onNeighborNotify(listener);
    }

    /** Fires a block-break check event; returns {@code true} if canceled. */
    public static boolean fireBlockBreak(ServerLevel level, BlockPos pos, BlockState state, @Nullable Player player) {
        return backend().fireBlockBreak(level, pos, state, player);
    }
}
