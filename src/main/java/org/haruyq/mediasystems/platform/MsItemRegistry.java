package org.haruyq.mediasystems.platform;

import java.util.Collection;
import java.util.function.Supplier;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

/** Loader-agnostic item registry abstraction returning {@link ItemEntry}. */
public interface MsItemRegistry {
    <I extends Item> ItemEntry<I> register(String name, Supplier<I> factory);

    default ItemEntry<BlockItem> registerSimpleBlockItem(String name, Supplier<? extends Block> block) {
        return register(name, () -> new BlockItem(block.get(), new Item.Properties()));
    }

    default ItemEntry<BlockItem> registerSimpleBlockItem(BlockEntry<?> block) {
        return registerSimpleBlockItem(block.getId().getPath(), block);
    }

    void addAlias(ResourceLocation from, ResourceLocation to);

    Collection<? extends ItemEntry<? extends Item>> getEntries();

    static MsItemRegistry create(String modId) {
        return MsPlatform.services().createItemRegistry(modId);
    }
}
