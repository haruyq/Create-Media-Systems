package org.haruyq.createmediasystems.items.launcher;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** What the HUD shows of a held launcher. The installed batteries are authoritative until the server commits a reload. */
public record LauncherReadout(int batteries, int shots, float charge, ItemStack disc) {
    public static LauncherReadout of(Player player, ItemStack launcher) {
        var installed = LauncherMagazine.batteries(launcher);
        return new LauncherReadout(LauncherMagazine.installed(launcher), LauncherMagazine.count(launcher),
                LauncherMagazine.charge(installed), DiscLauncherItem.disc(player));
    }
    public boolean hasBattery() { return batteries > 0; }
    public boolean hasDisc() { return !disc.isEmpty(); }
}
