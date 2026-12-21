package org.haruyq.createmediasystems.pedalboard;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.BoardCable;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.CableKind;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountLayer;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.Waypoint;
import org.haruyq.createmediasystems.pedalboard.dsp.DynamicWahDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalDsp;
import org.haruyq.createmediasystems.playback.Pcm;
import org.junit.jupiter.api.Test;

final class PedalStateAndContentsTest {
    @Test
    void allBuiltInPedalsHaveValidSpecsAndRoundTripState() {
        assertTrue(PedalRegistry.all().size() >= 17);
        for (PedalSpec spec : PedalRegistry.all()) {
            PedalState def = spec.defaultState();
            assertEquals(spec.controls.size(), def.count());
            PedalState modified = def.toggle();
            for (int i = 0; i < spec.controls.size(); i++) {
                modified = modified.withValue(i, (i * 23 + 17) % 101);
            }
            CompoundTag saved = modified.save();
            PedalState loaded = PedalState.load(saved, spec.id);
            assertEquals(modified, loaded, "PedalState NBT round-trip failed for " + spec.id);
        }
    }

    @Test
    void fullBoardContentsWithDiagonalPedalsUnderMountAndWaypointsRoundTripsNbt() {
        var mt2 = PedalRegistry.get(PedalRegistry.METAL_ZONE_ID).defaultState().withValue(5, 92);
        var wah = PedalRegistry.get(PedalRegistry.WAH_ID).defaultState().withValue(0, 81).withEnabled(false);
        var psu = PedalRegistry.get(PedalRegistry.POWER_SUPPLY_ID).defaultState();

        var contents = new PedalboardContents(
                BoardSize.Finish.WOOD_WALNUT,
                List.of(
                        new MountedPedal(1, 20.25f, 9.5f, 15f, MountLayer.TOP, -1, mt2),
                        new MountedPedal(2, 11.75f, 9.5f, 345f, MountLayer.TOP, -1, wah),
                        new MountedPedal(3, 16.0f, 4.0f, 0f, MountLayer.UNDER, -1, psu)),
                List.of(
                        new BoardCable(1, CableKind.PATCH, CableColor.TWEED, 1, "out", 2, "in",
                                List.of(new Waypoint(16.0f, 7.0f, true), new Waypoint(14.0f, 9.5f, false))),
                        new BoardCable(2, CableKind.DC, CableColor.BLACK, 3, "dc_1", 1, "dc", List.of())));

        PedalboardContents restored = PedalboardContents.load(contents.save());
        assertEquals(contents, restored);
    }

    @Test
    void jackCompatibilityEnforcesAudioVsDcAndDirection() {
        assertTrue(PedalSpec.JackKind.AUDIO_OUT.compatibleWith(PedalSpec.JackKind.AUDIO_IN));
        assertTrue(PedalSpec.JackKind.AUDIO_IN.compatibleWith(PedalSpec.JackKind.AUDIO_OUT));
        assertTrue(PedalSpec.JackKind.DC_OUT.compatibleWith(PedalSpec.JackKind.DC_IN));
        assertFalse(PedalSpec.JackKind.AUDIO_OUT.compatibleWith(PedalSpec.JackKind.AUDIO_OUT));
        assertFalse(PedalSpec.JackKind.AUDIO_IN.compatibleWith(PedalSpec.JackKind.AUDIO_IN));
        assertFalse(PedalSpec.JackKind.AUDIO_OUT.compatibleWith(PedalSpec.JackKind.DC_IN));
        assertFalse(PedalSpec.JackKind.DC_OUT.compatibleWith(PedalSpec.JackKind.AUDIO_IN));
    }

