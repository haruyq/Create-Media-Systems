package org.haruyq.mediasystems.blocks.audio;

import org.haruyq.mediasystems.platform.MsPlatform;

import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WeatheringCopper;
import net.minecraft.world.level.block.state.BlockState;

public final class NoteBlockSounds {
    private NoteBlockSounds() {}

    public static Holder<SoundEvent> sound(Holder<SoundEvent> original, BlockState below) {
        if (original != SoundEvents.NOTE_BLOCK_HARP) return original;
        Block block = below.getBlock();
        Block unwaxed = MsPlatform.getUnwaxedBlock(block);
        if (unwaxed != null) block = unwaxed;
        if (!(block instanceof WeatheringCopper copper)) return original;
        Block first = WeatheringCopper.getFirst(block);
        //? if >=1.21 {
        if (first != Blocks.COPPER_BLOCK && first != Blocks.CUT_COPPER && first != Blocks.CHISELED_COPPER
                && first != Blocks.CUT_COPPER_STAIRS && first != Blocks.CUT_COPPER_SLAB) return original;
        //? } else {
        /*if (first != Blocks.COPPER_BLOCK && first != Blocks.CUT_COPPER
                && first != Blocks.CUT_COPPER_STAIRS && first != Blocks.CUT_COPPER_SLAB) return original;
        *///? }
        return switch (copper.getAge()) {
            case UNAFFECTED -> AudioFeature.NOTE_BLOCK_TRUMPET.holder();
            case EXPOSED -> AudioFeature.NOTE_BLOCK_TRUMPET_EXPOSED.holder();
            case WEATHERED -> AudioFeature.NOTE_BLOCK_TRUMPET_WEATHERED.holder();
            case OXIDIZED -> AudioFeature.NOTE_BLOCK_TRUMPET_OXIDIZED.holder();
        };
    }
}
