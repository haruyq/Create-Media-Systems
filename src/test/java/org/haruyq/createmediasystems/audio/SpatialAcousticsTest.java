package org.haruyq.createmediasystems.audio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.haruyq.createmediasystems.api.audio.client.AcousticMaterials.Material;
import org.haruyq.createmediasystems.api.audio.client.AcousticZones.RoomProfile;
import org.haruyq.createmediasystems.api.audio.client.SpatialAudio;
import org.haruyq.createmediasystems.api.audio.client.SpatialAudio.Directivity;
import org.haruyq.createmediasystems.api.audio.client.SpatialAudio.Stats;
import org.haruyq.createmediasystems.api.media.Speakers;
import org.haruyq.createmediasystems.audio.AcousticDsp.FdnReverb16;
import org.haruyq.createmediasystems.audio.AcousticProbe.PathResult;
import org.haruyq.createmediasystems.audio.AcousticProbe.Snapshot;
import org.haruyq.createmediasystems.audio.AcousticProbe.VoxelWorld;
import org.junit.jupiter.api.Test;

import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic physics, DSP, 4-tier culling, unlimited-speaker scaling, and API tests for CMS's
 * built-in 48 kHz spatial acoustics engine.
 */
final class SpatialAcousticsTest {

    /** Simple enclosed box room model (air inside [0,w) x [0,h) x [0,d), solid walls outside). */
    private static VoxelWorld boxRoom(int w, int h, int d, Material wallMaterial, boolean soundproofWall) {
        return new VoxelWorld() {
            @Override
            public boolean isInBounds(int x, int y, int z) {
                return y >= -32 && y <= 256;
            }

            @Override
            public boolean isOpaque(int x, int y, int z) {
                return x < 0 || x >= w || y < 0 || y >= h || z < 0 || z >= d;
            }

            @Override
            public boolean isSoundproofSheeted(int x, int y, int z) {
                return soundproofWall && isOpaque(x, y, z);
            }

            @Override
            public Material materialAt(int x, int y, int z) {
                return isOpaque(x, y, z) ? wallMaterial : Material.DEFAULT;
            }
        };
    }

    /** Completely open flat plains: ground at y < 0, zero walls, zero obstacles. */
    private static VoxelWorld openPlains() {
        return new VoxelWorld() {
            @Override public boolean isInBounds(int x, int y, int z) { return y >= -32 && y <= 256; }
            @Override public boolean isOpaque(int x, int y, int z) { return y < 0; }
            @Override public boolean isSoundproofSheeted(int x, int y, int z) { return false; }
            @Override public Material materialAt(int x, int y, int z) { return y < 0 ? Material.SOIL : Material.DEFAULT; }
        };
    }

    /** Open-air outdoor stage: flat floor at y < 0 plus a single backdrop wall at z < -12. */
    private static VoxelWorld outdoorStage() {
        return new VoxelWorld() {
            @Override
            public boolean isInBounds(int x, int y, int z) {
                return y >= -32 && y <= 256;
            }

            @Override
            public boolean isOpaque(int x, int y, int z) {
                if (y < 0) return true;
                return z <= -12 && z >= -14 && x >= -12 && x <= 12 && y < 10;
            }

            @Override
            public boolean isSoundproofSheeted(int x, int y, int z) {
                return false;
            }

            @Override
            public Material materialAt(int x, int y, int z) {
                return y < 0 ? Material.SOIL : Material.CONCRETE;
            }
        };
    }

    /** Two rooms separated by a solid soundproof wall at x == 0, with an optional doorway opening. */
    private static VoxelWorld dividedRooms(boolean doorOpen) {
        return new VoxelWorld() {
            @Override
            public boolean isInBounds(int x, int y, int z) {
                return y >= -16 && y <= 64;
            }

            @Override
            public boolean isOpaque(int x, int y, int z) {
                // Outer shell: x in [-10, 10], y in [0, 6], z in [-8, 8]
                if (x < -10 || x > 10 || y < 0 || y > 6 || z < -8 || z > 8) return true;
                if (x == 0) {
                    if (doorOpen && z >= 4 && z <= 5 && y >= 0 && y <= 3) {
                        return false; // 2x4 open doorway offset to the side
                    }
                    return true;
                }
                return false;
            }

            @Override
            public boolean isSoundproofSheeted(int x, int y, int z) {
                return x == 0 && isOpaque(x, y, z);
            }

            @Override
            public Material materialAt(int x, int y, int z) {
                if (x == 0 && isOpaque(x, y, z)) return Material.SOUNDPROOF;
                return Material.CONCRETE;
            }
        };
    }

    @Test
    void roomProbeDistinguishesStudioHallCathedralAndOutdoor() {
        Snapshot studio = AcousticProbe.probe(boxRoom(6, 4, 6, Material.WOOL, true), new Vec3(3.0, 1.7, 3.0));
        Snapshot room10 = AcousticProbe.probe(boxRoom(10, 5, 10, Material.WOOD, false), new Vec3(5.0, 1.7, 5.0));
        Snapshot hallCenter = AcousticProbe.probe(boxRoom(24, 16, 40, Material.WOOD, false), new Vec3(12.0, 2.5, 20.0));
        Snapshot hallCorner = AcousticProbe.probe(boxRoom(24, 16, 40, Material.WOOD, false), new Vec3(1.5, 1.8, 1.5));
        Snapshot cathedral = AcousticProbe.probe(boxRoom(40, 32, 70, Material.STONE, false), new Vec3(20.0, 2.5, 35.0));
        Snapshot outdoor = AcousticProbe.probe(outdoorStage(), new Vec3(0.0, 1.7, 0.0));
        Snapshot plains = AcousticProbe.probe(openPlains(), new Vec3(0.0, 1.7, 0.0));

        System.out.printf("Studio    : RT60=(%.2f, %.2f, %.2f)s preDelay=%.1fms mfp=%.1fm sky=%.2f early=%d (lvl=%.2f) late=%.2f%n",
                studio.profile().rt60Low(), studio.profile().rt60Mid(), studio.profile().rt60High(),
                studio.profile().preDelayMs(), studio.profile().meanFreePath(), studio.profile().openSkyRatio(),
                studio.earlyTaps().length, studio.profile().earlyLevel(), studio.profile().lateLevel());
        System.out.printf("Room10x10 : RT60=(%.2f, %.2f, %.2f)s preDelay=%.1fms mfp=%.1fm sky=%.2f early=%d (lvl=%.2f) late=%.2f%n",
                room10.profile().rt60Low(), room10.profile().rt60Mid(), room10.profile().rt60High(),
                room10.profile().preDelayMs(), room10.profile().meanFreePath(), room10.profile().openSkyRatio(),
                room10.earlyTaps().length, room10.profile().earlyLevel(), room10.profile().lateLevel());
        System.out.printf("Hall(mid) : RT60=(%.2f, %.2f, %.2f)s preDelay=%.1fms mfp=%.1fm sky=%.2f early=%d (lvl=%.2f) late=%.2f%n",
                hallCenter.profile().rt60Low(), hallCenter.profile().rt60Mid(), hallCenter.profile().rt60High(),
                hallCenter.profile().preDelayMs(), hallCenter.profile().meanFreePath(), hallCenter.profile().openSkyRatio(),
                hallCenter.earlyTaps().length, hallCenter.profile().earlyLevel(), hallCenter.profile().lateLevel());
        System.out.printf("Hall(edge): RT60=(%.2f, %.2f, %.2f)s preDelay=%.1fms mfp=%.1fm sky=%.2f%n",
                hallCorner.profile().rt60Low(), hallCorner.profile().rt60Mid(), hallCorner.profile().rt60High(),
                hallCorner.profile().preDelayMs(), hallCorner.profile().meanFreePath(), hallCorner.profile().openSkyRatio());
        System.out.printf("Cathedral : RT60=(%.2f, %.2f, %.2f)s preDelay=%.1fms mfp=%.1fm sky=%.2f early=%d (lvl=%.2f) late=%.2f%n",
                cathedral.profile().rt60Low(), cathedral.profile().rt60Mid(), cathedral.profile().rt60High(),
                cathedral.profile().preDelayMs(), cathedral.profile().meanFreePath(), cathedral.profile().openSkyRatio(),
                cathedral.earlyTaps().length, cathedral.profile().earlyLevel(), cathedral.profile().lateLevel());
        System.out.printf("Outdoor   : RT60=(%.2f, %.2f, %.2f)s preDelay=%.1fms mfp=%.1fm sky=%.2f early=%d (lvl=%.2f) late=%.2f%n",
                outdoor.profile().rt60Low(), outdoor.profile().rt60Mid(), outdoor.profile().rt60High(),
                outdoor.profile().preDelayMs(), outdoor.profile().meanFreePath(), outdoor.profile().openSkyRatio(),
                outdoor.earlyTaps().length, outdoor.profile().earlyLevel(), outdoor.profile().lateLevel());
        System.out.printf("Plains    : RT60=(%.2f, %.2f, %.2f)s preDelay=%.1fms mfp=%.1fm sky=%.2f early=%d (lvl=%.2f) late=%.2f%n",
                plains.profile().rt60Low(), plains.profile().rt60Mid(), plains.profile().rt60High(),
                plains.profile().preDelayMs(), plains.profile().meanFreePath(), plains.profile().openSkyRatio(),
                plains.earlyTaps().length, plains.profile().earlyLevel(), plains.profile().lateLevel());

        // Studio: tight, dry, very short RT60
        assertTrue(studio.profile().rt60Mid() < 0.55f, "Studio should be dry: " + studio.profile());
        assertTrue(studio.profile().openSkyRatio() < 0.05f);

        // 10x5x10 Wooden Room: palpable 3D early wall reflections + warm intimate room body (never flat/dead!)
        assertTrue(room10.profile().rt60Mid() >= 0.45f && room10.profile().rt60Mid() <= 1.35f,
                "10x10 wood room should have natural room RT60: " + room10.profile());
        assertTrue(room10.profile().earlyLevel() >= 0.45f && room10.earlyTaps().length >= 12,
                "10x10 room must have lively directional early reflections: " + room10.profile());
        assertTrue(room10.profile().lateLevel() >= 0.30f,
                "10x10 wood room must have audible warm room body: " + room10.profile());

        // Wooden Concert Hall: rich musical hall reverberation (much longer than studio)
        assertTrue(hallCenter.profile().rt60Mid() > 1.0f && hallCenter.profile().rt60Mid() < 3.6f,
                "Concert hall RT60 should be in musical hall range: " + hallCenter.profile());
        assertTrue(hallCenter.profile().rt60Low() >= hallCenter.profile().rt60High(),
                "Low frequencies should decay slower than high frequencies in a hall");
        assertTrue(hallCenter.profile().meanFreePath() > studio.profile().meanFreePath() * 2.5f);

        // Position-invariant Mean Free Path: standing near a hall corner must NOT collapse room RT60!
        float rtDiffRatio = Math.abs(hallCenter.profile().rt60Mid() - hallCorner.profile().rt60Mid())
                / hallCenter.profile().rt60Mid();
        assertTrue(rtDiffRatio < 0.25f,
                "Hall RT60 must stay position-invariant near walls (diff=" + rtDiffRatio + ")");

        // Giant Stone Cathedral: grand long RT60 and noticeably longer pre-delay
        assertTrue(cathedral.profile().rt60Mid() > hallCenter.profile().rt60Mid() * 1.5f,
                "Stone cathedral must reverberate dramatically longer than wooden hall: " + cathedral.profile());
        assertTrue(cathedral.profile().rt60Mid() >= 3.2f && cathedral.profile().rt60Mid() <= 9.0f,
                "Cathedral RT60 should be grand and realistic: " + cathedral.profile());
        assertTrue(cathedral.profile().preDelayMs() > studio.profile().preDelayMs() + 10.0f);

        // Outdoor Stage: high sky escape, essentially zero late hall tail, preserves backdrop early reflections only
        assertTrue(outdoor.profile().openSkyRatio() > 0.70f, "Outdoor sky ratio: " + outdoor.profile().openSkyRatio());
        assertTrue(outdoor.profile().lateLevel() < 0.04f, "Outdoor late reverb must be negligible: " + outdoor.profile());
        assertTrue(outdoor.earlyTaps().length > 0, "Outdoor stage should still capture backdrop wall reflections");

        // Flat Open Plains (no obstacles!): completely dry — ZERO late hall reverb and ZERO fake ground echoes!
        assertTrue(plains.profile().openSkyRatio() > 0.90f, "Open plains sky ratio: " + plains.profile().openSkyRatio());
        assertEquals(0.0f, plains.profile().lateLevel(), 1e-4f, "Open plains must have ZERO late reverb");
        assertEquals(0.0f, plains.profile().earlyLevel(), 1e-4f, "Open plains must have ZERO room early level");
        assertEquals(0, plains.earlyTaps().length, "Open plains must have ZERO fake ground reflection taps");
    }

