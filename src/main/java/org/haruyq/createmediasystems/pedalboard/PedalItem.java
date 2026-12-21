package org.haruyq.createmediasystems.pedalboard;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

/** BlockItem for any pedal or board utility unit. Preserves knob settings across floor/board/item transitions. */
public class PedalItem extends BlockItem {
    private final ResourceLocation pedalId;

    public PedalItem(Block block, ResourceLocation pedalId, Properties properties) {
        super(block, properties);
        this.pedalId = pedalId;
    }

    public ResourceLocation pedalId() {
        return pedalId;
    }

    @Nullable
    public PedalSpec spec() {
        return PedalRegistry.get(pedalId);
    }

    public static PedalState stateOf(ItemStack stack, ResourceLocation pedalId) {
        PedalState stored = stack.get(PedalboardFeature.PEDAL_STATE.get());
        if (stored != null && stored.pedalId().equals(pedalId)) return stored;
        PedalSpec spec = PedalRegistry.get(pedalId);
        return spec != null ? spec.defaultState() : new PedalState(pedalId, true, new int[0]);
    }

    public static ItemStack withState(ItemStack stack, PedalState state) {
        PedalSpec spec = PedalRegistry.get(state.pedalId());
        if (spec != null && state.equals(spec.defaultState())) {
            stack.remove(PedalboardFeature.PEDAL_STATE.get());
        } else {
            stack.set(PedalboardFeature.PEDAL_STATE.get(), state);
        }
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        PedalSpec spec = spec();
        if (spec == null) return;
        if (spec.category == PedalSpec.Category.POWER_SUPPLY) {
            long dcCount = spec.jacks.stream().filter(j -> j.kind() == PedalSpec.JackKind.DC_OUT).count();
            tooltip.add(Component.translatable("pedalboard.create_media_systems.tooltip.psu_outputs", dcCount)
                    .withStyle(ChatFormatting.GOLD));
        }
        if (spec.underMountable) {
            tooltip.add(Component.translatable("pedalboard.create_media_systems.tooltip.under_mountable")
                    .withStyle(ChatFormatting.GRAY));
        }
        PedalState stored = stack.get(PedalboardFeature.PEDAL_STATE.get());
        if (stored != null && !spec.controls.isEmpty()) {
            StringBuilder summary = new StringBuilder();
            for (int i = 0; i < Math.min(3, spec.controls.size()); i++) {
                var c = spec.controls.get(i);
                if (!summary.isEmpty()) summary.append(" · ");
                summary.append(spec.controlLabel(c).getString()).append(" ").append(c.readout().apply(stored.value(i)));
            }
            tooltip.add(Component.literal(summary.toString()).withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
