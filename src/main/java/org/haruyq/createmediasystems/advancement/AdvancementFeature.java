package org.haruyq.createmediasystems.advancement;

import java.util.function.Supplier;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.Feature;
import org.haruyq.createmediasystems.blocks.audio.SpeakerCabinetBlock;
import org.haruyq.createmediasystems.blocks.audio.SpeakerShapeBlock;
import org.haruyq.createmediasystems.blocks.soundproof.AcousticPanelBlock;
import org.haruyq.createmediasystems.blocks.soundproof.SoundproofDoorBlock;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Registers custom advancement triggers and lightweight block-placement advancement listeners. */
public final class AdvancementFeature implements Feature {
    public static final Supplier<CmsEventTrigger> CMS_EVENT = CreateMediaSystems.TRIGGERS.register("cms_event",
            CmsEventTrigger::new);

    @Override
    public void register(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(AdvancementFeature::onBlockPlaced);
    }

    private static void onBlockPlaced(BlockEvent.EntityPlaceEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof Player player) || event.getLevel().isClientSide()) {
            return;
        }
        Block block = event.getPlacedBlock().getBlock();
        if (block instanceof SpeakerShapeBlock || block instanceof SpeakerCabinetBlock) {
            CmsAdvancements.award(player, CmsEvent.SPEAKER_SHAPES);
        } else if (block instanceof AcousticPanelBlock) {
            CmsAdvancements.award(player, CmsEvent.PLACE_ACOUSTIC_PANEL);
        } else if (block instanceof SoundproofDoorBlock) {
            CmsAdvancements.award(player, CmsEvent.PLACE_SOUNDPROOF_DOOR);
        }
    }
}
