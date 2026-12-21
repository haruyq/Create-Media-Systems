import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeSet;
import javax.imageio.ImageIO;

/**
 * Generates photorealistic NeoForge OBJ meshes & high-resolution TrueType silkscreen textures
 * matching the real-world hardware designs of all 11 compact effectors:
 *   1.  auto_wah_pedal        (aw_3) - BOSS AW-2 Auto Wah (warm cream, black deck, yellow-top knobs)
 *   2.  dynamic_wah_pedal     (dw_3) - BOSS AW-3 Dynamic Wah (metallic champagne gold, black deck, HUMANIZER vowel graphics)
 *   3.  auto_tremolo_pedal    (tr_2) - BOSS TR-2 Tremolo (teal green body & deck, gold-top 3-knob triangle, wave icons)
 *   4.  auto_chorus_pedal     (ch_1) - BOSS CH-1 SUPER Chorus (powder sky blue, black deck, pale-blue-top knobs)
 *   5.  flanger_pedal         (bf_3) - BOSS BF-2 Flanger (orchid-magenta purple, silver-bordered black deck, ivory-top knobs)
 *   6.  auto_compressor_pedal (cs_3) - BOSS CS-3 Compression Sustainer (royal blue, black deck, pure white-top knobs)
 *   7.  pedal_tuner           (tu_3) - BOSS TU-3 Chromatic Tuner (pure white, red-orange text, 4-bolt curved LED meter bezel)
 *   8.  distortion_pedal      (ds_1) - BOSS DS-1 Distortion (tangerine orange body & deck, silver-top 3-knob triangle)
 *   9.  overdrive_pedal       (od_3) - BOSS OD-3 OverDrive (golden amber body & deck, gold-top 3-knob triangle)
 *   10. super_overdrive_pedal (sd_1) - BOSS SD-1 SUPER OverDrive (canary yellow body & deck, silver-top 3-knob triangle)
 *   11. tube_screamer_pedal   (ts_9) - Ibanez TS9 Tube Screamer (lime-green stepped shell, radial ticks, blue Ibanez nameplate, silver switch plate)
 *
 * Run from repository root:
 *   java tools/instruments/pedals/GenerateCompactPedals.java
 */
public final class GenerateCompactPedals {
    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path ASSETS = ROOT.resolve("src/main/resources/assets/create_media_systems");
    private static final String MOD_ID = "create_media_systems";
    private static final double Z_LAMP = 1.48;

    private static Font fontBold;
    private static Font fontCond;
    private static Font fontRegular;
    private static Font fontSerifItalic;

    private enum DeckStyle {
        BLACK_4_KNOB,
        AW3_HUMANIZER,
        BODY_3_KNOB,
        TU3_TUNER
    }

    private enum KnobCapStyle {
        ALL_BLACK,       // AW-3: matte charcoal cap + white pointer
        MATTE_COLOR,     // AW-2 yellow, CH-1 pale blue, CS-3 white, BF-2 ivory + black pointer
        SPUN_METAL       // TR-2 / OD-3 gold, DS-1 / SD-1 silver + white skirt-to-cap pointer
    }

    private record KnobDef(double x, double z, String label, String leftMark, String rightMark,
                           int defaultPos, boolean small, boolean labelAbove, boolean topDot) {
        static KnobDef four(double x, String label, String leftMark, String rightMark, int def) {
            return new KnobDef(x, 2.95, label, leftMark, rightMark, def, false, true, false);
        }

        static KnobDef outer3(double x, String label, int def, boolean topDot) {
            return new KnobDef(x, 2.42, label, null, null, def, false, false, topDot);
        }

        static KnobDef center3(String label, int def) {
            return new KnobDef(8.00, 3.92, label, null, null, def, true, true, false);
        }
    }

    private record BossVariant(
            String id,
            String dir,
            String titleLine1,
            String titleLine2, // null for single-line title
            String code,
            int caseRgb,
            int deckRgb,
            int deckInkRgb,
            int treadInkRgb,
            int deckBorderRgb,
            int knobTopRgb,
            KnobCapStyle knobCapStyle,
            DeckStyle deckStyle,
            boolean waveIcons,
            boolean ch1Outputs,
            boolean aw3Inputs,
            boolean tu3Bypass,
            List<KnobDef> knobs,
            long seed
    ) {
    }

    public static void main(String[] args) throws Exception {
        loadFonts();

        List<BossVariant> bossVariants = List.of(
                // 1. BOSS AW-2 Auto Wah (warm cream, black deck, yellow-topped knobs, black text)
                new BossVariant(
                        "auto_wah_pedal", "aw_3", "Auto Wah", null, "AW-2",
                        0xEFE4C8, 0x151619, 0xF0EFEA, 0x18191B, 0x3A3A36,
                        0xF5DC32, KnobCapStyle.MATTE_COLOR, DeckStyle.BLACK_4_KNOB,
                        false, false, false, false,
                        List.of(
                                KnobDef.four(5.05, "SENS", "MIN", "MAX", 65),
                                KnobDef.four(7.02, "RES", "MIN", "MAX", 55),
                                KnobDef.four(8.98, "DECAY", "LO", "HI", 50),
                                KnobDef.four(10.95, "RANGE", "MIN", "MAX", 60)
                        ), 501L
                ),
                // 2. BOSS AW-3 Dynamic Wah (metallic champagne gold, black deck, HUMANIZER vowel layout, black knobs)
                new BossVariant(
                        "dynamic_wah_pedal", "dw_3", "Dynamic Wah", null, "AW-3",
                        0xC5B488, 0x1B1C1F, 0xF3F2EE, 0x191A1C, 0x3D3A30,
                        0x1F2124, KnobCapStyle.ALL_BLACK, DeckStyle.AW3_HUMANIZER,
                        false, false, true, false,
                        List.of(
                                KnobDef.four(5.05, "DECAY", null, null, 50),
                                KnobDef.four(7.02, "MANUAL", null, null, 45),
                                KnobDef.four(8.98, "SENS", null, null, 65),
                                KnobDef.four(10.95, "MODE", null, null, 15)
                        ), 502L
                ),
                // 3. BOSS TR-2 Tremolo (teal green body & deck, gold-top 3-knob triangle, white wave icons)
                new BossVariant(
                        "auto_tremolo_pedal", "tr_2", "Tremolo", null, "TR-2",
                        0x267F72, 0x267F72, 0xF4F8F7, 0xF4F8F7, 0x1E6A5F,
                        0xDFBF84, KnobCapStyle.SPUN_METAL, DeckStyle.BODY_3_KNOB,
                        true, false, false, false,
                        List.of(
                                KnobDef.outer3(5.38, "RATE", 60, false),
                                KnobDef.center3("WAVE", 25),
                                KnobDef.outer3(10.62, "DEPTH", 70, false)
                        ), 503L
                ),
                // 4. BOSS CH-1 SUPER Chorus (powder sky blue, black deck, pale-blue-top knobs, dark navy tread text)
                new BossVariant(
                        "auto_chorus_pedal", "ch_1", "SUPER", "Chorus", "CH-1",
                        0x76A2D4, 0x14161A, 0xEEF3F8, 0x1A2534, 0x2A3240,
                        0xCFD8E2, KnobCapStyle.MATTE_COLOR, DeckStyle.BLACK_4_KNOB,
                        false, true, false, false,
                        List.of(
                                KnobDef.four(5.05, "E.LEVEL", "MIN", "MAX", 60),
                                KnobDef.four(7.02, "EQ", "LO", "HI", 50),
                                KnobDef.four(8.98, "RATE", "MIN", "MAX", 52),
                                KnobDef.four(10.95, "DEPTH", "MIN", "MAX", 65)
                        ), 504L
                ),
                // 5. BOSS BF-2 Flanger (orchid-magenta purple, silver-bordered black deck, ivory-top knobs, black tread text)
                new BossVariant(
                        "flanger_pedal", "bf_3", "Flanger", null, "BF-2",
                        0xBA58B2, 0x141518, 0xF2F0F4, 0x17151A, 0xE6E4E8,
                        0xF2EAD4, KnobCapStyle.MATTE_COLOR, DeckStyle.BLACK_4_KNOB,
                        false, false, false, false,
                        List.of(
                                KnobDef.four(5.05, "MANUAL", "MIN", "MAX", 45),
                                KnobDef.four(7.02, "DEPTH", "MIN", "MAX", 65),
                                KnobDef.four(8.98, "RATE", "MIN", "MAX", 38),
                                KnobDef.four(10.95, "RES", "MIN", "MAX", 65)
                        ), 505L
                ),
                // 6. BOSS CS-3 Compression Sustainer (royal blue, black deck, pure white-top knobs, crisp white tread text)
                new BossVariant(
                        "auto_compressor_pedal", "cs_3", "Compression", "Sustainer", "CS-3",
                        0x1A71C6, 0x13161B, 0xF2F6FA, 0xF4F8FF, 0x26354A,
                        0xF2F4F0, KnobCapStyle.MATTE_COLOR, DeckStyle.BLACK_4_KNOB,
                        false, false, false, false,
                        List.of(
                                KnobDef.four(5.05, "LEVEL", "MIN", "MAX", 55),
                                KnobDef.four(7.02, "TONE", "LO", "HI", 50),
                                KnobDef.four(8.98, "ATTACK", "MIN", "MAX", 45),
                                KnobDef.four(10.95, "SUSTAIN", "MIN", "MAX", 65)
                        ), 506L
                ),
                // 7. BOSS TU-3 Chromatic Tuner (pure white, red-orange text, 4-bolt curved LED meter window)
                new BossVariant(
                        "pedal_tuner", "tu_3", "Chromatic", "Tuner", "TU-3",
                        0xECEDE9, 0x101216, 0xEAECEF, 0xEC3A1D, 0x282B30,
                        0x1F2124, KnobCapStyle.ALL_BLACK, DeckStyle.TU3_TUNER,
                        false, false, false, true,
                        List.of(), 507L
                ),
                // 8. BOSS DS-1 Distortion (tangerine orange body & deck, silver-top 3-knob triangle, dark charcoal text)
                new BossVariant(
                        "distortion_pedal", "ds_1", "Distortion", null, "DS-1",
                        0xEA681A, 0xEA681A, 0x1B1D20, 0x181A1D, 0xD25A12,
                        0xD8DCE0, KnobCapStyle.SPUN_METAL, DeckStyle.BODY_3_KNOB,
                        false, false, false, false,
                        List.of(
                                KnobDef.outer3(5.38, "TONE", 45, false),
                                KnobDef.center3("LEVEL", 65),
                                KnobDef.outer3(10.62, "DIST", 70, false)
                        ), 508L
                ),
                // 9. BOSS OD-3 OverDrive (golden amber body & deck, gold-top 3-knob triangle, black text + 12 o'clock dots)
                new BossVariant(
                        "overdrive_pedal", "od_3", "OverDrive", null, "OD-3",
                        0xF4C638, 0xF4C638, 0x18191B, 0x17181A, 0xDFB026,
                        0xE2C182, KnobCapStyle.SPUN_METAL, DeckStyle.BODY_3_KNOB,
                        false, false, false, false,
                        List.of(
                                KnobDef.outer3(5.38, "LEVEL", 60, true),
                                KnobDef.center3("TONE", 55),
                                KnobDef.outer3(10.62, "DRIVE", 60, true)
                        ), 509L
                ),
                // 10. BOSS SD-1 SUPER OverDrive (canary yellow body & deck, silver-top 3-knob triangle, black text + 12 o'clock dots)
                new BossVariant(
                        "super_overdrive_pedal", "sd_1", "SUPER", "OverDrive", "SD-1",
                        0xECD952, 0xECD952, 0x18191B, 0x17181A, 0xD6C33E,
                        0xD6DADF, KnobCapStyle.SPUN_METAL, DeckStyle.BODY_3_KNOB,
                        false, false, false, false,
                        List.of(
                                KnobDef.outer3(5.38, "LEVEL", 65, true),
                                KnobDef.center3("TONE", 55),
                                KnobDef.outer3(10.62, "DRIVE", 60, true)
                        ), 510L
                )
        );

        for (BossVariant v : bossVariants) {
            buildBossVariant(v);
        }
        buildIbanezTs9();
        System.out.println("Generated all 11 real-world faithful compact pedal OBJ models, textures, blockstates, and item models.");
    }

