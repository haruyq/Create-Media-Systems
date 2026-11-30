package org.haruyq.createmediasystems.api.radio;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.blocks.radio.RadioFeature;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RadioApiGameTests {
    @GameTest(template = "empty")
    public static void aTransmitterIsTunedAndPutOnATower(GameTestHelper h) {
        var level = h.getLevel();
        var transmitter = h.absolutePos(new BlockPos(1, 2, 1));
        var mast = h.absolutePos(new BlockPos(3, 2, 1));
        h.assertTrue(Radio.frequency(level, transmitter) == 0, "No transmitter, no frequency");
        h.assertFalse(Radio.setFrequency(level, transmitter, 900), "Nothing to tune");
        level.setBlockAndUpdate(transmitter, RadioFeature.TRANSMITTER.get().defaultBlockState());
        h.assertTrue(Radio.setFrequency(level, transmitter, 925) && Radio.frequency(level, transmitter) == 925, "Tuned to 92.5");
        h.assertTrue(Radio.setFrequency(level, transmitter, 5000) && Radio.frequency(level, transmitter) == Radio.MAX_FREQUENCY,
                "Kept within the band");
        h.assertFalse(Radio.setTower(level, transmitter, mast), "No tower there");
        level.setBlockAndUpdate(mast, RadioFeature.ANTENNA.get().defaultBlockState());
        h.assertTrue(Radio.setTower(level, transmitter, mast), "On a tower that is an antenna alone");
        // On air at once, linked to nothing yet.
        var stations = Radio.stations(level).stream().filter(station -> station.transmitter().equals(transmitter)).toList();
        h.assertTrue(stations.size() == 1 && stations.getFirst().frequency() == Radio.MAX_FREQUENCY
                && stations.getFirst().antenna().equals(mast) && stations.getFirst().source() == null, "On air: " + stations);
        Radio.Reception heard = Radio.receive(level, Radio.MAX_FREQUENCY, mast.getCenter());
        h.assertTrue(heard != null && heard.signal() == 1 && heard.station().transmitter().equals(transmitter),
                "Heard beside its antenna: " + heard);
        h.assertTrue(Radio.receive(level, Radio.MIN_FREQUENCY, mast.getCenter()) == null, "Nothing on another frequency");
        h.assertTrue(Radio.listeners(level, transmitter).isEmpty(), "Nobody listens");
        h.succeed();
    }
}
