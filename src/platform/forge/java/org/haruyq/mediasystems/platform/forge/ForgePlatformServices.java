package org.haruyq.mediasystems.platform.forge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import org.haruyq.mediasystems.MediaSystems;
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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.event.AttachCapabilitiesEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.server.ServerLifecycleHooks;

/** Forge 1.20.1 implementation of {@link PlatformServices}. */
public final class ForgePlatformServices implements PlatformServices {
    private static final List<DeferredRegister<?>> REGISTERED = new ArrayList<>();
    private static final ResourceLocation ITEM_ENERGY_CAP_ID = new ResourceLocation(MediaSystems.MOD_ID, "energy");
    private static volatile IEventBus modBus;

    private final Legacy120Attachments attachments = new Legacy120Attachments();
    private final Legacy120ItemData itemData = new Legacy120ItemData();
    private final ForgeNetwork network = new ForgeNetwork();
    private final ForgeEvents events = new ForgeEvents();

    public static void bind(IEventBus bus) {
        modBus = bus;
        ForgeEvents.registerBuiltinCallbacks();
    }

    public static IEventBus modBus() {
        if (modBus == null) {
            throw new IllegalStateException("ForgePlatformServices.bind() has not been called yet");
        }
        return modBus;
    }

    static <T> DeferredRegister<T> track(DeferredRegister<T> register) {
        synchronized (REGISTERED) {
            REGISTERED.add(register);
        }
        return register;
    }

    @Override
    public Loader loader() {
        return Loader.FORGE;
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
        return stack.canPerformAction(ToolActions.AXE_WAX_OFF);
    }

    @Override
    @Nullable
    public Block getUnwaxedBlock(Block block) {
        return HoneycombItem.WAX_OFF_BY_BLOCK.get().get(block);
    }

    @Override
    public <T> MsRegistry<T> createRegistry(ResourceKey<? extends Registry<T>> registryKey, String modId) {
        return new ForgeRegistries.Generic<>(registryKey, modId);
    }

    @Override
    public MsBlockRegistry createBlockRegistry(String modId) {
        return new ForgeRegistries.Blocks(modId);
    }

    @Override
    public MsItemRegistry createItemRegistry(String modId) {
        return new ForgeRegistries.Items(modId);
    }

    @Override
    public MsConfig.Builder createConfigBuilder() {
        return new ForgeConfig.BuilderImpl();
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
        IEventBus bus = modBus();
        List<DeferredRegister<?>> all;
        synchronized (REGISTERED) {
            all = List.copyOf(REGISTERED);
        }
        for (DeferredRegister<?> register : all) {
            register.register(bus);
        }
    }

    @Override
    public void registerItemEnergy(Predicate<Item> filter, Function<ItemStack, MsEnergyStorage> factory) {
        MinecraftForge.EVENT_BUS.addGenericListener(ItemStack.class, (AttachCapabilitiesEvent<ItemStack> event) -> {
            ItemStack stack = event.getObject();
            if (!filter.test(stack.getItem())) {
                return;
            }
            LazyOptional<IEnergyStorage> cap = LazyOptional.of(() -> {
                MsEnergyStorage storage = factory.apply(stack);
                return new IEnergyStorage() {
                    @Override public int receiveEnergy(int max, boolean simulate) { return storage.receiveEnergy(max, simulate); }
                    @Override public int extractEnergy(int max, boolean simulate) { return storage.extractEnergy(max, simulate); }
                    @Override public int getEnergyStored() { return storage.getEnergyStored(); }
                    @Override public int getMaxEnergyStored() { return storage.getMaxEnergyStored(); }
                    @Override public boolean canExtract() { return storage.canExtract(); }
                    @Override public boolean canReceive() { return storage.canReceive(); }
                };
            });
            event.addCapability(ITEM_ENERGY_CAP_ID, new ICapabilityProvider() {
                @Override
                public @NotNull <T> LazyOptional<T> getCapability(@NotNull Capability<T> capability, @Nullable Direction side) {
                    return capability == ForgeCapabilities.ENERGY ? cap.cast() : LazyOptional.empty();
                }
            });
            event.addListener(cap::invalidate);
        });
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
        return CreativeModeTab.builder();
    }
}