    private static void loadFonts() {
        fontBold = loadTrueType(List.of(
                "C:/Windows/Fonts/segoeuib.ttf",
                "C:/Windows/Fonts/arialbd.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
        ), Font.BOLD);
        fontCond = loadTrueType(List.of(
                "C:/Windows/Fonts/bahnschrift.ttf",
                "C:/Windows/Fonts/segoeuib.ttf",
                "C:/Windows/Fonts/arialbd.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
        ), Font.BOLD);
        fontRegular = loadTrueType(List.of(
                "C:/Windows/Fonts/segoeui.ttf",
                "C:/Windows/Fonts/arial.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
        ), Font.PLAIN);
        fontSerifItalic = loadTrueType(List.of(
                "C:/Windows/Fonts/georgiaz.ttf",
                "C:/Windows/Fonts/timesbi.ttf",
                "C:/Windows/Fonts/segoeuib.ttf"
        ), Font.BOLD | Font.ITALIC);
    }

    private static Font loadTrueType(List<String> candidates, int fallbackStyle) {
        for (String c : candidates) {
            Path p = Path.of(c);
            if (Files.exists(p)) {
                try {
                    return Font.createFont(Font.TRUETYPE_FONT, p.toFile());
                } catch (Exception ignored) {
                }
            }
        }
        return new Font("SansSerif", fallbackStyle, 16);
    }

    // =========================================================================
    // BOSS Compact Pedal Builder (Exact Real-World Models)
    // =========================================================================

    private static void buildBossVariant(BossVariant v) throws IOException {
        Path modelsDir = ASSETS.resolve("models/block/compact_pedal/" + v.dir);
        Path texDir = ASSETS.resolve("textures/block/compact_pedal/" + v.dir);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        savePng(texDir.resolve("cast.png"), noisy(32, 32, v.caseRgb, 6, v.seed + 1));
        savePng(texDir.resolve("seam.png"), noisy(16, 16, shade(v.caseRgb, 0.56f), 3, v.seed + 2));
        savePng(texDir.resolve("black.png"), noisy(16, 16, 0x0E0F12, 2, v.seed + 3));
        savePng(texDir.resolve("steel.png"), noisy(16, 16, 0xB0B7BD, 7, v.seed + 4));
        savePng(texDir.resolve("washer.png"), noisy(16, 16, 0x6A7076, 5, v.seed + 5));
        savePng(texDir.resolve("cap.png"), noisy(16, 16, 0x1B1D20, 3, v.seed + 6));
        savePng(texDir.resolve("cap_edge.png"), noisy(16, 16, 0x34373C, 4, v.seed + 7));
        savePng(texDir.resolve("lens_dark.png"), noisy(16, 16, 0x8C1418, 4, v.seed + 9));
        savePng(texDir.resolve("lens_dark_edge.png"), noisy(16, 16, 0x580C10, 4, v.seed + 10));
        savePng(texDir.resolve("lens_on.png"), noisy(16, 16, 0xFF4238, 4, v.seed + 11));
        savePng(texDir.resolve("lens_on_edge.png"), noisy(16, 16, 0xCC1A18, 3, v.seed + 12));

        // Real-world knob top disc & pointer color per model
        boolean blackPointer = v.knobCapStyle == KnobCapStyle.MATTE_COLOR;
        savePng(texDir.resolve("pointer.png"), noisy(16, 16, blackPointer ? 0x15171A : 0xF0F2EE, 1, v.seed + 8));
        savePng(texDir.resolve("knob_top.png"), drawKnobTopDisc(v.knobTopRgb, v.knobCapStyle, v.seed + 14));

        savePng(texDir.resolve("controls.png"), drawBossControlsPanel(v));
        savePng(texDir.resolve("tread.png"), drawBossTreadPanel(v));
        savePng(texDir.resolve("rubber.png"), drawRealBossRubberPad(v.seed + 41));

        boolean sameColorDeck = v.deckStyle == DeckStyle.BODY_3_KNOB;
        Geometry body = bossBodyModel(sameColorDeck);
        Geometry tread = bossTreadModel();
        Geometry checkOn = lensModel(Z_LAMP, 5.19, true);
        Geometry checkOff = lensModel(Z_LAMP, 5.19, false);

        Map<String, Geometry> parts = new LinkedHashMap<>();
        parts.put("body", body);
        parts.put("tread", tread);
        parts.put("check_on", checkOn);
        parts.put("check_off", checkOff);

        boolean hasSmall = v.knobs.stream().anyMatch(KnobDef::small);
        Geometry knobMain = null;
        Geometry knobSmall = null;
        if (!v.knobs.isEmpty()) {
            if (hasSmall) {
                knobMain = bossKnobModel(5.19, 0.94, 6.90, v.knobCapStyle);
                knobSmall = bossKnobModel(5.19, 0.70, 6.68, v.knobCapStyle);
                parts.put("knob", knobMain);
                parts.put("knob_small", knobSmall);
            } else {
                knobMain = bossKnobModel(5.19, 0.75, 6.82, v.knobCapStyle);
                parts.put("knob", knobMain);
            }
        }

        Geometry inventory = new Geometry();
        inventory.extend(body, 0, 0, 0);
        inventory.extend(tread, 0, 0, 0);
        inventory.extend(checkOff, 0, 0, 0);
        for (KnobDef k : v.knobs) {
            Geometry km = k.small ? knobSmall : knobMain;
            inventory.extend(km, k.x - 8.0, k.z - 8.0, 135.0 - 2.7 * k.defaultPos);
        }

        writePedalOutputs(v.id, v.dir, modelsDir, parts, inventory);
    }

    // =========================================================================
    // Real-World Ibanez TS9 Tube Screamer Builder (ts_9)
    // =========================================================================

