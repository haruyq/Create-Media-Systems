package org.haruyq.createmediasystems.pedalboard.client;

import static org.haruyq.createmediasystems.client.PonderScenes.plate;
import static org.haruyq.createmediasystems.client.PonderScenes.say;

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
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.pedalboard.BoardSize;
import org.haruyq.createmediasystems.pedalboard.CableColor;
import org.haruyq.createmediasystems.pedalboard.PedalCableItem;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlock;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents;
import org.haruyq.createmediasystems.pedalboard.PedalboardFeature;

/** Ponder scene demonstrating pedalboard building, under-mount power supplies, patch routing, and 15m shield hookups. */
public final class PedalboardPonder {
    private PedalboardPonder() {
    }

    public static void register(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        List<ResourceLocation> items = new ArrayList<>();
        PedalboardFeature.BOARD_ITEMS.forEach(i -> items.add(i.getId()));
        PedalboardFeature.PEDAL_ITEMS.forEach(i -> items.add(i.getId()));
        PedalboardFeature.CABLE_ITEMS.forEach(i -> items.add(i.getId()));
        helper.forComponents(items).addStoryBoard(Create.asResource("redstone_link"), PedalboardPonder::board);
    }

    private static void board(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = plate(builder, "pedalboard", "Building and Wiring a Pedalboard");
        BlockPos root = util.grid().at(1, 1, 2);
        BlockPos right = util.grid().at(2, 1, 2);

        scene.world().setBlock(root, PedalboardFeature.BOARD_MEDIUM.get().defaultBlockState()
                .setValue(PedalboardBlock.FACING, Direction.SOUTH), false);
        scene.world().setBlock(right, PedalboardFeature.BOARD_MEDIUM.get().defaultBlockState()
                .setValue(PedalboardBlock.FACING, Direction.SOUTH).setValue(PedalboardBlock.PART_X, 1), false);
        scene.world().showSection(util.select().fromTo(root, right), Direction.DOWN);
        scene.idle(15);

        Vec3 boardTop = util.vector().of(2.0, 1.35, 2.5);
        say(scene, 110, boardTop, "Place an empty pedalboard on the floor, then aim a pedal at the deck to see a live placement preview.");

        ItemStack mt2 = new ItemStack(PedalboardFeature.METAL_ZONE_ITEM.get());
        scene.overlay().showControls(boardTop, Pointing.DOWN, 55).rightClick().withItem(mt2);
        scene.world().modifyBlockEntity(root, PedalboardBlockEntity.class, b -> {
            b.mountPedal(PedalRegistry.get(PedalRegistry.TUNER_ID).defaultState(), 26.0f, 10.0f, 0f, false);
            b.mountPedal(PedalRegistry.get(PedalRegistry.METAL_ZONE_ID).defaultState(), 19.5f, 10.0f, 15f, false);
            b.mountPedal(PedalRegistry.get(PedalRegistry.CHORUS_ID).defaultState(), 12.5f, 10.0f, 0f, false);
            b.mountPedal(PedalRegistry.get(PedalRegistry.POWER_SUPPLY_ID).defaultState(), 16.0f, 4.0f, 0f, true);
        });
        scene.idle(20);
        say(scene, 120, boardTop, PonderPalette.GREEN, "Hold Sneak and scroll the wheel to rotate pedals in 15° steps (Ctrl for 5°). Press Ctrl to mount a Power Supply underneath slatted boards.");

        ItemStack patch = PedalCableItem.withColor(new ItemStack(PedalboardFeature.PATCH_CABLE.get()), CableColor.RED);
        scene.overlay().showControls(boardTop, Pointing.DOWN, 55).rightClick().withItem(patch);
        scene.world().modifyBlockEntity(root, PedalboardBlockEntity.class, b -> {
            b.connectInternal(PedalboardContents.CableKind.PATCH, CableColor.RED, 1, "out", 2, "in", List.of());
            b.connectInternal(PedalboardContents.CableKind.PATCH, CableColor.BLUE, 2, "out", 3, "in",
                    List.of(new PedalboardContents.Waypoint(16.0f, 6.5f, true)));
            b.connectInternal(PedalboardContents.CableKind.DC, CableColor.BLACK, 4, "dc_1", 1, "dc", List.of());
            b.connectInternal(PedalboardContents.CableKind.DC, CableColor.BLACK, 4, "dc_2", 2, "dc", List.of());
            b.connectInternal(PedalboardContents.CableKind.DC, CableColor.BLACK, 4, "dc_3", 3, "dc", List.of());
        });
        scene.idle(20);
        say(scene, 130, boardTop, "Wire OUT to IN with Patch Cables, clicking empty rails for bends or slat gaps for under-board routing. Connect each pedal's DC jack to the Power Supply.");
        say(scene, 120, boardTop, "Finally, run a Shield Cable (up to 15m) from your guitar into the first pedal and from the last pedal OUT to a Speaker or Line Mixer. Pick up the board with a wrench to carry your whole rig.");
    }
}
