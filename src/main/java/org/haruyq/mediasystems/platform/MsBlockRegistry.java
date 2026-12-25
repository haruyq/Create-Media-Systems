package org.haruyq.mediasystems.platform;

import java.util.Collection;
import java.util.function.Supplier;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;

/** Loader-agnostic block registry abstraction returning {@link BlockEntry}. */
public interface MsBlockRegistry {
    <B extends Block> BlockEntry<B> register(String name, Supplier<B> factory);

    void addAlias(ResourceLocation from, ResourceLocation to);

    Collection<? extends BlockEntry<? extends Block>> getEntries();

    static MsBlockRegistry create(String modId) {
        return MsPlatform.services().createBlockRegistry(modId);
    }
}
