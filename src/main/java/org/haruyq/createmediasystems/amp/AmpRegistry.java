package org.haruyq.createmediasystems.amp;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.amp.AmpSpec.FormFactor;
import org.haruyq.createmediasystems.amp.AmpSpec.KnobStyle;
import org.haruyq.createmediasystems.amp.nam.NamAssetLibrary;
import org.haruyq.createmediasystems.pedalboard.PedalSpec.JackKind;
import org.jetbrains.annotations.Nullable;

/**
 * Registry of all real-world guitar amplifiers (combos & heads) and 4x12 speaker cabinets.
 */
public final class AmpRegistry {
    private static final Map<ResourceLocation, AmpSpec> SPECS = new LinkedHashMap<>();

    public static final ResourceLocation ROLAND_JC_120_ID = CreateMediaSystems.id("roland_jc_120");
    public static final ResourceLocation FENDER_TWIN_REVERB_ID = CreateMediaSystems.id("fender_twin_reverb");
    public static final ResourceLocation MARSHALL_JCM800_ID = CreateMediaSystems.id("marshall_jcm800");
    public static final ResourceLocation MARSHALL_1960A_ID = CreateMediaSystems.id("marshall_1960a");
    public static final ResourceLocation MESA_DUAL_RECTIFIER_ID = CreateMediaSystems.id("mesa_dual_rectifier");
    public static final ResourceLocation MESA_RECTIFIER_4X12_ID = CreateMediaSystems.id("mesa_rectifier_4x12");
    public static final ResourceLocation EVH_5150III_ID = CreateMediaSystems.id("evh_5150iii");
    public static final ResourceLocation EVH_5150III_4X12_ID = CreateMediaSystems.id("evh_5150iii_4x12");

    private static String onOff(int v) { return v == 0 ? "OFF" : "ON"; }
    private static String standbyPlay(int v) { return v == 0 ? "STANDBY" : "PLAY"; }
    private static String jcChorus(int v) { return v == 0 ? "VIB" : (v == 1 ? "OFF" : "CHORUS"); }
    private static String rectoChannel(int v) { return v == 0 ? "CH 1 CLEAN" : (v == 1 ? "CH 2 VINTAGE" : "CH 3 MODERN"); }
    private static String rectoMode(int v) { return v == 0 ? "SILICON DIODES" : "VACUUM TUBES"; }
    private static String rectoPower(int v) { return v == 0 ? "SPONGY" : "BOLD"; }
    private static String evhChannel(int v) { return v == 0 ? "CH 1 GREEN" : (v == 1 ? "CH 2 BLUE" : "CH 3 RED"); }

