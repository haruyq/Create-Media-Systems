package org.haruyq.mediasystems.pedalboard;

import org.haruyq.mediasystems.platform.MsItemData;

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
        PedalState stored = MsItemData.get(stack, PedalboardFeature.PEDAL_STATE);
        if (stored != null && stored.pedalId().equals(pedalId)) return stored;
        PedalSpec spec = PedalRegistry.get(pedalId);
        return spec != null ? spec.defaultState() : new PedalState(pedalId, true, new int[0]);
    }

    public static ItemStack withState(ItemStack stack, PedalState state) {
        PedalSpec spec = PedalRegistry.get(state.pedalId());
        if (spec != null && state.equals(spec.defaultState())) {
            MsItemData.remove(stack, PedalboardFeature.PEDAL_STATE);
        } else {
            MsItemData.set(stack, PedalboardFeature.PEDAL_STATE, state);
        }
        return stack;
    }

    @Override
    //? if >=1.21 {
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
    //?} else {
    /*public void appendHoverText(ItemStack stack, @org.jetbrains.annotations.Nullable net.minecraft.world.level.Level level, List<Component> tooltip, TooltipFlag flag) {*/
    //?}
        PedalSpec spec = spec();
        if (spec == null) return;
        PedalState stored = MsItemData.get(stack, PedalboardFeature.PEDAL_STATE);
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
