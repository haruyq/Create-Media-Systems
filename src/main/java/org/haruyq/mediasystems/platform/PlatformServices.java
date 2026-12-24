package org.haruyq.mediasystems.platform;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/**
 * Loader-specific backend discovered via {@link java.util.ServiceLoader}.
 * Each loader module provides one implementation in {@code META-INF/services}.
 */
public interface PlatformServices {
    enum Loader {
        NEOFORGE,
        FORGE,
        FABRIC
    }

    Loader loader();

    boolean isClient();

    boolean isModLoaded(String modId);

    Path gameDir();

    Path configDir();

    @Nullable
    MinecraftServer currentServer();

    boolean canAxeWaxOff(ItemStack stack);

    @Nullable
    Block getUnwaxedBlock(Block block);

    <T> MsRegistry<T> createRegistry(ResourceKey<? extends Registry<T>> registryKey, String modId);

    MsBlockRegistry createBlockRegistry(String modId);

    MsItemRegistry createItemRegistry(String modId);

    MsConfig.Builder createConfigBuilder();

    MsAttachments.Backend attachments();

    MsItemData.Backend itemData();

    MsNetwork.Backend network();

    MsEvents.Backend events();

    void finishRegistration(List<String> legacyIds);

    void registerItemEnergy(Predicate<Item> filter, Function<ItemStack, MsEnergyStorage> factory);

    int getDynamicBlockLight(BlockGetter level, BlockPos pos);

    void setDynamicBlockLight(Level level, BlockPos pos, int light);

    CreativeModeTab.Builder creativeTabBuilder();
}