    private static void buildIbanezTs9() throws IOException {
        String id = "tube_screamer_pedal";
        String dir = "ts_9";
        Path modelsDir = ASSETS.resolve("models/block/compact_pedal/" + dir);
        Path texDir = ASSETS.resolve("textures/block/compact_pedal/" + dir);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        int tsGreen = 0x42BE4A;
        long seed = 511L;

        savePng(texDir.resolve("cast.png"), noisy(32, 32, tsGreen, 5, seed + 1));
        savePng(texDir.resolve("seam.png"), noisy(16, 16, 0x2A8530, 3, seed + 2));
        savePng(texDir.resolve("black.png"), noisy(16, 16, 0x16181A, 3, seed + 3));
        savePng(texDir.resolve("steel.png"), noisy(16, 16, 0xBCC2C8, 7, seed + 4));
        savePng(texDir.resolve("washer.png"), noisy(16, 16, 0x7A8086, 5, seed + 5));
        savePng(texDir.resolve("cap.png"), noisy(16, 16, 0x181A1C, 3, seed + 6));
        savePng(texDir.resolve("cap_edge.png"), noisy(16, 16, 0x33373B, 4, seed + 7));
        savePng(texDir.resolve("pointer.png"), noisy(16, 16, 0x1C1E20, 1, seed + 8));
        savePng(texDir.resolve("knob_top.png"), drawKnobTopDisc(0xC6C8C2, KnobCapStyle.SPUN_METAL, seed + 14));
        savePng(texDir.resolve("lens_dark.png"), noisy(16, 16, 0x8E1418, 4, seed + 9));
        savePng(texDir.resolve("lens_dark_edge.png"), noisy(16, 16, 0x5A0C10, 4, seed + 10));
        savePng(texDir.resolve("lens_on.png"), noisy(16, 16, 0xFF4238, 4, seed + 11));
        savePng(texDir.resolve("lens_on_edge.png"), noisy(16, 16, 0xD21C18, 3, seed + 12));

        List<KnobDef> knobs = List.of(
                new KnobDef(5.42, 2.52, "DRIVE", null, null, 55, false, false, false),
                new KnobDef(8.00, 3.95, "TONE", null, null, 55, true, true, false),
                new KnobDef(10.58, 2.52, "LEVEL", null, null, 65, false, false, false)
        );

        savePng(texDir.resolve("controls.png"), drawTs9UpperDeck(knobs, seed));
        savePng(texDir.resolve("nameplate.png"), drawTs9Nameplate(seed));
        savePng(texDir.resolve("switch_plate.png"), drawTs9SilverSwitchPlate(seed));

        // Authentic stepped Ibanez TS9 die-cast aluminum enclosure
        Geometry body = new Geometry();
        // Dark rubber base pad
        deck(body, 4.18, 11.82, 0.78, 15.02, 0.45, new double[][]{{0.0, 0.14}, {0.20, 0.0}}, "black", "black");
        // Lower main body shell (height 4.45 overall)
        deck(body, 4.08, 11.92, 0.62, 15.18, 0.56, new double[][]{
                {0.18, 0.20}, {0.40, 0.04}, {0.65, 0.0}, {4.28, 0.0}, {4.45, 0.14}
        }, "cast", "controls");
        // Iconic slightly taller front switch-deck step (z = 5.75..15.18, height 4.92)
        deck(body, 4.08, 11.92, 5.75, 15.18, 0.56, new double[][]{
                {4.35, 0.12}, {4.55, 0.0}, {4.78, 0.0}, {4.92, 0.14}
        }, "cast", "cast");
        // Recessed matte-black bezel surround around the nameplate + silver switch plate!
        deck(body, 4.62, 11.38, 6.62, 14.38, 0.34, new double[][]{
                {4.86, 0.06}, {4.98, 0.0}, {5.04, 0.05}
        }, "black", "black");
        // Upper brushed-aluminum "Ibanez / TS9 / Tube Screamer" nameplate sitting inside top half of black bezel!
        deck(body, 4.90, 11.10, 6.94, 10.04, 0.14, new double[][]{
                {5.00, 0.04}, {5.09, 0.0}
        }, "steel", "nameplate");

        // Side 1/4" chrome input/output jack nuts (IN right +X, OUT left -X, positioned right at z = 7.15!)
        for (double[] side : new double[][]{{4.08, -1}, {11.92, 1}}) {
            roundPart(body, side[0], 2.35, 7.15, side[1] > 0 ? "+x" : "-x", new Object[][]{
                    {-0.02, 0.58, "washer"}, {0.09, 0.61, "washer"}, {0.19, 0.56, "steel"},
                    {0.30, 0.49, "steel"}, {0.34, 0.39, "steel"}, {0.34, 0.29, "steel"},
                    {0.20, 0.29, "washer"}
            }, 16, "black", false);
        }
        // Rear 9V DC barrel socket
        roundPart(body, 8.0, 2.55, 0.68, "-z", new Object[][]{
                {0.02, 0.42, "seam"}, {0.11, 0.36, "seam"},
                {0.14, 0.34, "washer"}, {0.14, 0.24, "washer"}, {0.09, 0.24, "black"}
        }, 16, "black", false);
        roundPart(body, 8.0, 2.55, 0.68, "-z", new Object[][]{
                {0.086, 0.10, "washer"}, {0.138, 0.084, "washer"}
        }, 12, "washer", false);

        // Iconic brushed satin-silver aluminum TS9 rectangular spring switch plate (`tread.obj`)
        Geometry tread = new Geometry();
        deck(tread, 4.92, 11.08, 10.30, 14.08, 0.20, new double[][]{
                {4.96, 0.06}, {5.06, 0.0}, {5.24, 0.0}, {5.32, 0.07}
        }, "steel", "switch_plate");

        // Large DRIVE/LEVEL knobs + smaller center TONE knob (black fluted skirt + brushed silver disc + dark notch)
        Geometry knob = ts9KnobModel(4.45, 0.94, 6.15);
        Geometry knobSmall = ts9KnobModel(4.45, 0.70, 5.95);
        // Real TS9 red LED sits at top-center between DRIVE and LEVEL!
        Geometry checkOn = lensModel(1.42, 4.45, true);
        Geometry checkOff = lensModel(1.42, 4.45, false);

        Map<String, Geometry> parts = new LinkedHashMap<>();
        parts.put("body", body);
        parts.put("tread", tread);
        parts.put("knob", knob);
        parts.put("knob_small", knobSmall);
        parts.put("check_on", checkOn);
        parts.put("check_off", checkOff);

        Geometry inventory = new Geometry();
        inventory.extend(body, 0, 0, 0);
        inventory.extend(tread, 0, 0, 0);
        inventory.extend(checkOff, 0, 0, 0);
        for (KnobDef k : knobs) {
            inventory.extend(k.small ? knobSmall : knob, k.x - 8.0, k.z - 8.0, 135.0 - 2.7 * k.defaultPos);
        }

        writePedalOutputs(id, dir, modelsDir, parts, inventory);
    }

    private static BufferedImage drawTs9UpperDeck(List<KnobDef> knobs, long seed) {
        // Maps full top of lower shell: x in [4.08..11.92], z in [0.62..15.18]
        int w = 512, h = 960;
        double x0 = 4.08, x1 = 11.92, z0 = 0.62, z1 = 15.18;
        BufferedImage img = noisy(w, h, 0x42BE4A, 5, seed + 21);
        Graphics2D g = initG2(img);

        // Subtle gloss sheen on lime-green powder coat
        g.setPaint(new GradientPaint(0, 0, new Color(255, 255, 255, 22), 0, h, new Color(0, 0, 0, 18)));
        g.fillRect(0, 0, w, h);

        // Iconic TS9 black radial sunburst tick segments around each knob + thin black labels!
        Color ink = new Color(0x162417);
        for (KnobDef k : knobs) {
            float cx = mapX(k.x, x0, x1, w);
            float cy = mapZ(k.z, z0, z1, h);
            double rInner = k.small ? 36.0 : 48.0;
            double rOuter = k.small ? 58.0 : 75.0;

            g.setColor(ink);
            // 11 bold tapered radial sunburst wedges (from 135 deg to 405 deg = 270 deg sweep)
            for (int t = 0; t <= 10; t++) {
                double deg = 135.0 + t * 27.0;
                double rad = Math.toRadians(deg);
                double halfW = Math.toRadians(t == 0 || t == 10 ? 7.0 : 5.5);
                Path2D wedge = new Path2D.Double();
                wedge.moveTo(cx + Math.cos(rad - halfW * 0.7) * rInner, cy + Math.sin(rad - halfW * 0.7) * rInner);
                wedge.lineTo(cx + Math.cos(rad - halfW) * rOuter, cy + Math.sin(rad - halfW) * rOuter);
                wedge.lineTo(cx + Math.cos(rad + halfW) * rOuter, cy + Math.sin(rad + halfW) * rOuter);
                wedge.lineTo(cx + Math.cos(rad + halfW * 0.7) * rInner, cy + Math.sin(rad + halfW * 0.7) * rInner);
                wedge.closePath();
                g.fill(wedge);
            }

            // Clean thin sans-serif labels matching real TS9 (DRIVE & LEVEL below, TONE above!)
            g.setColor(ink);
            g.setFont(fontRegular.deriveFont(Font.PLAIN, 23f));
            if (k.labelAbove) {
                drawCentered(g, k.label, cx, cy - (float) rOuter - 12f);
            } else {
                drawCentered(g, k.label, cx, cy + (float) rOuter + 24f);
            }
        }

        // Subtle chrome bezel ring around the top-center LED
        float ledX = mapX(8.0, x0, x1, w);
        float ledY = mapZ(1.42, z0, z1, h);
        g.setColor(new Color(0xD8DED8));
        g.setStroke(new BasicStroke(3f));
        g.draw(new Ellipse2D.Double(ledX - 18, ledY - 18, 36, 36));

        g.dispose();
        return img;
    }

    private static BufferedImage drawTs9Nameplate(long seed) {
        int w = 512, h = 256;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Random rng = new Random(seed + 31);
        // Brushed white-silver anodized aluminum nameplate
        for (int y = 0; y < h; y++) {
            int band = (int) (Math.sin(y * 0.22) * 3);
            for (int x = 0; x < w; x++) {
                int d = rng.nextInt(5) - 2 + band;
                int v = Math.clamp(235 + d, 0, 255);
                img.setRGB(x, y, (v << 16) | (v << 8) | Math.clamp(v + 2, 0, 255));
            }
        }
        Graphics2D g = initG2(img);

        // Subtle chamfer highlight border
        g.setColor(new Color(180, 184, 188));
        g.setStroke(new BasicStroke(4f));
        g.drawRect(2, 2, w - 4, h - 4);

        // Iconic SKY-BLUE bold italic "Ibanez" wordmark!
        g.setColor(new Color(0x1D94DE));
        Font ibz = fontSerifItalic.deriveFont(Font.BOLD | Font.ITALIC, 96f);
        AffineTransform save = g.getTransform();
        g.translate(w * 0.5, 118);
        g.scale(1.12, 0.92);
        g.setFont(ibz);
        drawCentered(g, "Ibanez", 0, 0);
        g.setTransform(save);

        // Subtle silver-embossed "TS9" and "Tube Screamer" right beneath (just like ts9.jpg!)
        g.setFont(fontBold.deriveFont(Font.BOLD, 34f));
        g.setColor(new Color(204, 208, 212));
        drawCentered(g, "TS9", w * 0.5f + 1.5f, 166 + 1.5f);
        g.setColor(new Color(246, 248, 250));
        drawCentered(g, "TS9", w * 0.5f - 1f, 166 - 1f);
        g.setColor(new Color(224, 227, 230));
        drawCentered(g, "TS9", w * 0.5f, 166);

        g.setFont(fontRegular.deriveFont(Font.BOLD, 32f));
        g.setColor(new Color(198, 202, 206));
        drawCentered(g, "Tube Screamer", w * 0.5f + 1.5f, 214 + 1.5f);
        g.setColor(new Color(246, 248, 250));
        drawCentered(g, "Tube Screamer", w * 0.5f - 1f, 214 - 1f);
        g.setColor(new Color(222, 225, 228));
        drawCentered(g, "Tube Screamer", w * 0.5f, 214);

        g.dispose();
        return img;
    }

