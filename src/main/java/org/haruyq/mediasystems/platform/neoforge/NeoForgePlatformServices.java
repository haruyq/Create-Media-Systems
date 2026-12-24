package org.haruyq.mediasystems.platform.neoforge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.haruyq.mediasystems.platform.MsAttachments;
import org.haruyq.mediasystems.platform.MsBlockRegistry;
import org.haruyq.mediasystems.platform.MsConfig;
import org.haruyq.mediasystems.platform.MsItemData;
import org.haruyq.mediasystems.platform.MsItemRegistry;
import org.haruyq.mediasystems.platform.MsNetwork;
import org.haruyq.mediasystems.platform.MsRegistry;
import org.haruyq.mediasystems.platform.PlatformServices;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.DataMapHooks;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** NeoForge 1.21.1 implementation of {@link PlatformServices}. */
public final class NeoForgePlatformServices implements PlatformServices {
    private static volatile IEventBus modBus;
    private static volatile ModContainer modContainer;
    private static final List<DeferredRegister<?>> REGISTERED = new ArrayList<>();
    private final NeoForgeAttachments attachments = new NeoForgeAttachments();
    private final NeoForgeItemData itemData = new NeoForgeItemData();
    private final NeoForgeNetwork network = new NeoForgeNetwork();

    public static void bind(IEventBus bus, ModContainer container) {
        modBus = bus;
        modContainer = container;
    }

    public static IEventBus modBus() {
        if (modBus == null) {
            throw new IllegalStateException("NeoForgePlatformServices.bind() has not been called yet");
        }
        return modBus;
    }

    public static ModContainer modContainer() {
        if (modContainer == null) {
            throw new IllegalStateException("NeoForgePlatformServices.bind() has not been called yet");
        }
        return modContainer;
    }

    static <T extends DeferredRegister<?>> T track(T register) {
        synchronized (REGISTERED) {
            REGISTERED.add(register);
        }
        return register;
    }

    /**
     * Registers all tracked NeoForge {@link DeferredRegister}s onto {@code bus}, adding legacy namespace aliases
     * so 1.21.1 NeoForge worlds from {@code create_media_systems} and {@code disksb} migrate seamlessly.
     */
    public static void registerAll(IEventBus bus, List<String> legacyIds, DeferredRegister<?>... extras) {
        List<DeferredRegister<?>> all = new ArrayList<>();
        synchronized (REGISTERED) {
            all.addAll(REGISTERED);
        }
        for (DeferredRegister<?> extra : extras) {
            if (!all.contains(extra)) {
                all.add(extra);
            }
        }
        for (DeferredRegister<?> register : all) {
            for (DeferredHolder<?, ?> entry : register.getEntries()) {
                for (String legacyNs : legacyIds) {
                    register.addAlias(ResourceLocation.fromNamespaceAndPath(legacyNs, entry.getId().getPath()),
                            entry.getId());
                }
            }
            register.register(bus);
        }
    }

    @Override
    public Loader loader() {
        return Loader.NEOFORGE;
    }

    @Override
    public boolean isClient() {
        try {
            return FMLEnvironment.dist == Dist.CLIENT;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public boolean isModLoaded(String modId) {
        ModList list = ModList.get();
        return list != null && list.isLoaded(modId);
    }

    @Override
    public Path gameDir() {
        Path dir = FMLPaths.GAMEDIR.get();
        return dir != null ? dir : Path.of(".");
    }

    @Override
    public Path configDir() {
        Path dir = FMLPaths.CONFIGDIR.get();
        return dir != null ? dir : Path.of("config");
    }

    @Override
    @Nullable
    public MinecraftServer currentServer() {
        return ServerLifecycleHooks.getCurrentServer();
    }

    @Override
    public boolean canAxeWaxOff(ItemStack stack) {
        return stack.canPerformAction(ItemAbilities.AXE_WAX_OFF);
    }

    @Override
    @Nullable
    public Block getUnwaxedBlock(Block block) {
        return DataMapHooks.getBlockUnwaxed(block);
    }

    @Override
    public <T> MsRegistry<T> createRegistry(ResourceKey<? extends Registry<T>> registryKey, String modId) {
        return new NeoForgeRegistries.Generic<>(registryKey, modId);
    }

    @Override
    public MsBlockRegistry createBlockRegistry(String modId) {
        return new NeoForgeRegistries.Blocks(modId);
    }

    @Override
    public MsItemRegistry createItemRegistry(String modId) {
        return new NeoForgeRegistries.Items(modId);
    }

    @Override
    public MsConfig.Builder createConfigBuilder() {
        return new NeoForgeConfig.BuilderImpl();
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
}
