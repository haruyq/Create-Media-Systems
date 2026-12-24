package org.haruyq.mediasystems.items.launcher;

import java.util.ArrayList;
import java.util.List;

import org.haruyq.mediasystems.items.power.BatteryItem;
import org.haruyq.mediasystems.items.power.ChargeableItem;
import org.haruyq.mediasystems.platform.MsItemData;

import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * The launcher's battery slots. Installed and incoming batteries belong to the launcher, including during an
 * interrupted reload. A shot draws its energy from the slots in order, so only the last battery it touched is part-used.
 */
public final class LauncherMagazine {
    public static final int SLOTS = 4, ENERGY_PER_SHOT = 5000;
    /** The most shots full batteries in every slot hold. */
    public static final int MAX_SHOTS = SLOTS * BatteryItem.CAPACITY / ENERGY_PER_SHOT;

    private LauncherMagazine() {}

    public static NonNullList<ItemStack> batteries(ItemStack launcher) { return slots(launcher, LauncherFeature.LAUNCHER_BATTERIES); }
    public static NonNullList<ItemStack> pending(ItemStack launcher) { return slots(launcher, LauncherFeature.LAUNCHER_PENDING); }

    private static NonNullList<ItemStack> slots(ItemStack launcher, MsItemData.Key<MsItemData.ItemSlots> key) {
        NonNullList<ItemStack> slots = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        MsItemData.getOrDefault(launcher, key, MsItemData.ItemSlots.EMPTY).copyInto(slots);
        return slots;
    }

    private static void set(ItemStack launcher, MsItemData.Key<MsItemData.ItemSlots> key, List<ItemStack> slots) {
        if (slots.stream().allMatch(ItemStack::isEmpty)) MsItemData.remove(launcher, key);
        else MsItemData.set(launcher, key, MsItemData.ItemSlots.of(slots));
    }

    public static void setBatteries(ItemStack launcher, List<ItemStack> batteries) { set(launcher, LauncherFeature.LAUNCHER_BATTERIES, batteries); }

    public static boolean reloading(ItemStack launcher) { return MsItemData.has(launcher, LauncherFeature.LAUNCHER_RELOAD_START); }
    public static boolean ejecting(ItemStack launcher) { return MsItemData.getOrDefault(launcher, LauncherFeature.LAUNCHER_EJECT_ONLY, false); }
    public static int installed(ItemStack launcher) { return (int) batteries(launcher).stream().filter(b -> !b.isEmpty()).count(); }
    public static int energy(List<ItemStack> batteries) { return batteries.stream().mapToInt(ChargeableItem::energy).sum(); }
    public static int count(ItemStack launcher) { return energy(batteries(launcher)) / ENERGY_PER_SHOT; }
    /** How full {@code batteries} are, 0..1, against full batteries in every slot. */
    public static float charge(List<ItemStack> batteries) { return (float) energy(batteries) / (SLOTS * BatteryItem.CAPACITY); }
    private static boolean spent(ItemStack battery) { return battery.isEmpty() || ChargeableItem.energy(battery) == 0; }

    public static boolean reserve(Player player, ItemStack launcher, long gameTick) {
        return reserve(player,launcher,gameTick,false);
    }

    /** Starts a reload that puts charged batteries you carry into every empty slot and every flat battery's slot. */
    public static boolean reserve(Player player,ItemStack launcher,long gameTick,boolean automatic) {
        if (reloading(launcher)) return false;
        if (automatic && count(launcher)>0) return false;
        NonNullList<ItemStack> installed = batteries(launcher), incoming = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        int slot = 0;
        // Off hand first, then the hotbar and the rest of the inventory.
        for (int n = 0; n < player.getInventory().getContainerSize(); n++) {
            int at = n == 0 ? 40 : n <= 40 ? n - 1 : n;
            ItemStack candidate = player.getInventory().getItem(at);
            if (!BatteryItem.fits(candidate) || spent(candidate)) continue;
            while (slot < SLOTS && !spent(installed.get(slot))) slot++;
            if (slot == SLOTS) break;
            incoming.set(slot++, player.getInventory().removeItem(at, 1));
        }
        if (incoming.stream().allMatch(ItemStack::isEmpty)) return false;
        set(launcher, LauncherFeature.LAUNCHER_PENDING, incoming);
        MsItemData.remove(launcher, LauncherFeature.LAUNCHER_EJECT_ONLY);
        MsItemData.set(launcher, LauncherFeature.LAUNCHER_RELOAD_START, gameTick);
        player.stopUsingItem();
        player.getInventory().setChanged();
        return true;
    }

