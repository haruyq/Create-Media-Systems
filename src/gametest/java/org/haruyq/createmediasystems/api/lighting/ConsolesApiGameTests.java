package org.haruyq.createmediasystems.api.lighting;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.blocks.audio.AudioFeature;
import org.haruyq.createmediasystems.blocks.video.VideoFeature;
import org.haruyq.createmediasystems.lighting.ConsoleLayout;
import org.haruyq.createmediasystems.lighting.LightingConsoleBlock;
import org.haruyq.createmediasystems.lighting.LightingFeature;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ConsolesApiGameTests {
    @GameTest(template = "empty")
    public static void aConsoleIsFoundAndLinkedByPosition(GameTestHelper h) {
        var level = h.getLevel();
        var origin = h.absolutePos(new BlockPos(1, 2, 2));
        var fixture = origin.east(4);
        var player = fixture.north();
        var reader = fixture.north(2);
        h.assertTrue(Consoles.at(level, origin) == null, "No console yet");
        ConsoleLayout.place(level, origin, Direction.SOUTH, Block.UPDATE_ALL);
        ((LightingConsoleBlock.Entity) level.getBlockEntity(origin)).updateStructure();
        level.setBlockAndUpdate(fixture, LightingFeature.STAGE_LIGHT.get().defaultBlockState());
        level.setBlockAndUpdate(player, VideoFeature.VIDEO_PLAYER.get().defaultBlockState());
        level.setBlockAndUpdate(reader, AudioFeature.DISC_READER.get().defaultBlockState());

        ConsoleView console = Consoles.at(level, ConsoleLayout.at(origin, Direction.SOUTH, 3, 0, 1));
        h.assertTrue(console != null && console.getBlockPos().equals(origin), "Any of its blocks finds its controller");
        h.assertTrue(Consoles.family(level, fixture) != null && Consoles.ofFixture(level, fixture) == null,
                "A fixture of no console's");
        h.assertFalse(Consoles.link(level, origin, fixture, 6), "There is no seventh group");
        h.assertTrue(Consoles.link(level, origin, fixture, 2), "Linked into the third group");
        h.assertTrue(Consoles.ofFixture(level, fixture) == console && console.group(fixture) == 2, "Run by the console now");
        h.assertFalse(Consoles.setSources(level, origin, null, reader), "A disc reader has no picture");
        h.assertTrue(Consoles.setSources(level, origin, reader, player), "Its sound from one, its picture from another");
        h.assertTrue(reader.equals(console.audioSource()) && player.equals(console.videoSource()), "As set");
        h.assertTrue(Consoles.unlink(level, fixture) && Consoles.ofFixture(level, fixture) == null, "Unlinked");
        h.assertFalse(Consoles.unlink(level, fixture), "Nothing left to unlink");
        h.succeed();
    }
}
