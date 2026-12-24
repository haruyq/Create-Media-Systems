package org.haruyq.createmediasystems.items.launcher;

import java.util.List;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.blocks.audio.AudioFeature;
import org.haruyq.createmediasystems.items.power.BatteryItem;
import org.haruyq.createmediasystems.items.power.ChargeableItem;
import org.haruyq.createmediasystems.items.power.PowerFeature;

import com.simibubi.create.AllBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public final class LauncherBatteryGameTests {
    private static ItemStack original() {
        ItemStack disc = new ItemStack(AudioFeature.CUSTOM_DISC.get());
        disc.set(AudioFeature.URL.get(), "https://youtu.be/m1TPvPU9WTw");
        disc.set(AudioFeature.TITLE.get(), "Persistent original");
        return disc;
    }

    static ItemStack battery(int energy) {
        ItemStack battery = new ItemStack(PowerFeature.BATTERY.get());
        ChargeableItem.setEnergy(battery, energy);
        return battery;
    }

    @GameTest(batch = "launcher", template="empty")
    public static void aBatteryTakesFeButNeverGivesAny(GameTestHelper h) {
        ItemStack battery = battery(0);
        var energy = battery.getCapability(Capabilities.EnergyStorage.ITEM);
        h.assertTrue(energy != null && energy.receiveEnergy(1_000_000, true) == BatteryItem.CAPACITY, "FE simulation reports its capacity");
        h.assertTrue(ChargeableItem.energy(battery) == 0, "Simulating a charge changes nothing");
        h.assertTrue(energy.receiveEnergy(1_000_000, false) == BatteryItem.CAPACITY, "FE fills it");
        h.assertTrue(energy.extractEnergy(10000, false) == 0, "A battery cannot be used to generate free power");
        h.succeed();
    }

    /** A disc cell as an older world saved it: {@code id}, holding a disc and a start time. */
    private static CompoundTag oldCell(GameTestHelper h, String id, int count, int energy) {
        ItemStack carrier = new ItemStack(PowerFeature.BATTERY.get());
        carrier.set(LauncherFeature.CELL_MASTER.get(), ItemContainerContents.fromItems(List.of(original())));
        carrier.set(LauncherFeature.CELL_START_SECONDS.get(), 90);
        carrier.set(PowerFeature.ENERGY.get(), energy);
        var tag = (CompoundTag) carrier.save(h.getLevel().registryAccess());
        tag.putString("id", CreateMediaSystems.id(id).toString());
        tag.putInt("count", count);
        return tag;
    }

    @GameTest(batch = "launcher", template="empty")
    public static void anOldCellTurnsIntoItsDiscAndAnEmptyOneIntoABattery(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        var access = h.getLevel().registryAccess();
        ItemStack cells = ItemStack.parse(access, oldCell(h, "chemi_disc_cell", 3, 5_000_000)).orElseThrow();
        h.assertTrue(cells.is(PowerFeature.BATTERY.get()) && cells.getCount() == 3, "An old cell loads under the battery's ID");
        player.getInventory().setItem(5, cells);
        cells.getItem().inventoryTick(cells, h.getLevel(), player, 5, false);
        h.assertTrue(player.getInventory().countItem(AudioFeature.CUSTOM_DISC.get()) == 3
                && player.getInventory().countItem(PowerFeature.BATTERY.get()) == 0,
                "Each cell that held a disc becomes that disc, with no battery left over");

        var emptyTag = oldCell(h, "netherite_disc_cell", 2, 5_000_000);
        emptyTag.getCompound("components").remove(CreateMediaSystems.id("cell_master").toString());
        ItemStack empty = ItemStack.parse(access, emptyTag).orElseThrow();
        var other = h.makeMockPlayer(GameType.SURVIVAL);
        other.getInventory().setItem(5, empty);
        empty.getItem().inventoryTick(empty, h.getLevel(), other, 5, false);
        h.assertTrue(other.getInventory().countItem(PowerFeature.BATTERY.get()) == 2 && empty.getCount() == 1
                && other.getInventory().items.stream().filter(BatteryItem::fits).allMatch(b -> !b.has(LauncherFeature.CELL_START_SECONDS.get())
                        && b.get(PowerFeature.ENERGY.get()) == BatteryItem.CAPACITY),
                "A cell without a disc becomes single batteries holding no more than a battery does");

        ItemStack battery = ItemStack.parse(access, new CompoundTag() {{ putString("id", CreateMediaSystems.id("partybox_battery").toString()); }}).orElseThrow();
        h.assertTrue(battery.is(PowerFeature.BATTERY.get()), "The PartyBox battery loads as the battery");
        h.succeed();
    }

    @GameTest(batch = "launcher", template="empty")
    public static void chargerSimulationSaveAndRemovalPreserveOneRealBattery(GameTestHelper h) {
        BlockPos pos = h.absolutePos(new BlockPos(1, 1, 1));
        h.getLevel().setBlockAndUpdate(pos, LauncherFeature.DISC_CELL_CHARGER.get().defaultBlockState());
        var charger = (DiscCellCharger) h.getLevel().getBlockEntity(pos);
        h.assertTrue(new ItemStack(Items.STONE_PICKAXE).isCorrectToolForDrops(charger.getBlockState())
                && !new ItemStack(Items.WOODEN_PICKAXE).isCorrectToolForDrops(charger.getBlockState()),
                "The charger is recoverable with its proper survival pickaxe tier");
        charger.insert(battery(0));
        var port = h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, pos, null);
        h.assertTrue(port != null && port.receiveEnergy(1000, true) == 1000 && ChargeableItem.energy(charger.cell()) == 0,
                "Charging simulation leaves the dock unchanged");
        port.receiveEnergy(1000, false);
        CompoundTag saved = charger.saveWithoutMetadata(h.getLevel().registryAccess());
        var restored = new DiscCellCharger(pos, charger.getBlockState());
        restored.loadWithComponents(saved, h.getLevel().registryAccess());
        h.assertTrue(ItemStack.matches(charger.cell(), restored.cell()), "Block save/reload keeps the exact energy");
        h.getLevel().destroyBlock(pos, false);
        var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(2));
        h.assertTrue(drops.size() == 1 && ChargeableItem.energy(drops.getFirst().getItem()) == 1000, "Breaking a charger returns its battery");
        h.succeed();
    }

    @GameTest(batch = "launcher", template="empty", timeoutTicks=100)
    public static void createRotationChargesABatteryWithoutAnElectricalAddon(GameTestHelper h) {
        BlockPos motor = h.absolutePos(new BlockPos(1, 1, 1));
        BlockPos dock = motor.above();
        h.getLevel().setBlockAndUpdate(motor, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(DirectionalBlock.FACING, net.minecraft.core.Direction.UP));
        h.getLevel().setBlockAndUpdate(dock, LauncherFeature.DISC_CELL_CHARGER.get().defaultBlockState());
        var charger = (DiscCellCharger) h.getLevel().getBlockEntity(dock);
        charger.insert(battery(0));
        h.runAfterDelay(30, () -> {
            h.assertTrue(Math.abs(charger.getSpeed()) >= 16 && ChargeableItem.energy(charger.cell()) > 0,
                    "A real Create shaft connection charges the battery without CEE, Plant or FE machinery");
            h.succeed();
        });
    }
}
