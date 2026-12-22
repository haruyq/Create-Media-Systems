package org.haruyq.createmediasystems.amp;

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
        AmpState saved = stack.get(AmpFeature.AMP_STATE.get());
        AmpSpec spec = AmpRegistry.get(fallbackId);
        if (saved != null && saved.ampId().equals(fallbackId)) {
            return spec != null ? saved.normalized(spec) : saved;
        }
        return spec != null ? spec.defaultState() : new AmpState(fallbackId, new int[0]);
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
}