    private static BufferedImage drawTs9SilverSwitchPlate(long seed) {
        int w = 512, h = 320;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Random rng = new Random(seed + 37);
        // Brushed satin champagne-silver cast aluminum plate (matching ts9.jpg!)
        for (int y = 0; y < h; y++) {
            float grad = 1.0f - (float) y / h * 0.07f;
            for (int x = 0; x < w; x++) {
                int grain = rng.nextInt(9) - 4;
                int r = Math.clamp(Math.round(214 * grad) + grain, 0, 255);
                int gv = Math.clamp(Math.round(212 * grad) + grain, 0, 255);
                int b = Math.clamp(Math.round(202 * grad) + grain, 0, 255);
                img.setRGB(x, y, (r << 16) | (gv << 8) | b);
            }
        }
        Graphics2D g = initG2(img);

        // Beveled metallic outer edge
        g.setColor(new Color(242, 240, 234));
        g.setStroke(new BasicStroke(6f));
        g.draw(new RoundRectangle2D.Double(4, 4, w - 8, h - 8, 18, 18));
        g.setColor(new Color(148, 145, 138));
        g.setStroke(new BasicStroke(3f));
        g.draw(new RoundRectangle2D.Double(8, 8, w - 16, h - 16, 14, 14));

        // Authentic TS9 horizontal fine machined grip grooves across TOP strip and BOTTOM strip!
        for (int i = 0; i < 9; i++) {
            drawMachinedGroove(g, 16, 22 + i * 9, w - 32);
            drawMachinedGroove(g, 16, h - 98 + i * 9, w - 32);
        }

        g.dispose();
        return img;
    }

    private static void drawMachinedGroove(Graphics2D g, int x, int y, int width) {
        g.setColor(new Color(144, 142, 134));
        g.fillRect(x, y, width, 3);
        g.setColor(new Color(238, 236, 230));
        g.fillRect(x, y + 3, width, 2);
    }

    // =========================================================================
    // Real-World Knob Top Disc Texture (Spun Metal Gold/Silver & Matte Colors)
    // =========================================================================

