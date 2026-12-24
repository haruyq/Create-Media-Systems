package org.haruyq.mediasystems.platform;

import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/** Static facade over the active loader's {@link PlatformServices} implementation. */
public final class MsPlatform {
    private static final PlatformServices SERVICES =
            ServiceLoader.load(PlatformServices.class, PlatformServices.class.getClassLoader())
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("No PlatformServices provider registered"));

    private MsPlatform() {
    }

    public static PlatformServices services() {
        return SERVICES;
    }

    public static PlatformServices.Loader loader() {
        return SERVICES.loader();
    }

    public static boolean isClient() {
        return SERVICES.isClient();
    }

    public static boolean isModLoaded(String modId) {
        return SERVICES.isModLoaded(modId);
    }

    public static Path gameDir() {
        return SERVICES.gameDir();
    }

    public static Path configDir() {
        return SERVICES.configDir();
    }

    @Nullable
    public static MinecraftServer currentServer() {
        return SERVICES.currentServer();
    }

    public static boolean canAxeWaxOff(ItemStack stack) {
        return SERVICES.canAxeWaxOff(stack);
    }

    @Nullable
    public static Block getUnwaxedBlock(Block block) {
        return SERVICES.getUnwaxedBlock(block);
    }

    public static void finishRegistration(List<String> legacyIds) {
        SERVICES.finishRegistration(legacyIds);
    }

    public static void registerItemEnergy(Predicate<Item> filter, Function<ItemStack, MsEnergyStorage> factory) {
        SERVICES.registerItemEnergy(filter, factory);
    }

    public static int getDynamicBlockLight(BlockGetter level, BlockPos pos) {
        return SERVICES.getDynamicBlockLight(level, pos);
    }

    public static void setDynamicBlockLight(Level level, BlockPos pos, int light) {
        SERVICES.setDynamicBlockLight(level, pos, light);
    }

    public static CreativeModeTab.Builder creativeTabBuilder() {
        return SERVICES.creativeTabBuilder();
    }
}
