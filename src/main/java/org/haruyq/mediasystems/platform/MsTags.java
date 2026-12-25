package org.haruyq.mediasystems.platform;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

/**
 * Loader-neutral conventional tags. On MC 1.21+ both NeoForge and Fabric standardize on the {@code c:} namespace;
 * MC 1.20.1 targets can swap namespace/paths here in one place.
 */
public final class MsTags {
    private MsTags() {
    }

    public static final class Blocks {
        public static final TagKey<Block> GLASS_BLOCKS = block("c", "glass_blocks");
        public static final TagKey<Block> GLASS_PANES = block("c", "glass_panes");
        public static final TagKey<Block> STORAGE_BLOCKS_IRON = block("c", "storage_blocks/iron");
        public static final TagKey<Block> STORAGE_BLOCKS_GOLD = block("c", "storage_blocks/gold");
        public static final TagKey<Block> STORAGE_BLOCKS_COPPER = block("c", "storage_blocks/copper");
        public static final TagKey<Block> STORAGE_BLOCKS_NETHERITE = block("c", "storage_blocks/netherite");

        private Blocks() {
        }

        private static TagKey<Block> block(String namespace, String path) {
            return TagKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(namespace, path));
        }
    }

    public static final class Items {
        public static final TagKey<Item> TOOLS_WRENCH = item("c", "tools/wrench");

        private Items() {
        }

        private static TagKey<Item> item(String namespace, String path) {
            return TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(namespace, path));
        }
    }
}
