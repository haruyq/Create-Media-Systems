package org.haruyq.createmediasystems.items.instrument;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.items.power.PowerFeature;
import org.haruyq.createmediasystems.pedalboard.BoardSize;
import org.haruyq.createmediasystems.pedalboard.CableColor;
import org.haruyq.createmediasystems.pedalboard.JackAddress;
import org.haruyq.createmediasystems.pedalboard.PedalBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalCableItem;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkData;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlock;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents;
import org.haruyq.createmediasystems.pedalboard.PedalboardFeature;

@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public final class InstrumentGameTests {
    @GameTest(template = "empty")
    public static void allSixInstrumentsCraftAndRequireAFreeSupportingHand(GameTestHelper test) {
        var level = test.getLevel();
        var player = test.makeMockPlayer(GameType.SURVIVAL);
        var dyes = List.of(Items.RED_DYE, Items.WHITE_DYE, Items.BROWN_DYE, Items.BLACK_DYE);
        for (int i = 0; i < InstrumentFeature.ITEMS.size(); i++) {
            var item = InstrumentFeature.ITEMS.get(i);
            Item air = Items.AIR, iron = AllItems.IRON_SHEET.get(), brass = AllItems.BRASS_SHEET.get();
            List<Item> grid = switch (item.get().kind) {
                case STRATOCASTER -> List.of(air, air, iron, air, Items.STRING, Items.OAK_PLANKS, dyes.get(i), Items.NOTE_BLOCK, Items.LEATHER);
                case FLUTE -> List.of(air, air, Items.IRON_NUGGET, air, iron, Items.NOTE_BLOCK, Items.NOTE_BLOCK, iron, air);
                case TRUMPET -> List.of(air, air, brass, AllItems.BRASS_NUGGET.get(), AllItems.BRASS_INGOT.get(), Items.NOTE_BLOCK, brass, brass, air);
                default -> throw new AssertionError(item.getId());
            };
            var input = CraftingInput.of(3, 3, grid.stream().map(Item::getDefaultInstance).toList());
            var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow();
            var stack = recipe.value().assemble(input, level.registryAccess());
            test.assertTrue(recipe.id().equals(item.getId()) && stack.is(item.get()) && !recipe.value().isSpecial(),
                    "Craftable recipe viewer entry for " + item.getId());
            for (var hand : InteractionHand.values()) {
                var support = hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
                player.setItemInHand(hand, stack);
                player.setItemInHand(support, new ItemStack(Items.TORCH));
                test.assertTrue(!item.get().use(level, player, hand).getResult().consumesAction(), "Needs a supporting hand");
                player.setItemInHand(support, ItemStack.EMPTY);
                test.assertTrue(item.get().use(level, player, hand).getResult().consumesAction(), "Right click starts playing");
                test.assertTrue(player.getItemInHand(hand) == stack && stack.getCount() == 1, "The instrument stays in hand");
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty")
    public static void pedalboardRequiresPowerAndRoutesThroughCablesAndPersistsState(GameTestHelper helper) {
        var level = helper.getLevel();
        var root = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlockAndUpdate(root, PedalboardFeature.BOARD_MEDIUM.get().defaultBlockState()
                .setValue(PedalboardBlock.FACING, Direction.SOUTH));
        var board = (PedalboardBlockEntity) level.getBlockEntity(root);
        helper.assertTrue(board != null, "Pedalboard BlockEntity missing");

        int mt2Id = board.mountPedal(PedalRegistry.get(PedalRegistry.METAL_ZONE_ID).defaultState(), 18.0f, 9.0f, 15f, false);
        int chorusId = board.mountPedal(PedalRegistry.get(PedalRegistry.CHORUS_ID).defaultState(), 10.0f, 9.0f, 0f, false);
        int psuId = board.mountPedal(PedalRegistry.get(PedalRegistry.POWER_SUPPLY_ID).defaultState(), 16.0f, 4.0f, 0f, true);
        helper.assertTrue(mt2Id > 0 && chorusId > 0 && psuId > 0, "Failed to mount angled pedals and under-mounted PSU");
        helper.assertTrue(!board.isUnitPowered(mt2Id), "Board pedal must be unpowered without DC cable");

        helper.assertTrue(board.connectInternal(PedalboardContents.CableKind.PATCH, CableColor.TWEED,
                mt2Id, "out", chorusId, "in", List.of(new PedalboardContents.Waypoint(14.0f, 6.0f, true))),
                "Failed to route under-board patch cable");
        helper.assertTrue(board.connectInternal(PedalboardContents.CableKind.DC, CableColor.BLACK,
                psuId, "dc_1", mt2Id, "dc", List.of()), "Failed to route DC to MT-2");
        helper.assertTrue(board.connectInternal(PedalboardContents.CableKind.DC, CableColor.BLACK,
                psuId, "dc_2", chorusId, "dc", List.of()), "Failed to route DC to Chorus");
        helper.assertTrue(board.isUnitPowered(mt2Id) && board.isUnitPowered(chorusId), "DC cables should power mounted pedals");

        // Verify Power Supply recipe uses BatteryItem
        var psuGrid = List.of(
                AllItems.IRON_SHEET.get(), AllItems.IRON_SHEET.get(), AllItems.IRON_SHEET.get(),
                Items.COPPER_INGOT, PowerFeature.BATTERY.get(), Items.COPPER_INGOT,
                Items.REDSTONE, Items.REDSTONE, Items.REDSTONE);
        var psuInput = CraftingInput.of(3, 3, psuGrid.stream().map(Item::getDefaultInstance).toList());
        var psuRecipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, psuInput, level).orElseThrow();
        helper.assertTrue(psuRecipe.value().assemble(psuInput, level.registryAccess()).is(PedalboardFeature.POWER_SUPPLY_ITEM.get()),
                "Power supply recipe should craft with BatteryItem");

        // Verify whole-board snapshot persistence
        var saved = board.snapshot();
        var restored = new PedalboardBlockEntity(root, level.getBlockState(root));
        restored.loadContents(saved);
        helper.assertTrue(restored.pedals().size() == 3 && restored.cables().size() == 3, "Board contents did not round-trip");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void floorMetalZoneKnobsAndBypassWorkStandalone(GameTestHelper helper) {
        var level = helper.getLevel();
        var grid = List.of(Items.COMPARATOR, Items.COMPARATOR, Items.COMPARATOR, Items.LEVER, Items.REDSTONE,
                Items.LEVER, Items.AIR, AllBlocks.COPPER_CASING.asItem(), Items.AIR);
        var input = CraftingInput.of(3, 3, grid.stream().map(Item::getDefaultInstance).toList());
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level).orElseThrow();
        helper.assertTrue(recipe.value().assemble(input, level.registryAccess()).is(PedalboardFeature.METAL_ZONE_ITEM.get()),
                "The Metal Zone recipe should craft a placeable pedal");

        var pos = helper.absolutePos(new BlockPos(0, 2, 0));
        var switchHit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
        var player = helper.makeMockPlayer(GameType.CREATIVE);
        level.setBlockAndUpdate(pos, PedalboardFeature.METAL_ZONE.get().defaultBlockState());
        var pedal = (PedalBlockEntity) level.getBlockEntity(pos);
        helper.assertTrue(pedal != null, "Floor pedal BlockEntity missing");
        pedal.setControl(5, 88);
        helper.assertTrue(pedal.pedalState().value(5) == 88, "Knob value did not update");

        // Floor pedal is powered standalone without DC cables
        var rig = PedalNetworkData.get(level).snapshot().resolveFrom(level, JackAddress.floor(pos, "in"), List.of());
        helper.assertTrue(rig.chain().size() == 1 && rig.chain().getFirst().powered(), "Floor pedal must be powered standalone");

        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        level.getBlockState(pos).useWithoutItem(level, player, switchHit);
        helper.assertTrue(!pedal.pedalState().enabled() && pedal.pedalState().value(5) == 88,
                "Footswitch should bypass while keeping knob settings");
        helper.succeed();
    }
}
