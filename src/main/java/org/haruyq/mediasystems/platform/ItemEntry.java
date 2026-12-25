package org.haruyq.mediasystems.platform;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;

/** Loader-agnostic item registry handle (replaces NeoForge {@code DeferredItem}). */
public interface ItemEntry<I extends Item> extends RegistryEntry<I>, ItemLike {
    @Override
    default Item asItem() {
        return get();
    }

    default ItemStack toStack() {
        return new ItemStack(get());
    }

    default ItemStack toStack(int count) {
        return new ItemStack(get(), count);
    }
}
