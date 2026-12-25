package org.haruyq.mediasystems.platform.fabric;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import org.haruyq.mediasystems.platform.MsAttachments;
import org.haruyq.mediasystems.platform.MsBlockRegistry;
import org.haruyq.mediasystems.platform.MsConfig;
import org.haruyq.mediasystems.platform.MsEnergyStorage;
import org.haruyq.mediasystems.platform.MsEvents;
import org.haruyq.mediasystems.platform.MsItemData;
import org.haruyq.mediasystems.platform.MsItemRegistry;
import org.haruyq.mediasystems.platform.MsNetwork;
import org.haruyq.mediasystems.platform.MsRegistry;
import org.haruyq.mediasystems.platform.PlatformServices;
import org.haruyq.mediasystems.platform.legacy120.Legacy120Attachments;
import org.haruyq.mediasystems.platform.legacy120.Legacy120DynamicLights;
import org.haruyq.mediasystems.platform.legacy120.Legacy120ItemData;
import org.jetbrains.annotations.Nullable;

import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

/** Fabric 1.20.1 implementation of {@link PlatformServices}. */
public final class FabricPlatformServices implements PlatformServices {
    private static volatile MinecraftServer currentServer;
    private static boolean serverHooksRegistered;

    private final Legacy120Attachments attachments = new Legacy120Attachments();
    private final Legacy120ItemData itemData = new Legacy120ItemData();
    private final FabricNetwork network = new FabricNetwork();
    private final FabricEvents events = new FabricEvents();

    public FabricPlatformServices() {
    }

    static synchronized void ensureServerTracking() {
        if (serverHooksRegistered) {
            return;
        }
        serverHooksRegistered = true;
        ServerLifecycleEvents.SERVER_STARTING.register(server -> currentServer = server);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            if (currentServer == server) {
                currentServer = null;
            }
        });
    }

    @Override
    public Loader loader() {
        return Loader.FABRIC;
    }

    @Override
    public boolean isClient() {
        return FabricLoader.getInstance().getEnvironmentType() == EnvType.CLIENT;
    }

    @Override
    public boolean isModLoaded(String modId) {
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    @Override
    public Path gameDir() {
        return FabricLoader.getInstance().getGameDir();
    }

    @Override
    public Path configDir() {
        return FabricLoader.getInstance().getConfigDir();
    }

    @Override
    @Nullable
    public MinecraftServer currentServer() {
        return currentServer;
    }

    @Override
    public boolean canAxeWaxOff(ItemStack stack) {
        return stack.getItem() instanceof AxeItem;
    }

    @Override
    @Nullable
    public Block getUnwaxedBlock(Block block) {
        return HoneycombItem.WAX_OFF_BY_BLOCK.get().get(block);
    }

    @Override
    public <T> MsRegistry<T> createRegistry(ResourceKey<? extends Registry<T>> registryKey, String modId) {
        return new FabricRegistries.Generic<>(registryKey, modId);
    }

    @Override
    public MsBlockRegistry createBlockRegistry(String modId) {
        return new FabricRegistries.Blocks(modId);
    }

    @Override
    public MsItemRegistry createItemRegistry(String modId) {
        return new FabricRegistries.Items(modId);
    }

    @Override
    public MsConfig.Builder createConfigBuilder() {
        return new FabricConfig.BuilderImpl();
    }

    @Override
    public MsAttachments.Backend attachments() {
        return attachments;
    }

    @Override
    public MsItemData.Backend itemData() {
        return itemData;
    }

    @Override
    public MsNetwork.Backend network() {
        return network;
    }

    @Override
    public MsEvents.Backend events() {
        return events;
    }

    @Override
    public void finishRegistration(List<String> legacyIds) {
        FabricRegistries.registerAll();
    }

    @Override
    public void registerItemEnergy(Predicate<Item> filter, Function<ItemStack, MsEnergyStorage> factory) {
        // Internal ChargeableItem storage operates via MsItemData on all loaders.
    }

    @Override
    public int getDynamicBlockLight(BlockGetter level, BlockPos pos) {
        return Legacy120DynamicLights.get(level, pos);
    }

    @Override
    public void setDynamicBlockLight(Level level, BlockPos pos, int light) {
        Legacy120DynamicLights.set(level, pos, light);
    }

    @Override
    public CreativeModeTab.Builder creativeTabBuilder() {
        return FabricItemGroup.builder();
    }
}
