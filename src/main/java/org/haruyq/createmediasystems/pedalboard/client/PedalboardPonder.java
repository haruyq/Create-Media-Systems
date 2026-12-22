package org.haruyq.createmediasystems.pedalboard.client;

import static org.haruyq.createmediasystems.client.PonderScenes.holder;
import static org.haruyq.createmediasystems.client.PonderScenes.notes;
import static org.haruyq.createmediasystems.client.PonderScenes.plate;
import static org.haruyq.createmediasystems.client.PonderScenes.say;

import com.simibubi.create.AllItems;
import com.simibubi.create.Create;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;
import java.util.ArrayList;
import java.util.List;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Rotations;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.blocks.audio.AudioFeature;
import org.haruyq.createmediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.createmediasystems.items.instrument.InstrumentFeature;
import org.haruyq.createmediasystems.pedalboard.CableColor;
import org.haruyq.createmediasystems.pedalboard.PedalCableItem;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlock;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents;
import org.haruyq.createmediasystems.pedalboard.PedalboardFeature;

/**
 * Close-up, two-part Ponder guide for the Pedalboard system:
 * 1) {@code pedalboard_layout}: sizes, finishes, free/angled placement, risers, underside PSU, controls & wrench pickup.
 * 2) {@code pedalboard_wiring}: color-coded jack indicators, 9V DC power, patch cables & under-slat routing, 15m guitar shields & speaker output.
 */
public final class PedalboardPonder {
    private PedalboardPonder() {
    }

    public static void register(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        List<ResourceLocation> items = new ArrayList<>();
        PedalboardFeature.BOARD_ITEMS.forEach(i -> items.add(i.getId()));
        PedalboardFeature.PEDAL_ITEMS.forEach(i -> items.add(i.getId()));
        PedalboardFeature.CABLE_ITEMS.forEach(i -> items.add(i.getId()));
        helper.forComponents(items)
                .addStoryBoard(Create.asResource("redstone_link"), PedalboardPonder::layout)
                .addStoryBoard(Create.asResource("redstone_link"), PedalboardPonder::wiring);

        // Also attach the wiring guide directly to electric guitars so holding W on a guitar explains the full rig!
        List<ResourceLocation> guitars = List.of(
                InstrumentFeature.CORAL_RED.getId(), InstrumentFeature.POLAR_WHITE.getId(),
                InstrumentFeature.SUNBURST.getId(), InstrumentFeature.BLACK.getId());
        helper.forComponents(guitars)
                .addStoryBoard(Create.asResource("redstone_link"), PedalboardPonder::wiring);
    }

