package org.haruyq.mediasystems.blocks.speaker.model301v;

import static org.haruyq.mediasystems.MediaSystems.BLOCKS;
import static org.haruyq.mediasystems.MediaSystems.ITEMS;

import org.haruyq.mediasystems.Feature;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.haruyq.mediasystems.platform.BlockEntry;
import org.haruyq.mediasystems.platform.ItemEntry;

/** The BOZE 301V, a speaker that hangs under a ceiling or stands (see Speaker301vBlock). Its block entity is the speaker's. */
public final class Speaker301vFeature implements Feature {
    public static final BlockEntry<Speaker301vBlock> BLOCK = BLOCKS.register("speaker_301v",
            () -> new Speaker301vBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.NOTE_BLOCK).noOcclusion()));
    public static final ItemEntry<BlockItem> ITEM = ITEMS.registerSimpleBlockItem(BLOCK);
}
