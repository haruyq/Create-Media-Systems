package org.haruyq.createmediasystems.pedalboard.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.haruyq.createmediasystems.client.ItemRenderers;
import org.haruyq.createmediasystems.client.WorldEvents;
import org.haruyq.createmediasystems.pedalboard.PedalCableItem;
import org.haruyq.createmediasystems.pedalboard.PedalSpec;
import org.haruyq.createmediasystems.pedalboard.PedalboardFeature;
import org.haruyq.createmediasystems.pedalboard.PedalboardPackets;

/** Registers all client-side pedalboard renderers, item tints, previews, controls, and network listeners. */
public final class PedalboardClient {
    private PedalboardClient() {
    }

    public static void register(IEventBus modBus) {
        PedalboardPackets.client(PedalClientState::update);

        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) -> {
            event.registerBlockEntityRenderer(PedalboardFeature.PEDAL_ENTITY.get(), ctx -> new PedalboardRenderers.FloorPedalRenderer());
            event.registerBlockEntityRenderer(PedalboardFeature.PEDALBOARD_ENTITY.get(), ctx -> new PedalboardRenderers.BoardRenderer());
        });

        modBus.addListener((ModelEvent.RegisterAdditional event) -> {
            PedalMeshRenderer.MT2_PARTS.forEach(event::register);
            PedalMeshRenderer.COMPACT_PARTS.forEach(event::register);
            PedalMeshRenderer.PSU_PARTS.forEach(event::register);
        });

        modBus.addListener((RegisterClientExtensionsEvent event) -> {
            List<Item> customItems = new ArrayList<>();
            for (var item : PedalboardFeature.PEDAL_ITEMS) {
                // Keep standalone baked OBJ inventory models for MT-2, all 5 BOSS-compact pedals, and all 3 Power Supplies!
                PedalSpec spec = item.get().spec();
                boolean bakedObjItem = spec != null && switch (spec.visuals.style()) {
                    case METAL_ZONE_OBJ, BOSS_COMPACT, TUNER, POWER_SUPPLY -> true;
                    default -> false;
                };
                if (!bakedObjItem) {
                    customItems.add(item.get());
                }
            }
            for (var item : PedalboardFeature.BOARD_ITEMS) {
                customItems.add(item.get());
            }
            ItemRenderers.register(event, PedalboardRenderers.ItemRenderer::new, customItems.toArray(Item[]::new));
        });

        modBus.addListener((RegisterColorHandlersEvent.Item event) -> event.register(
                (stack, tintIndex) -> tintIndex == 0 ? (0xFF000000 | PedalCableItem.colorOf(stack).color) : 0xFFFFFFFF,
                PedalboardFeature.SHIELD_CABLE.get(), PedalboardFeature.PATCH_CABLE.get()));

        PedalboardInteraction.register();
        // Run at LOW priority so InstrumentClient's first-person Stratocaster draw captures its exact jack matrix first!
        NeoForge.EVENT_BUS.addListener(EventPriority.LOW, PedalboardRenderers::renderWorldCables);
        WorldEvents.onLevelChanged(() -> {
            PedalClientState.clear();
            PedalboardInteraction.clear();
        });
    }
}
