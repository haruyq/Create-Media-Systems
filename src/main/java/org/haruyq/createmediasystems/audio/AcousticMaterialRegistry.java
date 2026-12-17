package org.haruyq.createmediasystems.audio;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.haruyq.createmediasystems.api.audio.client.AcousticMaterials.Material;
import org.haruyq.createmediasystems.blocks.soundproof.Soundproofing;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;

/**
 * Resolves 3-band acoustic absorption, transmission loss, and scattering for any {@link BlockState},
 * combining external mod overrides, CMS soundproof blocks, and vanilla/modded material classification.
 */
public final class AcousticMaterialRegistry {
    private record TagRule(TagKey<Block> tag, Material material) {}

    private static final Map<Block, Material> BLOCK_OVERRIDES = new ConcurrentHashMap<>();
    private static final List<TagRule> TAG_OVERRIDES = new CopyOnWriteArrayList<>();
    private static final Map<BlockState, Material> CACHE = new ConcurrentHashMap<>();

    private AcousticMaterialRegistry() {
    }

    public static void register(Block block, Material material) {
        BLOCK_OVERRIDES.put(block, material);
        CACHE.clear();
    }

    public static void register(TagKey<Block> tag, Material material) {
        TAG_OVERRIDES.add(new TagRule(tag, material));
        CACHE.clear();
    }

    public static Material of(BlockState state) {
        return CACHE.computeIfAbsent(state, AcousticMaterialRegistry::classify);
    }

    /** Clears dynamic resolution cache (keeps explicit registrations). */
    public static void clearCache() {
        CACHE.clear();
    }

    private static Material classify(BlockState state) {
        Block block = state.getBlock();
        Material direct = BLOCK_OVERRIDES.get(block);
        if (direct != null) {
            return direct;
        }
        for (int i = TAG_OVERRIDES.size() - 1; i >= 0; i--) {
            TagRule rule = TAG_OVERRIDES.get(i);
            if (state.is(rule.tag())) {
                return rule.material();
            }
        }
        if (state.is(Soundproofing.BLOCKS)) {
            return Material.SOUNDPROOF;
        }
        if (!state.getFluidState().isEmpty()) {
            return Material.WATER;
        }
        if (state.is(BlockTags.WOOL) || state.is(BlockTags.WOOL_CARPETS) || state.is(BlockTags.BEDS)
                || state.is(BlockTags.BANNERS) || block == Blocks.HAY_BLOCK || block == Blocks.MOSS_BLOCK
                || block == Blocks.MOSS_CARPET || block == Blocks.SPONGE || block == Blocks.WET_SPONGE) {
            return Material.WOOL;
        }
        if (state.is(BlockTags.LEAVES) || state.is(BlockTags.FLOWERS) || state.is(BlockTags.CROPS)
                || state.is(BlockTags.SAPLINGS) || state.is(BlockTags.REPLACEABLE_BY_TREES)) {
            return Material.FOLIAGE;
        }
        if (state.is(Tags.Blocks.GLASS_BLOCKS) || state.is(Tags.Blocks.GLASS_PANES) || state.is(BlockTags.ICE)) {
            return Material.GLASS;
        }
        if (state.is(BlockTags.PLANKS) || state.is(BlockTags.LOGS) || state.is(BlockTags.WOODEN_SLABS)
                || state.is(BlockTags.WOODEN_STAIRS) || state.is(BlockTags.WOODEN_DOORS)
                || state.is(BlockTags.WOODEN_TRAPDOORS) || state.is(BlockTags.WOODEN_FENCES)
                || state.is(BlockTags.FENCE_GATES) || block == Blocks.BOOKSHELF || block == Blocks.CHISELED_BOOKSHELF) {
            return block == Blocks.BOOKSHELF || block == Blocks.CHISELED_BOOKSHELF
                    ? new Material(0.18f, 0.34f, 0.45f, 9f, 14f, 20f, 0.75f)
                    : Material.WOOD;
        }
        if (state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(BlockTags.SNOW)
                || block == Blocks.GRASS_BLOCK || block == Blocks.GRAVEL || block == Blocks.CLAY
                || block == Blocks.MUD || block == Blocks.SOUL_SAND || block == Blocks.SOUL_SOIL) {
            return Material.SOIL;
        }
        if (state.is(Tags.Blocks.STORAGE_BLOCKS_IRON) || state.is(Tags.Blocks.STORAGE_BLOCKS_GOLD)
                || state.is(Tags.Blocks.STORAGE_BLOCKS_COPPER) || state.is(Tags.Blocks.STORAGE_BLOCKS_NETHERITE)
                || state.is(BlockTags.IRON_ORES) || block == Blocks.IRON_BARS || block == Blocks.IRON_DOOR
                || block == Blocks.IRON_TRAPDOOR || block == Blocks.ANVIL) {
            return Material.METAL;
        }
        String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
        if (path.contains("concrete") || path.contains("quartz") || path.contains("terracotta")
                || path.contains("marble") || path.contains("obsidian")) {
            return Material.CONCRETE;
        }
        if (path.contains("stone") || path.contains("brick") || path.contains("deepslate")
                || path.contains("basalt") || path.contains("granite") || path.contains("diorite")
                || path.contains("andesite") || path.contains("tuff") || path.contains("calcite")
                || path.contains("prismarine") || path.contains("blackstone")) {
            return Material.STONE;
        }
        if (path.contains("wool") || path.contains("carpet") || path.contains("cloth")
                || path.contains("curtain") || path.contains("cushion") || path.contains("fabric")) {
            return Material.WOOL;
        }
        if (path.contains("wood") || path.contains("plank") || path.contains("log") || path.contains("timber")) {
            return Material.WOOD;
        }
        if (path.contains("iron") || path.contains("steel") || path.contains("copper")
                || path.contains("brass") || path.contains("metal") || path.contains("truss")) {
            return Material.METAL;
        }
        return Material.DEFAULT;
    }
}
