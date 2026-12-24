package org.haruyq.createmediasystems.items.power;

import static org.haruyq.createmediasystems.CreateMediaSystems.COMPONENTS;
import static org.haruyq.createmediasystems.CreateMediaSystems.ITEMS;
import static org.haruyq.createmediasystems.CreateMediaSystems.LEGACY_IDS;
import static org.haruyq.createmediasystems.CreateMediaSystems.id;

import java.util.List;
import java.util.function.Supplier;

import org.haruyq.createmediasystems.Feature;

import com.mojang.serialization.Codec;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.registries.DeferredItem;

public final class PowerFeature implements Feature {
    /** The FE a {@link ChargeableItem} holds. */
    public static final Supplier<DataComponentType<Integer>> ENERGY = COMPONENTS.registerComponentType(
            "cell_energy", b -> b.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));
    public static final DeferredItem<BatteryItem> BATTERY = ITEMS.register("battery",
            () -> new BatteryItem(new Item.Properties()));

    @Override
    public void register(IEventBus modBus) {
        // The battery was the PartyBox battery, and it replaced the disc launcher's cells: worlds keep theirs as batteries.
        for (String old : List.of("partybox_battery", "copper_disc_cell", "brass_disc_cell", "diamond_disc_cell",
                "netherite_disc_cell", "resonant_disc_cell", "chemi_disc_cell")) {
            ITEMS.addAlias(id(old), BATTERY.getId());
            for (String legacyNs : LEGACY_IDS) {
                ITEMS.addAlias(ResourceLocation.fromNamespaceAndPath(legacyNs, old), BATTERY.getId());
            }
        }
        modBus.addListener(PowerFeature::registerCapabilities);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerItem(Capabilities.EnergyStorage.ITEM, (stack, context) -> ChargeableItem.storage(stack),
                BuiltInRegistries.ITEM.stream().filter(item -> item instanceof ChargeableItem).toArray(Item[]::new));
    }
}