    @Test
    void occlusionAndDoorwayPortalDiffraction() {
        Vec3 speaker = new Vec3(-5.0, 1.7, 0.0);
        Vec3 listener = new Vec3(5.0, 1.7, 0.0);

        PathResult sealed = AcousticProbe.tracePath(dividedRooms(false), speaker, listener);
        PathResult doorway = AcousticProbe.tracePath(dividedRooms(true), speaker, listener);

        System.out.printf("Sealed wall : direct=(%.4f, %.4f, %.4f) portal=%.4f occ=%.2f%n",
                sealed.directLow(), sealed.directMid(), sealed.directHigh(), sealed.portalMid(), sealed.occlusionFactor());
        System.out.printf("Open doorway: direct=(%.4f, %.4f, %.4f) portal=%.4f portalDir=(%.2f,%.2f,%.2f) extraDelay=%.1fms%n",
                doorway.directLow(), doorway.directMid(), doorway.directHigh(), doorway.portalMid(),
                doorway.portalDirX(), doorway.portalDirY(), doorway.portalDirZ(), doorway.portalExtraDelaySec() * 1000f);

        // Sealed 1-layer soundproof wall/door: strongly muffles mids & highs while letting warm bass leak naturally
        assertTrue(sealed.directMid() < 0.14f, "Soundproof wall should strongly attenuate mids: " + sealed);
        assertTrue(sealed.directLow() >= 0.18f && sealed.directLow() <= 0.32f,
                "Single soundproof layer should leak realistic muffled bass (-12 dB), not dead silence: " + sealed);
        assertTrue(sealed.directHigh() < sealed.directLow() * 0.25f, "Wall should muffle highs far more than lows");
        assertEquals(0f, sealed.portalMid(), 1e-5f, "Sealed wall must have no doorway portal");
        assertTrue(sealed.occlusionFactor() > 0.5f);

        // Open doorway offset to +Z: direct ray is still blocked, but portal diffraction bends around the doorway!
        assertTrue(doorway.portalMid() > sealed.directMid() * 3.0f && doorway.portalMid() > 0.15f,
                "Open doorway must transmit clear diffracted portal audio: " + doorway);
        assertTrue(doorway.portalDirZ() > 0.3f,
                "Portal direction from listener should point toward +Z doorway: " + doorway);
        assertTrue(doorway.portalExtraDelaySec() > 0.002f,
                "Diffracted detour through doorway should incur physical extra travel delay");
    }

    @Test
    void openSoundproofDoorPassesAudioAndLoudOutdoorWallDoesNotDuckStudio() {
        // Studio behind x == 0 soundproof wall with an OPEN 1-block soundproof door at (0, 1..2, 0):
        // rayTransmissionCoverage returns 0 for the open doorway (matching SoundproofDoorBlock OPEN=true)
        // and 1 for closed walls.
        VoxelWorld openDoorWorld = new VoxelWorld() {
            @Override public boolean isInBounds(int x, int y, int z) { return y >= -8 && y <= 32; }
            @Override public boolean isOpaque(int x, int y, int z) {
                if (x == 0 && !(z == 0 && y >= 0 && y <= 2)) return true;
                return false;
            }
            @Override public boolean isSoundproofSheeted(int x, int y, int z) { return isOpaque(x, y, z); }
            @Override public Material materialAt(int x, int y, int z) { return Material.SOUNDPROOF; }
            @Override public float rayTransmissionCoverage(int x, int y, int z, Vec3 from, Vec3 to) {
                return isOpaque(x, y, z) ? 1.0f : 0.0f;
            }
        };

        // Direct ray through open soundproof doorway must have 0 dB loss
        PathResult directOpen = AcousticProbe.tracePath(openDoorWorld, new Vec3(-3.5, 1.5, 0.5), new Vec3(3.5, 1.5, 0.5));
        assertEquals(1.0f, directOpen.directMid(), 1e-4f, "Open soundproof doorway must pass unobstructed direct rays");

        // Oblique ray slightly past doorway edge (blocked by jamb wall 1 block away) must find the open 1-block door!
        PathResult obliqueOpen = AcousticProbe.tracePath(openDoorWorld, new Vec3(-3.5, 1.5, 1.5), new Vec3(3.5, 1.5, 1.5));
        assertTrue(obliqueOpen.portalMid() > 0.40f,
                "1-block adjacent open soundproof doorway must diffract loudly: " + obliqueOpen);

        // Steep diagonal ray (speaker 4 blocks to the side inside the studio, listener outside across the doorway)
        PathResult diagonalOpen = AcousticProbe.tracePath(openDoorWorld, new Vec3(-4.0, 1.5, 4.5), new Vec3(3.5, 1.5, -1.0));
        assertTrue(diagonalOpen.portalMid() > 0.35f,
                "Steep diagonal ray must still find the 1-block open doorway along the wall plane: " + diagonalOpen);

        // Now place a 56-speaker loud outdoor wall (exceeding Tier 2 cap of 48!) playing a 220 Hz outdoor source
        // alongside 1 studio speaker inside the open doorway playing a 1000 Hz tone at moderate volume.
        SpatialAudioMixer mixer = new SpatialAudioMixer();
        mixer.configure(48, 12, false, 40f, 0f);
        mixer.setListenerPose(new Vec3(3.5, 1.5, 0.5), new Vec3(-1, 0, 0), new Vec3(0, 0, -1));
        mixer.setAcousticSnapshot(new Snapshot(new Vec3(3.5, 1.5, 0.5), RoomProfile.OUTDOOR, new AcousticProbe.EarlyTap[0], 0));

        final double[] phOut = {0.0};
        AudioSourceNode outdoorSource = AudioSourceNode.callback((interleaved, frames) -> {
            double step = 2.0 * Math.PI * 220.0 / AcousticDsp.SAMPLE_RATE;
            for (int i = 0; i < frames; i++) {
                float v = (float) Math.sin(phOut[0]) * 0.5f;
                phOut[0] += step;
                interleaved[i * 2] = v;
                interleaved[i * 2 + 1] = v;
            }
            return frames;
        });
        final double[] phStudio = {0.0};
        AudioSourceNode studioSource = AudioSourceNode.callback((interleaved, frames) -> {
            double step = 2.0 * Math.PI * 1000.0 / AcousticDsp.SAMPLE_RATE;
            for (int i = 0; i < frames; i++) {
                float v = (float) Math.sin(phStudio[0]) * 0.45f;
                phStudio[0] += step;
                interleaved[i * 2] = v;
                interleaved[i * 2 + 1] = v;
            }
            return frames;
        });

        // 56 loud outdoor speakers right nearby on the +X side (volume=1.0)
        for (int i = 0; i < 56; i++) {
            mixer.addSpeaker(outdoorSource, new Vec3(8.0 + (i % 7), 1.5 + (i / 14), -4.0 + (i % 8)),
                    new Vec3(-1, 0, 0), Directivity.OMNI, Speakers.Channel.MIX,
                    SoundSource.RECORDS, 1.0f, 64f, true, false, true);
        }
        // 1 quieter studio speaker inside the open doorway (volume=0.55)
        mixer.addSpeaker(studioSource, new Vec3(-3.5, 1.5, 1.5),
                new Vec3(1, 0, 0), Directivity.OMNI, Speakers.Channel.MIX,
                SoundSource.RECORDS, 0.55f, 64f, true, false, true);

        mixer.updateSchedule(openDoorWorld, true);

        // Measure 1000 Hz (studio) Goertzel amplitude in the rendered master mix to prove it isn't crushed or starved!
        int block = MasterAudioOutput.BLOCK_FRAMES;
        float[] outL = new float[block], outR = new float[block];
        double cosSum = 0, sinSum = 0;
        int totalSamples = 0;
        for (int b = 0; b < 30; b++) {
            mixer.renderBlock(outL, outR, block);
            if (b >= 10) {
                for (int i = 0; i < block; i++) {
                    double s = 0.5 * (outL[i] + outR[i]);
                    double angle = 2.0 * Math.PI * 1000.0 * totalSamples / AcousticDsp.SAMPLE_RATE;
                    cosSum += s * Math.cos(angle);
                    sinSum += s * Math.sin(angle);
                    totalSamples++;
                }
            }
        }
        double studio1kHzAmp = 2.0 * Math.hypot(cosSum, sinSum) / totalSamples;
        System.out.printf("Studio 1 kHz tone behind open door alongside 56 loud outdoor speakers: amp=%.4f%n", studio1kHzAmp);
        assertTrue(studio1kHzAmp > 0.06,
                "Studio speaker through open door must stay clearly audible alongside 56 loud outdoor speakers (amp=" + studio1kHzAmp + ")");

        outdoorSource.close();
        studioSource.close();
    }

    @Test
    void fdnReverbMeasuredRt60StabilityAndClickFreeCrossfade() {
        float rtStudio = measureFdnRt60(RoomProfile.STUDIO, 2.5f);
        float rtHall = measureFdnRt60(RoomProfile.CONCERT_HALL, 5.0f);
        float rtCathedral = measureFdnRt60(RoomProfile.CATHEDRAL, 8.0f);

        System.out.printf("Measured FDN RT60: Studio=%.2fs (target %.2fs), Hall=%.2fs (target %.2fs), Cathedral=%.2fs (target %.2fs)%n",
                rtStudio, RoomProfile.STUDIO.rt60Mid(),
                rtHall, RoomProfile.CONCERT_HALL.rt60Mid(),
                rtCathedral, RoomProfile.CATHEDRAL.rt60Mid());

        assertTrue(rtStudio > 0.12f && rtStudio < 0.75f, "Studio measured RT60 out of range: " + rtStudio);
        assertTrue(rtHall > 1.2f && rtHall < 3.6f, "Hall measured RT60 out of range: " + rtHall);
        assertTrue(rtCathedral > 3.2f && rtCathedral < 7.8f, "Cathedral measured RT60 out of range: " + rtCathedral);
        assertTrue(rtCathedral > rtHall * 1.4f && rtHall > rtStudio * 2.5f);

        // High-frequency damping verification: 5 kHz burst decays significantly faster than 200 Hz burst in Concert Hall
        double tailLow = measureToneBurstTailEnergy(RoomProfile.CONCERT_HALL, 200.0);
        double tailHigh = measureToneBurstTailEnergy(RoomProfile.CONCERT_HALL, 5000.0);
        assertTrue(tailLow > tailHigh * 1.8,
                "Low frequencies must linger longer than highs (low=" + tailLow + ", high=" + tailHigh + ")");

        // Click-free room transition: continuous 440 Hz tone switching STUDIO -> CATHEDRAL mid-stream
        FdnReverb16 reverb = new FdnReverb16();
        reverb.setProfile(RoomProfile.STUDIO, 1.0f);
        int block = MasterAudioOutput.BLOCK_FRAMES;
        float[] inL = new float[block], inR = new float[block];
        float[] outL = new float[block], outR = new float[block];
        double phase = 0.0;
        double dPhase = 2.0 * Math.PI * 440.0 / AcousticDsp.SAMPLE_RATE;

        // Warm up in studio for 0.3 s
        for (int b = 0; b < 30; b++) {
            for (int i = 0; i < block; i++) {
                float s = (float) Math.sin(phase) * 0.25f;
                phase += dPhase;
                inL[i] = s;
                inR[i] = s;
            }
            Arrays.fill(outL, 0f);
            Arrays.fill(outR, 0f);
            reverb.processBlock(inL, inR, outL, outR, block);
        }

        // Abruptly switch to huge Cathedral (triggers dual-bank 250 ms crossfade + pre-delay sweep)
        reverb.setProfile(RoomProfile.CATHEDRAL, 1.0f);
        float prevL = outL[block - 1];
        float maxDelta = 0f;
        for (int b = 0; b < 50; b++) {
            for (int i = 0; i < block; i++) {
                float s = (float) Math.sin(phase) * 0.25f;
                phase += dPhase;
                inL[i] = s;
                inR[i] = s;
            }
            Arrays.fill(outL, 0f);
            Arrays.fill(outR, 0f);
            reverb.processBlock(inL, inR, outL, outR, block);
            for (int i = 0; i < block; i++) {
                assertTrue(Float.isFinite(outL[i]) && Float.isFinite(outR[i]), "Reverb produced non-finite sample");
                assertTrue(Math.abs(outL[i]) < 2.5f && Math.abs(outR[i]) < 2.5f, "Reverb blew up: " + outL[i]);
                float delta = Math.abs(outL[i] - prevL);
                if (delta > maxDelta) maxDelta = delta;
                prevL = outL[i];
            }
        }
        assertTrue(maxDelta < 0.25f, "Room crossfade had excessive click jump: " + maxDelta);
    }