    static {
        // 1. Roland JC-120 Jazz Chorus (2x12 Stereo Solid-State Combo)
        // Bounds: 15.4w x 12.8h x 7.2d; brushed aluminum control strip along top front (y=10.3..12.2, z=11.6)
        register(AmpSpec.builder(ROLAND_JC_120_ID, FormFactor.COMBO)
                .bounds(0.3f, 15.7f, 0.0f, 12.8f, 4.4f, 11.6f)
                .knobStyle(KnobStyle.ROLAND_SILVER)
                .panelViewport(0.6f, 15.4f, 10.1f, 12.4f, 11.6f)
                .channel("clean", NamAssetLibrary.BUILTIN_PREFIX + "jc_120_clean", 0xE83028)
                .defaultIr(NamAssetLibrary.BUILTIN_PREFIX + "jc120_2x12")
                // Front HIGH/LOW inputs on left of control strip + rear FX loop, line out & ext speaker
                .jack("high", JackKind.AUDIO_IN, 1.35f, 11.15f, 11.62f, 0, 0, 1, 1.4f)
                .jack("low", JackKind.AUDIO_IN, 2.25f, 11.15f, 11.62f, 0, 0, 1, 1.4f)
                .jack("fx_send", JackKind.AUDIO_OUT, 4.5f, 11.1f, 4.38f, 0, 0, -1, 1.4f)
                .jack("fx_return", JackKind.AUDIO_IN, 6.2f, 11.1f, 4.38f, 0, 0, -1, 1.4f)
                .jack("line_out", JackKind.AUDIO_OUT, 9.5f, 11.1f, 4.38f, 0, 0, -1, 1.4f)
                .jack("ext_speaker", JackKind.SPEAKER_OUT, 12.0f, 11.1f, 4.38f, 0, 0, -1, 1.4f)
                // Front controls left -> right across the iconic Roland aluminum strip
                .toggle("bright", 3.15f, 11.15f, 11.62f, 0.34f, 1, AmpRegistry::onOff)
                .knob("volume", 4.25f, 11.15f, 11.62f, 0.44f, 55)
                .knob("treble", 5.35f, 11.15f, 11.62f, 0.44f, 58)
                .knob("middle", 6.45f, 11.15f, 11.62f, 0.44f, 50)
                .knob("bass", 7.55f, 11.15f, 11.62f, 0.44f, 52)
                .knob("distortion", 8.65f, 11.15f, 11.62f, 0.44f, 0)
                .knob("reverb", 9.75f, 11.15f, 11.62f, 0.44f, 28)
                .knob("speed", 10.85f, 11.15f, 11.62f, 0.44f, 36)
                .knob("depth", 11.95f, 11.15f, 11.62f, 0.44f, 55)
                .switch3("chorus_mode", 13.05f, 11.15f, 11.62f, 0.36f, 2, AmpRegistry::jcChorus)
                .rocker("power", 14.45f, 11.15f, 11.62f, 0.40f, 1, AmpRegistry::onOff)
                .powerLamp(13.80f, 11.15f, 11.62f, 0.20f, 0xFF2820)
                .build());

        // 2. Fender '65 Twin Reverb (2x12 Blackface All-Tube Combo)
        // Bounds: 14.4w x 11.4h x 6.8d; iconic blackface aluminum control strip along top front (y=9.1..10.9, z=11.4)
        register(AmpSpec.builder(FENDER_TWIN_REVERB_ID, FormFactor.COMBO)
                .bounds(0.8f, 15.2f, 0.0f, 11.4f, 4.6f, 11.4f)
                .knobStyle(KnobStyle.FENDER_SKIRTED)
                .panelViewport(1.1f, 14.9f, 8.9f, 11.1f, 11.4f)
                .channel("blackface", NamAssetLibrary.BUILTIN_PREFIX + "twin_reverb_clean", 0xFF1A18)
                .defaultIr(NamAssetLibrary.BUILTIN_PREFIX + "twin_2x12_jensen")
                // Front Vibrato (1) & Normal (2) inputs + rear line out & ext speaker
                .jack("vibrato", JackKind.AUDIO_IN, 1.85f, 9.95f, 11.42f, 0, 0, 1, 1.4f)
                .jack("normal", JackKind.AUDIO_IN, 2.75f, 9.95f, 11.42f, 0, 0, 1, 1.4f)
                .jack("line_out", JackKind.AUDIO_OUT, 6.0f, 9.9f, 4.58f, 0, 0, -1, 1.4f)
                .jack("ext_speaker", JackKind.SPEAKER_OUT, 10.0f, 9.9f, 4.58f, 0, 0, -1, 1.4f)
                // Blackface AB763 Vibrato controls + Standby/Power toggles + Red Jewel Pilot Lamp
                .toggle("bright", 3.65f, 9.95f, 11.42f, 0.32f, 1, AmpRegistry::onOff)
                .knob("volume", 4.70f, 9.95f, 11.42f, 0.44f, 48)
                .knob("treble", 5.80f, 9.95f, 11.42f, 0.44f, 62)
                .knob("middle", 6.90f, 9.95f, 11.42f, 0.44f, 45)
                .knob("bass", 8.00f, 9.95f, 11.42f, 0.44f, 54)
                .knob("reverb", 9.15f, 9.95f, 11.42f, 0.44f, 38)
                .knob("speed", 10.30f, 9.95f, 11.42f, 0.44f, 42)
                .knob("intensity", 11.45f, 9.95f, 11.42f, 0.44f, 0)
                .toggle("standby", 12.50f, 9.95f, 11.42f, 0.34f, 1, AmpRegistry::standbyPlay)
                .toggle("power", 13.30f, 9.95f, 11.42f, 0.34f, 1, AmpRegistry::onOff)
                .powerLamp(14.25f, 9.95f, 11.42f, 0.30f, 0xFF2018)
                .build());

        // 3. Marshall JCM800 2203 (100W Master Volume All-Tube Head)
        // Bounds: 15.2w x 6.6h x 6.4d; brushed gold control strip along bottom front (y=0.9..2.9, z=11.2)
        register(AmpSpec.builder(MARSHALL_JCM800_ID, FormFactor.HEAD)
                .bounds(0.4f, 15.6f, 0.0f, 6.6f, 4.8f, 11.2f)
                .knobStyle(KnobStyle.MARSHALL_GOLD)
                .panelViewport(0.8f, 15.2f, 0.7f, 3.2f, 11.2f)
                .channel("lead", NamAssetLibrary.BUILTIN_PREFIX + "jcm800_2203", 0xFF2418)
                // Authentic JCM800 2203 left-to-right gold panel: Power, Standby, Lamp, Presence..Preamp, High/Low IN!
                .rocker("power", 1.75f, 1.90f, 11.22f, 0.44f, 1, AmpRegistry::onOff)
                .rocker("standby", 2.95f, 1.90f, 11.22f, 0.44f, 1, AmpRegistry::standbyPlay)
                .powerLamp(4.05f, 1.90f, 11.22f, 0.24f, 0xFF2418)
                .knob("presence", 5.25f, 1.90f, 11.22f, 0.50f, 55)
                .knob("bass", 6.65f, 1.90f, 11.22f, 0.50f, 56)
                .knob("middle", 8.05f, 1.90f, 11.22f, 0.50f, 62)
                .knob("treble", 9.45f, 1.90f, 11.22f, 0.50f, 58)
                .knob("master", 10.85f, 1.90f, 11.22f, 0.50f, 55)
                .knob("preamp", 12.25f, 1.90f, 11.22f, 0.50f, 68)
                // Front High/Low sensitivity jacks on the far right + Rear FX loop, 2x Speaker Out, Line Out
                .jack("high", JackKind.AUDIO_IN, 13.70f, 2.25f, 11.22f, 0, 0, 1, 1.4f)
                .jack("low", JackKind.AUDIO_IN, 13.70f, 1.45f, 11.22f, 0, 0, 1, 1.4f)
                .jack("fx_send", JackKind.AUDIO_OUT, 4.2f, 2.1f, 4.78f, 0, 0, -1, 1.4f)
                .jack("fx_return", JackKind.AUDIO_IN, 5.8f, 2.1f, 4.78f, 0, 0, -1, 1.4f)
                .jack("line_out", JackKind.AUDIO_OUT, 8.2f, 2.1f, 4.78f, 0, 0, -1, 1.4f)
                .jack("speaker_out", JackKind.SPEAKER_OUT, 11.0f, 2.1f, 4.78f, 0, 0, -1, 1.4f)
                .jack("speaker_out_2", JackKind.SPEAKER_OUT, 12.6f, 2.1f, 4.78f, 0, 0, -1, 1.4f)
                .build());

        // 4. Marshall 1960A 4x12 Slanted Speaker Cabinet
        register(AmpSpec.builder(MARSHALL_1960A_ID, FormFactor.CABINET)
                .bounds(0.3f, 15.7f, 0.0f, 16.0f, 3.6f, 12.4f)
                .panelViewport(2.0f, 14.0f, 2.0f, 14.0f, 12.4f)
                .defaultIr(NamAssetLibrary.BUILTIN_PREFIX + "marshall_1960a_4x12")
                .jack("speaker_in", JackKind.SPEAKER_IN, 7.1f, 7.8f, 3.58f, 0, 0, -1, 1.5f)
                .jack("thru", JackKind.SPEAKER_OUT, 8.9f, 7.8f, 3.58f, 0, 0, -1, 1.5f)
                .build());

        // 5. Mesa/Boogie Dual Rectifier (3-Channel 100W Solo Head)
        // Bounds: 14.4w x 6.2h x 6.8d; diamond-plate lower face, recessed black control strip (y=1.1..3.6, z=11.4)
        register(AmpSpec.builder(MESA_DUAL_RECTIFIER_ID, FormFactor.HEAD)
                .bounds(0.8f, 15.2f, 0.0f, 6.2f, 4.6f, 11.4f)
                .knobStyle(KnobStyle.MESA_KNURLED)
                .panelViewport(1.1f, 14.9f, 0.8f, 3.9f, 11.4f)
                .channel("clean", NamAssetLibrary.BUILTIN_PREFIX + "dual_rectifier_clean", 0x2AE048)
                .channel("vintage", NamAssetLibrary.BUILTIN_PREFIX + "dual_rectifier_vintage", 0xFF9018)
                .channel("modern", NamAssetLibrary.BUILTIN_PREFIX + "dual_rectifier_modern", 0xFF2222)
                // Front INPUT on far left + Rear FX Loop, Line Out, 2x Speaker Out
                .jack("in", JackKind.AUDIO_IN, 1.75f, 1.85f, 11.42f, 0, 0, 1, 1.4f)
                .jack("fx_send", JackKind.AUDIO_OUT, 4.2f, 2.0f, 4.58f, 0, 0, -1, 1.4f)
                .jack("fx_return", JackKind.AUDIO_IN, 5.8f, 2.0f, 4.58f, 0, 0, -1, 1.4f)
                .jack("line_out", JackKind.AUDIO_OUT, 8.2f, 2.0f, 4.58f, 0, 0, -1, 1.4f)
                .jack("speaker_out", JackKind.SPEAKER_OUT, 10.8f, 2.0f, 4.58f, 0, 0, -1, 1.4f)
                .jack("speaker_out_2", JackKind.SPEAKER_OUT, 12.4f, 2.0f, 4.58f, 0, 0, -1, 1.4f)
                // 2-row diamond-plate control layout: top row EQ/Channel/Power, bottom row Gain/Master/Output/Solo/Sag switches
                .switch3("channel", 2.90f, 2.85f, 11.42f, 0.36f, 2, AmpRegistry::rectoChannel)
                .knob("gain", 4.15f, 2.85f, 11.42f, 0.44f, 66)
                .knob("treble", 5.40f, 2.85f, 11.42f, 0.44f, 58)
                .knob("mid", 6.65f, 2.85f, 11.42f, 0.44f, 46)
                .knob("bass", 7.90f, 2.85f, 11.42f, 0.44f, 58)
                .knob("presence", 9.15f, 2.85f, 11.42f, 0.44f, 55)
                .knob("master", 10.40f, 2.85f, 11.42f, 0.44f, 56)
                .knob("output", 11.75f, 2.85f, 11.42f, 0.44f, 58)
                .knob("solo", 11.75f, 1.55f, 11.42f, 0.44f, 0)
                .toggle("rectifier", 4.80f, 1.55f, 11.42f, 0.34f, 0, AmpRegistry::rectoMode)
                .toggle("bold_spongy", 6.80f, 1.55f, 11.42f, 0.34f, 1, AmpRegistry::rectoPower)
                .toggle("standby", 13.15f, 2.20f, 11.42f, 0.36f, 1, AmpRegistry::standbyPlay)
                .toggle("power", 14.15f, 2.20f, 11.42f, 0.36f, 1, AmpRegistry::onOff)
                .channelLamp(2.90f, 1.65f, 11.42f, 0.22f, 0xFF2222)
                .powerLamp(13.65f, 3.15f, 11.42f, 0.24f, 0xFF2820)
                .build());

        // 6. Mesa/Boogie Rectifier 4x12 Oversized Cabinet
        register(AmpSpec.builder(MESA_RECTIFIER_4X12_ID, FormFactor.CABINET)
                .bounds(0.2f, 15.8f, 0.0f, 16.0f, 3.5f, 12.5f)
                .panelViewport(2.0f, 14.0f, 2.0f, 14.0f, 12.5f)
                .defaultIr(NamAssetLibrary.BUILTIN_PREFIX + "mesa_recto_4x12_v30")
                .jack("speaker_in", JackKind.SPEAKER_IN, 7.1f, 7.6f, 3.48f, 0, 0, -1, 1.5f)
                .jack("thru", JackKind.SPEAKER_OUT, 8.9f, 7.6f, 3.48f, 0, 0, -1, 1.5f)
                .build());

        // 7. EVH 5150III 100W 3-Channel Head
        // Bounds: 15.2w x 6.4h x 6.8d; ivory/white steel front panel along bottom (y=0.8..3.1, z=11.4), cream chicken-head knobs
        register(AmpSpec.builder(EVH_5150III_ID, FormFactor.HEAD)
                .bounds(0.4f, 15.6f, 0.0f, 6.4f, 4.6f, 11.4f)
                .knobStyle(KnobStyle.EVH_CHICKEN_HEAD)
                .panelViewport(0.7f, 15.3f, 0.7f, 3.3f, 11.4f)
                .channel("green", NamAssetLibrary.BUILTIN_PREFIX + "evh_5150_green", 0x28EE44)
                .channel("blue", NamAssetLibrary.BUILTIN_PREFIX + "evh_5150_blue", 0x2E88FF)
                .channel("red", NamAssetLibrary.BUILTIN_PREFIX + "evh_5150_red", 0xFF2626)
                // Front INPUT on far left + Rear FX Loop, Line Out, 2x Speaker Out
                .jack("in", JackKind.AUDIO_IN, 1.45f, 1.95f, 11.42f, 0, 0, 1, 1.4f)
                .jack("fx_send", JackKind.AUDIO_OUT, 4.2f, 2.0f, 4.58f, 0, 0, -1, 1.4f)
                .jack("fx_return", JackKind.AUDIO_IN, 5.8f, 2.0f, 4.58f, 0, 0, -1, 1.4f)
                .jack("line_out", JackKind.AUDIO_OUT, 8.2f, 2.0f, 4.58f, 0, 0, -1, 1.4f)
                .jack("speaker_out", JackKind.SPEAKER_OUT, 11.0f, 2.0f, 4.58f, 0, 0, -1, 1.4f)
                .jack("speaker_out_2", JackKind.SPEAKER_OUT, 12.6f, 2.0f, 4.58f, 0, 0, -1, 1.4f)
                // Left -> Right across ivory steel fascia: Channel selector + Chicken-head knobs + Power/Standby + Jewel
                .switch3("channel", 2.60f, 1.95f, 11.42f, 0.38f, 1, AmpRegistry::evhChannel)
                .knob("gain", 3.85f, 1.95f, 11.42f, 0.46f, 64)
                .knob("low", 5.10f, 1.95f, 11.42f, 0.46f, 55)
                .knob("mid", 6.35f, 1.95f, 11.42f, 0.46f, 54)
                .knob("high", 7.60f, 1.95f, 11.42f, 0.46f, 58)
                .knob("volume", 8.85f, 1.95f, 11.42f, 0.46f, 55)
                .knob("presence", 10.10f, 1.95f, 11.42f, 0.46f, 56)
                .knob("resonance", 11.35f, 1.95f, 11.42f, 0.46f, 54)
                .toggle("standby", 12.75f, 1.95f, 11.42f, 0.36f, 1, AmpRegistry::standbyPlay)
                .toggle("power", 13.75f, 1.95f, 11.42f, 0.36f, 1, AmpRegistry::onOff)
                .channelLamp(2.60f, 2.75f, 11.42f, 0.20f, 0x2E88FF)
                .powerLamp(14.65f, 1.95f, 11.42f, 0.26f, 0xFF2820)
                .build());

        // 8. EVH 5150III 4x12 Cabinet
        register(AmpSpec.builder(EVH_5150III_4X12_ID, FormFactor.CABINET)
                .bounds(0.3f, 15.7f, 0.0f, 16.0f, 3.6f, 12.4f)
                .panelViewport(2.0f, 14.0f, 2.0f, 14.0f, 12.4f)
                .defaultIr(NamAssetLibrary.BUILTIN_PREFIX + "evh_5150_4x12_g12evh")
                .jack("speaker_in", JackKind.SPEAKER_IN, 7.1f, 7.8f, 3.58f, 0, 0, -1, 1.5f)
                .jack("thru", JackKind.SPEAKER_OUT, 8.9f, 7.8f, 3.58f, 0, 0, -1, 1.5f)
                .build());
    }

    private AmpRegistry() {
    }

    private static void register(AmpSpec spec) {
        SPECS.put(spec.id, spec);
    }

    @Nullable
    public static AmpSpec get(ResourceLocation id) {
        return SPECS.get(id);
    }

    public static Collection<AmpSpec> all() {
        return Collections.unmodifiableCollection(SPECS.values());
    }
}
