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
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountLayer;

/** Changes a pedalboard's finish (slatted black/silver/walnut, black/tweed hardcase) while preserving loaded pedals. */
public final class BoardFinishRecipe extends CustomRecipe {
    public BoardFinishRecipe(CraftingBookCategory category) {
        super(category);
    }

    @Override
    public boolean matches(CraftingInput input, Level level) {
        return !assemble(input, level.registryAccess()).isEmpty();
    }

    @Override
    public ItemStack assemble(CraftingInput input, HolderLookup.Provider registries) {
        if (input.ingredientCount() != 2) return ItemStack.EMPTY;
        ItemStack board = ItemStack.EMPTY;
        BoardSize.Finish finish = null;
        for (ItemStack item : input.items()) {
            if (item.isEmpty()) continue;
            if (item.getItem() instanceof PedalboardItem && board.isEmpty()) {
                board = item;
            } else if (BoardSize.Finish.acceptsMaterial(item.getItem()) && finish == null) {
                finish = BoardSize.Finish.byMaterial(item.getItem());
            } else {
                return ItemStack.EMPTY;
            }
        }
        if (board.isEmpty() || finish == null) return ItemStack.EMPTY;
        PedalboardContents contents = PedalboardItem.contentsOf(board);
        // Refuse converting a board with under-mounted units into a flat case.
        if (!finish.slatted && contents.pedals().stream().anyMatch(p -> p.layer() == MountLayer.UNDER)) {
            return ItemStack.EMPTY;
        }
        return PedalboardItem.withContents(board.copyWithCount(1), contents.withFinish(finish));
    }

    @Override
    public boolean canCraftInDimensions(int width, int height) {
        return width * height >= 2;
    }

    @Override
    public RecipeSerializer<?> getSerializer() {
        return PedalboardFeature.BOARD_FINISH_RECIPE.get();
    }

    public static final class Serializer implements RecipeSerializer<BoardFinishRecipe> {
        private static final BoardFinishRecipe INSTANCE = new BoardFinishRecipe(CraftingBookCategory.MISC);
        private static final MapCodec<BoardFinishRecipe> CODEC = MapCodec.unit(INSTANCE);
        private static final StreamCodec<RegistryFriendlyByteBuf, BoardFinishRecipe> STREAM =
                StreamCodec.of((buf, recipe) -> {}, buf -> INSTANCE);

        @Override
        public MapCodec<BoardFinishRecipe> codec() {
            return CODEC;
        }

        @Override
        public StreamCodec<RegistryFriendlyByteBuf, BoardFinishRecipe> streamCodec() {
            return STREAM;
        }
    }
}