    @Test
    void unlimitedSpeakersFourTierCullingAndCpuBudget() {
        SpatialAudioMixer mixer = new SpatialAudioMixer();
        mixer.configure(48, 12, true, 40.0f, 1.0f);
        mixer.setListenerPose(new Vec3(0, 1.7, 0), new Vec3(0, 0, -1), new Vec3(1, 0, 0));

        VoxelWorld hall = boxRoom(80, 30, 80, Material.WOOD, false);
        Snapshot snap = AcousticProbe.probe(hall, new Vec3(40, 2, 40));
        mixer.setAcousticSnapshot(snap);

        // Create 20 independent audio sources (440..820 Hz oscillators)
        List<AudioSourceNode> sources = new ArrayList<>();
        for (int s = 0; s < 20; s++) {
            final double freq = 220.0 + s * 35.0;
            final double[] ph = {0.0};
            sources.add(AudioSourceNode.callback((interleaved, frames) -> {
                double step = 2.0 * Math.PI * freq / AcousticDsp.SAMPLE_RATE;
                for (int i = 0; i < frames; i++) {
                    float v = (float) Math.sin(ph[0]) * 0.25f;
                    ph[0] += step;
                    interleaved[i * 2] = v;
                    interleaved[i * 2 + 1] = v;
                }
                return frames;
            }));
        }

        // Register 2,000 virtual speakers:
        // - 500 speakers forming a giant concert wall in front (sources 0..9)
        // - 300 surround speakers within 35 blocks (sources 10..14)
        // - 1,200 distant speakers out of range at 120..300 blocks (sources 15..19 + overflow)
        for (int i = 0; i < 500; i++) {
            int row = i / 50;
            int col = i % 50;
            Vec3 pos = new Vec3(-25 + col, 1.0 + row * 0.8, -12.0 - (i % 3));
            mixer.addSpeaker(sources.get(i % 10), pos, new Vec3(0, 0, 1), Directivity.PA_SPEAKER,
                    i % 2 == 0 ? Speakers.Channel.LEFT : Speakers.Channel.RIGHT,
                    SoundSource.RECORDS, 0.8f, 64f, true, true, true);
        }
        for (int i = 0; i < 300; i++) {
            double ang = (2.0 * Math.PI * i) / 300.0;
            double r = 10.0 + (i % 25);
            Vec3 pos = new Vec3(Math.cos(ang) * r, 2.0, Math.sin(ang) * r);
            mixer.addSpeaker(sources.get(10 + (i % 5)), pos, new Vec3(-Math.cos(ang), 0, -Math.sin(ang)),
                    Directivity.OMNI, Speakers.Channel.MIX, SoundSource.RECORDS, 0.7f, 64f, true, true, true);
        }
        for (int i = 0; i < 1200; i++) {
            Vec3 pos = new Vec3(140.0 + (i % 100), 2.0, 140.0 + (i / 100) * 8.0);
            mixer.addSpeaker(sources.get(15 + (i % 5)), pos, new Vec3(0, 0, 1), Directivity.OMNI,
                    Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 64f, true, true, true);
        }

        // Run scheduler with null world (fast open path) and verify all 4 tiers
        mixer.updateSchedule(null, true);
        Stats stats = mixer.stats();
        System.out.printf("2,000 speakers schedule: reg=%d activeSrc=%d virtSrc=%d voices=%d clusters=%d culled=%d%n",
                stats.registeredSpeakers(), stats.activeSources(), stats.virtualizedSources(),
                stats.activeVoices(), stats.clusteredVoices(), stats.culledSpeakers());

        assertEquals(2000, stats.registeredSpeakers());
        assertTrue(stats.activeSources() <= 12, "Tier 0 must cap active sources at 12: " + stats);
        assertTrue(stats.virtualizedSources() >= 8, "Tier 0 must virtualize distant/excess sources: " + stats);
        assertTrue(stats.culledSpeakers() >= 1200, "Tier 1 must cull all 1200 out-of-range speakers: " + stats);
        assertTrue(stats.activeVoices() <= 48, "Tier 2 must cap individual voices at 48: " + stats);
        assertTrue(stats.clusteredVoices() > 0 && stats.clusteredVoices() <= 16,
                "Tier 3 must merge overflow speakers into spatial clusters: " + stats);

        // Warm up JIT + benchmark 50 blocks (0.5 s of 48 kHz audio)
        int block = MasterAudioOutput.BLOCK_FRAMES;
        float[] outL = new float[block], outR = new float[block];
        for (int w = 0; w < 25; w++) {
            mixer.renderBlock(outL, outR, block);
        }

        long t0 = System.nanoTime();
        float maxPeak = 0f;
        double rmsSum = 0.0;
        int benchBlocks = 50;
        for (int b = 0; b < benchBlocks; b++) {
            mixer.renderBlock(outL, outR, block);
            for (int i = 0; i < block; i++) {
                float l = outL[i], r = outR[i];
                assertTrue(Float.isFinite(l) && Float.isFinite(r), "Non-finite mixer output");
                float peak = Math.max(Math.abs(l), Math.abs(r));
                if (peak > maxPeak) maxPeak = peak;
                rmsSum += l * l + r * r;
            }
        }
        double avgMicros = (System.nanoTime() - t0) / 1000.0 / benchBlocks;
        double rms = Math.sqrt(rmsSum / (benchBlocks * block * 2.0));
        System.out.printf("2,000 speakers DSP bench: avg=%.1f us / 10ms block (%.2f%% CPU), peak=%.3f, rms=%.3f%n",
                avgMicros, avgMicros / 100.0, maxPeak, rms);

        assertTrue(maxPeak <= 0.99f, "Master limiter must prevent clipping even with 2,000 speakers: " + maxPeak);
        assertTrue(rms > 0.05, "Output must be clearly audible: " + rms);
        assertTrue(avgMicros < 4000.0, "10 ms audio block must render far faster than real-time: " + avgMicros + " us");

        sources.forEach(AudioSourceNode::close);
    }

    @Test
    void binauralPanningAndPropagationDelayAndVideoClamp() {
        // 1. Binaural stereo panning: speaker to the right (+X) must be louder in R ear than L ear
        SpatialAudioMixer panMixer = new SpatialAudioMixer();
        panMixer.configure(16, 4, false, 40f, 0f);
        panMixer.setListenerPose(Vec3.ZERO, new Vec3(0, 0, -1), new Vec3(1, 0, 0));
        panMixer.setAcousticSnapshot(new Snapshot(Vec3.ZERO, RoomProfile.OUTDOOR, new AcousticProbe.EarlyTap[0], 0));

        float[] tone = new float[4800];
        for (int i = 0; i < tone.length; i++) {
            tone[i] = (float) Math.sin(2.0 * Math.PI * 1000.0 * i / AcousticDsp.SAMPLE_RATE) * 0.5f;
        }
        AudioSourceNode toneSrc = AudioSourceNode.clip(tone, 1, true);
        panMixer.addSpeaker(toneSrc, new Vec3(10.0, 0.0, 0.0), new Vec3(-1, 0, 0),
                Directivity.OMNI, Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 64f, false, false, true);
        panMixer.updateSchedule(null, true);

        float[] l = new float[480], r = new float[480];
        double energyL = 0, energyR = 0;
        for (int b = 0; b < 10; b++) {
            panMixer.renderBlock(l, r, 480);
            if (b >= 3) {
                for (int i = 0; i < 480; i++) {
                    energyL += l[i] * l[i];
                    energyR += r[i] * r[i];
                }
            }
        }
        assertTrue(energyR > energyL * 3.0,
                "Speaker at +X (right) must dominate right ear (R=" + energyR + ", L=" + energyL + ")");

        // 2. Speed-of-sound delay (when explicitly opted in): 34.3 m away -> ~100 ms (~4800 samples) delay
        int normalDelaySample = measureImpulseArrivalSample(34.3, false, 40.0f);
        // 3. Video lip-sync clamp: 68.6 m away (200 ms physical) clamped to 40 ms (~1920 samples)
        int videoClampedSample = measureImpulseArrivalSample(68.6, true, 40.0f);

        System.out.printf("Propagation delay: 34.3m normal=%d samples (%.1fms), 68.6m videoClamped=%d samples (%.1fms)%n",
                normalDelaySample, normalDelaySample * 1000.0 / AcousticDsp.SAMPLE_RATE,
                videoClampedSample, videoClampedSample * 1000.0 / AcousticDsp.SAMPLE_RATE);

        assertTrue(Math.abs(normalDelaySample - 4800) < 250,
                "34.3m propagation delay should be ~4800 samples (~100ms), got " + normalDelaySample);
        assertTrue(Math.abs(videoClampedSample - 1920) < 250,
                "68.6m video-linked speaker should be clamped to ~1920 samples (40ms), got " + videoClampedSample);
    }