    @Test
    void customRecipeSerializersEncodeAndDecodeOverNetworkWithoutIdentityError() {
        var cableSerializer = new CableColorRecipe.Serializer();
        CableColorRecipe decodedCable = cableSerializer.codec().codec()
                .parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), null, null);
        cableSerializer.streamCodec().encode(buf, decodedCable);
        assertNotNull(cableSerializer.streamCodec().decode(buf));

        var boardSerializer = new BoardFinishRecipe.Serializer();
        BoardFinishRecipe decodedBoard = boardSerializer.codec().codec()
                .parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
        boardSerializer.streamCodec().encode(buf, decodedBoard);
        assertNotNull(boardSerializer.streamCodec().decode(buf));
    }

    @Test
    void newEffectorDspsProduceFiniteDistinctAndAuthenticOutput() {
        List<ResourceLocation> newIds = List.of(
                PedalRegistry.DYNAMIC_WAH_ID,
                PedalRegistry.DISTORTION_ID,
                PedalRegistry.OVERDRIVE_ID,
                PedalRegistry.TUBE_SCREAMER_ID,
                PedalRegistry.SUPER_OVERDRIVE_ID,
                PedalRegistry.FLANGER_ID);

        for (ResourceLocation id : newIds) {
            PedalSpec spec = PedalRegistry.get(id);
            assertNotNull(spec, "Missing spec for " + id);
            PedalDsp dsp = spec.createDsp();
            dsp.configure(spec.defaultState());

            double outEnergy = 0, diffEnergy = 0, stereoDiff = 0;
            int samples = Pcm.RATE / 4;
            for (int i = 0; i < samples; i++) {
                double t = i / (double) Pcm.RATE;
                double env = Math.exp(-t * 4.5);
                double dry = env * (0.35 * Math.sin(2 * Math.PI * 220 * t)
                        + 0.18 * Math.sin(2 * Math.PI * 330 * t)
                        + 0.10 * Math.sin(2 * Math.PI * 440 * t));
                double[] frame = {dry, dry};
                dsp.process(frame);
                assertTrue(Double.isFinite(frame[0]) && Double.isFinite(frame[1]), "Non-finite output in " + id);
                assertTrue(Math.abs(frame[0]) <= 4.0 && Math.abs(frame[1]) <= 4.0, "Unbounded output in " + id);
                outEnergy += frame[0] * frame[0];
                diffEnergy += (frame[0] - dry) * (frame[0] - dry);
                stereoDiff += Math.abs(frame[0] - frame[1]);
            }
            assertTrue(Math.sqrt(outEnergy / samples) > 0.02, "Silent output for " + id);
            assertTrue(Math.sqrt(diffEnergy / samples) > 0.01, "Effect barely altered signal for " + id);
            if (id.equals(PedalRegistry.FLANGER_ID)) {
                assertTrue(stereoDiff / samples > 0.002, "Flanger should produce lush stereo LFO movement");
            }
        }

        // Dynamic Wah DW-3: all 4 modes (UP / DOWN / SHARP / HUMAN) must produce audibly distinct responses
        PedalSpec dwSpec = PedalRegistry.get(PedalRegistry.DYNAMIC_WAH_ID);
        double[] modeRms = new double[4];
        int[] modeKnobs = {10, 35, 60, 90};
        assertEquals("UP", DynamicWahDsp.modeName(modeKnobs[0]));
        assertEquals("DOWN", DynamicWahDsp.modeName(modeKnobs[1]));
        assertEquals("SHARP", DynamicWahDsp.modeName(modeKnobs[2]));
        assertEquals("HUMAN", DynamicWahDsp.modeName(modeKnobs[3]));
        for (int m = 0; m < 4; m++) {
            PedalDsp dsp = dwSpec.createDsp();
            dsp.configure(dwSpec.defaultState().withValue(3, modeKnobs[m]));
            double sum = 0;
            for (int i = 0; i < 4096; i++) {
                double t = i / (double) Pcm.RATE;
                double s = 0.45 * Math.sin(2 * Math.PI * 300 * t) + 0.25 * Math.sin(2 * Math.PI * 1200 * t);
                double[] frame = {s, s};
                dsp.process(frame);
                assertTrue(Double.isFinite(frame[0]));
                sum += frame[0] * frame[0];
            }
            modeRms[m] = Math.sqrt(sum / 4096.0);
            assertTrue(modeRms[m] > 0.01, "Dynamic Wah mode " + m + " was silent");
        }
        assertNotEquals(Math.round(modeRms[0] * 1000), Math.round(modeRms[3] * 1000),
                "UP mode and HUMANIZER dual-formant mode should produce distinct spectral responses");

        // Authentic diode asymmetry check: SD-1 (3-diode asymmetric) has stronger positive/negative peak asymmetry than TS-9 (symmetric)
        double sd1Asym = measureHalfWaveAsymmetry(PedalRegistry.SUPER_OVERDRIVE_ID, 2, 85);
        double ts9Asym = measureHalfWaveAsymmetry(PedalRegistry.TUBE_SCREAMER_ID, 0, 85);
        assertTrue(sd1Asym > ts9Asym * 2.5,
                "SD-1 asymmetric clipping (" + sd1Asym + ") should be much more asymmetrical than TS-9 (" + ts9Asym + ")");
    }

    private static double measureHalfWaveAsymmetry(ResourceLocation id, int driveIndex, int driveValue) {
        PedalSpec spec = PedalRegistry.get(id);
        PedalDsp dsp = spec.createDsp();
        dsp.configure(spec.defaultState().withValue(driveIndex, driveValue));
        double maxPos = 0, maxNeg = 0;
        for (int i = 0; i < 4096; i++) {
            double s = 0.45 * Math.sin(2 * Math.PI * 440.0 * i / Pcm.RATE);
            double[] frame = {s, s};
            dsp.process(frame);
            if (i > 2048) {
                if (frame[0] > maxPos) maxPos = frame[0];
                if (-frame[0] > maxNeg) maxNeg = -frame[0];
            }
        }
        return Math.abs(maxPos - maxNeg) / Math.max(1e-6, Math.max(maxPos, maxNeg));
    }
}
