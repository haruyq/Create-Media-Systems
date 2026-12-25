package org.haruyq.mediasystems.advancement;

import java.util.function.Supplier;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.Feature;
import org.haruyq.mediasystems.blocks.audio.SpeakerCabinetBlock;
import org.haruyq.mediasystems.blocks.audio.SpeakerShapeBlock;
import org.haruyq.mediasystems.blocks.soundproof.AcousticPanelBlock;
import org.haruyq.mediasystems.blocks.soundproof.SoundproofDoorBlock;

import org.haruyq.mediasystems.platform.MsEvents;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Registers custom advancement triggers and lightweight block-placement advancement listeners. */
public final class AdvancementFeature implements Feature {
    //? if >=1.21 {
    public static final Supplier<CmsEventTrigger> CMS_EVENT = MediaSystems.TRIGGERS.register("cms_event",
            CmsEventTrigger::new);
    //?} else {
    /*private static final CmsEventTrigger CMS_EVENT_INSTANCE =
            net.minecraft.advancements.CriteriaTriggers.register(new CmsEventTrigger());
    public static final Supplier<CmsEventTrigger> CMS_EVENT = () -> CMS_EVENT_INSTANCE;*/
    //?}

    @Override
    public void register() {
        MsEvents.onBlockPlaced(AdvancementFeature::onBlockPlaced);
    }

    private static void onBlockPlaced(LevelAccessor level, BlockPos pos, BlockState placedBlock, @Nullable Entity entity) {
        if (!(entity instanceof Player player) || level.isClientSide()) {
            return;
        }
        Block block = placedBlock.getBlock();
        if (block instanceof SpeakerShapeBlock || block instanceof SpeakerCabinetBlock) {
            CmsAdvancements.award(player, CmsEvent.SPEAKER_SHAPES);
        } else if (block instanceof AcousticPanelBlock) {
            CmsAdvancements.award(player, CmsEvent.PLACE_ACOUSTIC_PANEL);
        } else if (block instanceof SoundproofDoorBlock) {
            CmsAdvancements.award(player, CmsEvent.PLACE_SOUNDPROOF_DOOR);
        }
    }
}
