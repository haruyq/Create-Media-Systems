package org.haruyq.createmediasystems.pedalboard;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.pedalboard.PedalSpec.Category;
import org.haruyq.createmediasystems.pedalboard.PedalSpec.ControlKind;
import org.haruyq.createmediasystems.pedalboard.PedalSpec.EnclosureStyle;
import org.haruyq.createmediasystems.pedalboard.PedalSpec.JackKind;
import org.haruyq.createmediasystems.pedalboard.dsp.AutoWahDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.ChorusDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.CompressorDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.DistortionDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.DynamicWahDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.FlangerDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.MetalZoneDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.OverdriveDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.PassThroughDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.SuperOverdriveDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.TremoloDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.TubeScreamerDsp;
import org.jetbrains.annotations.Nullable;

/**
 * Central extensible registry of all pedals and board-mountable hardware units.
 * Adding a new effector only requires registering a {@link PedalSpec} here (plus a DSP class and block entry).
 */
public final class PedalRegistry {
    private static final Map<ResourceLocation, PedalSpec> SPECS = new LinkedHashMap<>();

    public static final ResourceLocation METAL_ZONE_ID = CreateMediaSystems.id("boss_mt_2");
    public static final ResourceLocation WAH_ID = CreateMediaSystems.id("auto_wah_pedal");
    public static final ResourceLocation DYNAMIC_WAH_ID = CreateMediaSystems.id("dynamic_wah_pedal");
    public static final ResourceLocation DISTORTION_ID = CreateMediaSystems.id("distortion_pedal");
    public static final ResourceLocation OVERDRIVE_ID = CreateMediaSystems.id("overdrive_pedal");
    public static final ResourceLocation TUBE_SCREAMER_ID = CreateMediaSystems.id("tube_screamer_pedal");
    public static final ResourceLocation SUPER_OVERDRIVE_ID = CreateMediaSystems.id("super_overdrive_pedal");
    public static final ResourceLocation FLANGER_ID = CreateMediaSystems.id("flanger_pedal");
    public static final ResourceLocation TREMOLO_ID = CreateMediaSystems.id("auto_tremolo_pedal");
    public static final ResourceLocation CHORUS_ID = CreateMediaSystems.id("auto_chorus_pedal");
    public static final ResourceLocation COMPRESSOR_ID = CreateMediaSystems.id("auto_compressor_pedal");
    public static final ResourceLocation TUNER_ID = CreateMediaSystems.id("pedal_tuner");
    public static final ResourceLocation JUNCTION_BOX_ID = CreateMediaSystems.id("junction_box");
    public static final ResourceLocation POWER_SUPPLY_SMALL_ID = CreateMediaSystems.id("power_supply_small");
    public static final ResourceLocation POWER_SUPPLY_ID = CreateMediaSystems.id("power_supply");
    public static final ResourceLocation POWER_SUPPLY_LARGE_ID = CreateMediaSystems.id("power_supply_large");
    public static final ResourceLocation RISER_ID = CreateMediaSystems.id("pedal_riser");

    static {
        registerBuiltIns();
    }

    private PedalRegistry() {
    }

    public static PedalSpec register(PedalSpec spec) {
        SPECS.put(spec.id, spec);
        return spec;
    }

    @Nullable
    public static PedalSpec get(ResourceLocation id) {
        return SPECS.get(id);
    }

    public static Collection<PedalSpec> all() {
        return Collections.unmodifiableCollection(SPECS.values());
    }

    private static String percent(int v) {
        return v + "%";
    }

    private static String eqDb(int v) {
        return String.format(Locale.ROOT, "%+.1f dB", MetalZoneDsp.eqDb(v));
    }

    private static String midHz(int v) {
        return Math.round(MetalZoneDsp.midHertz(v)) + " Hz";
    }

    private static String hz(double value) {
        return String.format(Locale.ROOT, "%.2f Hz", value);
    }

