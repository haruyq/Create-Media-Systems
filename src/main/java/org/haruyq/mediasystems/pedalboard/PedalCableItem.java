package org.haruyq.mediasystems.pedalboard;

import org.haruyq.mediasystems.platform.MsItemData;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** Base item for the 3 pedalboard cable families: Shield (15m), Patch (2.5m), and DC Power (2.5m). */
public final class PedalCableItem extends Item {
    public enum Kind {
        SHIELD(15.0, true),
        PATCH(2.5, true),
        DC(2.5, false),
        SPEAKER(6.0, false);

        public final double maxLength;
        public final boolean colorable;

        Kind(double maxLength, boolean colorable) {
            this.maxLength = maxLength;
            this.colorable = colorable;
        }
    }

    public final Kind kind;

    public PedalCableItem(Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
    }

    public static CableColor colorOf(ItemStack stack) {
        if (stack.getItem() instanceof PedalCableItem cable && !cable.kind.colorable) {
            return CableColor.BLACK;
        }
        return MsItemData.getOrDefault(stack, PedalboardFeature.CABLE_COLOR, CableColor.BLACK);
    }

    public static ItemStack withColor(ItemStack stack, CableColor color) {
        if (color == CableColor.BLACK) {
            MsItemData.remove(stack, PedalboardFeature.CABLE_COLOR);
        } else {
            MsItemData.set(stack, PedalboardFeature.CABLE_COLOR, color);
        }
        return stack;
    }

    @Override
    //? if >=1.21 {
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
    //?} else {
    /*public void appendHoverText(ItemStack stack, @org.jetbrains.annotations.Nullable net.minecraft.world.level.Level level, List<Component> tooltip, TooltipFlag flag) {*/
    //?}
        if (kind.colorable) {
            tooltip.add(colorOf(stack).displayName().copy().withStyle(ChatFormatting.GRAY));
        }
    }
}
