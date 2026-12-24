package org.haruyq.createmediasystems.blocks.broadcast;

import java.util.UUID;

import com.simibubi.create.AllBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.blocks.audio.AudioFeature;
import org.haruyq.createmediasystems.blocks.audio.DiscReaderBlock;
import org.haruyq.createmediasystems.stream.DiscUrl;
import org.haruyq.createmediasystems.stream.Streams;

@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BroadcastGameTests {
    private record Station(BroadcastTowerBlock.Tower tower, BroadcastBaseBlock.Base base,
                           BlockPos mast, DiscReaderBlock.Entity source) {
        boolean relaying() {
            return Streams.relays().stream().anyMatch(r -> r.sound() != null
                    && r.sound().profile() == tower.profile() && r.sound().source().equals(source.getBlockPos()));
        }
    }

    private static Station station(GameTestHelper h, BroadcastTowerBlock head) {
        var level = h.getLevel();
        var base = h.absolutePos(new BlockPos(1, 2, 1));
        var source = base.east();
        level.setBlockAndUpdate(base, BroadcastFeature.BASE.get().defaultBlockState());
        level.setBlockAndUpdate(base.above(), BroadcastFeature.MAST.get().defaultBlockState());
        level.setBlockAndUpdate(base.above(2), head.defaultBlockState());
        level.setBlockAndUpdate(source, AudioFeature.DISC_READER.get().defaultBlockState());
        return new Station((BroadcastTowerBlock.Tower) level.getBlockEntity(base.above(2)),
                (BroadcastBaseBlock.Base) level.getBlockEntity(base), base.above(),
                (DiscReaderBlock.Entity) level.getBlockEntity(source));
    }

    private static void play(GameTestHelper h, Station station) {
        var disc = new ItemStack(AudioFeature.CUSTOM_DISC.get());
        disc.set(AudioFeature.URL.get(), new DiscUrl(UUID.randomUUID(), UUID.randomUUID()).toString());
        station.source.insert(disc, null);
        station.tower.configure(h.getLevel(), station.source.getBlockPos(), 1, Streams.Channel.MIX);
    }

    @GameTest(batch = "launcher", template = "empty")
    public static void soundPassesAroundAMastAndAContinuousWallStillMufflesIt(GameTestHelper h) {
        var station = station(h, BroadcastFeature.ARRAY.get());
        var listener = h.makeMockPlayer(GameType.SURVIVAL);
        var ear = station.base.getBlockPos().below().getCenter();
        var mouth = MovingBroadcastPackets.Frame.mouth(station.tower.getBlockPos());
        h.assertTrue(!BroadcastOcclusion.obstructed(listener, ear, mouth), "The mast leaves clear paths around the pole");
        h.getLevel().setBlockAndUpdate(station.mast.east(), Blocks.STONE.defaultBlockState());
        h.assertTrue(!BroadcastOcclusion.obstructed(listener, ear, mouth), "The other side can still carry sound");
        h.getLevel().setBlockAndUpdate(station.mast.west(), Blocks.STONE.defaultBlockState());
        h.assertTrue(BroadcastOcclusion.obstructed(listener, ear, mouth), "A barrier covering both sides muffles the sound");
        h.succeed();
    }

    @GameTest(batch = "launcher", template = "empty", timeoutTicks = 90)
    public static void aCreateShaftPowersAnIntactBroadcastMast(GameTestHelper h) {
        var station = station(h, BroadcastFeature.HORN.get());
        var level = h.getLevel();
        var motor = station.base.getBlockPos().below();
        level.setBlockAndUpdate(motor, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(DirectionalBlock.FACING, Direction.UP));
        play(h, station);
        h.runAfterDelay(26, () -> {
            h.assertTrue(station.base.powered() && station.relaying(), "An actual rotating bottom shaft drives the broadcast");
            level.setBlockAndUpdate(station.mast, Blocks.AIR.defaultBlockState());
            station.tower.relay(level);
            h.assertTrue(!station.relaying(), "A broken mast cuts the audio");
            level.setBlockAndUpdate(station.mast, BroadcastFeature.MAST.get().defaultBlockState());
            station.tower.relay(level);
            h.assertTrue(station.relaying(), "Restoring the mast resumes the broadcast");
            level.setBlockAndUpdate(motor, Blocks.AIR.defaultBlockState());
            station.tower.relay(level);
        });
        h.runAfterDelay(32, () -> {
            h.assertTrue(!station.base.powered() && !station.relaying() && station.source.nowPlaying() != null,
                    "Power loss silences the head while its linked source keeps its playback");
            h.succeed();
        });
    }
}
