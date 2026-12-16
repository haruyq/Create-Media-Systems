package org.haruyq.createmediasystems.blocks.speaker.model301v.client;

import static org.haruyq.createmediasystems.client.PonderScenes.plate;
import static org.haruyq.createmediasystems.client.PonderScenes.say;

import org.haruyq.createmediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.createmediasystems.blocks.speaker.model301v.Speaker301vBlock;
import org.haruyq.createmediasystems.blocks.speaker.model301v.Speaker301vFeature;

import com.simibubi.create.AllItems;
import com.simibubi.create.Create;
import com.simibubi.create.foundation.ponder.CreateSceneBuilder;

import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** The 301V's own Ponder scene: how it hangs or stands, and the wrench that makes the other one of a pair. */
public final class Speaker301vPonder {
    private Speaker301vPonder() {
    }

    public static void register(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.forComponents(Speaker301vFeature.BLOCK.getId())
                .addStoryBoard(Create.asResource("redstone_link"), Speaker301vPonder::scene);
    }

    private static void scene(SceneBuilder builder, SceneBuildingUtil util) {
        CreateSceneBuilder scene = plate(builder, "speaker_301v", "The BOZE 301V");
        // A wall with a ledge for a ceiling; the scene shows blocks no higher than y = 2.
        scene.world().setBlocks(util.select().fromTo(1, 1, 3, 3, 2, 3), Blocks.SMOOTH_QUARTZ.defaultBlockState(), false);
        scene.world().setBlocks(util.select().fromTo(1, 2, 2, 3, 2, 2), Blocks.SMOOTH_QUARTZ.defaultBlockState(), false);
        scene.world().showSection(util.select().fromTo(1, 1, 3, 3, 2, 3).add(util.select().fromTo(1, 2, 2, 3, 2, 2)),
                Direction.DOWN);
        scene.idle(20);

        BlockState speaker = Speaker301vFeature.BLOCK.get().defaultBlockState().setValue(SpeakerBlock.FACING, Direction.NORTH);
        BlockState hung = speaker.setValue(Speaker301vBlock.HANGING, true);
        BlockPos left = util.grid().at(3, 1, 2);
        BlockPos right = util.grid().at(1, 1, 2);
        BlockPos floor = util.grid().at(2, 1, 0);
        scene.world().setBlock(left, hung, false);
        scene.world().showSection(util.select().position(left), Direction.SOUTH);
        scene.idle(10);
        say(scene, 90, util.vector().centerOf(left), "Placed against the block above it, a BOZE 301V hangs from a ceiling bracket.");

        scene.world().setBlock(floor, speaker, false);
        scene.world().showSection(util.select().position(floor), Direction.DOWN);
        scene.idle(10);
        say(scene, 100, util.vector().centerOf(floor).add(0, -0.2, 0), "Placed any other way, it stands. It is linked as a Speaker is: pick its source with the Range Quill, then right-click it.");

        scene.world().setBlock(right, hung, false);
        scene.world().showSection(util.select().position(right), Direction.SOUTH);
        scene.idle(20);
        scene.overlay().showControls(util.vector().blockSurface(right, Direction.NORTH), Pointing.RIGHT, 40).rightClick()
                .withItem(AllItems.WRENCH.asStack());
        scene.idle(10);
        scene.world().setBlock(right, hung.setValue(Speaker301vBlock.MIRRORED, true), false);
        say(scene, 110, util.vector().centerOf(right), "A Wrench on its front or back swaps its tweeter and its port, making the other one of a pair. On another side the Wrench turns it.");
    }
}