    @Test
    void sprintingAndRoomChangeProduceZeroDopplerPitchShift() {
        // Play a pure 440 Hz A4 tone while the player sprints toward the speaker at 12 blocks/sec
        // AND while room acoustics transition Concert Hall -> Cathedral (default Doppler-free mode).
        // Dominant output pitch must stay locked tightly at 440.0 Hz (zero Doppler warble / Spiral shift!).
        SpatialAudioMixer mixer = new SpatialAudioMixer();
        mixer.configure(16, 4, false, 40f, 1.0f);
        mixer.setAcousticSnapshot(new Snapshot(Vec3.ZERO, RoomProfile.CONCERT_HALL, new AcousticProbe.EarlyTap[0], 0));

        final double[] ph = {0.0};
        AudioSourceNode src = AudioSourceNode.callback((interleaved, frames) -> {
            double step = 2.0 * Math.PI * 440.0 / AcousticDsp.SAMPLE_RATE;
            for (int i = 0; i < frames; i++) {
                float s = (float) Math.sin(ph[0]) * 0.5f;
                ph[0] += step;
                interleaved[i * 2] = s;
                interleaved[i * 2 + 1] = s;
            }
            return frames;
        });
        mixer.addSpeaker(src, new Vec3(0, 0, -30), new Vec3(0, 0, 1), Directivity.OMNI,
                Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 64f, true, true, true);

        int block = MasterAudioOutput.BLOCK_FRAMES;
        float[] outL = new float[block], outR = new float[block];
        float[] captured = new float[block * 60]; // 0.6 s during rapid 12 m/s sprint
        int capIdx = 0;
        for (int b = 0; b < 80; b++) {
            // Sprint toward speaker at 12 blocks/s (0.12 blocks per 10 ms block -> ~168 cents if Doppler existed!)
            double z = -b * 0.12;
            mixer.setListenerPose(new Vec3(0, 0, z), new Vec3(0, 0, -1), new Vec3(1, 0, 0));
            if (b == 30) {
                mixer.setAcousticSnapshot(new Snapshot(new Vec3(0, 0, z), RoomProfile.CATHEDRAL, new AcousticProbe.EarlyTap[0], 0));
            }
            if (b % 5 == 0) {
                mixer.updateSchedule(null, false);
            }
            mixer.renderBlock(outL, outR, block);
            if (b >= 20) {
                for (int i = 0; i < block; i++) {
                    captured[capIdx++] = 0.5f * (outL[i] + outR[i]);
                }
            }
        }
        // Measure frequency peak around 440 Hz vs shifted Doppler frequency (~455 Hz at +12 m/s)
        double mag440 = goertzel(captured, capIdx, 440.0);
        double mag455 = goertzel(captured, capIdx, 455.4);
        double mag425 = goertzel(captured, capIdx, 424.6);
        System.out.printf("12 m/s sprint pitch stability: mag(440Hz)=%.4f, mag(455Hz)=%.4f, mag(425Hz)=%.4f%n",
                mag440, mag455, mag425);
        assertTrue(mag440 > mag455 * 6.0 && mag440 > mag425 * 6.0,
                "Sprinting at 12 m/s must NOT shift pitch away from 440 Hz (440=" + mag440 + ", 455=" + mag455 + ")");

        // Also verify calibrated Early Reflections total tap gain stays natural (< 0.60, not +10 dB slapback!)
        Snapshot hall = AcousticProbe.probe(boxRoom(24, 16, 40, Material.WOOD, false), new Vec3(12, 2.5, 20));
        double sumEr = 0;
        for (AcousticProbe.EarlyTap tap : hall.earlyTaps()) {
            assertTrue(tap.delaySeconds() <= 0.085f, "Early tap delay must stay <= 85ms: " + tap.delaySeconds());
            sumEr += tap.gainMid();
        }
        System.out.printf("Hall Early Reflections calibrated sum=%.3f across %d taps, earlyLevel=%.2f, lateLevel=%.2f%n",
                sumEr, hall.earlyTaps().length, hall.profile().earlyLevel(), hall.profile().lateLevel());
        assertTrue(sumEr <= 0.60, "Summed Early Reflection tap gains must stay subtle (<= 0.60): " + sumEr);
        src.close();
    }

    @Test
    void hifiStereoPairFrequencyFlatnessAndLowThd() {
        // Standing 8 blocks in front of a stereo L/R PA speaker pair (4m apart, slightly off-axis):
        // Verify bit-transparent flat response across 200 Hz, 2.2 kHz (no ITD comb notch!), 10 kHz, and 16 kHz,
        // and verify ultra-low THD (< 0.2%) at normal playback level!
        double[] freqs = { 200.0, 2200.0, 10_000.0, 16_000.0 };
        double[] amps = new double[freqs.length];
        for (int fIdx = 0; fIdx < freqs.length; fIdx++) {
            double f = freqs[fIdx];
            SpatialAudioMixer mixer = new SpatialAudioMixer();
            mixer.configure(16, 4, false, 40f, 0f);
            mixer.setListenerPose(new Vec3(0, 1.7, 0), new Vec3(0, 0, -1), new Vec3(1, 0, 0));
            mixer.setAcousticSnapshot(new Snapshot(Vec3.ZERO, RoomProfile.OUTDOOR, new AcousticProbe.EarlyTap[0], 0));

            final double[] ph = {0.0};
            AudioSourceNode src = AudioSourceNode.callback((interleaved, frames) -> {
                double step = 2.0 * Math.PI * f / AcousticDsp.SAMPLE_RATE;
                for (int i = 0; i < frames; i++) {
                    float v = (float) Math.sin(ph[0]) * 0.45f;
                    ph[0] += step;
                    interleaved[i * 2] = v;
                    interleaved[i * 2 + 1] = v;
                }
                return frames;
            });
            // Stereo PA pair 8 blocks ahead, ±2.5 blocks left/right, facing listener (+Z)
            mixer.addSpeaker(src, new Vec3(-2.5, 1.7, -8.0), new Vec3(0, 0, 1), Directivity.PA_SPEAKER,
                    Speakers.Channel.LEFT, SoundSource.RECORDS, 0.8f, 64f, false, false, true);
            mixer.addSpeaker(src, new Vec3(2.5, 1.7, -8.0), new Vec3(0, 0, 1), Directivity.PA_SPEAKER,
                    Speakers.Channel.RIGHT, SoundSource.RECORDS, 0.8f, 64f, false, false, true);
            mixer.updateSchedule(null, true);

            int block = MasterAudioOutput.BLOCK_FRAMES;
            float[] outL = new float[block], outR = new float[block];
            float[] mono = new float[block * 20];
            int idx = 0;
            for (int b = 0; b < 30; b++) {
                mixer.renderBlock(outL, outR, block);
                if (b >= 10) {
                    for (int i = 0; i < block; i++) {
                        mono[idx++] = 0.5f * (outL[i] + outR[i]);
                    }
                }
            }
            amps[fIdx] = goertzel(mono, idx, f);
            if (fIdx == 1) { // Measure 2nd & 3rd harmonic THD at 2.2 kHz
                double h2 = goertzel(mono, idx, f * 2.0);
                double h3 = goertzel(mono, idx, f * 3.0);
                double thd = Math.hypot(h2, h3) / Math.max(1e-9, amps[fIdx]);
                System.out.printf("Hi-Fi stereo pair THD @ 2.2 kHz: %.5f%%%n", thd * 100.0);
                assertTrue(thd < 0.002, "Normal stereo playback must be distortion-free (THD=" + thd + ")");
            }
            src.close();
        }
        double ref = amps[0];
        double db2k2 = 20.0 * Math.log10(amps[1] / ref);
        double db10k = 20.0 * Math.log10(amps[2] / ref);
        double db16k = 20.0 * Math.log10(amps[3] / ref);
        System.out.printf("Hi-Fi stereo pair response rel 200Hz: 2.2kHz=%+.2fdB, 10kHz=%+.2fdB, 16kHz=%+.2fdB%n",
                db2k2, db10k, db16k);
        assertTrue(Math.abs(db2k2) < 0.5, "2.2 kHz must have zero ITD comb notch: " + db2k2 + " dB");
        assertTrue(Math.abs(db10k) < 0.5, "10 kHz must stay flat: " + db10k + " dB");
        assertTrue(Math.abs(db16k) < 0.5, "16 kHz must stay bit-transparent flat: " + db16k + " dB");
    }

    @Test
    void realisticDistanceFalloffAndObstacleAttenuation() {
        // 1. Verify smooth physical ISO 9613-2 distance falloff across 1.5 m -> 180 m (ZERO 43..64 m cliff!)
        double rmsNear = measureSpeakerRms(1.5, null, 1, 1.0f);
        double rmsRoom = measureSpeakerRms(8.0, null, 1, 1.0f);
        double rmsMid = measureSpeakerRms(24.0, null, 1, 1.0f);
        double rms64 = measureSpeakerRms(64.0, null, 1, 1.0f);
        double rms120 = measureSpeakerRms(120.0, null, 1, 1.0f);
        double rms180 = measureSpeakerRms(180.0, null, 1, 1.0f);
        double dbRoom = 20.0 * Math.log10(rmsRoom / rmsNear);
        double dbMid = 20.0 * Math.log10(rmsMid / rmsNear);
        double db64 = 20.0 * Math.log10(rms64 / rmsNear);
        double db120 = 20.0 * Math.log10(rms120 / rmsNear);
        double db180 = 20.0 * Math.log10(rms180 / rmsNear);
        System.out.printf("Single speaker open-air reach: 8m=%+.1fdB, 24m=%+.1fdB, 64m=%+.1fdB, 120m=%+.1fdB, 180m=%+.1fdB%n",
                dbRoom, dbMid, db64, db120, db180);
        assertTrue(dbRoom < -1.5 && dbRoom > -4.5, "8 m room loudness should stay full & natural (~-2.6 dB): " + dbRoom);
        assertTrue(dbMid < -6.0 && dbMid > -11.5, "24 m mid-field drop should be clear (~-8.5 dB): " + dbMid);
        assertTrue(rms64 > 0.03 && db64 > -20.0, "64 m open air must still be clearly audible (no 64m cutoff!): " + db64);
        assertTrue(rms120 > 0.01 && rms120 < rms64 * 0.6, "120 m open air should decay smoothly from 64 m: " + db120);
        assertTrue(rms180 > 0.005 && rms180 < rms120 * 0.65, "180 m open air should still gently trail off: " + db180);

        // 2. Verify multi-speaker PA wall (16 speakers): punchy close-up, smooth falloff to 140m (NO 64m cliff!),
        //    AND strong attenuation behind wood/stone walls (NO AGC erasing obstacle attenuation!)
        double wall5 = measureSpeakerRms(5.0, null, 16, 1.0f);
        double wall20 = measureSpeakerRms(20.0, null, 16, 1.0f);
        double wall40 = measureSpeakerRms(40.0, null, 16, 1.0f);
        double wall80 = measureSpeakerRms(80.0, null, 16, 1.0f);
        double wall140 = measureSpeakerRms(140.0, null, 16, 1.0f);
        double wall10Open = measureSpeakerRms(10.0, null, 16, 1.0f);
        VoxelWorld woodWall = singleWall(Material.WOOD, 1);
        VoxelWorld stoneWall = singleWall(Material.STONE, 1);
        VoxelWorld thickStone = singleWall(Material.STONE, 2);
        double wall10Wood = measureSpeakerRms(10.0, woodWall, 16, 1.0f);
        double wall10Stone = measureSpeakerRms(10.0, stoneWall, 16, 1.0f);
        double dbWall20 = 20.0 * Math.log10(wall20 / wall5);
        double dbWall40 = 20.0 * Math.log10(wall40 / wall5);
        double dbWall80 = 20.0 * Math.log10(wall80 / wall5);
        double dbWall140 = 20.0 * Math.log10(wall140 / wall5);
        double dbWallWoodDrop = 20.0 * Math.log10(wall10Wood / wall10Open);
        double dbWallStoneDrop = 20.0 * Math.log10(wall10Stone / wall10Open);
        System.out.printf("16-speaker PA wall: 20m=%+.1fdB, 40m=%+.1fdB, 80m=%+.1fdB, 140m=%+.1fdB | @10m wood=%+.1fdB, stone=%+.1fdB%n",
                dbWall20, dbWall40, dbWall80, dbWall140, dbWallWoodDrop, dbWallStoneDrop);
        assertTrue(wall20 > rmsNear * 0.80, "16-speaker PA wall at 20m must stay full & punchy: " + wall20);
        assertTrue(dbWall40 < -1.5, "16-speaker wall must smoothly attenuate by 40m: " + dbWall40);
        assertTrue(dbWall80 < dbWall40 - 4.0, "16-speaker wall must continue decaying smoothly to 80m: " + dbWall80);
        assertTrue(wall80 > rms64 * 1.8, "16-speaker PA wall must reach noticeably farther than 1 speaker at 80m");
        assertTrue(wall140 > 0.03, "16-speaker PA wall must still carry across open plains at 140m: " + wall140);
        assertTrue(dbWallWoodDrop < -5.5, "1-block wood wall must clearly attenuate even a 16-speaker wall: " + dbWallWoodDrop);
        assertTrue(dbWallStoneDrop < -14.0, "1-block stone wall must heavily attenuate even a 16-speaker wall: " + dbWallStoneDrop);

        // 3. Lowering Minecraft Records slider (e.g. 0.15) must NOT prematurely cull distant speakers!
        double rms120LowSlider = measureSpeakerRms(120.0, null, 1, 0.15f);
        assertTrue(rms120LowSlider > rms120 * 0.10, "Low category slider must scale volume without shrinking reach");

        // 4. Verify strong obstacle occlusion: 1-block wood wall & 1-block stone wall clearly attenuate
        PathResult pWood = AcousticProbe.tracePath(woodWall, new Vec3(0, 1.5, -5), new Vec3(0, 1.5, 5));
        PathResult pStone = AcousticProbe.tracePath(stoneWall, new Vec3(0, 1.5, -5), new Vec3(0, 1.5, 5));
        PathResult pThick = AcousticProbe.tracePath(thickStone, new Vec3(0, 1.5, -5), new Vec3(0, 1.5, 5));
        System.out.printf("Wall transmission: wood1=(%.3f/%.3f), stone1=(%.3f/%.3f), stone2=(%.4f/%.4f)%n",
                pWood.directMid(), pWood.directHigh(), pStone.directMid(), pStone.directHigh(),
                pThick.directMid(), pThick.directHigh());
        assertTrue(pWood.directMid() < 0.22f && pWood.directHigh() < 0.08f, "1-block wood wall must attenuate & muffle");
        assertTrue(pStone.directMid() < 0.08f && pStone.directHigh() < 0.025f, "1-block stone wall must heavily block");
        assertTrue(pThick.directMid() < 0.008f, "2-block stone wall must nearly silence speaker");
    }

