package org.haruyq.mediasystems.blocks.audio;

import org.haruyq.mediasystems.platform.MsNetwork;

import static org.haruyq.mediasystems.MediaSystems.BLOCKS;
import static org.haruyq.mediasystems.MediaSystems.BLOCK_ENTITIES;
import static org.haruyq.mediasystems.MediaSystems.ITEMS;
import static org.haruyq.mediasystems.MediaSystems.SOUNDS;
import static org.haruyq.mediasystems.MediaSystems.id;

import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import org.haruyq.mediasystems.Feature;
import org.haruyq.mediasystems.blocks.speaker.model301v.Speaker301vFeature;
import org.haruyq.mediasystems.platform.BlockEntry;
import org.haruyq.mediasystems.platform.HolderEntry;
import org.haruyq.mediasystems.platform.ItemEntry;
import org.haruyq.mediasystems.platform.MsAttachments;
import org.haruyq.mediasystems.platform.MsItemData;
import org.haruyq.mediasystems.platform.PacketCodecs;
import org.haruyq.mediasystems.stream.EmitterRange;
import org.haruyq.mediasystems.stream.PlaybackClock;

import com.mojang.serialization.Codec;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Item;
//? if >=1.21 {
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.JukeboxSong;
//?}
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

public final class AudioFeature implements Feature {
    public static final HolderEntry<SoundEvent> NOTE_BLOCK_TRUMPET =
            SOUNDS.register("block.note_block.trumpet", SoundEvent::createVariableRangeEvent);
    public static final HolderEntry<SoundEvent> NOTE_BLOCK_TRUMPET_EXPOSED =
            SOUNDS.register("block.note_block.trumpet_exposed", SoundEvent::createVariableRangeEvent);
    public static final HolderEntry<SoundEvent> NOTE_BLOCK_TRUMPET_WEATHERED =
            SOUNDS.register("block.note_block.trumpet_weathered", SoundEvent::createVariableRangeEvent);
    public static final HolderEntry<SoundEvent> NOTE_BLOCK_TRUMPET_OXIDIZED =
            SOUNDS.register("block.note_block.trumpet_oxidized", SoundEvent::createVariableRangeEvent);

    //? if >=1.21 {
    public static final ResourceKey<JukeboxSong> CUSTOM_SONG = ResourceKey.create(Registries.JUKEBOX_SONG, id("custom"));
    //?} else {
    /*public static final HolderEntry<SoundEvent> CUSTOM_DISC_SOUND =
            SOUNDS.register("custom_disc", SoundEvent::createVariableRangeEvent);*/
    //?}

    public static final MsItemData.Key<String> URL = MsItemData.register("url", Codec.STRING, PacketCodecs.STRING_UTF8);
    /** The track's cached title, shown on the disc. */
    public static final MsItemData.Key<String> TITLE = MsItemData.register("title", Codec.STRING, PacketCodecs.STRING_UTF8);

