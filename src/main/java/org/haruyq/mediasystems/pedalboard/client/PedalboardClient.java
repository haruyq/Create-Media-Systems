package org.haruyq.mediasystems.pedalboard.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.item.ClampedItemPropertyFunction;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import org.haruyq.mediasystems.platform.MsClientEvents;
import org.haruyq.mediasystems.platform.MsEvents;
import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.client.ItemRenderers;
import org.haruyq.mediasystems.client.WorldEvents;
import org.haruyq.mediasystems.pedalboard.CableColor;
import org.haruyq.mediasystems.pedalboard.PedalCableItem;
import org.haruyq.mediasystems.pedalboard.PedalSpec;
import org.haruyq.mediasystems.pedalboard.PedalboardFeature;
import org.haruyq.mediasystems.pedalboard.PedalboardPackets;

/** Registers all client-side pedalboard renderers, item tints, previews, controls, and network listeners. */
public final class PedalboardClient {
    private PedalboardClient() {
    }

    public static void register() {
        PedalboardPackets.client(PedalClientState::update);

        MsClientEvents.onRegisterRenderers(reg -> {
            reg.registerBlockEntity(PedalboardFeature.PEDAL_ENTITY.get(), ctx -> new PedalboardRenderers.FloorPedalRenderer());
            reg.registerBlockEntity(PedalboardFeature.PEDALBOARD_ENTITY.get(), ctx -> new PedalboardRenderers.BoardRenderer());
        });

        MsClientEvents.onRegisterAdditionalModels(reg -> {
            PedalMeshRenderer.MT2_PARTS.forEach(reg);
            PedalMeshRenderer.COMPACT_PARTS.forEach(reg);
            PedalMeshRenderer.PSU_PARTS.forEach(reg);
        });

        MsClientEvents.onRegisterItemRenderers(reg -> {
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
            ItemRenderers.register(reg, PedalboardRenderers.ItemRenderer::new, customItems.toArray(Item[]::new));
        });

        MsClientEvents.onClientSetup(() -> {
            ResourceLocation tweedPredicate = MediaSystems.id("tweed");
            ClampedItemPropertyFunction isTweed = (stack, level, entity, seed) ->
                    PedalCableItem.colorOf(stack) == CableColor.TWEED ? 1.0f : 0.0f;
            ItemProperties.register(PedalboardFeature.SHIELD_CABLE.get(), tweedPredicate, isTweed);
            ItemProperties.register(PedalboardFeature.PATCH_CABLE.get(), tweedPredicate, isTweed);
        });

        MsClientEvents.onRegisterItemColors(reg -> reg.register(
                (stack, tintIndex) -> {
                    if (tintIndex != 0) return 0xFFFFFFFF;
                    CableColor color = PedalCableItem.colorOf(stack);
                    return color == CableColor.TWEED ? 0xFFFFFFFF : (0xFF000000 | color.color);
                },
                PedalboardFeature.SHIELD_CABLE.get(), PedalboardFeature.PATCH_CABLE.get()));

        PedalboardInteraction.register();
        // Run at LOW priority so InstrumentClient's first-person Stratocaster draw captures its exact jack matrix first!
        MsClientEvents.onRenderLevelStage(MsEvents.Priority.LOW, MsClientEvents.RenderStage.AFTER_ENTITIES,
                PedalboardRenderers::renderWorldCables);
        WorldEvents.onLevelChanged(() -> {
            PedalClientState.clear();
            PedalboardInteraction.clear();
        });
    }
}
