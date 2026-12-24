package org.haruyq.mediasystems.amp;

import org.haruyq.mediasystems.platform.MsItemData;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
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
        AmpState saved = MsItemData.get(stack, AmpFeature.AMP_STATE);
        AmpSpec spec = AmpRegistry.get(fallbackId);
        if (saved != null && saved.ampId().equals(fallbackId)) {
            return spec != null ? saved.normalized(spec) : saved;
        }
        return spec != null ? spec.defaultState() : new AmpState(fallbackId, new int[0]);
    }

    public static ItemStack withState(ItemStack stack, AmpState state) {
        AmpSpec spec = AmpRegistry.get(state.ampId());
        if (spec != null && state.equals(spec.defaultState())) {
            MsItemData.remove(stack, AmpFeature.AMP_STATE);
        } else {
            MsItemData.set(stack, AmpFeature.AMP_STATE, state);
        }
        return stack;
    }
}
