package org.haruyq.createmediasystems.items.launcher.client;

import static org.haruyq.createmediasystems.client.PonderScenes.hold;
import static org.haruyq.createmediasystems.client.PonderScenes.holder;
import static org.haruyq.createmediasystems.client.PonderScenes.notes;
import static org.haruyq.createmediasystems.client.PonderScenes.plate;
import static org.haruyq.createmediasystems.client.PonderScenes.say;


import org.haruyq.createmediasystems.items.launcher.DiscProjectile;
import org.haruyq.createmediasystems.items.launcher.LauncherFeature;

import com.simibubi.create.Create;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.element.ElementLink;
import net.createmod.ponder.api.element.EntityElement;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.createmod.ponder.api.scene.Selection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Rotations;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** The Ponder scene of the Disc Launcher with its aim module. */
public final class LauncherPonder {
    private LauncherPonder() {
    }

    public static void register(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.forComponents(LauncherFeature.DISC_LAUNCHER.getId(), LauncherFeature.LAUNCHER_AIM_MODULE_ITEM.getId())
                .addStoryBoard(Create.asResource("redstone_link"), LauncherPonder::launcher);
    }

    private static void launcher(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = plate(builder, "disc_launcher", "The Disc Launcher");
        // As in the display's scene: the wall stands at the back, its face towards the camera at z = 3.
        Selection wall = util.select().fromTo(0, 1, 3, 4, 3, 3);
        scene.world().setBlocks(wall, Blocks.STONE_BRICKS.defaultBlockState(), false);
        scene.world().showSection(wall, Direction.DOWN);
        scene.idle(15);
        Vec3 hit = util.vector().of(2.5, 2.5, 2.97);
        ItemStack launcher = new ItemStack(LauncherFeature.DISC_LAUNCHER.get());
        // A player stand-in near the camera, facing the wall with the launcher raised.
        // Both arms forward as a player's are when holding it (LauncherClient.poseArms).
        ElementLink<EntityElement> player = holder(scene, util.vector().of(2.5, 1, 0.6), 0, launcher,
                new Rotations(-81, -7, 0), new Rotations(-80, 24, -6));
        scene.idle(10);
        Vec3 shooter = util.vector().of(2.5, 2.4, 0.9);

        say(scene, 130, shooter, "The Disc Launcher runs on up to four Battery Packs. Carry charged ones and press R to load them into its empty slots; flat ones go back into your inventory. Shift+R takes them all out.");

        scene.overlay().showControls(shooter, Pointing.DOWN, 60).leftClick();
        scene.idle(10);
        stuckDisc(scene, hit);
        notes(scene, hit, 80);
        say(scene, 110, shooter, "Hold left-click to fire. It fires the disc in your off hand, or else the first music disc, Custom Disc, DVD or Blu-ray you carry, and never uses it up. When the batteries run flat, it loads charged ones you carry by itself.");
        say(scene, 130, hit, PonderPalette.GREEN, "A disc that hits a block sticks in it and plays its track from the start for everyone nearby. It stays until its track ends or a minute passes, and disappears if the block is removed.");
        Vec3 zombieAt = util.vector().of(0.8, 1, 2.3);
        scene.world().createEntity(level -> {
            Zombie zombie = new Zombie(level);
            zombie.setPos(zombieAt);
            zombie.setYRot(180);
            zombie.yRotO = 180;
            zombie.setYBodyRot(180);
            zombie.yBodyRotO = 180;
            zombie.setYHeadRot(180);
            zombie.yHeadRotO = 180;
            return zombie;
        });
        scene.idle(10);
        say(scene, 120, zombieAt.add(0, 1.7, 0), "A disc that hits a creature damages it, twice as much on a headshot, and plays stuck to it for up to ten seconds, or until its track ends or the creature dies. A shot that hits nothing disappears within five seconds.");

        BlockPos table = util.grid().at(0, 1, 1);
        scene.world().setBlock(table, Blocks.SMITHING_TABLE.defaultBlockState(), false);
        scene.world().showSection(util.select().position(table), Direction.DOWN);
        scene.idle(15);
        scene.overlay().showControls(util.vector().topOf(table), Pointing.DOWN, 50).rightClick()
                .withItem(new ItemStack(LauncherFeature.LAUNCHER_AIM_MODULE_ITEM.get()));
        say(scene, 110, util.vector().topOf(table), "To install a Predictive Aim Module, put the module, the Disc Launcher and a Sturdy Sheet into a smithing table, from left to right.");

        ItemStack fitted = launcher.copy();
        fitted.set(LauncherFeature.LAUNCHER_AIM_MODULE.get(), true);
        hold(scene, player, fitted);
        scene.overlay().showControls(shooter, Pointing.DOWN, 50).rightClick();
        scene.idle(10);
        say(scene, 130, shooter, "With the module installed, holding right-click to aim locks onto a creature you can harm near your crosshair. Your view then turns to where a disc will meet it, even while it moves.");
    }

    /** A launched disc stuck in the wall whose face is at {@code at}, that face toward the camera. */
    private static void stuckDisc(CreateSceneBuilder scene, Vec3 at) {
        scene.world().createEntity(level -> {
            DiscProjectile disc = new DiscProjectile(LauncherFeature.DISC_PROJECTILE.get(), level);
            CompoundTag tag = new CompoundTag();
            tag.putBoolean("CmsDiscEmbedded", true);
            disc.readAdditionalSaveData(tag);
            disc.setPos(at);
            disc.setYRot(0);
            disc.yRotO = 0;
            return disc;
        });
    }
}