    private static void layout(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = plate(builder, "pedalboard_layout", "Building and Laying Out a Pedalboard", 4);
        scene.scaleSceneView(1.85f);
        scene.setSceneOffsetY(-0.42f);

        BlockPos root = util.grid().at(1, 1, 2);
        BlockPos right = util.grid().at(2, 1, 2);
        scene.world().setBlock(root, PedalboardFeature.BOARD_MEDIUM.get().defaultBlockState()
                .setValue(PedalboardBlock.FACING, Direction.SOUTH), false);
        scene.world().setBlock(right, PedalboardFeature.BOARD_MEDIUM.get().defaultBlockState()
                .setValue(PedalboardBlock.FACING, Direction.SOUTH).setValue(PedalboardBlock.PART_X, 1), false);
        scene.world().showSection(util.select().fromTo(root, right), Direction.DOWN);
        scene.idle(15);

        Vec3 boardCenter = util.vector().of(2.0, 1.25, 2.5);
        scene.overlay().chaseBoundingBoxOutline(PonderPalette.WHITE, "board", new AABB(1, 1, 2, 3, 1.35, 3), 90);
        say(scene, 115, boardCenter, "Place an empty Pedalboard on the floor (S, M, L, or XL). Craft a board with dye, oak planks, iron, or wheat to switch between slatted and hardcase finishes.");

        // Mount front-row pedals + diagonal MT-2 + riser + Wah
        ItemStack mt2 = new ItemStack(PedalboardFeature.METAL_ZONE_ITEM.get());
        scene.overlay().showControls(boardCenter, Pointing.DOWN, 55).rightClick().withItem(mt2);
        scene.world().modifyBlockEntity(root, PedalboardBlockEntity.class, b -> {
            b.mountPedal(PedalRegistry.get(PedalRegistry.TUNER_ID).defaultState(), 27.0f, 10.5f, 0f, false);
            b.mountPedal(PedalRegistry.get(PedalRegistry.METAL_ZONE_ID).defaultState(), 20.0f, 10.5f, 15f, false);
            b.mountPedal(PedalRegistry.get(PedalRegistry.CHORUS_ID).defaultState(), 13.0f, 10.5f, 0f, false);
        });
        scene.idle(15);
        say(scene, 130, util.vector().of(2.25, 1.35, 2.65), PonderPalette.GREEN,
                "Hold any pedal and aim at the board to see a translucent placement preview. Hold Sneak and scroll to rotate in 15° steps (Ctrl for 5°), then right-click to mount.");

        // Place Riser + Wah on top
        ItemStack riser = new ItemStack(PedalboardFeature.RISER_ITEM.get());
        Vec3 riserSpot = util.vector().of(1.38, 1.38, 2.45);
        scene.overlay().showControls(riserSpot, Pointing.DOWN, 45).rightClick().withItem(riser);
        scene.world().modifyBlockEntity(root, PedalboardBlockEntity.class, b -> {
            b.mountPedal(PedalRegistry.get(PedalRegistry.RISER_ID).defaultState(), 5.5f, 9.5f, 0f, false);
        });
        scene.idle(12);
        scene.world().modifyBlockEntity(root, PedalboardBlockEntity.class, b -> {
            b.mountPedal(PedalRegistry.get(PedalRegistry.WAH_ID).defaultState(), 5.5f, 9.5f, 0f, false);
        });
        say(scene, 115, riserSpot, "Place a Pedal Riser to elevate a second row of pedals cleanly above the front row. Floor-placed pedals stay full 1.0x size and need no DC power.");

        // Rotate camera to show underside of slatted board + mount Power Supply underneath!
        scene.rotateCameraY(155);
        scene.idle(25);
        Vec3 underSpot = util.vector().of(2.0, 1.10, 2.25);
        ItemStack psu = new ItemStack(PedalboardFeature.POWER_SUPPLY_ITEM.get());
        scene.overlay().showControls(underSpot, Pointing.DOWN, 55).rightClick().withItem(psu);
        scene.world().modifyBlockEntity(root, PedalboardBlockEntity.class, b -> {
            b.mountPedal(PedalRegistry.get(PedalRegistry.POWER_SUPPLY_ID).defaultState(), 16.0f, 3.75f, 0f, true);
        });
        scene.idle(15);
        say(scene, 135, underSpot, PonderPalette.OUTPUT,
                "Power Supplies (5, 8, or 12 isolated 9V DC outputs) and Junction Boxes can mount on top or underneath slatted boards—press Ctrl to toggle underside mount. Crafted with a Battery Pack, no external FE is needed.");

        // Rotate back to front & show knob dragging + stomp + unmount + wrench pickup
        scene.rotateCameraY(-155);
        scene.idle(25);
        Vec3 mt2Knob = util.vector().of(2.25, 1.38, 2.55);
        scene.overlay().showControls(mt2Knob, Pointing.DOWN, 55).rightClick();
        for (int v = 55; v <= 95; v += 8) {
            int val = v;
            scene.world().modifyBlockEntity(root, PedalboardBlockEntity.class, b -> b.setControl(2, 5, val));
            scene.idle(3);
        }
        say(scene, 130, mt2Knob, "With an empty hand, right-click any effector pedal to open a top-down close-up view: drag knobs up/down or scroll to dial them, right-click a knob to reset, and click the treadle to stomp bypass. Sneak-right-click a pedal to unmount it.");

        ItemStack wrench = new ItemStack(AllItems.WRENCH.get());
        scene.overlay().showControls(boardCenter, Pointing.DOWN, 55).rightClick().whileSneaking().withItem(wrench);
        say(scene, 115, boardCenter, PonderPalette.GREEN,
                "Break the board or Sneak-right-click it with a Wrench to pick up the entire rig as one item, keeping every pedal, angle, knob setting, and internal cable intact.");
    }

