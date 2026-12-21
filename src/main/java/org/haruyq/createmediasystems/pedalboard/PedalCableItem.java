package org.haruyq.createmediasystems.pedalboard;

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
        return stack.getOrDefault(PedalboardFeature.CABLE_COLOR.get(), CableColor.BLACK);
    }

    public static ItemStack withColor(ItemStack stack, CableColor color) {
        if (color == CableColor.BLACK) {
            stack.remove(PedalboardFeature.CABLE_COLOR.get());
        } else {
            stack.set(PedalboardFeature.CABLE_COLOR.get(), color);
        }
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        if (kind.colorable) {
            tooltip.add(colorOf(stack).displayName().copy().withStyle(ChatFormatting.GRAY));
        }
        String hintKey = switch (kind) {
            case SHIELD -> "pedalboard.create_media_systems.tooltip.shield_cable";
            case PATCH -> "pedalboard.create_media_systems.tooltip.patch_cable";
            case DC -> "pedalboard.create_media_systems.tooltip.dc_cable";
            case SPEAKER -> "amp.create_media_systems.tooltip.speaker_cable";
        };
        tooltip.add(Component.translatable(hintKey).withStyle(ChatFormatting.DARK_GRAY));
    }
}
