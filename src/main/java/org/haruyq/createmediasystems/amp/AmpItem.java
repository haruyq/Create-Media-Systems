package org.haruyq.createmediasystems.amp;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;
import org.haruyq.createmediasystems.amp.nam.NamAssetLibrary;
import org.jetbrains.annotations.Nullable;

/** BlockItem for Guitar Amplifiers (Combos & Heads) and 4x12 Speaker Cabinets carrying saved {@link AmpState}. */
public final class AmpItem extends BlockItem {
    private final ResourceLocation ampId;

    public AmpItem(Block block, ResourceLocation ampId, Properties properties) {
        super(block, properties);
        this.ampId = ampId;
    }

    public ResourceLocation ampId() {
        return ampId;
    }

    @Nullable
    public AmpSpec spec() {
        return AmpRegistry.get(ampId);
    }

    public static AmpState stateOf(ItemStack stack, ResourceLocation fallbackId) {
        AmpState saved = stack.get(AmpFeature.AMP_STATE.get());
        AmpSpec spec = AmpRegistry.get(fallbackId);
        if (saved != null && saved.ampId().equals(fallbackId)) {
            return spec != null ? saved.normalized(spec) : saved;
        }
        return spec != null ? spec.defaultState() : new AmpState(fallbackId, new int[0], "", "", false);
    }

    public static ItemStack withState(ItemStack stack, AmpState state) {
        AmpSpec spec = AmpRegistry.get(state.ampId());
        if (spec != null && state.equals(spec.defaultState())) {
            stack.remove(AmpFeature.AMP_STATE.get());
        } else {
            stack.set(AmpFeature.AMP_STATE.get(), state);
        }
        return stack;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        AmpSpec spec = spec();
        if (spec == null) return;
        String kindKey = switch (spec.formFactor) {
            case COMBO -> "amp.create_media_systems.tooltip.combo";
            case HEAD -> "amp.create_media_systems.tooltip.head";
            case CABINET -> "amp.create_media_systems.tooltip.cabinet";
        };
        tooltip.add(Component.translatable(kindKey).withStyle(ChatFormatting.GRAY));
        AmpState state = stateOf(stack, ampId);
        if (!state.customNam().isEmpty()) {
            tooltip.add(Component.literal("NAM: " + NamAssetLibrary.displayName(state.customNam()))
                    .withStyle(ChatFormatting.AQUA));
        }
        if (!state.customIr().isEmpty()) {
            tooltip.add(Component.literal("IR: " + NamAssetLibrary.displayName(state.customIr()))
                    .withStyle(ChatFormatting.GOLD));
        }
    }
}