    @Test
    void closedSoundproofDoorLeaksWarmBassAndDoubleLayerIsolates() {
        // 1. Single closed SoundproofDoorBlock: warm bass (200 Hz) & muffled mids (1 kHz) must audibly leak out,
        //    while highs (4 kHz) are heavily damped (NOT completely silent!).
        VoxelWorld oneDoor = singleWall(Material.SOUNDPROOF, 1);
        VoxelWorld twoDoors = singleWall(Material.SOUNDPROOF, 2);
        double open200 = measureToneRms(6.0, null, 200.0);
        double open1k = measureToneRms(6.0, null, 1000.0);
        double open4k = measureToneRms(6.0, null, 4000.0);
        double door200 = measureToneRms(6.0, oneDoor, 200.0);
        double door1k = measureToneRms(6.0, oneDoor, 1000.0);
        double door4k = measureToneRms(6.0, oneDoor, 4000.0);
        double dbl200 = measureToneRms(6.0, twoDoors, 200.0);
        double dbl1k = measureToneRms(6.0, twoDoors, 1000.0);

        double dbDoor200 = 20.0 * Math.log10(door200 / open200);
        double dbDoor1k = 20.0 * Math.log10(door1k / open1k);
        double dbDoor4k = 20.0 * Math.log10(door4k / open4k);
        double dbDbl200 = 20.0 * Math.log10(dbl200 / open200);
        double dbDbl1k = 20.0 * Math.log10(dbl1k / open1k);
        System.out.printf("Closed soundproof door: 200Hz=%+.1fdB, 1kHz=%+.1fdB, 4kHz=%+.1fdB | 2-layer: 200Hz=%+.1fdB, 1kHz=%+.1fdB%n",
                dbDoor200, dbDoor1k, dbDoor4k, dbDbl200, dbDbl1k);

        assertTrue(dbDoor200 > -16.5 && dbDoor200 < -9.5,
                "Closed soundproof door must leak audible warm bass (~-12.5 dB), not complete silence: " + dbDoor200);
        assertTrue(dbDoor1k > -22.5 && dbDoor1k < -15.0,
                "Closed soundproof door must muffle mids cleanly (~-18.5 dB): " + dbDoor1k);
        assertTrue(dbDoor4k < -26.0, "Closed soundproof door must strongly seal high treble: " + dbDoor4k);
        assertTrue(dbDbl200 < -23.0 && dbDbl1k < -33.0,
                "Two stacked soundproof doors (airlock) must achieve heavy isolation: " + dbDbl200 + " / " + dbDbl1k);

        // 2. Closed soundproof door embedded in a heavy concrete+sheet studio wall with off-axis speaker:
        //    warm muffled sound must leak specifically through the closed door portal!
        Material sheetedConcrete = AcousticProbe.combineWithSheet(Material.CONCRETE);
        VoxelWorld studioWithClosedDoor = new VoxelWorld() {
            @Override public boolean isInBounds(int x, int y, int z) { return y >= -8 && y <= 32; }
            @Override public boolean isOpaque(int x, int y, int z) { return x == 0; }
            @Override public boolean isDoor(int x, int y, int z) { return x == 0 && z == 0 && y >= 0 && y <= 2; }
            @Override public boolean isSoundproofSheeted(int x, int y, int z) { return x == 0 && !isDoor(x, y, z); }
            @Override public Material materialAt(int x, int y, int z) {
                if (x != 0) return Material.DEFAULT;
                return isDoor(x, y, z) ? Material.SOUNDPROOF : sheetedConcrete;
            }
        };
        PathResult offAxisDoor = AcousticProbe.tracePath(studioWithClosedDoor,
                new Vec3(-3.5, 1.5, 3.5), new Vec3(2.5, 1.5, 0.5));
        System.out.printf("Off-axis closed door in sheeted concrete wall: directLow=%.4f portalLow=%.4f portalHigh=%.4f%n",
                offAxisDoor.directLow(), offAxisDoor.portalLow(), offAxisDoor.portalHigh());
        assertTrue(offAxisDoor.portalLow() > offAxisDoor.directLow() * 4.0f && offAxisDoor.portalLow() > 0.12f,
                "Closed soundproof door in heavier studio wall must leak muffled bass from the door: " + offAxisDoor);
        assertTrue(offAxisDoor.portalHigh() < offAxisDoor.portalLow() * 0.25f,
                "Closed door leak portal must stay muffled (NOT open-door bright): " + offAxisDoor);
    }

    @Test
    void unloadedChunksOutsideRenderDistanceNeverPenetratePlacedBlocks() {
        // Server has ALL blocks loaded: a sealed stone wall at z == -110 right in front of a speaker at z == -120.
        VoxelWorld serverFullWorld = new VoxelWorld() {
            @Override public boolean isInBounds(int x, int y, int z) { return y >= -8 && y <= 32; }
            @Override public boolean isOpaque(int x, int y, int z) { return z <= -109 && z >= -111; }
            @Override public boolean isSoundproofSheeted(int x, int y, int z) { return false; }
            @Override public Material materialAt(int x, int y, int z) { return isOpaque(x, y, z) ? Material.STONE : Material.DEFAULT; }
        };
        // Client render distance is 6 chunks (96 blocks): chunks with z < -96 are UNLOADED on the client!
        VoxelWorld clientTruncatedWorld = new VoxelWorld() {
            @Override public boolean isInBounds(int x, int y, int z) { return y >= -8 && y <= 32; }
            @Override public boolean isChunkLoaded(int x, int z) { return z >= -96; }
            @Override public boolean isOpaque(int x, int y, int z) { return isChunkLoaded(x, z) && serverFullWorld.isOpaque(x, y, z); }
            @Override public boolean isSoundproofSheeted(int x, int y, int z) { return false; }
            @Override public Material materialAt(int x, int y, int z) { return isOpaque(x, y, z) ? Material.STONE : Material.DEFAULT; }
        };
        // Client truncated world ALSO has a local stone wall at z == -5 right next to the player
        VoxelWorld clientWithLocalWall = new VoxelWorld() {
            @Override public boolean isInBounds(int x, int y, int z) { return y >= -8 && y <= 32; }
            @Override public boolean isChunkLoaded(int x, int z) { return z >= -96; }
            @Override public boolean isOpaque(int x, int y, int z) { return z == -5; }
            @Override public boolean isSoundproofSheeted(int x, int y, int z) { return false; }
            @Override public Material materialAt(int x, int y, int z) { return isOpaque(x, y, z) ? Material.STONE : Material.DEFAULT; }
        };

        Vec3 remoteSpeaker = new Vec3(0, 1.5, -120);
        Vec3 listener = new Vec3(0, 1.5, 0);

        // 1. Client ray crossing unloaded chunk MUST report hitUnloaded == true
        AcousticProbe.CheckedPath clientCheck = AcousticProbe.tracePathChecked(clientTruncatedWorld, remoteSpeaker, listener);
        assertTrue(clientCheck.hitUnloaded(), "Ray into unloaded chunk past render distance must set hitUnloaded");

        // 2. Without server confirmation, mixer MUST block unverified unloaded chunks (zero block penetration!)
        double unverifiedRms = measureRemoteSpeakerRms(clientTruncatedWorld, remoteSpeaker, null);
        assertEquals(0.0, unverifiedRms, 1e-5,
                "Unloaded chunk without server occlusion confirmation must never bleed through placed blocks");

        // 3. With server authoritative occlusion (3-block stone building in ServerLevel), sound MUST stay blocked!
        AcousticProbe.CheckedPath serverCheck = AcousticProbe.tracePathChecked(serverFullWorld, remoteSpeaker, listener);
        assertFalse(serverCheck.hitUnloaded(), "Server full world has all chunks loaded");
        double serverBlockedRms = measureRemoteSpeakerRms(clientTruncatedWorld, remoteSpeaker, serverCheck.path());
        double openAirRms = measureRemoteSpeakerRms(clientTruncatedWorld, remoteSpeaker, PathResult.CLEAR);
        System.out.printf("Remote 120m speaker: openAir=%.5f, unverified=%.5f, remoteStoneWall=%.5f%n",
                openAirRms, unverifiedRms, serverBlockedRms);
        assertTrue(openAirRms > 0.01, "Open-air speaker at 120m with server CLEAR confirmation must be audible: " + openAirRms);
        assertTrue(serverBlockedRms < openAirRms * 0.02,
                "Placed stone wall in unloaded chunk must block remote speaker cleanly: " + serverBlockedRms);

        // 4. Even when server reports CLEAR (open air remotely), a local loaded stone wall next to the player blocks immediately!
        double localBlockedRms = measureRemoteSpeakerRms(clientWithLocalWall, remoteSpeaker, PathResult.CLEAR);
        assertTrue(localBlockedRms < openAirRms * 0.12,
                "Local loaded wall next to player must immediately occlude remote speaker: " + localBlockedRms);
    }

    /** Multi-room karaoke hallway: private rooms at x in [-6,-1], hallway at x in [1,3], 3-block ceiling, open 2-block door at (0,0..1,0). */
    private static VoxelWorld karaokeHallway() {
        Material sheetedWall = AcousticProbe.combineWithSheet(Material.CONCRETE);
        return new VoxelWorld() {
            @Override public boolean isInBounds(int x, int y, int z) { return y >= -8 && y <= 32; }
            @Override public boolean isOpaque(int x, int y, int z) {
                if (y < 0 || y >= 3) return true; // 3-block-tall hallway & rooms
                if (x <= -7 || x >= 4) return true; // outer walls
                if (x == 0) {
                    // Open 2-block-tall doorway for Room 1 at z == 0, y in [0, 1]
                    if (z == 0 && (y == 0 || y == 1)) return false;
                    return true;
                }
                // Inter-room partition walls every 6 blocks inside private room side (x < 0)
                if (x < 0 && (z == -3 || z == 3 || z == 9 || z == 15)) return true;
                return false;
            }
            @Override public boolean isDoor(int x, int y, int z) {
                return x == 0 && z == 0 && (y == 0 || y == 1);
            }
            @Override public boolean isSoundproofSheeted(int x, int y, int z) { return x == 0 && isOpaque(x, y, z); }
            @Override public Material materialAt(int x, int y, int z) {
                if (!isOpaque(x, y, z)) return Material.DEFAULT;
                return x == 0 ? sheetedWall : Material.CONCRETE;
            }
        };
    }

