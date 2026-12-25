package org.haruyq.mediasystems.items.power;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.haruyq.mediasystems.items.launcher.LauncherFeature;
import org.haruyq.mediasystems.platform.MsItemData;

/** The one disposable battery pack that portable devices and the disc launcher run on. Crafted full; consumed when empty. */
public final class BatteryItem extends Item implements ChargeableItem {
    /** 68 Wh, in FE. */
    public static final int CAPACITY = 244800;

    public BatteryItem(Properties properties) {
        super(MsItemData.defaultValue(properties.stacksTo(1), PowerFeature.ENERGY, CAPACITY));
    }

    /** Whether a battery slot takes {@code stack}: a battery, never another chargeable item. */
    public static boolean fits(ItemStack stack) { return stack.getItem() instanceof BatteryItem; }

    /**
     * Settles a battery that was a disc cell. A cell that held a disc turns into that disc, one per item, and leaves no
     * battery. An empty cell stays a battery with no more charge than a battery holds. A stack of cells loads as one
     * stack of batteries; the rest go back one by one, since a battery doesn't stack.
     */
    public static void settleLegacy(Player player, ItemStack battery) {
        if (!fits(battery)) return;
        ItemStack disc = MsItemData.getOrDefault(battery, LauncherFeature.CELL_MASTER, MsItemData.ItemSlots.EMPTY).copyOne();
        if (!disc.isEmpty()) {
            int count = battery.getCount();
            battery.setCount(0);
            for (int i = 0; i < count; i++) player.getInventory().placeItemBackInInventory(disc.copy());
            return;
        }
        if (MsItemData.has(battery, LauncherFeature.CELL_MASTER) || MsItemData.has(battery, LauncherFeature.CELL_START_SECONDS)) {
            MsItemData.remove(battery, LauncherFeature.CELL_MASTER);
            MsItemData.remove(battery, LauncherFeature.CELL_START_SECONDS);
            ChargeableItem.setEnergy(battery, ChargeableItem.energy(battery));
        }
        while (battery.getCount() > battery.getMaxStackSize()) player.getInventory().placeItemBackInInventory(battery.split(1));
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (!level.isClientSide && entity instanceof Player player) settleLegacy(player, stack);
    }

    @Override public int capacity() { return CAPACITY; }
    @Override public boolean isBarVisible(ItemStack stack) { return true; }
    @Override public int getBarWidth(ItemStack stack) { return ChargeableItem.barWidth(stack); }
    @Override public int getBarColor(ItemStack stack) { return ChargeableItem.energy(stack) == 0 ? 0xF04E38 : 0x67D8A0; }
}
