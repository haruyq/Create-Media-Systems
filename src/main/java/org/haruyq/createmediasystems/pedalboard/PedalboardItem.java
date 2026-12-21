package org.haruyq.createmediasystems.pedalboard;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/** Portable pedalboard item carrying its finish, mounted pedals (with knob settings), and internal cables. */
public final class PedalboardItem extends BlockItem {
    public final BoardSize size;

    public PedalboardItem(PedalboardBlock block, Properties properties) {
        super(block, properties.stacksTo(1));
        this.size = block.size();
    }

    public static PedalboardContents contentsOf(ItemStack stack) {
        return stack.getOrDefault(PedalboardFeature.BOARD_CONTENTS.get(), PedalboardContents.EMPTY);
    }

    public static ItemStack withContents(ItemStack stack, PedalboardContents contents) {
        if (contents.equals(PedalboardContents.EMPTY)) {
            stack.remove(PedalboardFeature.BOARD_CONTENTS.get());
        } else {
            stack.set(PedalboardFeature.BOARD_CONTENTS.get(), contents);
        }
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        PedalboardContents contents = contentsOf(stack);
        tooltip.add(contents.finish().displayName().copy().withStyle(ChatFormatting.GRAY));
        if (!contents.pedals().isEmpty()) {
            tooltip.add(Component.translatable("pedalboard.create_media_systems.tooltip.loaded",
                    contents.pedals().size(), contents.cables().size()).withStyle(ChatFormatting.AQUA));
            int shown = 0;
            for (var p : contents.pedals()) {
                if (shown >= 5) {
                    tooltip.add(Component.literal("  ... +" + (contents.pedals().size() - shown))
                            .withStyle(ChatFormatting.DARK_GRAY));
                    break;
                }
                PedalSpec spec = PedalRegistry.get(p.state().pedalId());
                if (spec != null) {
                    tooltip.add(Component.literal("  · ").append(spec.displayName()).withStyle(ChatFormatting.DARK_GRAY));
                    shown++;
                }
            }
        }
    }
}