    /** Starts a reload that takes every battery out. */
    public static boolean eject(Player player, ItemStack launcher, long gameTick) {
        if (reloading(launcher) || installed(launcher) == 0) return false;
        MsItemData.set(launcher, LauncherFeature.LAUNCHER_EJECT_ONLY, true);
        MsItemData.set(launcher, LauncherFeature.LAUNCHER_RELOAD_START, gameTick);
        player.stopUsingItem();
        return true;
    }

    public static boolean finish(Player player, ItemStack launcher) {
        if (!reloading(launcher)) return false;
        NonNullList<ItemStack> installed = batteries(launcher), incoming = pending(launcher);
        boolean eject = ejecting(launcher);
        MsItemData.remove(launcher, LauncherFeature.LAUNCHER_PENDING);
        MsItemData.remove(launcher, LauncherFeature.LAUNCHER_RELOAD_START);
        MsItemData.remove(launcher, LauncherFeature.LAUNCHER_EJECT_ONLY);
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < SLOTS; i++) {
            if (!eject && incoming.get(i).isEmpty()) continue;
            out.add(installed.get(i));
            installed.set(i, eject ? ItemStack.EMPTY : incoming.get(i));
        }
        setBatteries(launcher, installed);
        out.stream().filter(b -> !b.isEmpty() && ChargeableItem.energy(b) > 0)
                .forEach(b -> player.getInventory().placeItemBackInInventory(b));
        player.getInventory().setChanged();
        return true;
    }

    /** Spends one shot's energy from the batteries in slot order, consuming any that reach zero. */
    public static boolean spend(ItemStack launcher) {
        if (reloading(launcher) || count(launcher) == 0) return false;
        NonNullList<ItemStack> installed = batteries(launcher);
        int owed = ENERGY_PER_SHOT;
        for (int i = 0; i < installed.size() && owed > 0; i++) {
            ItemStack battery = installed.get(i);
            if (battery.isEmpty()) continue;
            int stored = ChargeableItem.energy(battery);
            int taken = Math.min(owed, stored);
            int remaining = stored - taken;
            if (remaining <= 0) {
                installed.set(i, ItemStack.EMPTY);
            } else {
                ChargeableItem.setEnergy(battery, remaining);
            }
            owed -= taken;
        }
        setBatteries(launcher, installed);
        return true;
    }

    /**
     * Settles what older launchers hold: discs loaded before cells existed go back to {@code player}, and a cell that
     * held a disc leaves its slot and goes back as that disc.
     */
    public static void migrateLegacy(Player player, ItemStack launcher) {
        for (var type : List.of(LauncherFeature.LAUNCHER_BATTERIES, LauncherFeature.LAUNCHER_PENDING)) {
            NonNullList<ItemStack> slots = slots(launcher, type);
            if (slots.stream().noneMatch(b -> MsItemData.has(b, LauncherFeature.CELL_MASTER) || MsItemData.has(b, LauncherFeature.CELL_START_SECONDS))) continue;
            slots.forEach(b -> BatteryItem.settleLegacy(player, b));
            set(launcher, type, slots);
        }
        if (!MsItemData.has(launcher, LauncherFeature.LAUNCHER_LOADED) && !MsItemData.has(launcher, LauncherFeature.LAUNCHER_RESERVED)) return;
        List<ItemStack> originals = new ArrayList<>(MsItemData.getOrDefault(launcher, LauncherFeature.LAUNCHER_LOADED, List.of()));
        originals.addAll(MsItemData.getOrDefault(launcher, LauncherFeature.LAUNCHER_RESERVED, List.of()));
        MsItemData.remove(launcher, LauncherFeature.LAUNCHER_LOADED);
        MsItemData.remove(launcher, LauncherFeature.LAUNCHER_RESERVED);
        if (!MsItemData.has(launcher, LauncherFeature.LAUNCHER_PENDING) && !ejecting(launcher)) MsItemData.remove(launcher, LauncherFeature.LAUNCHER_RELOAD_START);
        originals.forEach(item -> player.getInventory().placeItemBackInInventory(item.copy()));
    }
}
