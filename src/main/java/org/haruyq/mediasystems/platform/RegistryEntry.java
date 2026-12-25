package org.haruyq.mediasystems.platform;

import java.util.function.Supplier;

import net.minecraft.resources.ResourceLocation;

/** Loader-agnostic handle to a registered object (replaces NeoForge {@code DeferredHolder}). */
public interface RegistryEntry<T> extends Supplier<T> {
    @Override
    T get();

    ResourceLocation getId();
}
