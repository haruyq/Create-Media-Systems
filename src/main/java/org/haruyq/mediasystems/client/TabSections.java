package org.haruyq.mediasystems.client;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.mixin.CreativeModeInventoryScreenAccessor;
import org.haruyq.mediasystems.mod.MediaSystemsMod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.haruyq.mediasystems.platform.MsClientEvents;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

/**
 * Splits the mod's creative tab into titled sections: each starts on a row of its own, under an empty row that its
 * banner is drawn over.
 */
public final class TabSections {
    private static final int COLUMNS = 9;
    private static final int ROWS = 5;
    private static final int SLOT = 18;

    /** The section whose banner is on each row of the tab's list, as it was last laid out. */
    private static Map<Integer, String> banners = Map.of();
    private static int topRow;

    private TabSections() {
    }

    public static void register() {
        MsClientEvents.onRenderContainerForeground(TabSections::render);
    }

    /**
     * Called before the creative screen shows rows of its list (see ItemPickerMenuMixin). The screen refills the list
     * from the tab whenever it selects or rebuilds it, so a list that starts with an item is one to lay out.
     */
    public static void scrolling(List<ItemStack> items) {
        if (shown() && !items.isEmpty() && !items.get(0).isEmpty()) {
            Map<Item, String> sections = new HashMap<>();
            MediaSystemsMod.sections().forEach((name, section) -> section.forEach(item -> sections.put(item.get(), name)));
            banners = layOut(items, stack -> sections.get(stack.getItem()), ItemStack.EMPTY);
        }
    }

    public static void scrolledTo(int row) {
        topRow = row;
    }

    /**
     * Puts a row of `empty` above each run of items of one section and fills the row a run ends in, and answers the
     * section of each row so added. An item of no section stays in the section before it.
     */
    static <T> Map<Integer, String> layOut(List<T> items, Function<T, String> sectionOf, T empty) {
        List<T> all = List.copyOf(items);
        Map<Integer, String> rows = new HashMap<>();
        String section = null;
        items.clear();
        for (T item : all) {
            String next = sectionOf.apply(item);
            if (next != null && !next.equals(section)) {
                section = next;
                items.addAll(Collections.nCopies(Math.floorMod(-items.size(), COLUMNS), empty));
                rows.put(items.size() / COLUMNS, section);
                items.addAll(Collections.nCopies(COLUMNS, empty));
            }
            items.add(item);
        }
        return rows;
    }

    private static boolean shown() {
        return CreativeModeInventoryScreenAccessor.cms$selectedTab() == MediaSystemsMod.TAB.get();
    }

    private static void render(AbstractContainerScreen<?> screen, GuiGraphics graphics) {
        if (!(screen instanceof CreativeModeInventoryScreen) || !shown()) {
            return;
        }
        banners.forEach((row, section) -> {
            if (row >= topRow && row < topRow + ROWS) {
                // Inside the border of the row's slots, so that the banner is sunk into the panel as they are.
                int y = 18 + (row - topRow) * SLOT;
                //? if >=1.21 {
                graphics.blitSprite(MediaSystems.id("tab_section/" + section), 9, y, COLUMNS * SLOT - 2, SLOT - 2);
                //? } else {
                /*graphics.blit(MediaSystems.id("textures/gui/sprites/tab_section/" + section + ".png"),
                        9, y, 0, 0, COLUMNS * SLOT - 2, SLOT - 2, COLUMNS * SLOT - 2, SLOT - 2);
                *///? }
                graphics.drawString(Minecraft.getInstance().font,
                        Component.translatable("itemGroup.media_systems." + section), 13, y + 4, 0xFFFFFF);
            }
        });
    }
}
