package org.haruyq.mediasystems.pedalboard;

//? if >=1.21 {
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
//?} else {
/*import com.google.gson.JsonObject;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

public final class CableColorRecipe extends CustomRecipe {
    public CableColorRecipe(ResourceLocation id, CraftingBookCategory category) {
        super(id, category);
    }

    @Override
    public boolean matches(CraftingContainer input, Level level) {
        return !assemble(input, level.registryAccess()).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingContainer input, RegistryAccess registries) {
        int count = 0;
        ItemStack cable = ItemStack.EMPTY;
        CableColor color = null;
        for (int i = 0; i < input.getContainerSize(); i++) {
            ItemStack item = input.getItem(i);
            if (item.isEmpty()) continue;
            count++;
            if (item.getItem() instanceof PedalCableItem c && c.kind.colorable && cable.isEmpty()) {
                cable = item;
            } else if (CableColor.acceptsMaterial(item.getItem()) && color == null) {
                color = CableColor.byMaterial(item.getItem());
            } else {
                return ItemStack.EMPTY;
            }
        }
        if (count != 2 || cable.isEmpty() || color == null) return ItemStack.EMPTY;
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
        @Override
        public CableColorRecipe fromJson(ResourceLocation id, JsonObject json) {
            return new CableColorRecipe(id, CraftingBookCategory.MISC);
        }

        @Override
        public CableColorRecipe fromNetwork(ResourceLocation id, FriendlyByteBuf buf) {
            return new CableColorRecipe(id, CraftingBookCategory.MISC);
        }

        @Override
        public void toNetwork(FriendlyByteBuf buf, CableColorRecipe recipe) {
        }
    }
}*/
//?}