    @Test
    void karaokeHallwayWalkPastOpenDoorsHasZeroAbruptCutouts() {
        VoxelWorld hallway = karaokeHallway();
        Vec3 speaker = new Vec3(-3.5, 2.2, 0.5); // ceiling-hung BOZE 301V inside Room 1

        // 1. Walk step-by-step down the hallway from z = -12 through the open door (z = 0) to z = +18,
        //    crossing BOTH 45-degree angles (z = ±5.5) AND inter-room partition walls (z = ±3, +9, +15)!
        Vec3 stickyPortal = null;
        double prevEff = -1;
        double maxStepDropDb = 0.0;
        double transAtDoor = 0.0, transAt6 = 0.0, transAt12 = 0.0, transAt18 = 0.0;
        for (int z = -12; z <= 18; z++) {
            Vec3 ear = new Vec3(2.0, 1.62, z + 0.5);
            AcousticProbe.CheckedPath checked = AcousticProbe.tracePathChecked(hallway, speaker, ear, stickyPortal);
            if (checked.portalPos() != null) stickyPortal = checked.portalPos();
            PathResult p = checked.path();
            double eff = Math.max(p.directLow(), Math.max(p.portalLow(), p.portalMid()));
            if (z == 0) transAtDoor = eff;
            if (z == 6) transAt6 = eff;
            if (z == 12) transAt12 = eff;
            if (z == 18) transAt18 = eff;
            if (prevEff > 0) {
                double stepDb = Math.abs(20.0 * Math.log10(Math.max(1e-5, eff) / Math.max(1e-5, prevEff)));
                if (stepDb > maxStepDropDb) maxStepDropDb = stepDb;
            }
            prevEff = eff;
        }
        System.out.printf("Karaoke hallway walk (-12..+18): door=%.3f, z=+6=%.3f, z=+12=%.3f, z=+18=%.3f, max1BlockStep=%.2fdB%n",
                transAtDoor, transAt6, transAt12, transAt18, maxStepDropDb);
        assertTrue(transAtDoor > 0.85, "Standing at open door must be unobstructed: " + transAtDoor);
        assertTrue(transAt6 > 0.35, "Past 45 deg & partition wall (z=+6) must stay smoothly audible: " + transAt6);
        assertTrue(transAt12 > 0.20, "Two rooms down hallway (z=+12) must still smoothly hear open door: " + transAt12);
        assertTrue(transAt18 > 0.14, "Three rooms down hallway (z=+18) must decay smoothly, never cut out: " + transAt18);
        assertTrue(maxStepDropDb < 4.5, "No 1-block hallway step may have an abrupt dropout/cutout: " + maxStepDropDb + " dB");

        // 2. Occlusion-aware Tier 0: 14 closer CLOSED soundproof rooms MUST NOT evict an OPEN-door karaoke room!
        SpatialAudioMixer mixer = new SpatialAudioMixer();
        mixer.configure(48, 12, false, 40f, 0f);
        mixer.setListenerPose(new Vec3(2.0, 1.62, 4.5), new Vec3(0, 0, 1), new Vec3(-1, 0, 0));
        mixer.setAcousticSnapshot(new Snapshot(new Vec3(2.0, 1.62, 4.5), RoomProfile.STUDIO, new AcousticProbe.EarlyTap[0], 0));
        float[] tone = new float[4800];
        for (int i = 0; i < tone.length; i++) tone[i] = (float) Math.sin(2.0 * Math.PI * 500.0 * i / AcousticDsp.SAMPLE_RATE) * 0.4f;
        AudioSourceNode openRoomSrc = AudioSourceNode.clip(tone, 1, true);
        mixer.addSpeaker(openRoomSrc, speaker, new Vec3(1, 0, 0), Directivity.OMNI,
                Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 256f, true, false, true);
        List<AudioSourceNode> closedSources = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            AudioSourceNode closedSrc = AudioSourceNode.clip(tone, 1, true);
            closedSources.add(closedSrc);
            // Sealed behind thick concrete+sheet wall at x = -2.5, right beside the listener (closer than open room!)
            mixer.addSpeaker(closedSrc, new Vec3(-2.5, 1.5, 4.5 + (i % 3) * 0.3), new Vec3(1, 0, 0), Directivity.OMNI,
                    Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 256f, true, false, true);
        }
        // Two schedule ticks so cachedPath populates occlusion for all rooms
        mixer.updateSchedule(hallway, true);
        mixer.updateSchedule(hallway, false);
        assertFalse(openRoomSrc.isVirtualized(),
                "Open-door karaoke room must NEVER be virtualized/cut off by closer closed soundproof rooms!");
        openRoomSrc.close();
        closedSources.forEach(AudioSourceNode::close);
    }

    @Test
    void sprintJumpingPastOpenDoorAndLowCeilingProducesSmoothAudio() {
        VoxelWorld hallway = karaokeHallway();
        Vec3 speaker = new Vec3(-3.5, 2.2, 0.5);

        // 1. Jumping to y = 2.87 (0.13 blocks under 3-block ceiling!) must NOT collapse room pre-delay!
        Snapshot standSnap = AcousticProbe.probe(hallway, new Vec3(2.0, 1.62, 0.5));
        Snapshot jumpSnap = AcousticProbe.probe(hallway, new Vec3(2.0, 2.87, 0.5));
        float preDelayDiff = Math.abs(standSnap.profile().preDelayMs() - jumpSnap.profile().preDelayMs());
        System.out.printf("Jump under 3-block ceiling: standPreDelay=%.1fms, jumpPreDelay=%.1fms (diff=%.1fms)%n",
                standSnap.profile().preDelayMs(), jumpSnap.profile().preDelayMs(), preDelayDiff);
        assertTrue(preDelayDiff < 5.0f, "Jumping under a 3-block ceiling must not collapse preDelayMs: " + preDelayDiff);

        // 2. Jumping above the 2-block open door lintel (y = 2.87) must stay smoothly connected via doorway portal!
        AcousticProbe.CheckedPath onGround = AcousticProbe.tracePathChecked(hallway, speaker, new Vec3(2.0, 1.62, 0.5), null);
        AcousticProbe.CheckedPath atApex = AcousticProbe.tracePathChecked(hallway, speaker, new Vec3(2.0, 2.87, 0.5), onGround.portalPos());
        double apexEff = Math.max(atApex.path().directLow(), Math.max(atApex.path().portalLow(), atApex.path().portalMid()));
        System.out.printf("Jump apex above 2-block door lintel: groundDirect=%.3f, apexDirect=%.3f, apexPortal=%.3f%n",
                onGround.path().directLow(), atApex.path().directLow(), atApex.path().portalLow());
        assertTrue(apexEff > 0.65, "Jumping above 2-block open door lintel must not cause audio blackout: " + apexEff);

        // 3. Full 48 kHz PCM continuity test while sprint-jumping down the hallway (zero clicks / discontinuities!)
        SpatialAudioMixer mixer = new SpatialAudioMixer();
        mixer.configure(16, 8, false, 40f, 1.0f);
        mixer.setAcousticSnapshot(standSnap);
        final double[] ph = {0.0};
        AudioSourceNode src = AudioSourceNode.callback((interleaved, frames) -> {
            double step = 2.0 * Math.PI * 440.0 / AcousticDsp.SAMPLE_RATE;
            for (int i = 0; i < frames; i++) {
                float v = (float) Math.sin(ph[0]) * 0.45f;
                ph[0] += step;
                interleaved[i * 2] = v;
                interleaved[i * 2 + 1] = v;
            }
            return frames;
        });
        mixer.addSpeaker(src, speaker, new Vec3(1, 0, 0), Directivity.OMNI,
                Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 256f, true, false, true);

        float[] l = new float[480], r = new float[480];
        float prevL = 0f, maxDelta = 0f;
        double minRms = Double.MAX_VALUE, maxRms = 0.0;
        // 40 ticks (2 seconds = ~3 full sprint-jumps across z = -1..+7)
        for (int tick = 0; tick < 40; tick++) {
            double z = -1.0 + tick * 0.2;
            double jumpPhase = (tick % 12) / 12.0;
            double y = 1.62 + 1.25 * Math.sin(Math.PI * jumpPhase);
            Vec3 ear = new Vec3(2.0, y, z);
            mixer.setListenerPose(ear, new Vec3(0, 0, 1), new Vec3(-1, 0, 0));
            if (tick % 10 == 0) {
                mixer.setAcousticSnapshot(AcousticProbe.probe(hallway, ear));
            }
            mixer.updateSchedule(hallway, false);
            double tickEnergy = 0;
            for (int b = 0; b < 5; b++) {
                mixer.renderBlock(l, r, 480);
                for (int i = 0; i < 480; i++) {
                    if (tick >= 4) {
                        float delta = Math.abs(l[i] - prevL);
                        if (delta > maxDelta) maxDelta = delta;
                        tickEnergy += l[i] * l[i] + r[i] * r[i];
                    }
                    prevL = l[i];
                }
            }
            if (tick >= 4) {
                double rms = Math.sqrt(tickEnergy / (5 * 480 * 2));
                if (rms < minRms) minRms = rms;
                if (rms > maxRms) maxRms = rms;
            }
        }
        System.out.printf("Sprint-jump 48 kHz continuity: maxSampleDelta=%.4f, minRms=%.4f, maxRms=%.4f%n",
                maxDelta, minRms, maxRms);
        assertTrue(maxDelta < 0.08f, "Sprint-jumping must produce zero clicks/step discontinuities: " + maxDelta);
        assertTrue(minRms > 0.06, "Sprint-jumping past open door must never drop out: minRms=" + minRms);
        src.close();
    }

    @Test
    void lShapedHallwayTwoWallsAroundCornerPlaysWithoutWalkingPastDoorFirst() {
        // Exact geometry of an L-shaped karaoke corridor:
        // - Private Room 1 at x in [-6, -1], z in [-2, 2], open doorway at (0, 0..1, 0)
        // - Main hallway runs along x in [1, 3], z in [-4, 10]
        // - Side corridor branches +X at z in [10, 12], x in [1, 8] (so x >= 4, z < 10 is solid corner wall!)
        // - Standing at (6, 1.62, 11) puts TWO solid walls between listener and Room 1 AND hides the open door!
        Material sheetedConcrete = AcousticProbe.combineWithSheet(Material.CONCRETE);
        VoxelWorld lHallwayOpen = buildLHallway(true, sheetedConcrete);
        VoxelWorld lHallwayClosed = buildLHallway(false, sheetedConcrete);
        Vec3 speaker = new Vec3(-3.5, 2.0, 0.5);
        Vec3 aroundCorner = new Vec3(6.5, 1.62, 11.5); // behind L-corner, 2 walls in between, NEVER visited door!

        // 1. Cold-start around the L-corner (stickyPortalHint == null!): MUST immediately hear the open room!
        AcousticProbe.CheckedPath coldCorner = AcousticProbe.tracePathChecked(lHallwayOpen, speaker, aroundCorner, null);
        PathResult pCorner = coldCorner.path();
        System.out.printf("L-hallway cold-start around 2-wall corner: directLow=%.4f portal=(%.3f, %.3f, %.3f) dir=(%.2f,%.2f,%.2f)%n",
                pCorner.directLow(), pCorner.portalLow(), pCorner.portalMid(), pCorner.portalHigh(),
                pCorner.portalDirX(), pCorner.portalDirY(), pCorner.portalDirZ());
        assertTrue(pCorner.directLow() < 0.05f, "Direct path must be blocked by 2 walls: " + pCorner);
        assertTrue(pCorner.portalLow() > 0.25f && pCorner.portalMid() > 0.18f,
                "Open room around L-corner must play smoothly even without walking past door first: " + pCorner);
        assertTrue(pCorner.portalDirX() < -0.5f,
                "Perceived sound direction must bend from the hallway corner (-X): " + pCorner);
        assertTrue(pCorner.portalHigh() < pCorner.portalLow() * 0.65f,
                "2nd-order corner diffraction should naturally warm/soften treble around the bend: " + pCorner);

        // 2. Walk smoothly from behind the L-corner -> around the corner -> down hallway -> open door: ZERO cutout!
        Vec3[] walkPath = {
                new Vec3(6.5, 1.62, 11.5), new Vec3(5.5, 1.62, 11.5), new Vec3(4.5, 1.62, 11.5),
                new Vec3(3.5, 1.62, 11.5), new Vec3(2.5, 1.62, 11.5), new Vec3(2.0, 1.62, 10.5),
                new Vec3(2.0, 1.62, 9.0),  new Vec3(2.0, 1.62, 7.0),  new Vec3(2.0, 1.62, 5.0),
                new Vec3(2.0, 1.62, 3.0),  new Vec3(2.0, 1.62, 1.5),  new Vec3(2.0, 1.62, 0.5)
        };
        Vec3 sticky = null;
        double prevEff = -1;
        double maxStepDb = 0.0;
        for (Vec3 pos : walkPath) {
            AcousticProbe.CheckedPath c = AcousticProbe.tracePathChecked(lHallwayOpen, speaker, pos, sticky);
            if (c.portalPos() != null) sticky = c.portalPos();
            double eff = Math.max(c.path().directLow(), Math.max(c.path().portalLow(), c.path().portalMid()));
            if (prevEff > 0) {
                double stepDb = Math.abs(20.0 * Math.log10(Math.max(1e-5, eff) / Math.max(1e-5, prevEff)));
                if (stepDb > maxStepDb) maxStepDb = stepDb;
            }
            prevEff = eff;
        }
        System.out.printf("L-hallway continuous walk around corner -> open door: maxStep=%.2fdB%n", maxStepDb);
        assertTrue(maxStepDb < 4.5, "Stepping around L-corner must transition smoothly with zero cutout: " + maxStepDb + " dB");

        // 3. With the room door CLOSED, bi-directional A* exits early with ZERO false open-air leak!
        long t0 = System.nanoTime();
        AcousticProbe.CheckedPath closedCorner = null;
        for (int i = 0; i < 50; i++) {
            closedCorner = AcousticProbe.tracePathChecked(lHallwayClosed, speaker, aroundCorner, null);
        }
        double avgMicrosClosed = (System.nanoTime() - t0) / 1000.0 / 50.0;
        long t1 = System.nanoTime();
        for (int i = 0; i < 50; i++) {
            AcousticProbe.tracePathChecked(lHallwayOpen, speaker, aroundCorner, null);
        }
        double avgMicrosOpen = (System.nanoTime() - t1) / 1000.0 / 50.0;
        System.out.printf("L-hallway bi-directional A* speed: open=%.1fus, closed=%.1fus | closedPortal=%.4f%n",
                avgMicrosOpen, avgMicrosClosed, closedCorner.path().portalLow());
        assertTrue(closedCorner.path().portalLow() < 0.05f,
                "Closed room behind 2 walls must NOT falsely leak open air: " + closedCorner.path());
        assertTrue(avgMicrosOpen < 1500.0 && avgMicrosClosed < 1500.0,
                "Bi-directional A* must remain fast (< 1.5 ms even cold): open=" + avgMicrosOpen + "us, closed=" + avgMicrosClosed + "us");
    }

    private static VoxelWorld buildLHallway(boolean doorOpen, Material wallMat) {
        return new VoxelWorld() {
            @Override public boolean isInBounds(int x, int y, int z) { return y >= -8 && y <= 32; }
            @Override public boolean isOpaque(int x, int y, int z) {
                if (y < 0 || y >= 3) return true;
                // Room 1 interior: x in [-6,-1], z in [-2, 2]
                if (x >= -6 && x <= -1 && z >= -2 && z <= 2) return false;
                // Room 1 doorway at (0, 0..1, 0)
                if (x == 0 && z == 0 && (y == 0 || y == 1)) return !doorOpen;
                // Main hallway: x in [1, 3], z in [-4, 12]
                if (x >= 1 && x <= 3 && z >= -4 && z <= 12) return false;
                // Branch hallway turning +X around the L-corner: x in [4, 8], z in [10, 12]
                if (x >= 4 && x <= 8 && z >= 10 && z <= 12) return false;
                return true;
            }
            @Override public boolean isDoor(int x, int y, int z) { return x == 0 && z == 0 && (y == 0 || y == 1); }
            @Override public boolean isSoundproofSheeted(int x, int y, int z) { return isOpaque(x, y, z); }
            @Override public Material materialAt(int x, int y, int z) { return isOpaque(x, y, z) ? wallMat : Material.DEFAULT; }
        };
    }

    private static double measureToneRms(double dist, VoxelWorld world, double freqHz) {
        SpatialAudioMixer mixer = new SpatialAudioMixer();
        mixer.configure(16, 4, false, 40f, 0f);
        mixer.setListenerPose(new Vec3(0, 1.5, 0), new Vec3(0, 0, -1), new Vec3(1, 0, 0));
        mixer.setAcousticSnapshot(new Snapshot(Vec3.ZERO, RoomProfile.OUTDOOR, new AcousticProbe.EarlyTap[0], 0));
        final double[] ph = {0.0};
        AudioSourceNode src = AudioSourceNode.callback((interleaved, frames) -> {
            double step = 2.0 * Math.PI * freqHz / AcousticDsp.SAMPLE_RATE;
            for (int i = 0; i < frames; i++) {
                float v = (float) Math.sin(ph[0]) * 0.5f;
                ph[0] += step;
                interleaved[i * 2] = v;
                interleaved[i * 2 + 1] = v;
            }
            return frames;
        });
        mixer.addSpeaker(src, new Vec3(0, 1.5, -dist), new Vec3(0, 0, 1), Directivity.OMNI,
                Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 256f, world != null, false, true);
        mixer.updateSchedule(world, true);
        float[] l = new float[480], r = new float[480];
        double sum = 0;
        int n = 0;
        for (int b = 0; b < 24; b++) {
            mixer.renderBlock(l, r, 480);
            if (b >= 12) {
                for (int i = 0; i < 480; i++) {
                    sum += l[i] * l[i] + r[i] * r[i];
                    n += 2;
                }
            }
        }
        src.close();
        return Math.sqrt(sum / n);
    }

    private static double measureRemoteSpeakerRms(VoxelWorld clientWorld, Vec3 spPos, PathResult serverOcc) {
        SpatialAudioMixer mixer = new SpatialAudioMixer();
        mixer.configure(16, 4, false, 40f, 0f);
        mixer.setListenerPose(new Vec3(0, 1.5, 0), new Vec3(0, 0, -1), new Vec3(1, 0, 0));
        mixer.setAcousticSnapshot(new Snapshot(Vec3.ZERO, RoomProfile.OUTDOOR, new AcousticProbe.EarlyTap[0], 0));
        final double[] ph = {0.0};
        AudioSourceNode src = AudioSourceNode.callback((interleaved, frames) -> {
            double step = 2.0 * Math.PI * 1000.0 / AcousticDsp.SAMPLE_RATE;
            for (int i = 0; i < frames; i++) {
                float v = (float) Math.sin(ph[0]) * 0.5f;
                ph[0] += step;
                interleaved[i * 2] = v;
                interleaved[i * 2 + 1] = v;
            }
            return frames;
        });
        SpatialAudioMixer.VirtualSpeaker sp = mixer.addSpeaker(src, spPos, new Vec3(0, 0, 1), Directivity.OMNI,
                Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 256f, true, false, true);
        sp.setServerOcclusion(serverOcc);
        mixer.updateSchedule(clientWorld, true);
        float[] l = new float[480], r = new float[480];
        double sum = 0;
        int n = 0;
        for (int b = 0; b < 20; b++) {
            mixer.renderBlock(l, r, 480);
            if (b >= 10) {
                for (int i = 0; i < 480; i++) {
                    sum += l[i] * l[i] + r[i] * r[i];
                    n += 2;
                }
            }
        }
        src.close();
        return Math.sqrt(sum / n);
    }

    private static VoxelWorld singleWall(Material mat, int thickness) {
        return new VoxelWorld() {
            @Override public boolean isInBounds(int x, int y, int z) { return y >= -8 && y <= 32; }
            @Override public boolean isOpaque(int x, int y, int z) { return z >= -2 && z < -2 + thickness; }
            @Override public boolean isSoundproofSheeted(int x, int y, int z) { return false; }
            @Override public Material materialAt(int x, int y, int z) { return isOpaque(x, y, z) ? mat : Material.DEFAULT; }
        };
    }

    private static double measureSpeakerRms(double dist, VoxelWorld world, int speakerCount, float categoryVol) {
        SpatialAudioMixer mixer = new SpatialAudioMixer();
        mixer.configure(48, 4, false, 40f, 0f);
        float[] cats = new float[SoundSource.values().length];
        Arrays.fill(cats, categoryVol);
        mixer.setCategoryVolumes(cats);
        mixer.setListenerPose(new Vec3(0, 1.5, 0), new Vec3(0, 0, -1), new Vec3(1, 0, 0));
        mixer.setAcousticSnapshot(new Snapshot(Vec3.ZERO, RoomProfile.OUTDOOR, new AcousticProbe.EarlyTap[0], 0));
        final double[] ph = {0.0};
        AudioSourceNode src = AudioSourceNode.callback((interleaved, frames) -> {
            double step = 2.0 * Math.PI * 1000.0 / AcousticDsp.SAMPLE_RATE;
            for (int i = 0; i < frames; i++) {
                float v = (float) Math.sin(ph[0]) * 0.5f;
                ph[0] += step;
                interleaved[i * 2] = v;
                interleaved[i * 2 + 1] = v;
            }
            return frames;
        });
        for (int i = 0; i < speakerCount; i++) {
            double ox = (i % 4 - 1.5) * 0.6;
            double oy = (i / 4) * 0.6;
            mixer.addSpeaker(src, new Vec3(ox, 1.5 + oy, -dist), new Vec3(0, 0, 1), Directivity.OMNI,
                    Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 256f, world != null, false, true);
        }
        mixer.updateSchedule(world, true);
        float[] l = new float[480], r = new float[480];
        double sum = 0;
        int n = 0;
        for (int b = 0; b < 20; b++) {
            mixer.renderBlock(l, r, 480);
            if (b >= 10) {
                for (int i = 0; i < 480; i++) {
                    sum += l[i] * l[i] + r[i] * r[i];
                    n += 2;
                }
            }
        }
        src.close();
        return Math.sqrt(sum / n);
    }

    private static double goertzel(float[] samples, int count, double freqHz) {
        double cos = 0, sin = 0;
        double step = 2.0 * Math.PI * freqHz / AcousticDsp.SAMPLE_RATE;
        for (int i = 0; i < count; i++) {
            double a = step * i;
            cos += samples[i] * Math.cos(a);
            sin += samples[i] * Math.sin(a);
        }
        return 2.0 * Math.hypot(cos, sin) / count;
    }

    @Test
    void acousticZoneOverrideBlendsAndClosesCleanly() {
        AcousticZoneRegistry.clearAll();
        // Use null level key? Registry uses WeakHashMap<Level, ...>; test pure RoomProfile.lerp mathematically
        RoomProfile half = RoomProfile.STUDIO.lerp(RoomProfile.CATHEDRAL, 0.5f);
        assertEquals((RoomProfile.STUDIO.rt60Mid() + RoomProfile.CATHEDRAL.rt60Mid()) * 0.5f, half.rt60Mid(), 1e-4f);
        assertEquals(RoomProfile.STUDIO.rt60Mid(), RoomProfile.STUDIO.lerp(RoomProfile.CATHEDRAL, 0f).rt60Mid(), 1e-4f);
        assertEquals(RoomProfile.CATHEDRAL.rt60Mid(), RoomProfile.STUDIO.lerp(RoomProfile.CATHEDRAL, 1f).rt60Mid(), 1e-4f);
        // Also verify AABB construction & SpeakerSpec factory helpers
        SpatialAudio.Source clip = SpatialAudio.fromClip(new float[] { 0f, 0.5f, -0.5f, 0f }, 1, false);
        SpatialAudio.SpeakerSpec spec = SpatialAudio.SpeakerSpec.paSpeaker(
                clip, new Vec3(1, 2, 3), new Vec3(0, 0, 1), Speakers.Channel.LEFT, 0.9f, 48f);
        assertEquals(Speakers.Channel.LEFT, spec.channel());
        assertEquals(Directivity.PA_SPEAKER, spec.directivity());
        assertTrue(spec.spatialAcoustics());
        assertTrue(spec.propagationDelay());
        assertFalse(spec.withEnabled(false).enabled());
        assertEquals(new AABB(0, 0, 0, 10, 10, 10).getXsize(), 10.0, 1e-6);
    }

    @Test
    void optionalWavRenderForAuditoryVerification() throws IOException {
        String dumpDir = System.getProperty("cms.dumpAudioWavs", System.getenv("CMS_DUMP_AUDIO_WAVS"));
        if (dumpDir == null || dumpDir.isBlank()) {
            return;
        }
        Path outDir = Path.of(dumpDir);
        Files.createDirectories(outDir);
        renderRoomDemoWav(outDir.resolve("01_studio.wav"), boxRoom(6, 4, 6, Material.WOOL, true),
                new Vec3(3, 1.7, 3), new Vec3(3, 1.7, 1), 3.0);
        renderRoomDemoWav(outDir.resolve("02_concert_hall.wav"), boxRoom(24, 16, 40, Material.WOOD, false),
                new Vec3(12, 2.5, 25), new Vec3(12, 3.0, 6), 5.0);
        renderRoomDemoWav(outDir.resolve("03_stone_cathedral.wav"), boxRoom(40, 32, 70, Material.STONE, false),
                new Vec3(20, 2.5, 45), new Vec3(20, 4.0, 12), 7.5);
        renderRoomDemoWav(outDir.resolve("04_doorway_diffraction.wav"), dividedRooms(true),
                new Vec3(5, 1.7, 0), new Vec3(-5, 1.7, 0), 4.0);
        renderRoomDemoWav(outDir.resolve("05_room_10x10.wav"), boxRoom(10, 5, 10, Material.WOOD, false),
                new Vec3(5, 1.7, 8), new Vec3(5, 1.7, 2), 3.0);
        renderRoomDemoWav(outDir.resolve("06_open_plains.wav"), openPlains(),
                new Vec3(0, 1.7, 6), new Vec3(0, 1.7, 0), 2.5);
    }

    // ---- Measurement helpers ----

    private static float measureFdnRt60(RoomProfile profile, float totalSeconds) {
        FdnReverb16 reverb = new FdnReverb16();
        reverb.setProfile(profile, 1.0f);
        int block = MasterAudioOutput.BLOCK_FRAMES;
        float[] zero = new float[block];
        float[] outL = new float[block], outR = new float[block];

        // Settle crossfade & smoothing before impulse
        for (int b = 0; b < 40; b++) {
            Arrays.fill(outL, 0f);
            Arrays.fill(outR, 0f);
            reverb.processBlock(zero, zero, outL, outR, block);
        }

        // Feed short 2 ms broadband noise burst (rich excitation across all modes)
        int totalBlocks = (int) Math.ceil(totalSeconds * AcousticDsp.SAMPLE_RATE / block);
        double[] blockEnergy = new double[totalBlocks];
        float[] inL = new float[block], inR = new float[block];
        java.util.Random rng = new java.util.Random(42);
        for (int b = 0; b < totalBlocks; b++) {
            Arrays.fill(inL, 0f);
            Arrays.fill(inR, 0f);
            if (b == 0) {
                for (int i = 0; i < 96; i++) {
                    float s = (rng.nextFloat() * 2f - 1f) * 0.6f;
                    inL[i] = s;
                    inR[i] = s;
                }
            }
            Arrays.fill(outL, 0f);
            Arrays.fill(outR, 0f);
            reverb.processBlock(inL, inR, outL, outR, block);
            double e = 0.0;
            for (int i = 0; i < block; i++) {
                assertTrue(Float.isFinite(outL[i]) && Float.isFinite(outR[i]));
                e += outL[i] * outL[i] + outR[i] * outR[i];
            }
            blockEnergy[b] = e;
        }

        // Schroeder backward energy integration (standard ISO 3382 T30 -> RT60 measurement)
        double[] schroeder = new double[totalBlocks];
        double cum = 0.0;
        for (int b = totalBlocks - 1; b >= 0; b--) {
            cum += blockEnergy[b];
            schroeder[b] = cum;
        }
        double peak = schroeder[0];
        assertTrue(peak > 1e-4, "FDN produced no reverb energy");

        int idxM5 = -1, idxM35 = -1;
        for (int b = 0; b < totalBlocks; b++) {
            double db = 10.0 * Math.log10(Math.max(1e-20, schroeder[b] / peak));
            if (idxM5 < 0 && db <= -5.0) idxM5 = b;
            if (idxM35 < 0 && db <= -35.0) idxM35 = b;
        }
        assertTrue(idxM5 >= 0 && idxM35 > idxM5, "Reverb did not decay 35 dB within " + totalSeconds + "s");
        double t30 = (idxM35 - idxM5) * (block / (double) AcousticDsp.SAMPLE_RATE);
        return (float) (t30 * 2.0); // T30 * 2 = RT60
    }

    private static double measureToneBurstTailEnergy(RoomProfile profile, double freqHz) {
        FdnReverb16 reverb = new FdnReverb16();
        reverb.setProfile(profile, 1.0f);
        int block = MasterAudioOutput.BLOCK_FRAMES;
        float[] inL = new float[block], inR = new float[block];
        float[] outL = new float[block], outR = new float[block];
        for (int b = 0; b < 40; b++) {
            Arrays.fill(outL, 0f);
            Arrays.fill(outR, 0f);
            reverb.processBlock(inL, inR, outL, outR, block);
        }
        double ph = 0.0;
        double step = 2.0 * Math.PI * freqHz / AcousticDsp.SAMPLE_RATE;
        double tailEnergy = 0.0;
        for (int b = 0; b < 150; b++) { // 1.5 s
            Arrays.fill(inL, 0f);
            Arrays.fill(inR, 0f);
            if (b < 5) { // 50 ms tone burst
                for (int i = 0; i < block; i++) {
                    float s = (float) Math.sin(ph) * 0.5f;
                    ph += step;
                    inL[i] = s;
                    inR[i] = s;
                }
            }
            Arrays.fill(outL, 0f);
            Arrays.fill(outR, 0f);
            reverb.processBlock(inL, inR, outL, outR, block);
            if (b >= 60) { // energy after 0.6 s
                for (int i = 0; i < block; i++) {
                    tailEnergy += outL[i] * outL[i] + outR[i] * outR[i];
                }
            }
        }
        return tailEnergy;
    }

    private static int measureImpulseArrivalSample(double distanceBlocks, boolean hasVideo, float videoMaxDelayMs) {
        SpatialAudioMixer mixer = new SpatialAudioMixer();
        mixer.configure(16, 4, true, videoMaxDelayMs, 0f);
        mixer.setListenerPose(Vec3.ZERO, new Vec3(0, 0, -1), new Vec3(1, 0, 0));
        mixer.setAcousticSnapshot(new Snapshot(Vec3.ZERO, RoomProfile.OUTDOOR, new AcousticProbe.EarlyTap[0], 0));

        // Put a sharp 16-sample pulse starting at sample 960 (after voice fade-in settles!)
        int pulseStart = 2400;
        float[] clip = new float[14_400];
        for (int i = 0; i < 16; i++) {
            clip[pulseStart + i] = 0.9f;
        }
        AudioSourceNode src = AudioSourceNode.clip(clip, 1, false);
        src.setHasVideo(hasVideo);
        mixer.addSpeaker(src, new Vec3(0.0, 0.0, -distanceBlocks), new Vec3(0, 0, 1),
                Directivity.OMNI, Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 128f, false, true, true);
        mixer.updateSchedule(null, true);

        float[] l = new float[480], r = new float[480];
        int peakIdx = -1;
        float peakVal = 0f;
        for (int b = 0; b < 30; b++) {
            mixer.renderBlock(l, r, 480);
            for (int i = 0; i < 480; i++) {
                float mag = Math.max(Math.abs(l[i]), Math.abs(r[i]));
                if (mag > peakVal) {
                    peakVal = mag;
                    peakIdx = b * 480 + i;
                }
            }
        }
        assertTrue(peakVal > 0.01f, "Impulse was not detected");
        return peakIdx - pulseStart;
    }

    private static void renderRoomDemoWav(Path wavPath, VoxelWorld world, Vec3 ear, Vec3 speakerPos, double seconds)
            throws IOException {
        SpatialAudioMixer mixer = new SpatialAudioMixer();
        mixer.configure(16, 4, true, 40f, 1.0f);
        mixer.setListenerPose(ear, speakerPos.subtract(ear).normalize(), new Vec3(1, 0, 0));
        Snapshot snap = AcousticProbe.probe(world, ear);
        mixer.setAcousticSnapshot(snap);

        // Synthesize a clean piano-like plucked C-major chord (C4-E4-G4-C5) decaying over 0.4 s
        int totalFrames = (int) (seconds * AcousticDsp.SAMPLE_RATE);
        float[] chord = new float[totalFrames];
        double[] freqs = {261.63, 329.63, 392.00, 523.25};
        int hitStart = 4800; // 100 ms in after voice fade-in
        for (int i = hitStart; i < Math.min(totalFrames, hitStart + 28_800); i++) {
            double t = (i - hitStart) / (double) AcousticDsp.SAMPLE_RATE;
            double env = Math.min(1.0, t / 0.004) * Math.exp(-t * 6.5);
            double s = 0.0;
            for (double f : freqs) {
                s += Math.sin(2.0 * Math.PI * f * t) * 0.22 + Math.sin(4.0 * Math.PI * f * t) * 0.08 * Math.exp(-t * 8.0);
            }
            chord[i] = (float) (s * env);
        }
        AudioSourceNode src = AudioSourceNode.clip(chord, 1, false);
        mixer.addSpeaker(src, speakerPos, ear.subtract(speakerPos).normalize(),
                Directivity.PA_SPEAKER, Speakers.Channel.MIX, SoundSource.RECORDS, 1.0f, 96f, true, true, true);
        mixer.updateSchedule(world, true);

        int block = MasterAudioOutput.BLOCK_FRAMES;
        int blocks = totalFrames / block;
        float[] outL = new float[block], outR = new float[block];
        byte[] pcm = new byte[blocks * block * 4];
        for (int b = 0; b < blocks; b++) {
            mixer.renderBlock(outL, outR, block);
            for (int i = 0; i < block; i++) {
                int idx = (b * block + i) * 4;
                short sl = (short) Math.round(Math.clamp(outL[i], -1f, 1f) * 32767f);
                short sr = (short) Math.round(Math.clamp(outR[i], -1f, 1f) * 32767f);
                pcm[idx] = (byte) sl;
                pcm[idx + 1] = (byte) (sl >> 8);
                pcm[idx + 2] = (byte) sr;
                pcm[idx + 3] = (byte) (sr >> 8);
            }
        }
        writeWav16Stereo(wavPath, AcousticDsp.SAMPLE_RATE, pcm);
    }

    private static void writeWav16Stereo(Path path, int sampleRate, byte[] pcm) throws IOException {
        ByteBuffer hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        hdr.put(new byte[]{'R', 'I', 'F', 'F'});
        hdr.putInt(36 + pcm.length);
        hdr.put(new byte[]{'W', 'A', 'V', 'E'});
        hdr.put(new byte[]{'f', 'm', 't', ' '});
        hdr.putInt(16);
        hdr.putShort((short) 1); // PCM
        hdr.putShort((short) 2); // Stereo
        hdr.putInt(sampleRate);
        hdr.putInt(sampleRate * 4);
        hdr.putShort((short) 4);
        hdr.putShort((short) 16);
        hdr.put(new byte[]{'d', 'a', 't', 'a'});
        hdr.putInt(pcm.length);
        byte[] full = new byte[44 + pcm.length];
        System.arraycopy(hdr.array(), 0, full, 0, 44);
        System.arraycopy(pcm, 0, full, 44, pcm.length);
        Files.write(path, full);
    }
}
