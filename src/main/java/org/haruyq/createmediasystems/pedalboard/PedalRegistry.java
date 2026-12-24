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
import org.haruyq.createmediasystems.pedalboard.dsp.BigMuffDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.BluesDriverDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.ChorusDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.CompressorDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.DigitalDelayDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.DistortionDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.DynamicWahDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.FlangerDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.GraphicEqDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.MetalZoneDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.NoiseSuppressorDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.OverdriveDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.PassThroughDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.Phase90Dsp;
import org.haruyq.createmediasystems.pedalboard.dsp.RatDsp;
import org.haruyq.createmediasystems.pedalboard.dsp.ReverbDsp;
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
    public static final ResourceLocation DIGITAL_DELAY_ID = CreateMediaSystems.id("digital_delay_pedal");
    public static final ResourceLocation REVERB_ID = CreateMediaSystems.id("reverb_pedal");
    public static final ResourceLocation GRAPHIC_EQ_ID = CreateMediaSystems.id("graphic_eq_pedal");
    public static final ResourceLocation BLUES_DRIVER_ID = CreateMediaSystems.id("blues_driver_pedal");
    public static final ResourceLocation NOISE_SUPPRESSOR_ID = CreateMediaSystems.id("noise_suppressor_pedal");
    public static final ResourceLocation PHASE_90_ID = CreateMediaSystems.id("phase_90_pedal");
    public static final ResourceLocation BIG_MUFF_ID = CreateMediaSystems.id("big_muff_pedal");
    public static final ResourceLocation RAT_2_ID = CreateMediaSystems.id("rat_2_pedal");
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
        return SPECS.get(CreateMediaSystems.normalizeId(id));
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

        // 2. BOSS AW-2 Auto Wah (warm cream, black deck, yellow-top 4-knob OBJ)
        register(PedalSpec.builder(WAH_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("sens", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .knob("res", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 55, PedalRegistry::percent)
                .knob("decay", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 50, PedalRegistry::percent)
                .knob("range", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 60, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xEFE4C8, 0x151619, 0x18191B, 0xF5DC32)
                .dsp(AutoWahDsp::new)
                .build());

        // 3. BOSS TR-2 Tremolo (teal green body & deck, gold-top 3-knob triangle OBJ)
        register(PedalSpec.builder(TREMOLO_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("rate", 5.38f, 5.19f, 6.90f, 2.42f, 0.94f, 60, v -> hz(TremoloDsp.rateHz(v)))
                .knob("wave", 8.00f, 5.19f, 6.68f, 3.92f, 0.70f, 25, v -> v < 30 ? "SINE" : v < 70 ? "TRI/TRAP" : "SQUARE")
                .knob("depth", 10.62f, 5.19f, 6.90f, 2.42f, 0.94f, 70, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x267F72, 0x267F72, 0xF4F8F7, 0xDFBF84)
                .dsp(TremoloDsp::new)
                .build());

        // 4. BOSS CH-1 SUPER Chorus (powder sky blue, black deck, pale-blue-top 4-knob OBJ)
        register(PedalSpec.builder(CHORUS_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("level", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 60, PedalRegistry::percent)
                .knob("eq", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 50, v -> String.format(Locale.ROOT, "%+.1f dB", (v - 50) * .20))
                .knob("rate", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 52, v -> hz(ChorusDsp.rateHz(v)))
                .knob("depth", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x76A2D4, 0x14161A, 0x1A2534, 0xCFD8E2)
                .dsp(ChorusDsp::new)
                .build());

        // 5. BOSS CS-3 Compression Sustainer (royal blue, black deck, white-top 4-knob OBJ)
        register(PedalSpec.builder(COMPRESSOR_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("level", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 55, PedalRegistry::percent)
                .knob("tone", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 50, v -> String.format(Locale.ROOT, "%+.1f dB", (v - 50) * .18))
                .knob("attack", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 45, PedalRegistry::percent)
                .knob("sustain", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x1A71C6, 0x13161B, 0xF4F8FF, 0xF2F4F0)
                .dsp(CompressorDsp::new)
                .build());

        // 5b. BOSS AW-3 Dynamic Wah (metallic champagne gold, black deck, HUMANIZER vowel graphics, 4 black knobs)
        register(PedalSpec.builder(DYNAMIC_WAH_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("decay", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 50, PedalRegistry::percent)
                .knob("manual", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 45, PedalRegistry::percent)
                .knob("sens", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .knob("mode", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 15, DynamicWahDsp::modeName)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xC5B488, 0x1B1C1F, 0x191A1C, 0x1F2124)
                .dsp(DynamicWahDsp::new)
                .build());

        // 5c. BOSS DS-1 Distortion (vibrant orange body & deck, silver-top 3-knob triangle hard-clipping)
        register(PedalSpec.builder(DISTORTION_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("tone", 5.38f, 5.19f, 6.90f, 2.42f, 0.94f, 45, PedalRegistry::percent)
                .knob("level", 8.00f, 5.19f, 6.68f, 3.92f, 0.70f, 65, PedalRegistry::percent)
                .knob("dist", 10.62f, 5.19f, 6.90f, 2.42f, 0.94f, 70, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xEA681A, 0xEA681A, 0x181A1D, 0xD8DCE0)
                .dsp(DistortionDsp::new)
                .build());

        // 5d. BOSS OD-3 OverDrive (golden amber body & deck, gold-top 3-knob triangle dual-stage overdrive)
        register(PedalSpec.builder(OVERDRIVE_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("level", 5.38f, 5.19f, 6.90f, 2.42f, 0.94f, 60, PedalRegistry::percent)
                .knob("tone", 8.00f, 5.19f, 6.68f, 3.92f, 0.70f, 55, PedalRegistry::percent)
                .knob("drive", 10.62f, 5.19f, 6.90f, 2.42f, 0.94f, 60, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xF4C638, 0xF4C638, 0x17181A, 0xE2C182)
                .dsp(OverdriveDsp::new)
                .build());

        // 5e. Ibanez TS9 Tube Screamer (lime-green stepped shell, radial ticks, blue Ibanez nameplate, silver switch plate)
        register(PedalSpec.builder(TUBE_SCREAMER_ID, Category.EFFECT)
                .bounds(4.08f, 11.92f, 0.62f, 15.18f, 4.92f)
                .jack("in", JackKind.AUDIO_IN, 12.12f, 2.35f, 7.15f, 1, 0, 0, 2.1f)
                .jack("out", JackKind.AUDIO_OUT, 3.88f, 2.35f, 7.15f, -1, 0, 0, 2.1f)
                .jack("dc", JackKind.DC_IN, 8.00f, 2.55f, 0.58f, 0, 0, -1, 1.4f)
                .knob("drive", 5.42f, 4.45f, 6.15f, 2.52f, 0.94f, 55, PedalRegistry::percent)
                .knob("tone", 8.00f, 4.45f, 5.95f, 3.95f, 0.70f, 55, PedalRegistry::percent)
                .knob("level", 10.58f, 4.45f, 6.15f, 2.52f, 0.94f, 65, PedalRegistry::percent)
                .footSwitch(4.92f, 11.08f, 10.30f, 14.08f, 5.32f, 5.06f, 10.30f, 1.8f)
                .led(8.0f, 4.45f, 1.42f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x42BE4A, 0x42BE4A, 0x1D94DE, 0xC6C8C2)
                .dsp(TubeScreamerDsp::new)
                .build());

        // 5f. BOSS SD-1 SUPER OverDrive (canary lemon yellow body & deck, silver-top 3-knob triangle asymmetric overdrive)
        register(PedalSpec.builder(SUPER_OVERDRIVE_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("level", 5.38f, 5.19f, 6.90f, 2.42f, 0.94f, 65, PedalRegistry::percent)
                .knob("tone", 8.00f, 5.19f, 6.68f, 3.92f, 0.70f, 55, PedalRegistry::percent)
                .knob("drive", 10.62f, 5.19f, 6.90f, 2.42f, 0.94f, 60, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xECD952, 0xECD952, 0x17181A, 0xD6DADF)
                .dsp(SuperOverdriveDsp::new)
                .build());

        // 5g. BOSS BF-2 Flanger (orchid-magenta purple, silver-bordered black deck, ivory-top 4-knob analog BBD flanger)
        register(PedalSpec.builder(FLANGER_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("manual", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 45, PedalRegistry::percent)
                .knob("depth", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .knob("rate", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 38, v -> hz(FlangerDsp.rateHz(v)))
                .knob("res", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 65, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xBA58B2, 0x141518, 0x17151A, 0xF2EAD4)
                .dsp(FlangerDsp::new)
                .build());

        // 5h. BOSS DD-8 Digital Delay (off-white, royal-blue silkscreen, cyan-top 4-knob multi-mode delay)
        register(PedalSpec.builder(DIGITAL_DELAY_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("level", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 50, PedalRegistry::percent)
                .knob("feedback", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 42, PedalRegistry::percent)
                .knob("time", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 58, v -> Math.round(DigitalDelayDsp.timeMs(v)) + " ms")
                .knob("mode", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 5, DigitalDelayDsp::modeName)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xE6E2D4, 0x15161A, 0x133A90, 0x1EB5EC)
                .dsp(DigitalDelayDsp::new)
                .build());

        // 5i. BOSS RV-6 Reverb (sparkle charcoal gunmetal, brushed titanium deck, 4 black knobs, 6 studio reverb modes)
        register(PedalSpec.builder(REVERB_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("level", 5.05f, 5.19f, 6.82f, 2.95f, 0.75f, 45, PedalRegistry::percent)
                .knob("tone", 7.02f, 5.19f, 6.82f, 2.95f, 0.75f, 55, PedalRegistry::percent)
                .knob("time", 8.98f, 5.19f, 6.82f, 2.95f, 0.75f, 55, PedalRegistry::percent)
                .knob("mode", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 25, ReverbDsp::modeName)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x373A3E, 0xAAA7A0, 0xE8EAEF, 0x1E2023)
                .dsp(ReverbDsp::new)
                .build());

        // 5j. BOSS GE-7 Equalizer (silver-taupe BOSS enclosure with 8 interactive 3D vertical faders!)
        var ge7 = PedalSpec.builder(GRAPHIC_EQ_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks();
        String[] ge7Names = {"band_100", "band_200", "band_400", "band_800", "band_1600", "band_3200", "band_6400", "level"};
        float[] ge7X = {4.92f, 5.72f, 6.52f, 7.32f, 8.12f, 8.92f, 9.72f, 10.95f};
        for (int i = 0; i < ge7Names.length; i++) {
            ge7.slider(ge7Names[i], ge7X[i], 5.19f, 5.92f, 3.30f, 50,
                    v -> String.format(Locale.ROOT, "%+.1f dB", GraphicEqDsp.sliderDb(v)));
        }
        register(ge7.bossFootSwitch()
                .led(10.35f, 5.20f, 1.25f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xBCB5AD, 0x151619, 0x16171A, 0xEAEAE2)
                .dsp(GraphicEqDsp::new)
                .build());

        // 5k. BOSS BD-2 Blues Driver (deep cobalt blue, golden-amber text, gold-top 3-knob triangle JFET overdrive)
        register(PedalSpec.builder(BLUES_DRIVER_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("level", 5.38f, 5.19f, 6.90f, 2.42f, 0.94f, 60, PedalRegistry::percent)
                .knob("tone", 8.00f, 5.19f, 6.68f, 3.92f, 0.70f, 55, PedalRegistry::percent)
                .knob("gain", 10.62f, 5.19f, 6.90f, 2.42f, 0.94f, 50, PedalRegistry::percent)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x165382, 0x165382, 0xF4A900, 0xCDB789)
                .dsp(BluesDriverDsp::new)
                .build());

        // 5l. BOSS NS-2 Noise Suppressor (off-white, charcoal deck, 3 offset white-top knobs + REDUCTION LED)
        register(PedalSpec.builder(NOISE_SUPPRESSOR_ID, Category.EFFECT)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .knob("threshold", 6.95f, 5.19f, 6.82f, 2.95f, 0.75f, 35, PedalRegistry::percent)
                .knob("decay", 8.95f, 5.19f, 6.82f, 2.95f, 0.75f, 30, PedalRegistry::percent)
                .knob("mode", 10.95f, 5.19f, 6.82f, 2.95f, 0.75f, 15, NoiseSuppressorDsp::modeName)
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xE8EAED, 0x222529, 0x2A2E34, 0xF2F4F0)
                .dsp(NoiseSuppressorDsp::new)
                .build());

        // 5m. MXR M101 Phase 90 (bespoke safety-orange 1590B enclosure, single giant SPEED knob, chrome stomp switch)
        register(PedalSpec.builder(PHASE_90_ID, Category.EFFECT)
                .bounds(4.65f, 11.35f, 1.15f, 14.65f, 3.85f)
                .jack("in", JackKind.AUDIO_IN, 11.55f, 1.95f, 7.20f, 1, 0, 0, 2.1f)
                .jack("out", JackKind.AUDIO_OUT, 4.45f, 1.95f, 7.20f, -1, 0, 0, 2.1f)
                .jack("dc", JackKind.DC_IN, 8.00f, 1.95f, 1.05f, 0, 0, -1, 1.4f)
                .knob("speed", 8.00f, 3.85f, 5.65f, 3.65f, 1.58f, 38, v -> hz(Phase90Dsp.rateHz(v)))
                .footSwitch(6.80f, 9.20f, 9.65f, 12.05f, 5.10f, 4.20f, 10.85f, 0f)
                .led(8.0f, 3.85f, 8.55f, 0.25f, 0xFF3E30)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xF0661A, 0xF0661A, 0x141416, 0x151618)
                .dsp(Phase90Dsp::new)
                .build());

        // 5n. Electro-Harmonix Nano Big Muff Pi (bespoke brushed steel & jet-black fuzz enclosure + chrome stomp switch)
        register(PedalSpec.builder(BIG_MUFF_ID, Category.EFFECT)
                .bounds(4.45f, 11.55f, 1.05f, 14.75f, 3.95f)
                .jack("in", JackKind.AUDIO_IN, 11.75f, 2.00f, 7.60f, 1, 0, 0, 2.1f)
                .jack("out", JackKind.AUDIO_OUT, 4.25f, 2.00f, 7.60f, -1, 0, 0, 2.1f)
                .jack("dc", JackKind.DC_IN, 8.00f, 2.00f, 0.95f, 0, 0, -1, 1.4f)
                .knob("vol", 5.85f, 3.95f, 5.60f, 2.75f, 0.94f, 60, PedalRegistry::percent)
                .knob("tone", 8.00f, 3.95f, 5.60f, 4.75f, 0.94f, 52, PedalRegistry::percent)
                .knob("sustain", 10.15f, 3.95f, 5.60f, 2.75f, 0.94f, 70, PedalRegistry::percent)
                .footSwitch(6.80f, 9.20f, 9.65f, 12.05f, 5.20f, 4.30f, 10.85f, 0f)
                .led(9.65f, 3.95f, 10.85f, 0.25f, 0xFF6228)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0xC8CCD0, 0x101114, 0xC61B20, 0x17181B)
                .dsp(BigMuffDsp::new)
                .build());

        // 5o. ProCo RAT 2 (bespoke matte-black steel box, top-mounted jacks, LED inside 'A' of RAT, reversed FILTER)
        register(PedalSpec.builder(RAT_2_ID, Category.EFFECT)
                .bounds(3.40f, 12.60f, 1.50f, 14.30f, 4.35f)
                .jack("in", JackKind.AUDIO_IN, 10.20f, 2.30f, 1.40f, 0, 0, -1, 2.1f)
                .jack("out", JackKind.AUDIO_OUT, 5.80f, 2.30f, 1.40f, 0, 0, -1, 2.1f)
                .jack("dc", JackKind.DC_IN, 8.00f, 2.30f, 1.40f, 0, 0, -1, 1.4f)
                .knob("distortion", 5.30f, 4.35f, 6.02f, 4.85f, 0.88f, 65, PedalRegistry::percent)
                .knob("filter", 8.00f, 4.35f, 6.02f, 4.85f, 0.88f, 45, PedalRegistry::percent)
                .knob("volume", 10.70f, 4.35f, 6.02f, 4.85f, 0.88f, 60, PedalRegistry::percent)
                .footSwitch(6.80f, 9.20f, 10.20f, 12.60f, 5.60f, 4.70f, 11.40f, 0f)
                .led(8.00f, 4.35f, 8.04f, 0.25f, 0xFF5632)
                .visuals(EnclosureStyle.BOSS_COMPACT, 0x16171A, 0x131417, 0xF2F5F4, 0x1B1C20)
                .dsp(RatDsp::new)
                .build());

        // 6. BOSS TU-3 Chromatic Tuner (pure white, red-orange text, 4-bolt curved 21-seg LED meter + 7-seg readout)
        register(PedalSpec.builder(TUNER_ID, Category.UTILITY)
                .bounds(4.10f, 11.90f, 0.57f, 15.25f, 5.19f)
                .standardBossJacks()
                .bossFootSwitch()
                .led(8.0f, 5.20f, 1.48f, 0.25f, 0xFF3A30)
                .visuals(EnclosureStyle.TUNER, 0xECEDE9, 0x101216, 0xEC3A1D, 0x1F2124)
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
