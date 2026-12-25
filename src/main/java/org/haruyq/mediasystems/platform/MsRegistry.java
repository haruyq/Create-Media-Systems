package org.haruyq.mediasystems.platform;

import java.util.Collection;
import java.util.function.Function;
import java.util.function.Supplier;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

/** Loader-agnostic deferred registry abstraction. */
public interface MsRegistry<T> {
    <V extends T> RegistryEntry<V> register(String name, Supplier<V> factory);

    HolderEntry<T> register(String name, Function<ResourceLocation, T> factory);

    /** Registers a legacy world-migration alias where the loader supports it (1.21.1 NeoForge). */
    void addAlias(ResourceLocation from, ResourceLocation to);

    Collection<? extends RegistryEntry<? extends T>> getEntries();

    static <T> MsRegistry<T> create(ResourceKey<? extends Registry<T>> registryKey, String modId) {
        return MsPlatform.services().createRegistry(registryKey, modId);
    }
}
