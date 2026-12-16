package org.haruyq.createmediasystems.blocks.speaker.model301v;

import static org.haruyq.createmediasystems.CreateMediaSystems.BLOCKS;
import static org.haruyq.createmediasystems.CreateMediaSystems.ITEMS;

import org.haruyq.createmediasystems.Feature;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;

/** The BOZE 301V, a speaker that hangs under a ceiling or stands (see Speaker301vBlock). Its block entity is the speaker's. */
public final class Speaker301vFeature implements Feature {
    public static final DeferredBlock<Speaker301vBlock> BLOCK = BLOCKS.register("speaker_301v",
            () -> new Speaker301vBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.NOTE_BLOCK).noOcclusion()));
    public static final DeferredItem<BlockItem> ITEM = ITEMS.registerSimpleBlockItem(BLOCK);
}
