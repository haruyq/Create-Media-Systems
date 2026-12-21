package org.haruyq.createmediasystems.amp.client;

import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.amp.AmpBlock;
import org.haruyq.createmediasystems.amp.AmpFeature;
import org.haruyq.createmediasystems.client.PonderScenes;
import org.haruyq.createmediasystems.items.instrument.InstrumentFeature;
import org.haruyq.createmediasystems.pedalboard.PedalBlock;
import org.haruyq.createmediasystems.pedalboard.PedalboardFeature;

/** Ponder guides for Neural Amp Modeler (NAM) Combo Amps, Head + 4x12 Stacks, Speaker Cables, and Serial FX Loops. */
public final class AmpPonder {
    private AmpPonder() {
    }

    public static void register(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.forComponents(AmpFeature.ROLAND_JC_120_ITEM.getId(), AmpFeature.FENDER_TWIN_REVERB_ITEM.getId())
                .addStoryBoard(ResourceLocation.fromNamespaceAndPath("create", "empty_5x5"), AmpPonder::comboScene);
        helper.forComponents(
                        AmpFeature.MARSHALL_JCM800_ITEM.getId(),
                        AmpFeature.MARSHALL_1960A_ITEM.getId(),
                        AmpFeature.MESA_DUAL_RECTIFIER_ITEM.getId(),
                        AmpFeature.MESA_RECTIFIER_4X12_ITEM.getId(),
                        AmpFeature.EVH_5150III_ITEM.getId(),
                        AmpFeature.EVH_5150III_4X12_ITEM.getId(),
                        AmpFeature.SPEAKER_CABLE.getId())
                .addStoryBoard(ResourceLocation.fromNamespaceAndPath("create", "empty_5x5"), AmpPonder::stackScene);
    }

    private static void comboScene(SceneBuilder builder, SceneBuildingUtil util) {
        var scene = PonderScenes.plate(builder, "guitar_combo_amp", "Neural Amp Modeler Combo Amps", 5);
        scene.scaleSceneView(1.05f);
        scene.setSceneOffsetY(-0.5f);

        BlockPos comboPos = util.grid().at(2, 1, 2);
        scene.world().setBlock(comboPos,
                AmpFeature.ROLAND_JC_120.get().defaultBlockState().setValue(AmpBlock.FACING, Direction.SOUTH), false);
        scene.world().showSection(util.select().position(comboPos), Direction.DOWN);
        scene.idle(15);

        PonderScenes.say(scene, 75, util.vector().centerOf(comboPos),
                "Combo amplifiers run built-in Neural Amp Modeler (.nam) captures and 2x12 cabinet IRs right out of the box.");

        var player = PonderScenes.holder(scene, new Vec3(2.5, 1.0, 4.1), 180f,
                new ItemStack(InstrumentFeature.SUNBURST.get()));
        scene.idle(12);
        PonderScenes.say(scene, 80, util.vector().centerOf(comboPos), PonderPalette.GREEN,
                "Right-click the front input jack while holding an electric guitar (or wire a pedalboard in front) to play immediately.");
        PonderScenes.notes(scene, util.vector().topOf(comboPos).add(0, 0.2, 0), 8);

        PonderScenes.say(scene, 85, util.vector().centerOf(comboPos), PonderPalette.BLUE,
                "Empty-hand right-click the amp to dial physical 3D knobs, switches, and drop custom TONE3000 .nam or .wav IR files.");
        scene.idle(15);
    }

    private static void stackScene(SceneBuilder builder, SceneBuildingUtil util) {
        var scene = PonderScenes.plate(builder, "guitar_amp_stack", "Amp Heads, 4x12 Cabinets & FX Loops", 5);
        scene.scaleSceneView(1.0f);
        scene.setSceneOffsetY(-0.6f);

        BlockPos cabPos = util.grid().at(2, 1, 2);
        BlockPos headPos = util.grid().at(2, 2, 2);
        BlockPos delayPos = util.grid().at(3, 1, 3);

        scene.world().setBlock(cabPos,
                AmpFeature.MARSHALL_1960A.get().defaultBlockState().setValue(AmpBlock.FACING, Direction.SOUTH), false);
        scene.world().showSection(util.select().position(cabPos), Direction.DOWN);
        scene.idle(12);
        scene.world().setBlock(headPos,
                AmpFeature.MARSHALL_JCM800.get().defaultBlockState().setValue(AmpBlock.FACING, Direction.SOUTH), false);
        scene.world().showSection(util.select().position(headPos), Direction.DOWN);
        scene.idle(15);

        PonderScenes.say(scene, 80, util.vector().centerOf(headPos),
                "Stack any Amp Head onto a 4x12 Cabinet, then patch rear SPEAKER OUT to SPEAKER IN with a Speaker Cable.");

        scene.rotateCameraY(145f);
        scene.idle(20);
        PonderScenes.say(scene, 80, util.vector().centerOf(cabPos), PonderPalette.GREEN,
                "Heads stay silent without a Cabinet (or Line Out) and obey real POWER, STANDBY, and multi-channel switching.");

        scene.rotateCameraY(-145f);
        scene.idle(15);
        scene.world().setBlock(delayPos,
                PedalboardFeature.DIGITAL_DELAY.get().defaultBlockState().setValue(PedalBlock.FACING, Direction.SOUTH), false);
        scene.world().showSection(util.select().position(delayPos), Direction.DOWN);
        scene.idle(12);

        PonderScenes.say(scene, 85, util.vector().centerOf(delayPos), PonderPalette.BLUE,
                "Patch rear FX SEND -> Delay/Reverb pedals -> FX RETURN to run time effects after high-gain NAM preamp saturation.");
        PonderScenes.notes(scene, util.vector().topOf(headPos).add(0, 0.2, 0), 8);
        scene.idle(15);
    }
}
