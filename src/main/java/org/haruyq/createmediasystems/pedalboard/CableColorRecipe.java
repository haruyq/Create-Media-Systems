package org.haruyq.createmediasystems.pedalboard;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

/** Shapeless dye/tweed recoloring for Shield Cables and Patch Cables. */
public final class CableColorRecipe extends CustomRecipe {
    public CableColorRecipe(CraftingBookCategory category) {
        super(category);
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return !assemble(input, level.registryAccess()).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        if (input.ingredientCount() != 2) return ItemStack.EMPTY;
        ItemStack cable = ItemStack.EMPTY;
        CableColor color = null;
        for (ItemStack item : input.items()) {
            if (item.isEmpty()) continue;
            if (item.getItem() instanceof PedalCableItem c && c.kind.colorable && cable.isEmpty()) {
                cable = item;
            } else if (CableColor.acceptsMaterial(item.getItem()) && color == null) {
                color = CableColor.byMaterial(item.getItem());
            } else {
                return ItemStack.EMPTY;
            }
        }
        if (cable.isEmpty() || color == null) return ItemStack.EMPTY;
        return PedalCableItem.withColor(cable.copyWithCount(1), color);
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return PedalboardFeature.CABLE_COLOR_RECIPE.get();
    }

    public static final class Serializer implements RecipeSerializer<CableColorRecipe> {
        private static final CableColorRecipe INSTANCE = new CableColorRecipe(CraftingBookCategory.MISC);
        private static final MapCodec<CableColorRecipe> CODEC = MapCodec.unit(INSTANCE);
        private static final StreamCodec<RegistryFriendlyByteBuf, CableColorRecipe> STREAM =
                StreamCodec.of((buf, recipe) -> {}, buf -> INSTANCE);

        @Override
        public MapCodec<CableColorRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, CableColorRecipe> streamCodec() {
            return STREAM;
        }
    }
}
