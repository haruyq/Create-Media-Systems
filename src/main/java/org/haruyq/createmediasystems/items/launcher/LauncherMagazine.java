package org.haruyq.createmediasystems.items.launcher;

import java.util.ArrayList;
import java.util.List;

import org.haruyq.createmediasystems.items.power.BatteryItem;
import org.haruyq.createmediasystems.items.power.ChargeableItem;

import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

/**
 * The launcher's battery slots. Installed and incoming batteries belong to the launcher, including during an
 * interrupted reload. A shot draws its energy from the slots in order, so only the last battery it touched is part-used.
 */
public final class LauncherMagazine {
    public static final int SLOTS = 4, ENERGY_PER_SHOT = 5000;
    /** The most shots full batteries in every slot hold. */
    public static final int MAX_SHOTS = SLOTS * BatteryItem.CAPACITY / ENERGY_PER_SHOT;

    private LauncherMagazine() {}

    public static NonNullList<ItemStack> batteries(ItemStack launcher) { return slots(launcher, LauncherFeature.LAUNCHER_BATTERIES.get()); }
    public static NonNullList<ItemStack> pending(ItemStack launcher) { return slots(launcher, LauncherFeature.LAUNCHER_PENDING.get()); }

    private static NonNullList<ItemStack> slots(ItemStack launcher, net.minecraft.core.component.DataComponentType<ItemContainerContents> type) {
        NonNullList<ItemStack> slots = NonNullList.withSize(SLOTS, ItemStack.EMPTY);
        launcher.getOrDefault(type, ItemContainerContents.EMPTY).copyInto(slots);
        return slots;
    }

    private static void set(ItemStack launcher, net.minecraft.core.component.DataComponentType<ItemContainerContents> type, List<ItemStack> slots) {
        if (slots.stream().allMatch(ItemStack::isEmpty)) launcher.remove(type);
        else launcher.set(type, ItemContainerContents.fromItems(slots));
    }

    public static void setBatteries(ItemStack launcher, List<ItemStack> batteries) { set(launcher, LauncherFeature.LAUNCHER_BATTERIES.get(), batteries); }

    public static boolean reloading(ItemStack launcher) { return launcher.has(LauncherFeature.LAUNCHER_RELOAD_START.get()); }
    public static boolean ejecting(ItemStack launcher) { return launcher.getOrDefault(LauncherFeature.LAUNCHER_EJECT_ONLY.get(), false); }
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
        set(launcher, LauncherFeature.LAUNCHER_PENDING.get(), incoming);
        launcher.remove(LauncherFeature.LAUNCHER_EJECT_ONLY.get());
        launcher.set(LauncherFeature.LAUNCHER_RELOAD_START.get(), gameTick);
        player.stopUsingItem();
        player.getInventory().setChanged();
        return true;
    }

    /** Starts a reload that takes every battery out. */
    public static boolean eject(Player player, ItemStack launcher, long gameTick) {
        if (reloading(launcher) || installed(launcher) == 0) return false;
        launcher.set(LauncherFeature.LAUNCHER_EJECT_ONLY.get(), true);
        launcher.set(LauncherFeature.LAUNCHER_RELOAD_START.get(), gameTick);
        player.stopUsingItem();
        return true;
    }

    public static boolean finish(Player player, ItemStack launcher) {
        if (!reloading(launcher)) return false;
        NonNullList<ItemStack> installed = batteries(launcher), incoming = pending(launcher);
        boolean eject = ejecting(launcher);
        launcher.remove(LauncherFeature.LAUNCHER_PENDING.get());
        launcher.remove(LauncherFeature.LAUNCHER_RELOAD_START.get());
        launcher.remove(LauncherFeature.LAUNCHER_EJECT_ONLY.get());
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
        for (var type : List.of(LauncherFeature.LAUNCHER_BATTERIES.get(), LauncherFeature.LAUNCHER_PENDING.get())) {
            NonNullList<ItemStack> slots = slots(launcher, type);
            if (slots.stream().noneMatch(b -> b.has(LauncherFeature.CELL_MASTER.get()) || b.has(LauncherFeature.CELL_START_SECONDS.get()))) continue;
            slots.forEach(b -> BatteryItem.settleLegacy(player, b));
            set(launcher, type, slots);
        }
        if (!launcher.has(LauncherFeature.LAUNCHER_LOADED.get()) && !launcher.has(LauncherFeature.LAUNCHER_RESERVED.get())) return;
        List<ItemStack> originals = new ArrayList<>(launcher.getOrDefault(LauncherFeature.LAUNCHER_LOADED.get(), List.of()));
        originals.addAll(launcher.getOrDefault(LauncherFeature.LAUNCHER_RESERVED.get(), List.of()));
        launcher.remove(LauncherFeature.LAUNCHER_LOADED.get());
        launcher.remove(LauncherFeature.LAUNCHER_RESERVED.get());
        if (!launcher.has(LauncherFeature.LAUNCHER_PENDING.get()) && !ejecting(launcher)) launcher.remove(LauncherFeature.LAUNCHER_RELOAD_START.get());
        originals.forEach(item -> player.getInventory().placeItemBackInInventory(item.copy()));
    }
}
