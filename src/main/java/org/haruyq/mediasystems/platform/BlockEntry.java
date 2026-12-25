package org.haruyq.mediasystems.platform;

import net.minecraft.world.item.Item;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.block.Block;

/** Loader-agnostic block registry handle (replaces NeoForge {@code DeferredBlock}). */
public interface BlockEntry<B extends Block> extends RegistryEntry<B>, ItemLike {
    @Override
    default Item asItem() {
        return get().asItem();
    }
}
