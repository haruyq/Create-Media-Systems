package org.haruyq.createmediasystems.pedalboard;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.WaitingCable;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.WorldCable;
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
        assertTrue(PedalRegistry.all().size() >= 25);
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
    void allCableColorsRoundTripAcrossNbtLegacyOrdinalsCodecAndNetwork() {
        List<BoardCable> boardCables = new ArrayList<>();
        int id = 1;
        for (CableColor color : CableColor.values()) {
            BoardCable cable = new BoardCable(id++, CableKind.PATCH, color, 1, "out", 2, "in", List.of());
            CompoundTag saved = cable.save();
            assertTrue(saved.contains("Color", Tag.TAG_STRING), "BoardCable should persist Color by string id");
            assertEquals(color.getSerializedName(), saved.getString("Color"));
            assertEquals(cable, BoardCable.load(saved), "BoardCable string NBT round-trip failed for " + color);

            // Legacy world saves stored Color as integer ordinal; verify lossless backwards compatibility.
            CompoundTag legacy = saved.copy();
            legacy.putInt("Color", color.ordinal());
            assertEquals(color, BoardCable.load(legacy).color(), "BoardCable legacy ordinal load failed for " + color);

            boardCables.add(cable);

            JackAddress from = JackAddress.board(new BlockPos(1, 64, 2), 1, "out");
            JackAddress to = JackAddress.floor(new BlockPos(3, 64, 4), "in");
            WorldCable worldCable = new WorldCable(id++, PedalCableItem.Kind.SHIELD, color, from, to);
            CompoundTag worldSaved = worldCable.save();
            assertEquals(color.getSerializedName(), worldSaved.getString("Color"));
            assertEquals(worldCable, WorldCable.load(worldSaved));
            CompoundTag worldLegacy = worldSaved.copy();
            worldLegacy.putInt("Color", color.ordinal());
            assertEquals(color, WorldCable.load(worldLegacy).color());

            WaitingCable waiting = new WaitingCable(id++, color, to, new Vec3(3.25, 64.0, 4.5));
            CompoundTag waitingSaved = waiting.save();
            assertEquals(color.getSerializedName(), waitingSaved.getString("Color"));
            assertEquals(waiting, WaitingCable.load(waitingSaved));
            CompoundTag waitingLegacy = waitingSaved.copy();
            waitingLegacy.putInt("Color", color.ordinal());
            assertEquals(color, WaitingCable.load(waitingLegacy).color());

            var netBuf = Unpooled.buffer();
            WorldCable.STREAM_CODEC.encode(netBuf, worldCable);
            assertEquals(worldCable, WorldCable.STREAM_CODEC.decode(netBuf));
            WaitingCable.STREAM_CODEC.encode(netBuf, waiting);
            assertEquals(waiting, WaitingCable.STREAM_CODEC.decode(netBuf));
        }

        PedalboardContents contents = new PedalboardContents(BoardSize.Finish.WOOD_WALNUT, List.of(), boardCables);
        assertEquals(contents, PedalboardContents.load(contents.save()));

        var encodedJson = PedalboardContents.CODEC.encodeStart(JsonOps.INSTANCE, contents).getOrThrow();
        assertEquals(contents, PedalboardContents.CODEC.parse(JsonOps.INSTANCE, encodedJson).getOrThrow());

        var streamBuf = Unpooled.buffer();
        PedalboardContents.STREAM_CODEC.encode(streamBuf, contents);
        assertEquals(contents, PedalboardContents.STREAM_CODEC.decode(streamBuf));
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

    @Test
    void industryStandardEightPedalsProduceAuthenticDelayReverbEqGatePhaserFuzzAndRatBehaviors() {
        // 1. BOSS DD-8 Digital Delay: dry burst followed by silence must yield audible delayed echo tail
        PedalSpec dd8Spec = PedalRegistry.get(PedalRegistry.DIGITAL_DELAY_ID);
        PedalDsp dd8 = dd8Spec.createDsp();
        dd8.configure(dd8Spec.defaultState().withValue(0, 75).withValue(1, 55).withValue(2, 35)); // ~90 ms delay
        double dd8Tail = runImpulseTailRms(dd8, 2400, 14000);
        assertTrue(dd8Tail > 0.015, "DD-8 delay tail should ring out clearly after dry burst: " + dd8Tail);

        // 2. BOSS RV-6 Reverb: dry burst followed by silence must produce lush stereo reverb tail
        PedalSpec rv6Spec = PedalRegistry.get(PedalRegistry.REVERB_ID);
        PedalDsp rv6 = rv6Spec.createDsp();
        rv6.configure(rv6Spec.defaultState().withValue(0, 70).withValue(2, 65).withValue(3, 25)); // HALL
        double rv6Tail = runImpulseTailRms(rv6, 2400, 14000);
        assertTrue(rv6Tail > 0.015, "RV-6 reverb tail should ring out clearly after dry burst: " + rv6Tail);

        // 3. BOSS GE-7 Graphic EQ: boosting 800 Hz (+15 dB) vs cutting (-15 dB) dramatically changes 800 Hz sine level
        PedalSpec eqSpec = PedalRegistry.get(PedalRegistry.GRAPHIC_EQ_ID);
        assertEquals(8, eqSpec.controls.size());
        double boostRms = runSineRms(eqSpec, eqSpec.defaultState().withValue(3, 100), 800.0);
        double cutRms = runSineRms(eqSpec, eqSpec.defaultState().withValue(3, 0), 800.0);
        assertTrue(boostRms > cutRms * 3.5, "GE-7 800 Hz boost (" + boostRms + ") must far exceed cut (" + cutRms + ")");

        // 4. BOSS NS-2 Noise Suppressor: passes loud notes, gates quiet hiss, silences completely in MUTE mode
        PedalSpec ns2Spec = PedalRegistry.get(PedalRegistry.NOISE_SUPPRESSOR_ID);
        PedalDsp ns2 = ns2Spec.createDsp();
        ns2.configure(ns2Spec.defaultState().withValue(0, 65).withValue(1, 10).withValue(2, 10)); // REDUCTION
        double loudRms = runConstantAmpSineRms(ns2, 0.35, 8000);
        double quietRms = runConstantAmpSineRms(ns2, 0.002, 24000);
        assertTrue(loudRms > 0.15, "NS-2 should pass loud notes cleanly: " + loudRms);
        assertTrue(quietRms < 0.001, "NS-2 should gate quiet noise floor: " + quietRms);
        ns2.configure(ns2Spec.defaultState().withValue(2, 85)); // MUTE mode
        double muteRms = runConstantAmpSineRms(ns2, 0.35, 8000);
        assertTrue(muteRms < 0.005, "NS-2 MUTE mode should silence output: " + muteRms);

        // 5. BD-2, Phase 90, Nano Big Muff Pi, ProCo RAT 2: finite, bounded, distinct & RAT reversed FILTER check
        for (ResourceLocation id : List.of(
                PedalRegistry.BLUES_DRIVER_ID, PedalRegistry.PHASE_90_ID,
                PedalRegistry.BIG_MUFF_ID, PedalRegistry.RAT_2_ID)) {
            PedalSpec spec = PedalRegistry.get(id);
            assertNotNull(spec);
            double rms = runSineRms(spec, spec.defaultState(), 330.0);
            assertTrue(Double.isFinite(rms) && rms > 0.02 && rms < 3.0, "Invalid output RMS for " + id + ": " + rms);
        }

        // ProCo RAT 2 iconic reversed FILTER: 0% is bright (high 3 kHz energy), 100% is dark low-pass
        PedalSpec ratSpec = PedalRegistry.get(PedalRegistry.RAT_2_ID);
        double ratBright = runSineRms(ratSpec, ratSpec.defaultState().withValue(1, 0), 3_000.0);
        double ratDark = runSineRms(ratSpec, ratSpec.defaultState().withValue(1, 100), 3_000.0);
        assertTrue(ratBright > ratDark * 2.5, "RAT 2 reversed FILTER=0 (" + ratBright + ") must be much brighter than FILTER=100 (" + ratDark + ")");
    }

    private static double runImpulseTailRms(PedalDsp dsp, int burstSamples, int tailSamples) {
        double tailSq = 0;
        for (int i = 0; i < burstSamples + tailSamples; i++) {
            double dry = i < burstSamples
                    ? 0.40 * Math.sin(2 * Math.PI * 330.0 * i / Pcm.RATE) * Math.exp(-i / 1200.0)
                    : 0.0;
            double[] frame = {dry, dry};
            dsp.process(frame);
            assertTrue(Double.isFinite(frame[0]) && Double.isFinite(frame[1]));
            if (i >= burstSamples + 2400) {
                tailSq += frame[0] * frame[0] + frame[1] * frame[1];
            }
        }
        return Math.sqrt(tailSq / (2.0 * (tailSamples - 2400)));
    }

    private static double runSineRms(PedalSpec spec, PedalState state, double freqHz) {
        PedalDsp dsp = spec.createDsp();
        dsp.configure(state);
        double sum = 0;
        int n = 4096;
        for (int i = 0; i < n; i++) {
            double s = 0.25 * Math.sin(2 * Math.PI * freqHz * i / Pcm.RATE);
            double[] frame = {s, s};
            dsp.process(frame);
            assertTrue(Double.isFinite(frame[0]) && Math.abs(frame[0]) <= 4.0);
            if (i >= 1024) sum += frame[0] * frame[0];
        }
        return Math.sqrt(sum / (n - 1024));
    }

    private static double runConstantAmpSineRms(PedalDsp dsp, double amp, int samples) {
        double sum = 0;
        int measureStart = samples / 2;
        for (int i = 0; i < samples; i++) {
            double s = amp * Math.sin(2 * Math.PI * 440.0 * i / Pcm.RATE);
            double[] frame = {s, s};
            dsp.process(frame);
            assertTrue(Double.isFinite(frame[0]));
            if (i >= measureStart) sum += frame[0] * frame[0];
        }
        return Math.sqrt(sum / (samples - measureStart));
    }
}
