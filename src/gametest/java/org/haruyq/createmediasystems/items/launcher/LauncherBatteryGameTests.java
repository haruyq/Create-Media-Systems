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
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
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

    /** A launcher with {@code count} full batteries, the rest of its slots empty. */
    static ItemStack launcher(int count) {
        ItemStack launcher = new ItemStack(LauncherFeature.DISC_LAUNCHER.get());
        var batteries = new java.util.ArrayList<ItemStack>();
        for (int i = 0; i < LauncherMagazine.SLOTS; i++) batteries.add(i < count ? battery(BatteryItem.CAPACITY) : ItemStack.EMPTY);
        LauncherMagazine.setBatteries(launcher, batteries);
        return launcher;
    }

    private static boolean fire(GameTestHelper h, net.minecraft.world.entity.player.Player player, ItemStack gun) {
        player.getCooldowns().removeCooldown(gun.getItem());
        gun.remove(LauncherFeature.LAUNCHER_SHOT_AT.get());
        boolean fired = DiscLauncherItem.fire(player, player.getYRot(), player.getXRot());
        h.getLevel().getEntitiesOfClass(DiscProjectile.class, player.getBoundingBox().inflate(2)).forEach(net.minecraft.world.entity.Entity::discard);
        return fired;
    }

    @GameTest(batch = "launcher", template="empty")
    public static void fourBatteriesFireEveryShotThenReloadByThemselves(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        player.setPos(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
        ItemStack gun = launcher(4);
        player.getInventory().setItem(0, gun);
        player.getInventory().setItem(40, original());
        player.getInventory().setItem(4, battery(BatteryItem.CAPACITY));
        h.assertTrue(LauncherMagazine.count(gun) == LauncherMagazine.MAX_SHOTS && LauncherMagazine.MAX_SHOTS == 195,
                "Four 244800 FE batteries hold 195 shots of 5000 FE");
        for (int fired = 1; fired <= LauncherMagazine.MAX_SHOTS; fired++) {
            player.setShiftKeyDown(fired % 2 == 0);
            h.assertTrue(fire(h, player, gun), "Round " + fired + " fires, including while crouched");
            h.assertTrue(!LauncherMagazine.reloading(gun) && LauncherMagazine.count(gun) == LauncherMagazine.MAX_SHOTS - fired,
                    "Each shot spends exactly 5000 FE and starts no reload");
            if (fired == 100) {
                gun = ItemStack.parse(h.getLevel().registryAccess(), gun.save(h.getLevel().registryAccess())).orElseThrow();
                player.getInventory().setItem(0, gun);
            }
        }
        h.assertTrue(ItemStack.matches(player.getInventory().getItem(40), original()), "Firing never uses up the disc");
        h.assertTrue(!fire(h, player, gun) && LauncherMagazine.reloading(gun) && !LauncherMagazine.ejecting(gun),
                "An empty magazine starts loading the carried battery instead of firing");
        h.assertTrue(player.getInventory().getItem(4).isEmpty(), "The incoming battery is held by the launcher");
        LauncherMagazine.finish(player, gun);
        // 4 x 244800 - 195 x 5000 = 4200 FE stay in the last slot; the spare goes into the first flat one.
        h.assertTrue(LauncherMagazine.count(gun) == (BatteryItem.CAPACITY + 4200) / LauncherMagazine.ENERGY_PER_SHOT
                && LauncherMagazine.installed(gun) == 4, "The charged battery replaces a flat one and the rest stay installed");
        h.assertTrue(player.getInventory().items.stream().filter(b -> BatteryItem.fits(b) && ChargeableItem.energy(b) == 0).count() == 1,
                "The replaced flat battery comes back once");
        h.succeed();
    }

    @GameTest(batch = "launcher", template="empty")
    public static void theDiscComesFromTheOffHandFirstThenTheInventory(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        player.setPos(Vec3.atCenterOf(h.absolutePos(new BlockPos(1, 3, 1))));
        ItemStack gun = launcher(1);
        player.getInventory().setItem(0, gun);
        h.assertTrue(!fire(h, player, gun) && LauncherMagazine.count(gun) == 48, "Without a disc nothing fires and no energy is spent");
        var inPack = new ItemStack(Items.MUSIC_DISC_CAT);
        var playback = DiscPlayback.prepare(h.getLevel(), inPack).at(400);
        inPack.set(LauncherFeature.DISC_PLAYBACK.get(), playback);
        player.getInventory().setItem(20, inPack);
        player.getInventory().setItem(3, new ItemStack(Items.STONE));
        player.getInventory().setItem(40, original());
        h.assertTrue(ItemStack.matches(DiscLauncherItem.disc(player), original()), "The off hand goes first");
        player.getInventory().setItem(40, ItemStack.EMPTY);
        h.assertTrue(DiscLauncherItem.disc(player) == inPack, "Without one in the off hand, the inventory's first disc is used");
        h.assertTrue(DiscLauncherItem.fire(player, 0, 0), "It fires");
        var disc = h.getLevel().getEntitiesOfClass(DiscProjectile.class, player.getBoundingBox().inflate(2)).getFirst();
        h.assertTrue(disc.playbackPositionTicks() == 0
                && !disc.getItem().get(LauncherFeature.DISC_PLAYBACK.get()).id().equals(playback.id()),
                "The projection has its own identity and starts from the beginning");
        h.assertTrue(inPack.get(LauncherFeature.DISC_PLAYBACK.get()).equals(playback) && inPack.getCount() == 1,
                "Firing keeps the carried disc and its own playback state");
        h.succeed();
    }

    @GameTest(batch = "launcher", template="empty")
    public static void readoutChangesOnlyWhenTheReloadCommits(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        ItemStack gun = new ItemStack(LauncherFeature.DISC_LAUNCHER.get());
        player.getInventory().setItem(0, gun);
        h.assertTrue(!LauncherReadout.of(player, gun).hasBattery() && LauncherReadout.of(player, gun).shots() == 0, "An empty gun reads empty");
        LauncherMagazine.setBatteries(gun, List.of(battery(23000)));
        player.getInventory().setItem(4, battery(BatteryItem.CAPACITY));
        h.assertTrue(LauncherMagazine.reserve(player, gun, h.getLevel().getGameTime()), "A manual reload fills the empty slots");
        h.assertTrue(LauncherReadout.of(player, gun).shots() == 4 && LauncherReadout.of(player, gun).batteries() == 1,
                "The incoming battery cannot change the readout before it is in");
        LauncherMagazine.finish(player, gun);
        h.assertTrue(LauncherReadout.of(player, gun).shots() == (23000 + BatteryItem.CAPACITY) / LauncherMagazine.ENERGY_PER_SHOT
                && LauncherReadout.of(player, gun).batteries() == 2, "Committing the reload changes the readout");
        h.succeed();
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

    @GameTest(batch = "launcher", template="empty")
    public static void interruptedReloadKeepsEveryBatteryAcrossSave(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        ItemStack launcher = new ItemStack(LauncherFeature.DISC_LAUNCHER.get());
        ItemStack old = battery(2000), next = battery(120000);
        LauncherMagazine.setBatteries(launcher, List.of(old, battery(0)));
        player.getInventory().setItem(0, launcher);
        player.getInventory().setItem(4, next.copy());
        h.assertTrue(LauncherMagazine.reserve(player, launcher, h.getLevel().getGameTime()), "Reload starts");
        h.assertTrue(player.getInventory().getItem(4).isEmpty() && !LauncherMagazine.spend(launcher),
                "The incoming battery is held, and firing is locked");
        var restored = ItemStack.parse(h.getLevel().registryAccess(), launcher.save(h.getLevel().registryAccess())).orElseThrow();
        player.getInventory().setItem(0, restored);
        h.assertTrue(ItemStack.matches(next, LauncherMagazine.pending(restored).get(1)),
                "The flat battery's slot gets the charged one, and a save mid-reload keeps it");
        h.assertTrue(LauncherMagazine.finish(player, restored), "Recovered reload finishes");
        h.assertTrue(ItemStack.matches(old, LauncherMagazine.batteries(restored).get(0)) && ItemStack.matches(next, LauncherMagazine.batteries(restored).get(1))
                && player.getInventory().countItem(PowerFeature.BATTERY.get()) == 1, "Only the flat battery comes back, exactly once");
        h.assertTrue(!LauncherMagazine.finish(player, restored) && player.getInventory().countItem(PowerFeature.BATTERY.get()) == 1,
                "Finishing twice cannot duplicate a battery");
        h.succeed();
    }

    @GameTest(batch = "launcher", template="empty")
    public static void ejectTakesOutEveryBattery(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        ItemStack launcher = launcher(3);
        player.getInventory().setItem(0, launcher);
        h.assertTrue(LauncherMagazine.eject(player, launcher, 0), "Batteries can be ejected");
        LauncherMagazine.finish(player, launcher);
        h.assertTrue(LauncherMagazine.installed(launcher) == 0 && player.getInventory().countItem(PowerFeature.BATTERY.get()) == 3,
                "All three come back");
        h.assertTrue(!LauncherMagazine.eject(player, launcher, 0), "An empty launcher has nothing to eject");
        h.succeed();
    }

    @GameTest(batch = "launcher", template="empty")
    public static void legacyAmmoIsRefundedOnce(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        ItemStack launcher = new ItemStack(LauncherFeature.DISC_LAUNCHER.get());
        launcher.set(LauncherFeature.LAUNCHER_LOADED.get(), List.of(original()));
        launcher.set(LauncherFeature.LAUNCHER_RESERVED.get(), List.of(original()));
        launcher.set(LauncherFeature.LAUNCHER_RELOAD_START.get(), 12L);
        LauncherMagazine.migrateLegacy(player, launcher);
        LauncherMagazine.migrateLegacy(player, launcher);
        h.assertTrue(player.getInventory().countItem(AudioFeature.CUSTOM_DISC.get()) == 2,
                "All pre-cell originals are refunded once rather than deleted or duplicated");
        h.assertTrue(!LauncherMagazine.reloading(launcher) && LauncherMagazine.count(launcher) == 0, "Raw discs never fuel the gun");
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

        var launcherTag = (CompoundTag) new ItemStack(LauncherFeature.DISC_LAUNCHER.get()).save(access);
        var components = launcherTag.getCompound("components");
        var slot = new CompoundTag();
        slot.putInt("slot", 0);
        slot.put("item", oldCell(h, "copper_disc_cell", 1, 12000));
        var list = new net.minecraft.nbt.ListTag();
        list.add(slot);
        components.put(CreateMediaSystems.id("launcher_cell").toString(), list);
        launcherTag.put("components", components);
        ItemStack launcher = ItemStack.parse(access, launcherTag).orElseThrow();
        h.assertTrue(LauncherMagazine.batteries(launcher).get(0).has(LauncherFeature.CELL_MASTER.get()), "A launcher's loaded cell still loads");
        var owner = h.makeMockPlayer(GameType.SURVIVAL);
        LauncherMagazine.migrateLegacy(owner, launcher);
        h.assertTrue(owner.getInventory().countItem(AudioFeature.CUSTOM_DISC.get()) == 1 && LauncherMagazine.installed(launcher) == 0
                && owner.getInventory().countItem(PowerFeature.BATTERY.get()) == 0,
                "The loaded cell leaves the launcher as its disc");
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

    @GameTest(batch = "launcher", template="empty")
    public static void everyShotDeals25DamageAndForgetsAnOldTier(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        var target = new IronGolem(EntityType.IRON_GOLEM, h.getLevel());
        var point = h.absolutePos(new BlockPos(1, 2, 1));
        target.setPos(point.getX(), point.getY(), point.getZ());
        var shot = new DiscProjectile(h.getLevel(), player, original());
        h.assertTrue(shot.getPickResult().isEmpty(), "Creative pick-block cannot copy the disc from a projection");
        shot.onHitEntity(new EntityHitResult(target));
        h.assertTrue(Math.abs(target.getHealth() - 75) < .01, "A body hit deals 25");
        CompoundTag tag = new CompoundTag(); shot.save(tag);
        tag.putInt("CmsDiscCellTier", 6);
        var loaded = new DiscProjectile(LauncherFeature.DISC_PROJECTILE.get(), h.getLevel()); loaded.load(tag);
        h.assertTrue(loaded.damage() == 25, "A disc saved with a cell tier still deals 25");
        h.succeed();
    }

    @GameTest(batch = "launcher", template="empty", timeoutTicks=40)
    public static void legacyReloadLightExpiresWithoutLeavingABlockBehind(GameTestHelper h) {
        BlockPos feet = h.absolutePos(new BlockPos(1, 1, 1));
        // As an old save left it: the block, and the scheduled tick that was to remove it.
        h.getLevel().setBlockAndUpdate(feet.above(), LauncherFeature.RELOAD_GLOW.get().defaultBlockState());
        h.getLevel().scheduleTick(feet.above(), LauncherFeature.RELOAD_GLOW.get(), 8);
        h.assertTrue(h.getLevel().getBlockState(feet.above()).is(LauncherFeature.RELOAD_GLOW.get()), "Legacy saves may still contain the old white light block");
        h.runAfterDelay(12, () -> {
            h.assertTrue(h.getLevel().getBlockState(feet.above()).isAir(), "The temporary light cannot remain after reloading stops");
            h.succeed();
        });
    }

    @GameTest(batch = "launcher", template="empty")
    public static void magazineLightingDoesNotPlaceBlocksInTheWorld(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        BlockPos feet = h.absolutePos(new BlockPos(1, 1, 1));
        player.setPos(feet.getX() + .5, feet.getY(), feet.getZ() + .5);
        h.getLevel().setBlockAndUpdate(feet.above(), Blocks.AIR.defaultBlockState());
        ItemStack gun = launcher(4);
        gun.set(LauncherFeature.LAUNCHER_RELOAD_START.get(), h.getLevel().getGameTime() - 20);
        gun.getItem().inventoryTick(gun, h.getLevel(), player, 0, true);
        h.assertTrue(h.getLevel().getBlockState(feet.above()).isAir(), "Magazine light is a client RGB pass and cannot mutate a server block");
        h.succeed();
    }

    @GameTest(batch = "launcher", template="empty")
    public static void decoderDurationOnlyFillsUnknownMetadataAndPersists(GameTestHelper h) {
        var player = h.makeMockPlayer(GameType.SURVIVAL);
        var shot = new DiscProjectile(h.getLevel(), player, original());
        for (double invalid : new double[] {Double.NaN, Double.POSITIVE_INFINITY, -1, 0, 86401}) shot.learnLength(invalid);
        h.assertTrue(shot.trackLength() < 0, "Invalid decoder metadata cannot change the server lifetime");
        shot.learnLength(254);
        shot.learnLength(1);
        h.assertTrue(shot.trackLength() == 254, "A later client cannot shorten an established track");
        CompoundTag tag = new CompoundTag(); shot.save(tag);
        var restored = new DiscProjectile(LauncherFeature.DISC_PROJECTILE.get(), h.getLevel()); restored.load(tag);
        h.assertTrue(restored.trackLength() == 254, "Chunk reload keeps the established duration");
        restored.musicStartedAgo(254 * 20);
        h.assertTrue(!restored.tickPlayback() && restored.isRemoved(), "An expired reloaded projection disappears immediately");
        h.succeed();
    }
}
