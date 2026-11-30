package org.haruyq.createmediasystems.items.partybox.stage320;

import org.haruyq.createmediasystems.items.power.PowerFeature;
import org.haruyq.createmediasystems.items.power.BatteryItem;
import org.haruyq.createmediasystems.items.power.ChargeableItem;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.items.launcher.LauncherFeature;
import org.haruyq.createmediasystems.disc.DiscFeature;
import org.haruyq.createmediasystems.stream.DiscUrl;
import com.simibubi.create.AllItems;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public final class PartyBoxGameTests {
    private static net.neoforged.neoforge.common.util.FakePlayer player(GameTestHelper h) {
        var p=new net.neoforged.neoforge.common.util.FakePlayer(h.getLevel(),new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),"PartyBoxTest"));
        h.getLevel().addFreshEntity(p); return p;
    }
    private static PartyBoxEntity box(GameTestHelper h,int energy) {
        var box=new PartyBoxEntity(PartyBoxFeature.PARTYBOX_ENTITY.get(),h.getLevel());
        var p=h.absolutePos(new BlockPos(1,1,1));box.setPos(p.getX()+.5,p.getY(),p.getZ()+.5);
        ItemStack battery=new ItemStack(PowerFeature.BATTERY.get());ChargeableItem.setEnergy(battery,energy);
        box.inventory.setItem(1,battery);box.inventory.setItem(0,new ItemStack(Items.MUSIC_DISC_CAT));
        return box;
    }
    @GameTest(batch = "launcher", template="empty") public static void movingAndSavingKeepsTheSameMusicClockAndBothOriginalItems(GameTestHelper h) {
        var box=box(h,BatteryItem.CAPACITY);CompoundTag tag=new CompoundTag();box.save(tag);
        tag.putLong("Start",h.getLevel().getGameTime()-210);tag.putLong("Offset",70);box.load(tag);
        h.assertTrue(box.positionTicks()==280 && box.playing(),"World reload restores the authoritative playing clock");
        box.setPos(box.getX()+12,box.getY(),box.getZ()+2);
        h.assertTrue(box.positionTicks()==280,"Dragging cannot restart a song");
        ItemStack portable=box.portableItem();var restored=new PartyBoxEntity(PartyBoxFeature.PARTYBOX_ENTITY.get(),h.getLevel());
        restored.loadPortable(portable.get(PartyBoxFeature.PARTYBOX_STATE.get()));
        h.assertTrue(!restored.playing() && restored.positionTicks()==280,"Packed speakers pause at their actual position");
        h.assertTrue(restored.inventory.getItem(0).is(Items.MUSIC_DISC_CAT) && restored.energy()==BatteryItem.CAPACITY,"One packed item owns its CD and battery");
        restored.play();h.assertTrue(restored.positionTicks()==280,"Unpacking resumes rather than restarting");h.succeed();
    }
    @GameTest(batch = "launcher", template="empty") public static void unloadingChargesTheWholeElapsedIntervalAndStopsAtActualDepletion(GameTestHelper h) {
        var box=box(h,1);CompoundTag tag=new CompoundTag();box.save(tag);
        long now=h.getLevel().getGameTime();tag.putLong("PowerAt",now-1000);tag.putLong("Start",now-1000);
        box.load(tag);box.tick();
        h.assertTrue(box.energy()==0 && !box.playing(),"An unloaded battery cannot provide free power");
        h.assertTrue(box.positionTicks()>0 && box.positionTicks()<10,"Clock freezes when the last FE ran out, not when the chunk reloaded");
        h.assertTrue(box.inventory.getItem(0).is(Items.MUSIC_DISC_CAT),"Depletion preserves the real source disc");h.succeed();
    }
    @GameTest(batch = "launcher", template="empty") public static void batteryCanUseTheExistingCreateChargerAndFESimulationIsPure(GameTestHelper h) {
        ItemStack battery=new ItemStack(PowerFeature.BATTERY.get());
        var port=battery.getCapability(Capabilities.EnergyStorage.ITEM);
        h.assertTrue(port!=null && port.receiveEnergy(1000,true)==1000 && ChargeableItem.energy(battery)==0,"FE simulation changes nothing");
        BlockPos pos=h.absolutePos(new BlockPos(1,1,1));h.getLevel().setBlockAndUpdate(pos,LauncherFeature.DISC_CELL_CHARGER.get().defaultBlockState());
        var charger=(org.haruyq.createmediasystems.items.launcher.DiscCellCharger)h.getLevel().getBlockEntity(pos);charger.insert(battery);
        var dock=h.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK,pos,null);dock.receiveEnergy(777,false);
        h.assertTrue(ChargeableItem.energy(charger.cell())==777,"The normal rotation/FE charger charges a real PartyBox battery");
        h.assertTrue(port.extractEnergy(1000,false)==0,"Battery cannot generate free energy");h.succeed();
    }
    @GameTest(batch = "launcher", template="empty") public static void unloadedFinishedSongsStopConsumingPowerAtTheirEnd(GameTestHelper h) {
        var box=box(h,BatteryItem.CAPACITY);CompoundTag tag=new CompoundTag();box.save(tag);
        long now=h.getLevel().getGameTime();tag.putLong("PowerAt",now-1000);tag.putLong("Start",now-1000);tag.putDouble("Duration",10);
        box.load(tag);box.tick();
        h.assertTrue(!box.playing() && box.positionTicks()==0,"Finished track returns to its beginning");
        h.assertTrue(box.energy()>=BatteryItem.CAPACITY-39,"Only the ten seconds of actual music drain the battery");h.succeed();
    }
    @GameTest(batch = "launcher", template="empty") public static void bluRayAdvancesAcrossUnloadAndKeepsItsPlaylistWhenPacked(GameTestHelper h) {
        var box=box(h,10000);
        var owner=java.util.UUID.randomUUID();
        var first=new DiscUrl(owner,java.util.UUID.randomUUID()).toString();
        var second=new DiscUrl(owner,java.util.UUID.randomUUID()).toString();
        var disc=new ItemStack(DiscFeature.BLU_RAY.get());
        disc.set(DiscFeature.PLAYLIST.get(),java.util.List.of(first,second));
        box.inventory.setItem(0,disc);
        box.learnLength(5);
        var tag=new CompoundTag();box.save(tag);
        long now=h.getLevel().getGameTime();
        tag.putLong("PowerAt",now-160);tag.putLong("Start",now-160);
        box.load(tag);box.settlePower();
        h.assertTrue(box.playing() && box.track()==1 && second.equals(box.currentUrl()) && box.positionTicks()==60,
                "Time past the first track's end belongs to the second track after reload");
        box.learnLength(120);
        var packed=box.portableItem();var restored=new PartyBoxEntity(PartyBoxFeature.PARTYBOX_ENTITY.get(),h.getLevel());
        restored.loadPortable(packed.get(PartyBoxFeature.PARTYBOX_STATE.get()));
        h.assertTrue(!restored.playing() && restored.track()==1 && restored.positionTicks()==60
                && ItemStack.matches(disc,restored.disc()),"Packing preserves the track, its position and the original Blu-ray playlist");
        h.succeed();
    }
    @GameTest(batch = "launcher", template="empty") public static void rightClicksSwapTheDiscAndBatteryAndAWrenchTakesTheBatteryOut(GameTestHelper h) {
        var box=new PartyBoxEntity(PartyBoxFeature.PARTYBOX_ENTITY.get(),h.getLevel());
        var at=h.absolutePos(new BlockPos(1,1,1));box.setPos(at.getX()+.5,at.getY(),at.getZ()+.5);h.getLevel().addFreshEntity(box);
        var p=h.makeMockPlayer(GameType.SURVIVAL);p.setPos(box.getX(),box.getY(),box.getZ()+1);
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.MUSIC_DISC_CAT));
        h.assertTrue(box.interact(p,InteractionHand.MAIN_HAND).consumesAction() && box.disc().is(Items.MUSIC_DISC_CAT)
                && p.getMainHandItem().isEmpty() && !box.playing(),"A disc goes in, and without a battery it waits");
        ItemStack battery=new ItemStack(PowerFeature.BATTERY.get());ChargeableItem.setEnergy(battery,10000);
        p.setItemInHand(InteractionHand.MAIN_HAND,battery);box.interact(p,InteractionHand.MAIN_HAND);
        h.assertTrue(box.energy()==10000 && box.playing() && p.getMainHandItem().isEmpty(),"A charged battery goes in and it plays");
        p.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(Items.MUSIC_DISC_13));box.interact(p,InteractionHand.MAIN_HAND);
        h.assertTrue(box.disc().is(Items.MUSIC_DISC_13) && p.getInventory().countItem(Items.MUSIC_DISC_CAT)==1,"Another disc hands back the old one");
        p.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);box.interact(p,InteractionHand.MAIN_HAND);
        h.assertTrue(box.disc().isEmpty() && !box.playing() && p.getInventory().countItem(Items.MUSIC_DISC_13)==1,"An empty hand takes the disc out");
        p.getInventory().clearContent();
        h.assertTrue(box.interact(p,InteractionHand.MAIN_HAND)==InteractionResult.PASS,"An empty hand on a box without a disc does nothing");
        p.setItemInHand(InteractionHand.MAIN_HAND,AllItems.WRENCH.asStack());box.interact(p,InteractionHand.MAIN_HAND);
        h.assertTrue(box.battery().isEmpty() && box.energy()==0 && p.getInventory().countItem(PowerFeature.BATTERY.get())==1
                && p.getInventory().countItem(AllItems.WRENCH.get())==1,"A wrench takes the battery out, with its charge");
        h.assertTrue(box.interact(p,InteractionHand.MAIN_HAND)==InteractionResult.PASS,"A wrench on a box without a battery does nothing");
        box.discard();h.succeed();
    }
    @GameTest(batch = "launcher", template="empty") public static void sneakingWithAnEmptyHandTakesAndLetsGoOfTheHandle(GameTestHelper h) {
        var box=box(h,10000);h.getLevel().addFreshEntity(box);var p=player(h);p.setPos(box.getX(),box.getY(),box.getZ()+1);
        p.setShiftKeyDown(true);
        h.assertTrue(box.interact(p,InteractionHand.MAIN_HAND).consumesAction() && box.puller().filter(p.getUUID()::equals).isPresent()
                && box.disc().is(Items.MUSIC_DISC_CAT),"Sneaking with an empty hand takes the handle and leaves the disc in");
        box.interact(p,InteractionHand.MAIN_HAND);
        h.assertTrue(box.puller().isEmpty(),"Doing it again lets go");
        p.setShiftKeyDown(false);box.interact(p,InteractionHand.MAIN_HAND);
        h.assertTrue(box.puller().isEmpty() && box.disc().isEmpty(),"Without sneaking an empty hand still takes the disc out");
        box.discard();p.discard();h.succeed();
    }
    @GameTest(batch = "launcher", template="empty",timeoutTicks=70) public static void trolleyUsesCollisionInsteadOfTeleportingThroughWalls(GameTestHelper h) {
        var box=box(h,10000);h.getLevel().addFreshEntity(box);var player=player(h);
        double start=box.getZ();player.setPos(box.getX(),box.getY(),start+1.8);player.setYRot(0);
        for(int x=0;x<=3;x++) for(int z=0;z<=4;z++) h.setBlock(x,0,z,Blocks.STONE);
        for(int x=0;x<=3;x++) for(int y=1;y<=3;y++) h.setBlock(x,y,2,Blocks.STONE);
        box.togglePull(player);
        h.runAfterDelay(35,()->{
            h.assertTrue(box.getZ()<start+.5,"Trolley does not cross the solid wall");
            h.assertTrue(box.seconds()>0 && box.inventory.getItem(0).is(Items.MUSIC_DISC_CAT),"A blocked trolley still plays the same CD");h.succeed();
        });
    }
    @GameTest(batch = "launcher", template="empty",timeoutTicks=40) public static void walkingKeepsTheHandleWithinReachInsteadOfAccumulatingSpringLag(GameTestHelper h) {
        var box=box(h,10000);h.getLevel().addFreshEntity(box);var p=player(h);
        double z=box.getZ()+.85;p.setPos(box.getX(),box.getY(),z);p.setYRot(0);
        for(int x=0;x<=3;x++)for(int zz=0;zz<=5;zz++)h.setBlock(x,0,zz,Blocks.STONE);
        box.togglePull(p);
        for(int i=1;i<=16;i++){int step=i;h.runAfterDelay(i,()->p.setPos(p.getX(),p.getY(),z+step*.12));}
        h.runAfterDelay(15,()->{
            h.assertTrue(box.distanceToSqr(p)<1.18*1.18,"Moving handle stays within reach while walking, not just after stopping");
            h.assertTrue(box.playing() && box.getZ()>z+.2,"The same playing speaker follows the walking player");h.succeed();
        });
    }
    @GameTest(batch = "launcher", template="empty") public static void hittingDropsExactlyOneSpeakerHoldingItsDiscAndBattery(GameTestHelper h) {
        var box=box(h,12345);h.getLevel().addFreshEntity(box);
        box.hurt(h.getLevel().damageSources().generic(),1);box.hurt(h.getLevel().damageSources().generic(),1);
        var drops=h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,box.getBoundingBox().inflate(2));
        h.assertTrue(box.isRemoved() && drops.size()==1 && drops.getFirst().getItem().is(PartyBoxFeature.PARTYBOX.get()),"One speaker item drops, once");
        var restored=new PartyBoxEntity(PartyBoxFeature.PARTYBOX_ENTITY.get(),h.getLevel());
        restored.loadPortable(drops.getFirst().getItem().get(PartyBoxFeature.PARTYBOX_STATE.get()));
        h.assertTrue(restored.disc().is(Items.MUSIC_DISC_CAT) && restored.energy()==12345,"The dropped item keeps its disc and battery");
        drops.getFirst().discard();h.succeed();
    }
}