    private static void registerBuiltIns() {
        // 1. BOSS MT-2 Metal Zone (uses existing pixel-exact OBJ geometry + dual concentric pots)
        register(PedalSpec.builder(METAL_ZONE_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .jack("in", JackKind.AUDIO_IN, 12.10f, 2.39f, 5.81f, 1, 0, 0, 2.1f)
                .jack("out", JackKind.AUDIO_OUT, 3.90f, 2.39f, 5.81f, -1, 0, 0, 2.1f)
                .jack("dc", JackKind.DC_IN, 8.00f, 2.84f, 0.53f, 0, 0, -1, 1.4f)
                .knob("level", ControlKind.KNOB_FULL, 4.91f, 5.19f, 6.86f, 2.91f, 0.78f, 55, 0, 100, 0, PedalRegistry::percent)
                .knob("low", ControlKind.KNOB_OUTER, 6.97f, 5.19f, 6.00f, 2.91f, 0.82f, 50, 0, 100, 1, PedalRegistry::eqDb)
                .knob("high", ControlKind.KNOB_INNER, 6.97f, 6.00f, 6.76f, 2.91f, 0.51f, 50, 0, 100, 1, PedalRegistry::eqDb)
                .knob("mid_freq", ControlKind.KNOB_OUTER, 9.03f, 5.19f, 6.00f, 2.91f, 0.82f, 50, 0, 100, 3, PedalRegistry::midHz)
                .knob("middle", ControlKind.KNOB_INNER, 9.03f, 6.00f, 6.76f, 2.91f, 0.51f, 50, 0, 100, 3, PedalRegistry::eqDb)
                .knob("dist", ControlKind.KNOB_FULL, 11.09f, 5.19f, 6.86f, 2.91f, 0.78f, 55, 0, 100, 5, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.05f, 0.25f, 0xFF2820)
                .visuals(EnclosureStyle.METAL_ZONE_OBJ, 0x191A1D, 0x141518, 0xD9651E, 0x18181A)
                .dsp(MetalZoneDsp::new)
                .build());

        // 2. Auto Wah / Dynamic Wah AW-3 (4-knob BOSS-compact crimson OBJ)
        register(PedalSpec.builder(WAH_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("sens", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .knob("res", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 55, PedalRegistry::percent)
                .knob("decay", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 50, PedalRegistry::percent)
                .knob("range", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 60, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x942030, 0x222329, 0xF5E8EA, 0x1F2124)
                .dsp(AutoWahDsp::new)
                .build());

        // 3. Tremolo TR-2 (3-knob BOSS-compact emerald green triangle OBJ)
        register(PedalSpec.builder(TREMOLO_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("rate", 5.30f, 5.19f, 6.82f, 2.85f, 0.75f, 60, v -> hz(TremoloDsp.rateHz(v)))
                .knob("wave", 8.00f, 5.19f, 6.82f, 3.85f, 0.75f, 25, v -> v < 30 ? "SINE" : v < 70 ? "TRI/TRAP" : "SQUARE")
                .knob("depth", 10.70f, 5.19f, 6.82f, 2.85f, 0.75f, 70, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x1E6F49, 0x1A201E, 0xE2F6EA, 0x1F2124)
                .dsp(TremoloDsp::new)
                .build());

        // 4. Super Chorus CH-1 (4-knob BOSS-compact sky blue OBJ)
        register(PedalSpec.builder(CHORUS_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("level", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 60, PedalRegistry::percent)
                .knob("eq", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 50, v -> String.format(Locale.ROOT, "%+.1f dB", (v - 50) * .20))
                .knob("rate", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 52, v -> hz(ChorusDsp.rateHz(v)))
                .knob("depth", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0x55C8FF)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x2C7BC2, 0x1A212B, 0xE8F4FF, 0x1F2124)
                .dsp(ChorusDsp::new)
                .build());

        // 5. Compression Sustainer CS-3 (4-knob BOSS-compact cobalt navy OBJ)
        register(PedalSpec.builder(COMPRESSOR_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("level", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 55, PedalRegistry::percent)
                .knob("tone", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 50, v -> String.format(Locale.ROOT, "%+.1f dB", (v - 50) * .18))
                .knob("attack", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 45, PedalRegistry::percent)
                .knob("sustain", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x214696, 0x171D2A, 0xE2EAFF, 0x1F2124)
                .dsp(CompressorDsp::new)
                .build());

        // 5b. Dynamic Wah DW-3 (BOSS AW-3 style metallic magenta-plum 4-mode UP/DOWN/SHARP/HUMANIZER)
        register(PedalSpec.builder(DYNAMIC_WAH_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("decay", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 50, PedalRegistry::percent)
                .knob("manual", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 45, PedalRegistry::percent)
                .knob("sens", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .knob("mode", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 15, DynamicWahDsp::modeName)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x8E1E56, 0x1F1A22, 0xF7E6F0, 0x1F2124)
                .dsp(DynamicWahDsp::new)
                .build());

        // 5c. Distortion DS-1 (iconic tangerine orange 3-knob triangle hard-clipping)
        register(PedalSpec.builder(DISTORTION_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("tone", 5.30f, 5.19f, 6.82f, 2.85f, 0.75f, 45, PedalRegistry::percent)
                .knob("level", 8.00f, 5.19f, 6.82f, 3.85f, 0.75f, 65, PedalRegistry::percent)
                .knob("dist", 10.70f, 5.19f, 6.82f, 2.85f, 0.75f, 70, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xEA6A12, 0x191A1E, 0xF5F2EC, 0x1F2124)
                .dsp(DistortionDsp::new)
                .build());

        // 5d. OverDrive OD-3 (warm golden amber 3-knob dual-stage full-range overdrive)
        register(PedalSpec.builder(OVERDRIVE_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("level", 5.30f, 5.19f, 6.82f, 2.85f, 0.75f, 60, PedalRegistry::percent)
                .knob("tone", 8.00f, 5.19f, 6.82f, 3.85f, 0.75f, 55, PedalRegistry::percent)
                .knob("drive", 10.70f, 5.19f, 6.82f, 2.85f, 0.75f, 60, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xE09C14, 0x1B1A18, 0xF6F0E0, 0x1F2124)
                .dsp(OverdriveDsp::new)
                .build());

        // 5e. Tube Screamer TS-9 (bespoke Ibanez kelly-green enclosure, smaller center TONE knob, 720 Hz mid-hump)
        register(PedalSpec.builder(TUBE_SCREAMER_ID, Category.EFFECT)
                .bounds(4.08f, 11.92f, 0.62f, 15.18f, 4.65f)
                .jack("in", JackKind.AUDIO_IN, 12.12f, 2.35f, 5.95f, 1, 0, 0, 2.1f)
                .jack("out", JackKind.AUDIO_OUT, 3.88f, 2.35f, 5.95f, -1, 0, 0, 2.1f)
                .jack("dc", JackKind.DC_IN, 8.00f, 2.70f, 0.58f, 0, 0, -1, 1.4f)
                .knob("drive", 5.45f, 4.65f, 6.26f, 2.75f, 0.75f, 55, PedalRegistry::percent)
                .knob("tone", 8.00f, 4.65f, 6.08f, 4.15f, 0.58f, 55, PedalRegistry::percent)
                .knob("level", 10.55f, 4.65f, 6.26f, 2.75f, 0.75f, 65, PedalRegistry::percent)
                .footSwitch(4.74f, 11.26f, 7.78f, 13.62f, 5.12f, 4.80f, 7.78f, 1.8f)
                .led(8.0f, 4.65f, 6.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x26A647, 0x16381F, 0xEEF8F0, 0x1C201E)
                .dsp(TubeScreamerDsp::new)
                .build());

        // 5f. SUPER OverDrive SD-1 (canary lemon yellow 3-knob asymmetric diode overdrive)
        register(PedalSpec.builder(SUPER_OVERDRIVE_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("level", 5.30f, 5.19f, 6.82f, 2.85f, 0.75f, 65, PedalRegistry::percent)
                .knob("tone", 8.00f, 5.19f, 6.82f, 3.85f, 0.75f, 55, PedalRegistry::percent)
                .knob("drive", 10.70f, 5.19f, 6.82f, 2.85f, 0.75f, 60, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xF2CF1A, 0x1A1A18, 0xFAF6E0, 0x1F2124)
                .dsp(SuperOverdriveDsp::new)
                .build());

        // 5g. Flanger BF-3 (metallic deep violet-purple 4-knob analog BBD stereo jet flanger)
        register(PedalSpec.builder(FLANGER_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("manual", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 45, PedalRegistry::percent)
                .knob("depth", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .knob("rate", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 38, v -> hz(FlangerDsp.rateHz(v)))
                .knob("res", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x6F278E, 0x1D1924, 0xEFE6FA, 0x1F2124)
                .dsp(FlangerDsp::new)
                .build());

        // 6. Chromatic Pedal Tuner TU-3 (BOSS-compact ivory white OBJ + live 7-segment LED meter)
        register(PedalSpec.builder(TUNER_ID, Category.UTILITY)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0x44FF77)
                .visuals(EnclosureStyle.TUNER, 0xE6E4DC, 0x0C0E13, 0x22252D, 0x1F2124)
                .dsp(() -> new PassThroughDsp(true))
                .build());

        // 7. Passive 2-Channel Junction Box (clean board edge I/O, no DC needed)
        register(PedalSpec.builder(JUNCTION_BOX_ID, Category.UTILITY)
                .bounds(4.80f, 11.20f, 3.20f, 12.80f, 3.10f)
                .requiresPower(false)
                // Channel A (Guitar IN from right side -> Board feed out left side)
                .jack("in_a", JackKind.AUDIO_IN, 11.35f, 1.55f, 6.0f, 1, 0, 0, 2.1f)
                .jack("out_a", JackKind.AUDIO_OUT, 4.65f, 1.55f, 6.0f, -1, 0, 0, 2.1f)
                // Channel B (Board return IN from left side -> Amp/Mixer OUT right side)
                .jack("in_b", JackKind.AUDIO_IN, 4.65f, 1.55f, 10.0f, -1, 0, 0, 2.1f)
                .jack("out_b", JackKind.AUDIO_OUT, 11.35f, 1.55f, 10.0f, 1, 0, 0, 2.1f)
                .internalRoute("in_a", "out_a")
                .internalRoute("in_b", "out_b")
                .visuals(EnclosureStyle.JUNCTION_BOX, 0x2A2D33, 0x202228, 0xC8C8C4, 0x1A1A1D)
                .dsp(() -> new PassThroughDsp(false))
                .build());

        // 8a. Small Isolated 5-Out Power Supply — Stryvolt OJ-5 (compact brushed cobalt-blue aluminum, OBJ)
        var psuSmall = PedalSpec.builder(POWER_SUPPLY_SMALL_ID, Category.POWER_SUPPLY)
                .bounds(3.20f, 12.80f, 4.80f, 11.20f, 2.20f)
                .underMountable(true)
                .requiresPower(false)
                .led(11.40f, 2.20f, 5.45f, 0.16f, 0x4CFF88)
                .visuals(EnclosureStyle.POWER_SUPPLY, 0x1D5FA8, 0x16191F, 0xE8F2FF, 0x262A32)
                .dsp(() -> new PassThroughDsp(false));
        for (int i = 0; i < 5; i++) {
            float x = 4.60f + i * 1.70f;
            psuSmall.jack("dc_" + (i + 1), JackKind.DC_OUT, x, 1.05f, 11.30f, 0, 0, 1, 1.4f);
        }
        register(psuSmall.build());

        // 8b. Medium Isolated 8-Out Power Supply — Vitalsound VA-08 Mk-II (brushed crimson-red aluminum, OBJ)
        var psu = PedalSpec.builder(POWER_SUPPLY_ID, Category.POWER_SUPPLY)
                .bounds(1.80f, 14.20f, 4.20f, 11.80f, 2.85f)
                .underMountable(true)
                .requiresPower(false)
                .led(13.05f, 2.85f, 5.05f, 0.19f, 0xFFD24D)
                .visuals(EnclosureStyle.POWER_SUPPLY, 0xA81D26, 0x15171C, 0xF5F5F5, 0x1D1F25)
                .dsp(() -> new PassThroughDsp(false));
        for (int i = 0; i < 8; i++) {
            float x = 2.80f + i * 1.48f;
            psu.jack("dc_" + (i + 1), JackKind.DC_OUT, x, 1.35f, 11.90f, 0, 0, 1, 1.4f);
        }
        register(psu.build());

        // 8c. Large Isolated 12-Out Power Supply — Voodoobox PP-12 Pro (matte-black & gold touring brick, OBJ)
        var psuLarge = PedalSpec.builder(POWER_SUPPLY_LARGE_ID, Category.POWER_SUPPLY)
                .bounds(0.40f, 15.60f, 3.50f, 12.50f, 3.05f)
                .underMountable(true)
                .requiresPower(false)
                .led(14.30f, 1.50f, 3.35f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.POWER_SUPPLY, 0x202227, 0x16181C, 0xE8B84A, 0x2A2D34)
                .dsp(() -> new PassThroughDsp(false));
        for (int i = 0; i < 8; i++) {
            float x = 1.75f + i * 1.785f;
            psuLarge.jack("dc_" + (i + 1), JackKind.DC_OUT, x, 1.45f, 12.60f, 0, 0, 1, 1.4f);
        }
        for (int i = 0; i < 4; i++) {
            float x = 2.10f + i * 2.00f;
            psuLarge.jack("dc_" + (9 + i), JackKind.DC_OUT, x, 1.45f, 3.40f, 0, 0, -1, 1.4f);
        }
        register(psuLarge.build());

        // 9. Pedal Riser (elevates back-row pedals on a board)
        register(PedalSpec.builder(RISER_ID, Category.RISER)
                .bounds(3.60f, 12.40f, 0.30f, 15.50f, 2.30f)
                .requiresPower(false)
                .riser(true)
                .visuals(EnclosureStyle.RISER, 0x202227, 0x272A30, 0x5A5E66, 0x202227)
                .dsp(() -> new PassThroughDsp(false))
                .build());
    }
}