    private static void wiring(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = plate(builder, "pedalboard_wiring", "Wiring, DC Power and Guitar Hookup", 4);
        scene.scaleSceneView(1.50f);
        scene.setSceneOffsetY(-0.32f);

        BlockPos root = util.grid().at(1, 1, 2);
        BlockPos right = util.grid().at(2, 1, 2);
        BlockPos speaker = util.grid().at(0, 1, 1);

        scene.world().setBlock(root, PedalboardFeature.BOARD_MEDIUM.get().defaultBlockState()
                .setValue(PedalboardBlock.FACING, Direction.SOUTH), false);
        scene.world().setBlock(right, PedalboardFeature.BOARD_MEDIUM.get().defaultBlockState()
                .setValue(PedalboardBlock.FACING, Direction.SOUTH).setValue(PedalboardBlock.PART_X, 1), false);
        scene.world().modifyBlockEntity(root, PedalboardBlockEntity.class, b -> {
            b.mountPedal(PedalRegistry.get(PedalRegistry.TUNER_ID).defaultState(), 26.5f, 10.0f, 0f, false);
            b.mountPedal(PedalRegistry.get(PedalRegistry.METAL_ZONE_ID).defaultState(), 19.0f, 10.0f, 0f, false);
            b.mountPedal(PedalRegistry.get(PedalRegistry.CHORUS_ID).defaultState(), 11.5f, 10.0f, 0f, false);
            b.mountPedal(PedalRegistry.get(PedalRegistry.POWER_SUPPLY_ID).defaultState(), 16.0f, 3.75f, 0f, true);
        });
        scene.world().showSection(util.select().fromTo(root, right), Direction.DOWN);
        scene.idle(15);

        Vec3 boardCenter = util.vector().of(2.0, 1.30, 2.5);
        say(scene, 120, boardCenter, "Hold any cable or an electric guitar to highlight all connectable ports in color: Cyan for IN, Orange for OUT, Yellow for 9V DC, and Green for valid targets.");

        // 1. Wire 9V DC Power Cables -> LEDs light up!
        ItemStack dcCable = new ItemStack(PedalboardFeature.DC_CABLE.get());
        Vec3 dcSpot = util.vector().of(2.0, 1.35, 2.25);
        scene.overlay().showControls(dcSpot, Pointing.DOWN, 55).rightClick().withItem(dcCable);
        scene.world().modifyBlockEntity(root, PedalboardBlockEntity.class, b -> {
            b.connectInternal(PedalboardContents.CableKind.DC, CableColor.BLACK, 4, "dc_1", 1, "dc", List.of());
            b.connectInternal(PedalboardContents.CableKind.DC, CableColor.BLACK, 4, "dc_2", 2, "dc", List.of());
            b.connectInternal(PedalboardContents.CableKind.DC, CableColor.BLACK, 4, "dc_3", 3, "dc", List.of());
        });
        scene.idle(15);
        say(scene, 130, dcSpot, PonderPalette.OUTPUT,
                "First, wire 9V DC Power Cables (max 2.5m) from the Power Supply's DC outputs to each pedal's rear 9V DC jack. Board-mounted pedals need DC power to light up and pass signal.");

        // 2. Wire Patch Cables OUT -> IN (direct + under-slat waypoint!)
        ItemStack redPatch = PedalCableItem.withColor(new ItemStack(PedalboardFeature.PATCH_CABLE.get()), CableColor.RED);
        Vec3 patchSpot = util.vector().of(2.0, 1.30, 2.60);
        scene.overlay().showControls(patchSpot, Pointing.DOWN, 55).rightClick().withItem(redPatch);
        scene.world().modifyBlockEntity(root, PedalboardBlockEntity.class, b -> {
            b.connectInternal(PedalboardContents.CableKind.PATCH, CableColor.RED, 1, "out", 2, "in", List.of());
            b.connectInternal(PedalboardContents.CableKind.PATCH, CableColor.TWEED, 2, "out", 3, "in",
                    List.of(new PedalboardContents.Waypoint(15.25f, 6.25f, true)));
        });
        scene.idle(15);
        say(scene, 140, patchSpot, PonderPalette.GREEN,
                "Connect OUT to IN with short Patch Cables (max 2.5m, dyeable in 9 colors including Vintage Tweed). Click empty rails mid-route for bends, or slat gaps for clean under-board routing. Sneak-right-click a jack to unplug.");

        // 3. Connect last pedal OUT -> Speaker with Shield Cable!
        scene.world().setBlock(speaker, AudioFeature.SPEAKER.get().defaultBlockState()
                .setValue(SpeakerBlock.FACING, Direction.SOUTH), false);
        scene.world().showSection(util.select().position(speaker), Direction.DOWN);
        scene.idle(12);

        Vec3 lastOut = util.vector().of(1.58, 1.25, 2.60);
        Vec3 speakerCenter = util.vector().of(0.5, 1.45, 1.5);
        ItemStack shield = PedalCableItem.withColor(new ItemStack(PedalboardFeature.SHIELD_CABLE.get()), CableColor.TWEED);
        scene.overlay().showControls(speakerCenter, Pointing.DOWN, 55).rightClick().withItem(shield);
        scene.overlay().showBigLine(PonderPalette.OUTPUT, lastOut, speakerCenter, 90);
        say(scene, 125, speakerCenter, "Run a Shield Cable (up to 15m) from the final pedal's OUT jack to a guitar amp, Speaker, or Line Mixer. Without an output device connected, electric audio stays silent.");

        // 4. Plug Electric Guitar into the first IN jack (max 15m) + sound from Speaker!
        ItemStack guitar = new ItemStack(InstrumentFeature.CORAL_RED.get());
        holder(scene, util.vector().of(3.35, 1, 2.75), 115, guitar,
                new Rotations(-35, 0, 0), new Rotations(-25, 0, 0));
        scene.idle(12);

        Vec3 firstIn = util.vector().of(2.80, 1.25, 2.60);
        Vec3 guitarBody = util.vector().of(3.30, 2.05, 2.75);
        scene.overlay().showControls(firstIn, Pointing.DOWN, 60).rightClick().withItem(guitar);
        scene.overlay().showBigLine(PonderPalette.GREEN, guitarBody.add(0, -0.45, 0), firstIn, 120);
        notes(scene, speakerCenter.add(0, 0.55, 0), 70);
        say(scene, 145, firstIn, PonderPalette.GREEN,
                "Hold your Stratocaster (with a Shield Cable in your inventory) and right-click the glowing IN port to plug in directly—or drop a Shield Cable's loose plug on the floor first and click it later.");

        say(scene, 130, guitarBody,
                "Unplugged, the guitar plays only a quiet acoustic string sound. Walking past 15m, stowing the guitar, or Sneak-right-clicking leaves the shield plug waiting on the floor for one-click reconnection.");
    }
}
