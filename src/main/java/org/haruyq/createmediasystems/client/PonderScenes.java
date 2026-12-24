package org.haruyq.createmediasystems.client;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.lighting.LightingFeature;

import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.element.ElementLink;
import net.createmod.ponder.api.element.EntityElement;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.minecraft.core.Rotations;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * What every feature's Ponder scene (hold W over the item) is made of. Scenes run on standalone Ponder base-plate
 * schematics ({@link #PLATE_5X5}, {@link #PLATE_5X8}, {@link #PLATE_7X7}) and place blocks directly into them.
 * Their English text is in the scenes; translations are in the lang files under {@code create_media_systems.ponder.<scene>.*}.
 */
public final class PonderScenes {
    public static final ResourceLocation PLATE_5X5 = CreateMediaSystems.id("plate_5x5");
    public static final ResourceLocation PLATE_5X8 = CreateMediaSystems.id("plate_5x8");
    public static final ResourceLocation PLATE_7X7 = CreateMediaSystems.id("plate_7x7");

    private PonderScenes() {
    }

    public static ItemStack tuningWrench() {
        return new ItemStack(LightingFeature.LIGHTING_LINK.get());
    }

    /** A scene on a 5x5 plate, shown, titled {@code title}. */
    public static SceneBuilder plate(SceneBuilder scene, String id, String title) {
        return plate(scene, id, title, 5);
    }

    /** A scene on a {@code size} by {@code size} plate, for a schematic at least that large, shown. */
    public static SceneBuilder plate(SceneBuilder scene, String id, String title, int size) {
        scene.title(id, title);
        scene.configureBasePlate(0, 0, size);
        scene.showBasePlate();
        scene.idle(10);
        return scene;
    }

    /** A text box at {@code at}, a key frame, shown {@code ticks} and waited out with a beat after. */
    public static void say(SceneBuilder scene, int ticks, Vec3 at, String text) {
        scene.overlay().showText(ticks).attachKeyFrame().pointAt(at).placeNearTarget().text(text);
        scene.idle(ticks + 10);
    }

    public static void say(SceneBuilder scene, int ticks, Vec3 at, PonderPalette color, String text) {
        scene.overlay().showText(ticks).attachKeyFrame().colored(color).pointAt(at).placeNearTarget().text(text);
        scene.idle(ticks + 10);
    }

    /**
     * An armour stand standing in for a player who holds {@code held} in the main hand, that arm raised forward: its
     * feet at {@code at}, facing {@code yaw} (0 south, 90 west, 180 north toward the camera, -90 east).
     */
    public static ElementLink<EntityElement> holder(SceneBuilder scene, Vec3 at, float yaw, ItemStack held) {
        return holder(scene, at, yaw, held, new Rotations(-80, 0, 0), new Rotations(0, 0, 0));
    }

    /** {@link #holder}, its arms posed as {@code rightArm} and {@code leftArm} (pitch, yaw, roll in degrees). */
    public static ElementLink<EntityElement> holder(SceneBuilder scene, Vec3 at, float yaw, ItemStack held,
            Rotations rightArm, Rotations leftArm) {
        return scene.world().createEntity(level -> {
            ArmorStand stand = new ArmorStand(level, at.x, at.y, at.z);
            stand.setShowArms(true);
            stand.setNoBasePlate(true);
            stand.setYRot(yaw);
            stand.yRotO = yaw;
            stand.setYBodyRot(yaw);
            stand.yBodyRotO = yaw;
            stand.setYHeadRot(yaw);
            stand.yHeadRotO = yaw;
            stand.setRightArmPose(rightArm);
            stand.setLeftArmPose(leftArm);
            stand.setItemSlot(EquipmentSlot.MAINHAND, held.copy());
            return stand;
        });
    }

    /** The armour stand of {@link #holder} at {@code link} now holds {@code held} instead. */
    public static void hold(SceneBuilder scene, ElementLink<EntityElement> link, ItemStack held) {
        scene.world().modifyEntity(link, entity -> ((ArmorStand) entity).setItemSlot(EquipmentSlot.MAINHAND, held.copy()));
    }

    /** Music notes rising from {@code at} for {@code cycles} ticks. */
    public static void notes(SceneBuilder scene, Vec3 at, int cycles) {
        scene.effects().emitParticles(at, scene.effects().simpleParticleEmitter(ParticleTypes.NOTE, Vec3.ZERO), 1, cycles);
    }
}
