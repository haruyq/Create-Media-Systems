package org.haruyq.mediasystems.items.power;

import static org.haruyq.mediasystems.MediaSystems.ITEMS;
import static org.haruyq.mediasystems.MediaSystems.LEGACY_IDS;
import static org.haruyq.mediasystems.MediaSystems.id;

import java.util.List;

import org.haruyq.mediasystems.Feature;
import org.haruyq.mediasystems.platform.ItemEntry;
import org.haruyq.mediasystems.platform.MsItemData;
import org.haruyq.mediasystems.platform.MsPlatform;
import org.haruyq.mediasystems.platform.PacketCodecs;

import com.mojang.serialization.Codec;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

public final class PowerFeature implements Feature {
    /** The FE a {@link ChargeableItem} holds. */
    public static final MsItemData.Key<Integer> ENERGY = MsItemData.register(
            "cell_energy", Codec.INT, PacketCodecs.VAR_INT);
    public static final ItemEntry<BatteryItem> BATTERY = ITEMS.register("battery",
            () -> new BatteryItem(new Item.Properties()));

    @Override
    public void register() {
        // The battery was the PartyBox battery, and it replaced the disc launcher's cells: worlds keep theirs as batteries.
        for (String old : List.of("partybox_battery", "copper_disc_cell", "brass_disc_cell", "diamond_disc_cell",
                "netherite_disc_cell", "resonant_disc_cell", "chemi_disc_cell")) {
            ITEMS.addAlias(id(old), BATTERY.getId());
            for (String legacyNs : LEGACY_IDS) {
                ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath(legacyNs, old), BATTERY.getId());
            }
        }
        MsPlatform.registerItemEnergy(item -> item instanceof ChargeableItem, ChargeableItem::storage);
    }
}