    private static BufferedImage drawKnobTopDisc(int rgb, KnobCapStyle style, long seed) {
        int s = 128;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_RGB);
        Random rng = new Random(seed);
        int br = (rgb >> 16) & 255, bg = (rgb >> 8) & 255, bb = rgb & 255;
        double cx = s * 0.5, cy = s * 0.5;
        for (int y = 0; y < s; y++) {
            for (int x = 0; x < s; x++) {
                double dx = x - cx, dy = y - cy;
                double dist = Math.hypot(dx, dy) / (s * 0.5);
                double ang = Math.atan2(dy, dx);
                float shade;
                if (style == KnobCapStyle.SPUN_METAL) {
                    // Authentic spun-aluminum radial bow-tie sheen (just like DS-1 / SD-1 / OD-3 / TR-2 / TS9!)
                    double bow = Math.cos(2.0 * (ang - 0.65));
                    double rings = Math.sin(dist * 46.0) * 0.03;
                    shade = (float) (0.86 + 0.24 * bow + rings - 0.10 * dist * dist);
                } else if (style == KnobCapStyle.MATTE_COLOR) {
                    // Subtle soft dome shading on BOSS yellow/white/pale-blue/ivory plastic knob cap
                    double highlight = -dx * 0.0018 - dy * 0.0018;
                    shade = (float) (0.98 + highlight - 0.08 * dist * dist);
                } else {
                    shade = (float) (1.0 - 0.08 * dist * dist);
                }
                int grain = rng.nextInt(5) - 2;
                int r = Math.clamp(Math.round(br * shade) + grain, 0, 255);
                int gv = Math.clamp(Math.round(bg * shade) + grain, 0, 255);
                int b = Math.clamp(Math.round(bb * shade) + grain, 0, 255);
                img.setRGB(x, y, (r << 16) | (gv << 8) | b);
            }
        }
        return img;
    }

    // =========================================================================
    // Real-World BOSS Control Deck Artwork (512 x 256 crisp TrueType)
    // =========================================================================

    private static BufferedImage drawBossControlsPanel(BossVariant v) {
        int w = 512, h = 256;
        double x0 = 4.24, x1 = 11.76, z0 = 0.76, z1 = 5.39;
        BufferedImage img = noisy(w, h, v.deckRgb, v.deckStyle == DeckStyle.BODY_3_KNOB ? 6 : 3, v.seed + 21);
        Graphics2D g = initG2(img);

        Color ink = new Color(v.deckInkRgb);
        if (v.deckStyle != DeckStyle.BODY_3_KNOB) {
            g.setPaint(new GradientPaint(0, 0, new Color(255, 255, 255, 14), 0, h, new Color(0, 0, 0, 22)));
            g.fillRect(0, 0, w, h);
            g.setColor(new Color(v.deckBorderRgb));
            g.setStroke(new BasicStroke(v.code.equals("BF-2") ? 7.5f : 3.0f));
            g.draw(new RoundRectangle2D.Double(4, 4, w - 8, h - 8, 12, 12));
        }

        switch (v.deckStyle) {
            case AW3_HUMANIZER -> drawAw3Controls(g, v, w, h, x0, x1, z0, z1, ink);
            case BODY_3_KNOB -> drawBody3KnobControls(g, v, w, h, x0, x1, z0, z1, ink);
            case TU3_TUNER -> drawTu3Controls(g, w, h);
            case BLACK_4_KNOB -> drawBlack4KnobControls(g, v, w, h, x0, x1, z0, z1, ink);
        }

        g.dispose();
        return img;
    }

    /** Exact recreation of the user's uploaded BOSS AW-3 Dynamic Wah control panel! */
    private static void drawAw3Controls(Graphics2D g, BossVariant v, int w, int h,
                                        double x0, double x1, double z0, double z1, Color ink) {
        g.setColor(ink);
        g.setFont(fontCond.deriveFont(Font.BOLD, 21f));
        drawCentered(g, "CHECK", w * 0.5f, 24);

        float xDec = mapX(5.05, x0, x1, w);
        float xMan = mapX(7.02, x0, x1, w);
        float xSen = mapX(8.98, x0, x1, w);
        float xMod = mapX(10.95, x0, x1, w);
        float cy = mapZ(2.95, z0, z1, h);

        // Top knob titles
        g.setFont(fontCond.deriveFont(Font.BOLD, 21f));
        drawCentered(g, "DECAY", xDec, 54);
        drawCentered(g, "MANUAL", xMan, 54);
        drawCentered(g, "SENS", xSen, 54);
        drawCentered(g, "MODE", xMod, 32);

        // DECAY min/max dots
        g.fill(new Ellipse2D.Double(xDec - 36, cy + 44, 7, 7));
        g.fill(new Ellipse2D.Double(xDec + 29, cy + 44, 7, 7));

        // Iconic AW-3 HUMANIZER white-boxed vowel markers [a] [e] [i] [o] [u] around MANUAL & SENS!
        for (float kx : new float[]{xMan, xSen}) {
            drawVowelBox(g, "a", kx - 48, cy + 42, ink);
            drawVowelBox(g, "e", kx - 48, cy - 38, ink);
            drawVowelBox(g, "i", kx, cy - 52, ink);
            drawVowelBox(g, "o", kx + 48, cy - 38, ink);
            drawVowelBox(g, "u", kx + 48, cy + 42, ink);
            // Subtle white arc around vowel knob
            g.setColor(new Color(235, 235, 230, 180));
            g.setStroke(new BasicStroke(2.2f));
            g.draw(new Arc2D.Double(kx - 42, cy - 42, 84, 84, -40, 260, Arc2D.OPEN));
        }

        // Bottom VOWEL 2 / VOWEL 1 / HUMANIZER double-row white box!
        float bx0 = xMan - 54, bx1 = xSen + 54;
        float by0 = cy + 62, byMid = cy + 88, by1 = cy + 114;
        g.setColor(ink);
        g.setStroke(new BasicStroke(2.2f));
        g.draw(new Line2D.Double(bx0, by0, bx1, by0));
        g.draw(new Line2D.Double(bx0, byMid, bx1, byMid));
        g.draw(new Line2D.Double(bx0, by1, bx1, by1));
        g.draw(new Line2D.Double(bx0, by0, bx0, by1));
        g.draw(new Line2D.Double(bx1, by0, bx1, by1));

        g.setFont(fontCond.deriveFont(Font.BOLD, 16f));
        drawCentered(g, "VOWEL 2", xMan, by0 + 19);
        drawCentered(g, "VOWEL 1", xSen, by0 + 19);
        drawCentered(g, "HUMANIZER", (xMan + xSen) * 0.5f, byMid + 19);

        // Routing line from HUMANIZER box right into MODE selector + SHARP/DOWN/UP labels
        g.setStroke(new BasicStroke(2.0f));
        g.draw(new Line2D.Double(bx1, byMid + 13, xMod - 46, byMid + 13));
        g.draw(new Line2D.Double(xMod - 46, byMid + 13, xMod - 46, cy + 28));
        g.draw(new Line2D.Double(xMod - 46, cy + 28, xMod - 32, cy + 20));

        // MODE selector labels above knob 4 (SHARP / DOWN / UP)
        g.setFont(fontCond.deriveFont(Font.BOLD, 13f));
        g.drawString("SHARP", xMod - 64, 52);
        g.drawString("DOWN", xMod - 52, 67);
        g.drawString("UP", xMod - 8, 79);
        g.setStroke(new BasicStroke(1.8f));
        g.draw(new Line2D.Double(xMod - 58, 56, xMod - 58, cy - 2));
        g.draw(new Line2D.Double(xMod - 58, cy - 2, xMod - 38, cy - 2));
        g.draw(new Line2D.Double(xMod - 36, 70, xMod - 36, cy - 22));
        g.draw(new Line2D.Double(xMod - 4, 82, xMod - 4, cy - 36));

        // TEMPO / SET: PRESS & HOLD >2 sec. below MODE knob
        g.setFont(fontCond.deriveFont(Font.BOLD, 13.5f));
        drawCentered(g, "TEMPO", xMod, cy + 68);
        g.setFont(fontCond.deriveFont(Font.BOLD, 11.5f));
        drawCentered(g, "SET:", xMod, cy + 84);
        drawCentered(g, "PRESS", xMod, cy + 96);
        drawCentered(g, "& HOLD", xMod, cy + 108);
        drawCentered(g, ">2 sec.", xMod, cy + 120);
        // Curved brackets around SET text
        g.setStroke(new BasicStroke(1.8f));
        g.draw(new Arc2D.Double(xMod - 40, cy + 72, 16, 48, 120, 120, Arc2D.OPEN));
        g.draw(new Arc2D.Double(xMod + 24, cy + 72, 16, 48, -60, 120, Arc2D.OPEN));
    }

    private static void drawVowelBox(Graphics2D g, String letter, float cx, float cy, Color ink) {
        g.setColor(ink);
        g.setStroke(new BasicStroke(1.8f));
        g.draw(new RoundRectangle2D.Double(cx - 8, cy - 9, 16, 17, 3, 3));
        g.setFont(fontCond.deriveFont(Font.BOLD, 13f));
        drawCentered(g, letter, cx, cy + 5);
    }

    /** Real-world BOSS 3-knob triangle decks (TR-2, DS-1, OD-3, SD-1) — body-colored, large outer + smaller center knob! */
    private static void drawBody3KnobControls(Graphics2D g, BossVariant v, int w, int h,
                                              double x0, double x1, double z0, double z1, Color ink) {
        g.setColor(ink);
        g.setFont(fontCond.deriveFont(Font.BOLD, 19f));
        drawCentered(g, "CHECK", w * 0.5f, 24);

        for (KnobDef k : v.knobs) {
            float cx = mapX(k.x, x0, x1, w);
            float cy = mapZ(k.z, z0, z1, h);
            g.setColor(ink);
            if (k.small) {
                // Center knob label sits ABOVE center knob (WAVE / LEVEL / TONE)
                g.setFont(fontCond.deriveFont(Font.BOLD, 25f));
                drawCentered(g, k.label, cx, cy - 52f);
                if (v.waveIcons) {
                    // Iconic BOSS TR-2 curved arrows + triangle wave (left) and square wave (right)!
                    g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(new Arc2D.Double(cx - 56, cy - 42, 112, 112, 145, 42, Arc2D.OPEN));
                    g.draw(new Arc2D.Double(cx - 56, cy - 42, 112, 112, -7, 42, Arc2D.OPEN));
                    // Triangle wave icon left
                    Path2D tri = new Path2D.Double();
                    float wx = cx - 72, wy = cy + 36;
                    tri.moveTo(wx - 10, wy + 7);
                    tri.lineTo(wx - 4, wy - 7);
                    tri.lineTo(wx + 3, wy + 7);
                    tri.lineTo(wx + 9, wy - 7);
                    g.draw(tri);
                    // Square wave icon right
                    Path2D sq = new Path2D.Double();
                    float sx = cx + 72, sy = cy + 36;
                    sq.moveTo(sx - 9, sy + 7);
                    sq.lineTo(sx - 9, sy - 7);
                    sq.lineTo(sx - 1, sy - 7);
                    sq.lineTo(sx - 1, sy + 7);
                    sq.lineTo(sx + 7, sy + 7);
                    sq.lineTo(sx + 7, sy - 7);
                    g.draw(sq);
                }
            } else {
                // Outer large knobs: 12 o'clock dot (OD-3 / SD-1), two lower dots, bold label BELOW!
                if (k.topDot) {
                    g.fill(new Ellipse2D.Double(cx - 4.5, cy - 72, 9, 9));
                }
                g.fill(new Ellipse2D.Double(cx - 56, cy + 56, 9, 9));
                g.fill(new Ellipse2D.Double(cx + 47, cy + 56, 9, 9));
                g.setFont(fontCond.deriveFont(Font.BOLD, 28f));
                drawCentered(g, k.label, cx, cy + 98f);
            }
        }
    }

    /** Real-world BOSS black-plate 4-knob decks (AW-2, CH-1, BF-2, CS-3). */
    private static void drawBlack4KnobControls(Graphics2D g, BossVariant v, int w, int h,
                                               double x0, double x1, double z0, double z1, Color ink) {
        g.setColor(ink);
        g.setFont(fontCond.deriveFont(Font.BOLD, 20f));
        drawCentered(g, "CHECK", w * 0.5f, 24);

        for (KnobDef k : v.knobs) {
            float cx = mapX(k.x, x0, x1, w);
            float cy = mapZ(k.z, z0, z1, h);
            g.setColor(ink);
            g.setFont(fontCond.deriveFont(Font.BOLD, 20f));
            drawCentered(g, k.label, cx, cy - 52f);

            // Clean two white min/max dots below each knob (exact real BOSS 4-knob layout!)
            g.fill(new Ellipse2D.Double(cx - 32, cy + 44, 7, 7));
            g.fill(new Ellipse2D.Double(cx + 25, cy + 44, 7, 7));

            if (k.leftMark != null && k.rightMark != null) {
                g.setFont(fontCond.deriveFont(Font.BOLD, 15f));
                drawCentered(g, k.leftMark, cx - 28f, cy + 70f);
                drawCentered(g, k.rightMark, cx + 28f, cy + 70f);
            }
        }

        if (v.ch1Outputs) {
            // Real BOSS CH-1 has "← OUTPUT [B]" printed along bottom of the black control deck!
            g.setColor(ink);
            g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            drawLeftArrow(g, 24, h - 22, 24, 9);
            g.setFont(fontCond.deriveFont(Font.BOLD, 22f));
            g.drawString("OUTPUT", 58, h - 14);
            g.fill(new RoundRectangle2D.Double(152, h - 34, 24, 24, 4, 4));
            g.setColor(new Color(v.deckRgb));
            g.setFont(fontBold.deriveFont(Font.BOLD, 19f));
            drawCentered(g, "B", 164, h - 15);
        }
    }

    /** Real-world BOSS TU-3 Chromatic Tuner glossy 4-bolt display window (tu-3.jpg). */
    private static void drawTu3Controls(Graphics2D g, int w, int h) {
        // 4 real hex corner mounting bolts
        for (int[] b : new int[][]{{38, 34}, {w - 38, 34}, {38, h - 30}, {w - 38, h - 30}}) {
            g.setColor(new Color(0x32363E));
            g.fill(new Ellipse2D.Double(b[0] - 16, b[1] - 16, 32, 32));
            g.setColor(new Color(0x14161A));
            g.fill(new Ellipse2D.Double(b[0] - 8, b[1] - 8, 16, 16));
            g.setColor(new Color(0x5A606B));
            g.setStroke(new BasicStroke(2f));
            g.draw(new Ellipse2D.Double(b[0] - 15, b[1] - 15, 30, 30));
        }

        // CHECK label to right of center red LED + yellow Accu-Pitch inward arrows!
        g.setColor(new Color(0xEAECEF));
        g.setFont(fontCond.deriveFont(Font.BOLD, 18f));
        g.drawString("CHECK", w * 0.5f + 22, 34);

        // Yellow Accu-Pitch triangles flanking LED
        g.setColor(new Color(0xF0A818));
        Path2D leftTri = new Path2D.Double();
        leftTri.moveTo(106, 20);
        leftTri.lineTo(148, 30);
        leftTri.lineTo(106, 40);
        leftTri.closePath();
        g.fill(leftTri);
        Path2D rightTri = new Path2D.Double();
        rightTri.moveTo(w - 106, 20);
        rightTri.lineTo(w - 148, 30);
        rightTri.lineTo(w - 106, 40);
        rightTri.closePath();
        g.fill(rightTri);

        // Curved dark meter channel arc + scale marks (-50 .. 0 .. +50)
        g.setColor(new Color(0x1E2128));
        g.setStroke(new BasicStroke(30f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Arc2D.Double(28, 60, w - 56, 220, 42, 96, Arc2D.OPEN));
        g.setColor(new Color(0x090B0E));
        g.setStroke(new BasicStroke(22f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Arc2D.Double(28, 60, w - 56, 220, 44, 92, Arc2D.OPEN));

        g.setColor(new Color(0xDCDFE6));
        g.setFont(fontCond.deriveFont(Font.BOLD, 17f));
        g.drawString("-50", 24, 78);
        drawCentered(g, "0", w * 0.5f, 54);
        drawRight(g, "+50", w - 24, 78);

        // Scale legend below arc
        g.setFont(fontCond.deriveFont(Font.BOLD, 13f));
        g.setColor(new Color(0xC2C8D4));
        drawCentered(g, "BASS   6 5 4 3 2 b  GUITAR   CHROMATIC", w * 0.5f, 128);

        // Central 7-segment display recess box + "-#" label
        g.setColor(new Color(0x1A1014));
        g.fill(new RoundRectangle2D.Double(w * 0.5 - 38, 138, 76, 72, 6, 6));
        g.setColor(new Color(0x4A4E58));
        g.setStroke(new BasicStroke(2f));
        g.draw(new RoundRectangle2D.Double(w * 0.5 - 38, 138, 76, 72, 6, 6));
        g.setColor(new Color(0xEAECEF));
        g.setFont(fontCond.deriveFont(Font.BOLD, 18f));
        g.drawString("-#", w * 0.5f + 46, 206);

        // Left & right tactile MODE / STREAM-CENT push buttons
        g.setColor(new Color(0x2B2E35));
        g.fill(new RoundRectangle2D.Double(92, 174, 72, 26, 6, 6));
        g.fill(new RoundRectangle2D.Double(w - 164, 174, 72, 26, 6, 6));
        g.setColor(new Color(0x626874));
        g.draw(new RoundRectangle2D.Double(92, 174, 72, 26, 6, 6));
        g.draw(new RoundRectangle2D.Double(w - 164, 174, 72, 26, 6, 6));

        g.setColor(new Color(0xDCDFE6));
        g.setFont(fontCond.deriveFont(Font.BOLD, 13f));
        drawCentered(g, "STREAM/CENT", 128, 166);
        drawCentered(g, "MODE", w - 128, 166);

        // Bottom "▼ —— PITCH —— ▲" bar
        g.setFont(fontCond.deriveFont(Font.BOLD, 17f));
        drawCentered(g, "PITCH", w * 0.5f, h - 16);
        g.setStroke(new BasicStroke(2.2f));
        g.drawLine(142, h - 22, 214, h - 22);
        g.drawLine(w - 214, h - 22, w - 142, h - 22);
    }

    // =========================================================================
    // Real-World BOSS Treadle & Embossed [B] BOSS Rubber Pad Artwork
    // =========================================================================

    private static BufferedImage drawBossTreadPanel(BossVariant v) {
        int w = 512, h = 512;
        BufferedImage img = noisy(w, h, v.caseRgb, 6, v.seed + 31);
        Graphics2D g = initG2(img);

        Color ink = new Color(v.treadInkRgb);
        g.setColor(ink);
        g.setStroke(new BasicStroke(6.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

        if (v.aw3Inputs) {
            // Exact BOSS AW-3 dual-row jack lettering from user's photo!
            drawLeftArrow(g, 28, 32, 32, 13);
            drawRightArrow(g, 60, 68, 32, 13);
            drawLeftArrow(g, 452, 32, 32, 13);
            drawLeftArrow(g, 452, 68, 32, 13);

            g.setFont(fontCond.deriveFont(Font.BOLD, 30f));
            g.drawString("OUTPUT", 72, 43);
            g.drawString("EXP/CTL", 72, 79);
            drawRight(g, "GUITAR IN", 440, 43);
            drawRight(g, "BASS IN", 440, 79);

            // Iconic BOSS AW-3 title centered below
            drawBossModelTitle(g, v, w, 152, 198, ink);
        } else if (v.ch1Outputs) {
            // Real BOSS CH-1: "← OUTPUT [A] (MONO)" & "INPUT ←"
            drawLeftArrow(g, 28, 34, 30, 13);
            drawLeftArrow(g, 454, 34, 30, 13);
            g.setFont(fontCond.deriveFont(Font.BOLD, 28f));
            g.drawString("OUTPUT", 68, 44);
            g.fill(new RoundRectangle2D.Double(186, 20, 28, 28, 4, 4));
            g.setColor(new Color(v.caseRgb));
            g.setFont(fontBold.deriveFont(Font.BOLD, 22f));
            drawCentered(g, "A", 200, 42);
            g.setColor(ink);
            g.setFont(fontCond.deriveFont(Font.BOLD, 17f));
            g.drawString("(MONO)", 68, 66);
            g.setFont(fontCond.deriveFont(Font.BOLD, 28f));
            drawRight(g, "INPUT", 442, 44);

            drawBossModelTitle(g, v, w, 112, 202, ink);
        } else if (v.tu3Bypass) {
            // Real BOSS TU-3: bright red-orange "← OUTPUT", "← BYPASS", "INPUT ←"
            drawLeftArrow(g, 28, 32, 30, 13);
            drawLeftArrow(g, 28, 66, 30, 13);
            drawLeftArrow(g, 454, 32, 30, 13);
            g.setFont(fontCond.deriveFont(Font.BOLD, 29f));
            g.drawString("OUTPUT", 70, 43);
            g.drawString("BYPASS", 70, 77);
            drawRight(g, "INPUT", 442, 43);

            drawBossModelTitle(g, v, w, 120, 204, ink);
        } else {
            // Classic BOSS single-row "← OUTPUT" and "INPUT ←"
            drawLeftArrow(g, 28, 36, 32, 14);
            drawLeftArrow(g, 452, 36, 32, 14);
            g.setFont(fontCond.deriveFont(Font.BOLD, 31f));
            g.drawString("OUTPUT", 72, 47);
            drawRight(g, "INPUT", 440, 47);

            drawBossModelTitle(g, v, w, v.titleLine2 != null ? 112 : 146, 202, ink);
        }

        g.dispose();
        return img;
    }

    private static void drawBossModelTitle(Graphics2D g, BossVariant v, int w, float y1, float yCode, Color ink) {
        g.setColor(ink);
        if (v.titleLine2 != null) {
            // Iconic staggered BOSS 2-line titles (SUPER / OverDrive, SUPER / Chorus, Compression / Sustainer, Chromatic / Tuner)
            AffineTransform save = g.getTransform();
            boolean superStyle = v.titleLine1.equals("SUPER");
            boolean compactGap = v.tu3Bypass;
            float s1 = superStyle ? 52f : 46f;
            float s2 = compactGap ? 44f : 48f;
            g.setFont(fontBold.deriveFont(Font.BOLD, s1));
            g.translate(superStyle ? 54 : 56, y1);
            g.scale(1.16, 0.90);
            g.drawString(v.titleLine1, 0, 0);
            g.setTransform(save);

            g.setFont(fontBold.deriveFont(Font.BOLD, s2));
            g.translate(w - 44, y1 + (compactGap ? 39 : 44));
            g.scale(1.10, 0.92);
            drawRight(g, v.titleLine2, 0, 0);
            g.setTransform(save);
        } else {
            // Iconic wide stretched single-line BOSS titles (Dynamic Wah, Auto Wah, Distortion, OverDrive, Tremolo, Flanger)
            AffineTransform save = g.getTransform();
            float sz = v.titleLine1.length() > 10 ? 52f : 60f;
            g.setFont(fontBold.deriveFont(Font.BOLD, sz));
            g.translate(w * 0.5, y1);
            g.scale(1.12, 0.92);
            drawCentered(g, v.titleLine1, 0, 0);
            g.setTransform(save);
        }

        g.setFont(fontCond.deriveFont(Font.BOLD, v.titleLine2 != null ? 38f : 44f));
        drawRight(g, v.code, w - 42, yCode);
    }

    /** Exact high-resolution reproduction of the real embossed "[B] BOSS" rubber stomp pad (matching BOSS MT-2!). */
    private static BufferedImage drawRealBossRubberPad(long seed) {
        int w = 512, h = 256;
        BufferedImage img = noisy(w, h, 0x1A1C1E, 5, seed);
        Graphics2D g = initG2(img);

        // Recessed perimeter lip matching tools/instruments/metal_zone/generate.py
        g.setColor(new Color(0x0D0E10));
        g.setStroke(new BasicStroke(10f));
        g.draw(new RoundRectangle2D.Double(4, 4, w - 8, h - 8, 22, 22));
        g.setColor(new Color(0x2E3034));
        g.setStroke(new BasicStroke(2.5f));
        g.draw(new RoundRectangle2D.Double(12, 12, w - 24, h - 24, 16, 16));

        // Embossed [B] square-circle-arrow BOSS icon (scaled 2x from metal_zone/generate.py!)
        drawBossIcon(g, 94, 38, 52, new Color(0x090A0C), 3, 4);
        drawBossIcon(g, 94, 38, 52, new Color(0x393C40), -1, -1);
        drawBossIcon(g, 94, 38, 52, new Color(0x25272A), 0, 0);

        // Embossed wide "BOSS" wordmark right beside the emblem
        AffineTransform save = g.getTransform();
        g.setFont(fontBold.deriveFont(Font.BOLD, 66f));
        // Shadow
        g.translate(298 + 4, 86 + 5);
        g.scale(1.36, 0.86);
        g.setColor(new Color(0x090A0B));
        drawCentered(g, "BOSS", 0, 0);
        g.setTransform(save);
        // Top-left bevel highlight
        g.translate(298 - 2, 86 - 2);
        g.scale(1.36, 0.86);
        g.setColor(new Color(0x3B3E42));
        drawCentered(g, "BOSS", 0, 0);
        g.setTransform(save);
        // Face fill
        g.translate(298, 86);
        g.scale(1.36, 0.86);
        g.setColor(new Color(0x242629));
        drawCentered(g, "BOSS", 0, 0);
        g.setTransform(save);

        g.dispose();
        return img;
    }

    private static void drawBossIcon(Graphics2D g, float x, float y, float size, Color c, float ox, float oy) {
        g.setColor(c);
        g.setStroke(new BasicStroke(4.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new RoundRectangle2D.Double(x + ox, y + oy, size, size, 8, 8));
        g.draw(new Arc2D.Double(x + ox + 8, y + oy + 8, size - 16, size - 16, 0, 275, Arc2D.OPEN));
        g.draw(new Line2D.Double(x + ox + size - 10, y + oy + size * 0.45, x + ox + size - 10, y + oy + 9));
        g.draw(new Line2D.Double(x + ox + size - 10, y + oy + 9, x + ox + size - 19, y + oy + 9));
    }

    // =========================================================================
    // Output Writer (OBJ + MTL + Blockstate + Baked Item JSON)
    // =========================================================================

    private static void writePedalOutputs(String id, String dir, Path modelsDir,
                                          Map<String, Geometry> parts, Geometry inventory) throws IOException {
        String texPrefix = MOD_ID + ":block/compact_pedal/" + dir + "/";
        String modelPrefix = MOD_ID + ":models/block/compact_pedal/" + dir + "/";
        String mtlName = dir + ".mtl";

        for (var e : parts.entrySet()) {
            e.getValue().write(modelsDir.resolve(e.getKey() + ".obj"), mtlName);
            Files.writeString(modelsDir.resolve(e.getKey() + ".json"),
                    objModelJson(modelPrefix + e.getKey() + ".obj", texPrefix + "cast", null), StandardCharsets.UTF_8);
        }
        inventory.write(modelsDir.resolve("inventory.obj"), mtlName);

        TreeSet<String> mats = new TreeSet<>();
        for (Geometry g : parts.values()) {
            for (Face f : g.faces) mats.add(f.material);
        }
        StringBuilder mtl = new StringBuilder();
        for (String m : mats) {
            mtl.append("newmtl ").append(m).append("\nKd 1.0 1.0 1.0\nmap_Kd ").append(texPrefix).append(m).append("\n\n");
        }
        Files.writeString(modelsDir.resolve(mtlName), mtl.toString().trim() + "\n", StandardCharsets.US_ASCII);

        String blockstate = """
                {
                  "variants": {
                    "facing=south": {
                      "model": "%s:block/compact_pedal/%s/body",
                      "y": 0
                    },
                    "facing=west": {
                      "model": "%s:block/compact_pedal/%s/body",
                      "y": 90
                    },
                    "facing=north": {
                      "model": "%s:block/compact_pedal/%s/body",
                      "y": 180
                    },
                    "facing=east": {
                      "model": "%s:block/compact_pedal/%s/body",
                      "y": 270
                    }
                  }
                }
                """.formatted(MOD_ID, dir, MOD_ID, dir, MOD_ID, dir, MOD_ID, dir);
        Files.writeString(ASSETS.resolve("blockstates/" + id + ".json"), blockstate, StandardCharsets.UTF_8);

        Files.writeString(ASSETS.resolve("models/item/" + id + ".json"),
                objModelJson(modelPrefix + "inventory.obj", texPrefix + "cast", "minecraft:block/block"),
                StandardCharsets.UTF_8);
    }

    // =========================================================================
    // Exact BOSS-Compact & Real Knob 3D Geometry
    // =========================================================================

    private static Geometry bossBodyModel(boolean sameColorDeck) {
        Geometry mesh = new Geometry();
        deck(mesh, 4.16, 11.84, 0.74, 15.05, 0.37, new double[][]{{0.0, 0.14}, {0.19, 0.0}}, "black", "black");
        deck(mesh, 4.10, 11.90, 0.57, 15.25, 0.43, new double[][]{
                {0.16, 0.24}, {0.39, 0.04}, {0.58, 0.0}, {3.06, 0.0}, {3.31, 0.13}
        }, "cast", "cast");
        deck(mesh, 4.12, 11.88, 0.61, 5.46, 0.42, new double[][]{
                {3.20, 0.11}, {3.42, 0.0}, {4.96, 0.0}, {5.15, 0.13}
        }, "cast", "cast");
        deck(mesh, 4.24, 11.76, 0.76, 5.39, 0.24, new double[][]{{5.125, 0.01}, {5.19, 0.0}},
                sameColorDeck ? "cast" : "seam", "controls");
        deck(mesh, 4.16, 11.84, 5.32, 14.97, 0.32, new double[][]{{3.285, 0.0}, {3.40, 0.11}}, "seam", "seam");
        for (double[] side : new double[][]{{4.10, -1}, {11.90, 1}}) {
            roundPart(mesh, side[0], 2.39, 5.81, side[1] > 0 ? "+x" : "-x", new Object[][]{
                    {-0.02, 0.58, "washer"}, {0.09, 0.61, "washer"}, {0.19, 0.56, "steel"},
                    {0.30, 0.49, "steel"}, {0.344, 0.40, "steel"}, {0.344, 0.30, "steel"},
                    {0.205, 0.30, "washer"}
            }, 16, "black", false);
        }
        roundPart(mesh, 8.0, 2.84, 0.63, "-z", new Object[][]{
                {0.02, 0.42, "seam"}, {0.11, 0.36, "seam"},
                {0.14, 0.34, "washer"}, {0.14, 0.24, "washer"}, {0.092, 0.24, "black"}
        }, 16, "black", false);
        roundPart(mesh, 8.0, 2.84, 0.63, "-z", new Object[][]{
                {0.086, 0.10, "washer"}, {0.138, 0.084, "washer"}
        }, 12, "washer", false);
        roundPart(mesh, 8.0, 1.36, 15.01, "z", new Object[][]{
                {0.0, 0.44, "seam"}, {0.16, 0.43, "black"}, {0.43, 0.41, "black"}, {0.49, 0.34, "seam"}
        }, 32, "seam", true);
        return mesh;
    }

    private static Geometry bossTreadModel() {
        Geometry mesh = new Geometry();
        deck(mesh, 4.01, 11.99, 5.37, 15.01, 0.39, new double[][]{
                {3.39, 0.13}, {3.51, 0.0}, {3.73, 0.0}, {3.88, 0.12}
        }, "cast", "tread");
        deck(mesh, 4.21, 11.79, 9.56, 14.63, 0.26, new double[][]{
                {3.874, 0.11}, {3.915, 0.0}, {4.014, 0.07}
        }, "seam", "rubber");
        return mesh;
    }

    /** Authentic BOSS rotary knob with polar-UV top disc (matte yellow/white/pale-blue/ivory OR spun gold/silver!). */
    private static Geometry bossKnobModel(double baseY, double maxR, double topY, KnobCapStyle style) {
        Geometry mesh = new Geometry();
        double h = topY - baseY;
        double topR = style == KnobCapStyle.MATTE_COLOR ? maxR * 0.78
                : (style == KnobCapStyle.SPUN_METAL ? maxR * 0.62 : maxR * 0.56);
        roundPart(mesh, 8.0, 0.0, 8.0, "y", new Object[][]{
                {baseY, maxR * 0.90, "black"},
                {baseY + h * 0.12, maxR, "cap_edge"},
                {baseY + h * 0.22, maxR * 1.01, "cap"},
                {baseY + h * 0.58, maxR * 0.96, "cap"},
                {baseY + h * 0.80, maxR * 0.84, "cap"},
                {baseY + h * 0.94, topR * 1.08, "cap_edge"},
                {topY, topR, "knob_top"}
        }, 36, "knob_top", true, true);

        double half = 0.055;
        if (style == KnobCapStyle.SPUN_METAL) {
            // Classic BOSS 3-knob white pointer stripe on the black sloped skirt right up to the silver/gold disc!
            double yTop = topY + 0.008;
            double ySkirt = baseY + h * 0.78;
            mesh.face("pointer", new double[][]{
                    {8 - half, ySkirt, 8 - maxR * 0.94},
                    {8 - half, yTop, 8 - topR * 0.96},
                    {8 + half, yTop, 8 - topR * 0.96},
                    {8 + half, ySkirt, 8 - maxR * 0.94}
            }, null);
        } else {
            // Crisp top-disc inlaid pointer line (black on colored caps, white on AW-3 black cap)
            double y = topY + 0.007;
            double tip = -topR * 0.96;
            double start = -topR * 0.18;
            mesh.face("pointer", new double[][]{
                    {8 - half, y, 8 + tip}, {8 - half, y, 8 + start},
                    {8 + half, y, 8 + start}, {8 + half, y, 8 + tip}
            }, null);
        }
        return mesh;
    }

    /** Authentic Ibanez TS9 rotary knob: fluted black skirt + brushed silver disc + dark recessed top notch! */
    private static Geometry ts9KnobModel(double baseY, double maxR, double topY) {
        Geometry mesh = new Geometry();
        double h = topY - baseY;
        double topR = maxR * 0.76;
        roundPart(mesh, 8.0, 0.0, 8.0, "y", new Object[][]{
                {baseY, maxR * 0.94, "black"},
                {baseY + h * 0.15, maxR, "cap"},
                {baseY + h * 0.65, maxR * 0.96, "cap"},
                {baseY + h * 0.88, topR * 1.08, "cap_edge"},
                {topY, topR, "knob_top"}
        }, 36, "knob_top", true, true);
        double y = topY + 0.008, tip = -topR * 0.98, start = -topR * 0.10, half = 0.060;
        mesh.face("pointer", new double[][]{
                {8 - half, y, 8 + tip}, {8 - half, y, 8 + start},
                {8 + half, y, 8 + start}, {8 + half, y, 8 + tip}
        }, null);
        return mesh;
    }

    private static Geometry lensModel(double zLamp, double baseY, boolean on) {
        Geometry mesh = new Geometry();
        String edge = on ? "lens_on_edge" : "lens_dark_edge";
        String cap = on ? "lens_on" : "lens_dark";
        roundPart(mesh, 8.0, 0.0, zLamp, "y", new Object[][]{
                {baseY, 0.26, "seam"}, {baseY + 0.045, 0.255, "seam"},
                {baseY + 0.13, 0.218, edge}, {baseY + 0.28, 0.20, edge}, {baseY + 0.35, 0.137, cap}
        }, 20, cap, false);
        return mesh;
    }

    // =========================================================================
    // Core OBJ Writer & Geometry Primitives
    // =========================================================================

    private record Face(String material, double[][] points, double[][] uvs) {
    }

    private static final class Geometry {
        final List<Face> faces = new ArrayList<>();

        void face(String material, double[][] points, double[][] uvs) {
            if (uvs == null) {
                double[][] def = {{0.10, 0.10}, {0.88, 0.10}, {0.88, 0.88}, {0.10, 0.88}};
                uvs = new double[points.length][2];
                for (int i = 0; i < points.length; i++) uvs[i] = def[i % def.length];
            }
            faces.add(new Face(material, points, uvs));
        }

        void extend(Geometry other, double dx, double dz, double angleDeg) {
            double cos = Math.cos(Math.toRadians(angleDeg));
            double sin = Math.sin(Math.toRadians(angleDeg));
            for (Face f : other.faces) {
                double[][] transformed = new double[f.points.length][3];
                for (int i = 0; i < f.points.length; i++) {
                    double xr = f.points[i][0] - 8.0;
                    double zr = f.points[i][2] - 8.0;
                    transformed[i][0] = 8.0 + dx + xr * cos + zr * sin;
                    transformed[i][1] = f.points[i][1];
                    transformed[i][2] = 8.0 + dz - xr * sin + zr * cos;
                }
                faces.add(new Face(f.material, transformed, f.uvs));
            }
        }

        void write(Path path, String mtlLib) throws IOException {
            Map<String, Integer> vertices = new LinkedHashMap<>();
            Map<String, Integer> texcoords = new LinkedHashMap<>();
            List<String> faceLines = new ArrayList<>();
            String lastMat = null;

            for (Face f : faces) {
                if (!f.material.equals(lastMat)) {
                    faceLines.add("usemtl " + f.material);
                    lastMat = f.material;
                }
                StringBuilder sb = new StringBuilder("f");
                for (int i = 0; i < f.points.length; i++) {
                    double[] p = f.points[i];
                    double[] t = f.uvs[i];
                    String vk = String.format(Locale.ROOT, "%.6f %.6f %.6f", p[0] / 16.0, p[1] / 16.0, p[2] / 16.0);
                    String tk = String.format(Locale.ROOT, "%.6f %.6f", t[0], t[1]);
                    int vid = vertices.computeIfAbsent(vk, k -> vertices.size() + 1);
                    int tid = texcoords.computeIfAbsent(tk, k -> texcoords.size() + 1);
                    sb.append(' ').append(vid).append('/').append(tid);
                }
                faceLines.add(sb.toString());
            }

            StringBuilder out = new StringBuilder();
            out.append("# Generated by tools/instruments/pedals/GenerateCompactPedals.java\n");
            out.append("mtllib ").append(mtlLib).append("\n");
            out.append("g pedal\n");
            for (String vk : vertices.keySet()) out.append("v ").append(vk).append('\n');
            for (String tk : texcoords.keySet()) out.append("vt ").append(tk).append('\n');
            for (String fl : faceLines) out.append(fl).append('\n');
            Files.writeString(path, out.toString(), StandardCharsets.US_ASCII);
        }
    }

    private static List<double[]> roundedRect(double x0, double x1, double z0, double z1, double radius, double inset) {
        x0 += inset;
        x1 -= inset;
        z0 += inset;
        z1 -= inset;
        double r = Math.max(0.035, radius - inset);
        double[][] corners = {
                {x1 - r, z0 + r, -90},
                {x1 - r, z1 - r, 0},
                {x0 + r, z1 - r, 90},
                {x0 + r, z0 + r, 180}
        };
        List<double[]> pts = new ArrayList<>(16);
        for (double[] c : corners) {
            for (int step = 0; step < 4; step++) {
                double rad = Math.toRadians(c[2] + step * 30.0);
                pts.add(new double[]{c[0] + r * Math.cos(rad), c[1] + r * Math.sin(rad)});
            }
        }
        return pts;
    }

    private static void strip(Geometry mesh, List<double[]> lower, List<double[]> upper, String mat, boolean flip) {
        int n = lower.size();
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double[][] pts = flip
                    ? new double[][]{lower.get(j), upper.get(j), upper.get(i), lower.get(i)}
                    : new double[][]{lower.get(i), upper.get(i), upper.get(j), lower.get(j)};
            mesh.face(mat, pts, null);
        }
    }

    private static void deck(Geometry mesh, double x0, double x1, double z0, double z1, double radius,
                             double[][] rings, String sideMat, String topMat) {
        List<List<double[]>> rows = new ArrayList<>();
        for (double[] ring : rings) {
            double y = ring[0], inset = ring[1];
            List<double[]> poly = roundedRect(x0, x1, z0, z1, radius, inset);
            List<double[]> row = new ArrayList<>(poly.size());
            for (double[] xz : poly) row.add(new double[]{xz[0], y, xz[1]});
            rows.add(row);
        }
        for (int r = 0; r < rows.size() - 1; r++) {
            strip(mesh, rows.get(r), rows.get(r + 1), sideMat, false);
        }
        capDeck(mesh, rows.get(0), x0, x1, z0, z1, sideMat, false);
        capDeck(mesh, rows.get(rows.size() - 1), x0, x1, z0, z1, topMat, true);
    }

    private static void capDeck(Geometry mesh, List<double[]> row, double x0, double x1, double z0, double z1,
                                String mat, boolean up) {
        double[] center = {(x0 + x1) * 0.5, row.get(0)[1], (z0 + z1) * 0.5};
        int n = row.size();
        for (int i = 0; i < n; i++) {
            double[] c = row.get(i);
            double[] next = row.get((i + 1) % n);
            double[][] pts = up ? new double[][]{center, next, c} : new double[][]{center, c, next};
            double[][] uvs = new double[3][2];
            for (int k = 0; k < 3; k++) {
                uvs[k][0] = Math.clamp((pts[k][0] - x0) / (x1 - x0), 0.0, 1.0);
                uvs[k][1] = Math.clamp((pts[k][2] - z0) / (z1 - z0), 0.0, 1.0);
            }
            mesh.face(mat, pts, uvs);
        }
    }

    private static void roundPart(Geometry mesh, double cx, double cy, double cz, String axis,
                                  Object[][] rings, int segments, String capMat, boolean ribbed) {
        roundPart(mesh, cx, cy, cz, axis, rings, segments, capMat, ribbed, false);
    }

    private static void roundPart(Geometry mesh, double cx, double cy, double cz, String axis,
                                  Object[][] rings, int segments, String capMat, boolean ribbed, boolean polarCapUv) {
        List<List<double[]>> rows = new ArrayList<>();
        boolean inverted = axis.equals("+x") || axis.equals("-x");
        int signX = axis.equals("+x") ? 1 : -1;

        for (int ri = 0; ri < rings.length; ri++) {
            Object[] ring = rings[ri];
            double h = ((Number) ring[0]).doubleValue();
            double rad = ((Number) ring[1]).doubleValue();
            // Keep top flat cap smooth circular while skirt remains tactile fluted!
            boolean flute = ribbed && !(polarCapUv && ri == rings.length - 1);
            List<double[]> row = new ArrayList<>(segments);
            for (int i = 0; i < segments; i++) {
                double ang = 2.0 * Math.PI * i / segments;
                double r = rad - (flute && (i % 2 == 1) ? 0.045 : 0.0);
                double u = r * Math.cos(ang);
                double v = r * Math.sin(ang);
                double[] p = switch (axis) {
                    case "y" -> new double[]{cx + u, cy + h, cz + v};
                    case "z" -> new double[]{cx + u, cy - v, cz + h};
                    case "-z" -> new double[]{cx + u, cy + v, cz - h};
                    default -> new double[]{cx + h * signX, cy + u, cz + signX * v};
                };
                row.add(p);
            }
            rows.add(row);
        }

        for (int r = 0; r < rows.size() - 1; r++) {
            String mat = (String) rings[r + 1][2];
            strip(mesh, rows.get(r), rows.get(r + 1), mat, inverted);
        }
        if (capMat != null) {
            double hEnd = ((Number) rings[rings.length - 1][0]).doubleValue();
            double[] center = switch (axis) {
                case "y" -> new double[]{cx, cy + hEnd, cz};
                case "z" -> new double[]{cx, cy, cz + hEnd};
                case "-z" -> new double[]{cx, cy, cz - hEnd};
                default -> new double[]{cx + hEnd * signX, cy, cz};
            };
            List<double[]> last = rows.get(rows.size() - 1);
            for (int i = 0; i < segments; i++) {
                int j = (i + 1) % segments;
                double[] a = last.get(i);
                double[] b = last.get(j);
                double[][] pts = inverted ? new double[][]{center, a, b} : new double[][]{center, b, a};
                double[][] uvs = null;
                if (polarCapUv && axis.equals("y")) {
                    double angA = 2.0 * Math.PI * i / segments;
                    double angB = 2.0 * Math.PI * j / segments;
                    uvs = new double[][]{
                            {0.5, 0.5},
                            {0.5 + 0.46 * Math.cos(angB), 0.5 + 0.46 * Math.sin(angB)},
                            {0.5 + 0.46 * Math.cos(angA), 0.5 + 0.46 * Math.sin(angA)}
                    };
                }
                mesh.face(capMat, pts, uvs);
            }
        }
    }

    private static String objModelJson(String objModel, String particleTex, String parent) {
        if (parent == null) {
            return """
                    {
                      "loader": "neoforge:obj",
                      "model": "%s",
                      "automatic_culling": false,
                      "shade_quads": true,
                      "ambientocclusion": false,
                      "textures": {
                        "particle": "%s"
                      }
                    }
                    """.formatted(objModel, particleTex);
        }
        return """
                {
                  "loader": "neoforge:obj",
                  "model": "%s",
                  "automatic_culling": false,
                  "shade_quads": true,
                  "ambientocclusion": false,
                  "textures": {
                    "particle": "%s"
                  },
                  "parent": "%s",
                  "display": {
                    "gui": {
                      "rotation": [39, 202, 0],
                      "translation": [0, 2.2, 0],
                      "scale": [1.14, 1.14, 1.14]
                    },
                    "ground": {
                      "translation": [0, 2, 0],
                      "scale": [0.65, 0.65, 0.65]
                    },
                    "fixed": {
                      "rotation": [90, 0, 0],
                      "translation": [0, 0, -2.5],
                      "scale": [1, 1, 1]
                    }
                  }
                }
                """.formatted(objModel, particleTex, parent);
    }

    private static BufferedImage noisy(int w, int h, int baseRgb, int grain, long seed) {
        Random rng = new Random(seed);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int br = (baseRgb >> 16) & 255, bg = (baseRgb >> 8) & 255, bb = baseRgb & 255;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int d = rng.nextInt(grain * 2 + 1) - grain;
                int r = Math.clamp(br + d, 0, 255);
                int g = Math.clamp(bg + d, 0, 255);
                int b = Math.clamp(bb + d, 0, 255);
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static int shade(int rgb, float f) {
        int r = Math.clamp(Math.round(((rgb >> 16) & 255) * f), 0, 255);
        int g = Math.clamp(Math.round(((rgb >> 8) & 255) * f), 0, 255);
        int b = Math.clamp(Math.round((rgb & 255) * f), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    private static Graphics2D initG2(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g;
    }

    private static float mapX(double modelX, double x0, double x1, int w) {
        return (float) ((modelX - x0) / (x1 - x0) * w);
    }

    private static float mapZ(double modelZ, double z0, double z1, int h) {
        return (float) ((modelZ - z0) / (z1 - z0) * h);
    }

    private static void drawCentered(Graphics2D g, String text, float cx, float y) {
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, cx - fm.stringWidth(text) * 0.5f, y);
    }

    private static void drawRight(Graphics2D g, String text, float rx, float y) {
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, rx - fm.stringWidth(text), y);
    }

    private static void drawLeftArrow(Graphics2D g, float tipX, float cy, float len, float halfH) {
        Path2D p = new Path2D.Double();
        p.moveTo(tipX + halfH, cy - halfH);
        p.lineTo(tipX, cy);
        p.lineTo(tipX + halfH, cy + halfH);
        g.draw(p);
        g.draw(new Line2D.Double(tipX, cy, tipX + len, cy));
    }

    private static void drawRightArrow(Graphics2D g, float tipX, float cy, float len, float halfH) {
        Path2D p = new Path2D.Double();
        p.moveTo(tipX - halfH, cy - halfH);
        p.lineTo(tipX, cy);
        p.lineTo(tipX - halfH, cy + halfH);
        g.draw(p);
        g.draw(new Line2D.Double(tipX - len, cy, tipX, cy));
    }

    private static void savePng(Path file, BufferedImage img) throws IOException {
        ImageIO.write(img, "PNG", file.toFile());
    }
}