    //? if >=1.21 {
    public static final ItemEntry<CustomDiscItem> CUSTOM_DISC = ITEMS.register("custom_disc",
            () -> new CustomDiscItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE).jukeboxPlayable(CUSTOM_SONG)));
    //?} else {
    /*public static final ItemEntry<CustomDiscItem> CUSTOM_DISC = ITEMS.register("custom_disc",
            () -> new CustomDiscItem(new Item.Properties().stacksTo(1).rarity(Rarity.RARE)));*/
    //?}
    public static final ItemEntry<Item> RANGE_QUILL = ITEMS.register("range_quill",
            () -> new Item(new Item.Properties().stacksTo(1)));
    public static final MsAttachments.Key<EmitterRange> JUKEBOX_SETTINGS = MsAttachments.registerPersistentCustom(
            "jukebox_settings", () -> EmitterRange.DEFAULT, RangeQuill::readJukeboxRange, RangeQuill::writeJukeboxRange);
    /**
     * Where a jukebox's custom disc is in its track. Not saved: its song player keeps that, and the clock takes it
     * up from there.
     */
    public static final MsAttachments.Key<PlaybackClock> JUKEBOX_CLOCK = MsAttachments.registerTransient(
            "jukebox_clock", PlaybackClock::new);
    /** Who locked the tuning of which note block in a chunk. */
    public static final MsAttachments.Key<Map<BlockPos, UUID>> NOTE_BLOCK_LOCKS = MsAttachments.registerPersistent(
            "note_block_locks", Map::of, NoteBlockLocks.CODEC);
    public static final BlockEntry<DiscReaderBlock> DISC_READER = BLOCKS.register("disc_reader",
            () -> new DiscReaderBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.JUKEBOX)));
    public static final ItemEntry<?> DISC_READER_ITEM = ITEMS.registerSimpleBlockItem("disc_reader", DISC_READER);
    public static final Supplier<BlockEntityType<DiscReaderBlock.Entity>> DISC_READER_ENTITY = BLOCK_ENTITIES.register(
            "disc_reader", () -> BlockEntityType.Builder.of(DiscReaderBlock.Entity::new, DISC_READER.get()).build(null));
    public static final BlockEntry<SpeakerBlock> SPEAKER = BLOCKS.register("speaker",
            () -> new CubeSpeakerBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.NOTE_BLOCK)));
    public static final ItemEntry<?> SPEAKER_ITEM = ITEMS.registerSimpleBlockItem("speaker", SPEAKER);
    public static final Supplier<BlockEntityType<SpeakerBlock.Entity>> SPEAKER_ENTITY = BLOCK_ENTITIES.register(
            "speaker", () -> BlockEntityType.Builder.of(SpeakerBlock.Entity::new, SPEAKER.get(),
                    AudioFeature.SPEAKER_LAYER.get(), AudioFeature.SPEAKER_HALF_LAYER.get(),
                    AudioFeature.SPEAKER_SLOPE.get(), Speaker301vFeature.BLOCK.get()).build(null));
    /** Speakers of other shapes, to build a speaker of any outline from; each block of them is one speaker. */
    public static final BlockEntry<SpeakerLayerBlock> SPEAKER_LAYER = BLOCKS.register("speaker_layer",
            () -> new SpeakerLayerBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.NOTE_BLOCK).noOcclusion()));
    public static final ItemEntry<?> SPEAKER_LAYER_ITEM = ITEMS.registerSimpleBlockItem("speaker_layer", SPEAKER_LAYER);
    public static final BlockEntry<SpeakerHalfLayerBlock> SPEAKER_HALF_LAYER = BLOCKS.register("speaker_half_layer",
            () -> new SpeakerHalfLayerBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.NOTE_BLOCK).noOcclusion()));
    public static final ItemEntry<?> SPEAKER_HALF_LAYER_ITEM =
            ITEMS.registerSimpleBlockItem("speaker_half_layer", SPEAKER_HALF_LAYER);
    public static final BlockEntry<SpeakerSlopeBlock> SPEAKER_SLOPE = BLOCKS.register("speaker_slope",
            () -> new SpeakerSlopeBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.NOTE_BLOCK).noOcclusion()));
    public static final ItemEntry<?> SPEAKER_SLOPE_ITEM = ITEMS.registerSimpleBlockItem("speaker_slope", SPEAKER_SLOPE);
    /** No speaker: the body behind the layers of a speaker built of them. */
    public static final BlockEntry<SpeakerCabinetBlock> SPEAKER_CABINET = BLOCKS.register("speaker_cabinet",
            () -> new SpeakerCabinetBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.NOTE_BLOCK)));
    public static final ItemEntry<?> SPEAKER_CABINET_ITEM =
            ITEMS.registerSimpleBlockItem("speaker_cabinet", SPEAKER_CABINET);

    public static final BlockEntry<LineMixerBlock> LINE_MIXER = BLOCKS.register("line_mixer",
            () -> new LineMixerBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_BLOCK).strength(1.5f).noOcclusion()));
    public static final ItemEntry<?> LINE_MIXER_ITEM = ITEMS.registerSimpleBlockItem("line_mixer", LINE_MIXER);
    public static final Supplier<BlockEntityType<LineMixerBlock.Entity>> LINE_MIXER_ENTITY = BLOCK_ENTITIES.register(
            "line_mixer", () -> BlockEntityType.Builder.of(LineMixerBlock.Entity::new, LINE_MIXER.get()).build(null));

    @Override
    public void register() {
        org.haruyq.mediasystems.stream.TitleCache.onStored(CustomDiscItem::onTitleCached);
    }

    @Override
    public void registerPayloads(MsNetwork.Registrar registrar) {
        RangeQuill.registerPayloads(registrar);
        LineMixerBlock.registerPayloads(registrar);
        CustomDiscItem.registerPayloads(registrar);
    }
}
