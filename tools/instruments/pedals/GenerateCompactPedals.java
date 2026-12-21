import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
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
 * Generates museum-grade BOSS-compact NeoForge OBJ meshes & high-resolution TrueType silkscreen textures
 * matching {@code tools/instruments/metal_zone/generate.py} for all 5 compact effectors:
 *   1. auto_wah_pedal        (aw_3) - Dynamic Wah AW-3 (crimson red)
 *   2. auto_tremolo_pedal    (tr_2) - Tremolo TR-2 (emerald green, 3-knob triangle)
 *   3. auto_chorus_pedal     (ch_1) - Super Chorus CH-1 (sky metallic blue)
 *   4. auto_compressor_pedal (cs_3) - Compression Sustainer CS-3 (cobalt navy blue)
 *   5. pedal_tuner           (tu_3) - Chromatic Tuner TU-3 (ivory white, glossy recessed OLED window)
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

    private record KnobDef(double x, double z, String topLabel, String leftMark, String rightMark, int defaultPos) {
    }

    private record PedalVariant(
            String id,
            String dir,
            String title,
            String code,
            int caseRgb,
            int deckRgb,
            int inkRgb,
            int treadInkRgb,
            int ledOnRgb,
            int ledOnEdgeRgb,
            int ledDarkRgb,
            int ledDarkEdgeRgb,
            boolean isTuner,
            List<KnobDef> knobs,
            long seed
    ) {
    }

    public static void main(String[] args) throws Exception {
        loadFonts();
        List<PedalVariant> variants = List.of(
                new PedalVariant(
                        "auto_wah_pedal", "aw_3", "Dynamic Wah", "AW-3",
                        0x942030, 0x222329, 0xF5E8EA, 0xF7E4E6,
                        0xFF4238, 0xCC1A18, 0x8C1418, 0x580C10,
                        false,
                        List.of(
                                new KnobDef(5.05, 2.95, "SENS", "MIN", "MAX", 65),
                                new KnobDef(7.02, 2.95, "RES", "MIN", "MAX", 55),
                                new KnobDef(8.98, 2.95, "DECAY", "FAST", "SLOW", 50),
                                new KnobDef(10.95, 2.95, "RANGE", "LOW", "HIGH", 60)
                        ), 401L
                ),
                new PedalVariant(
                        "auto_tremolo_pedal", "tr_2", "Tremolo", "TR-2",
                        0x1E6F49, 0x1A201E, 0xE2F6EA, 0xE6FAEE,
                        0xFF4238, 0xCC1A18, 0x8C1418, 0x580C10,
                        false,
                        List.of(
                                new KnobDef(5.30, 2.85, "RATE", "MIN", "MAX", 60),
                                new KnobDef(8.00, 3.85, "WAVE", "TRI", "SQR", 25),
                                new KnobDef(10.70, 2.85, "DEPTH", "MIN", "MAX", 70)
                        ), 402L
                ),
                new PedalVariant(
                        "auto_chorus_pedal", "ch_1", "Super Chorus", "CH-1",
                        0x2C7BC2, 0x1A212B, 0xE8F4FF, 0xECF6FF,
                        0x55C8FF, 0x1E8ED6, 0x164E75, 0x0E324D,
                        false,
                        List.of(
                                new KnobDef(5.05, 2.95, "E.LEVEL", "MIN", "MAX", 60),
                                new KnobDef(7.02, 2.95, "EQ", "LOW", "HIGH", 50),
                                new KnobDef(8.98, 2.95, "RATE", "MIN", "MAX", 52),
                                new KnobDef(10.95, 2.95, "DEPTH", "MIN", "MAX", 65)
                        ), 403L
                ),
                new PedalVariant(
                        "auto_compressor_pedal", "cs_3", "Compression", "CS-3",
                        0x214696, 0x171D2A, 0xE2EAFF, 0xE8F0FF,
                        0xFF4238, 0xCC1A18, 0x8C1418, 0x580C10,
                        false,
                        List.of(
                                new KnobDef(5.05, 2.95, "LEVEL", "MIN", "MAX", 55),
                                new KnobDef(7.02, 2.95, "TONE", "DARK", "BRT", 50),
                                new KnobDef(8.98, 2.95, "ATTACK", "FAST", "SLOW", 45),
                                new KnobDef(10.95, 2.95, "SUSTAIN", "MIN", "MAX", 65)
                        ), 404L
                ),
                new PedalVariant(
                        "pedal_tuner", "tu_3", "Chromatic Tuner", "TU-3",
                        0xE6E4DC, 0x0C0E13, 0xEAECEF, 0x22252D,
                        0x44FF77, 0x18BD48, 0x165E2B, 0x0D3B1B,
                        true,
                        List.of(), 405L
                )
        );

        for (PedalVariant v : variants) {
            buildVariant(v);
        }
        System.out.println("Generated all 5 BOSS-compact OBJ pedal models, silkscreen textures, blockstates, and item models.");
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

    private static void buildVariant(PedalVariant v) throws IOException {
        Path modelsDir = ASSETS.resolve("models/block/compact_pedal/" + v.dir);
        Path texDir = ASSETS.resolve("textures/block/compact_pedal/" + v.dir);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        // 1. Material textures (matching metal_zone tactile quality!)
        savePng(texDir.resolve("cast.png"), noisy(32, 32, v.caseRgb, 6, v.seed + 1));
        savePng(texDir.resolve("seam.png"), noisy(16, 16, shade(v.caseRgb, 0.45f), 3, v.seed + 2));
        savePng(texDir.resolve("black.png"), noisy(16, 16, 0x0D0E10, 2, v.seed + 3));
        savePng(texDir.resolve("steel.png"), noisy(16, 16, 0xA8B0B6, 7, v.seed + 4));
        savePng(texDir.resolve("washer.png"), noisy(16, 16, 0x62686E, 5, v.seed + 5));
        savePng(texDir.resolve("cap.png"), noisy(16, 16, 0x1F2124, 3, v.seed + 6));
        savePng(texDir.resolve("cap_edge.png"), noisy(16, 16, 0x33363A, 4, v.seed + 7));
        savePng(texDir.resolve("white_pointer.png"), noisy(16, 16, 0xE6E8E4, 1, v.seed + 8));
        savePng(texDir.resolve("lens_dark.png"), noisy(16, 16, v.ledDarkRgb, 4, v.seed + 9));
        savePng(texDir.resolve("lens_dark_edge.png"), noisy(16, 16, v.ledDarkEdgeRgb, 4, v.seed + 10));
        savePng(texDir.resolve("lens_on.png"), noisy(16, 16, v.ledOnRgb, 4, v.seed + 11));
        savePng(texDir.resolve("lens_on_edge.png"), noisy(16, 16, v.ledOnEdgeRgb, 3, v.seed + 12));

        // 2. High-resolution silkscreen faceplate, treadle, and embossed rubber pad PNGs (512px crisp TrueType!)
        savePng(texDir.resolve("controls.png"), drawControlsPanel(v));
        savePng(texDir.resolve("tread.png"), drawTreadPanel(v));
        savePng(texDir.resolve("rubber.png"), drawRubberPad(v));

        // 3. Exact BOSS-compact 3D OBJ parts (matching metal_zone/generate.py geometry & dimensions!)
        Geometry body = bodyModel();
        Geometry tread = treadModel();
        Geometry knob = knobModel();
        Geometry checkOn = lensModel(true);
        Geometry checkOff = lensModel(false);

        String texPrefix = MOD_ID + ":block/compact_pedal/" + v.dir + "/";
        String modelPrefix = MOD_ID + ":models/block/compact_pedal/" + v.dir + "/";
        String mtlName = v.dir + ".mtl";

        Map<String, Geometry> parts = new LinkedHashMap<>();
        parts.put("body", body);
        parts.put("tread", tread);
        parts.put("check_on", checkOn);
        parts.put("check_off", checkOff);
        if (!v.knobs.isEmpty()) {
            parts.put("knob", knob);
        }

        for (var e : parts.entrySet()) {
            e.getValue().write(modelsDir.resolve(e.getKey() + ".obj"), mtlName);
            Files.writeString(modelsDir.resolve(e.getKey() + ".json"),
                    objModelJson(modelPrefix + e.getKey() + ".obj", texPrefix + "cast", null), StandardCharsets.UTF_8);
        }

        // Combined inventory OBJ with knobs at factory default positions
        Geometry inventory = new Geometry();
        inventory.extend(body, 0, 0, 0);
        inventory.extend(tread, 0, 0, 0);
        inventory.extend(checkOff, 0, 0, 0);
        for (KnobDef k : v.knobs) {
            inventory.extend(knob, k.x - 8.0, k.z - 8.0, 135.0 - 2.7 * k.defaultPos);
        }
        inventory.write(modelsDir.resolve("inventory.obj"), mtlName);

        // MTL file listing every referenced material
        TreeSet<String> mats = new TreeSet<>();
        for (Geometry g : parts.values()) {
            for (Face f : g.faces) mats.add(f.material);
        }
        StringBuilder mtl = new StringBuilder();
        for (String m : mats) {
            mtl.append("newmtl ").append(m).append("\nKd 1.0 1.0 1.0\nmap_Kd ").append(texPrefix).append(m).append("\n\n");
        }
        Files.writeString(modelsDir.resolve(mtlName), mtl.toString().trim() + "\n", StandardCharsets.US_ASCII);

        // Blockstate (4 horizontal facings, identical to boss_mt_2.json!)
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
                """.formatted(MOD_ID, v.dir, MOD_ID, v.dir, MOD_ID, v.dir, MOD_ID, v.dir);
        Files.writeString(ASSETS.resolve("blockstates/" + v.id + ".json"), blockstate, StandardCharsets.UTF_8);

        // Baked NeoForge OBJ item model (identical display transforms to boss_mt_2.json!)
        Files.writeString(ASSETS.resolve("models/item/" + v.id + ".json"),
                objModelJson(modelPrefix + "inventory.obj", texPrefix + "cast", "minecraft:block/block"),
                StandardCharsets.UTF_8);
    }

    // =========================================================================
    // High-Resolution Silkscreen Artwork (512px crisp TrueType)
    // =========================================================================

    private static BufferedImage drawControlsPanel(PedalVariant v) {
        int w = 512, h = 256;
        // Control deck maps x in [4.24..11.76], z in [0.76..5.39]
        double x0 = 4.24, x1 = 11.76, z0 = 0.76, z1 = 5.39;
        BufferedImage img = noisy(w, h, v.deckRgb, 3, v.seed + 21);
        Graphics2D g = initG2(img);

        // Subtle satin sheen & hairline rounded bezel border
        g.setPaint(new GradientPaint(0, 0, new Color(255, 255, 255, 16), 0, h, new Color(0, 0, 0, 26)));
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(255, 255, 255, 58));
        g.setStroke(new BasicStroke(2.5f));
        g.draw(new RoundRectangle2D.Double(4, 4, w - 8, h - 8, 14, 14));

        Color ink = new Color(v.inkRgb);
        g.setColor(ink);
        g.setFont(fontCond.deriveFont(Font.BOLD, 20f));
        drawCentered(g, "CHECK", w * 0.5f, 24);

        if (v.isTuner) {
            // Glossy recessed tuner meter bezel markings around the live LED bar & note window
            g.setColor(new Color(8, 10, 14));
            g.fill(new RoundRectangle2D.Double(22, 58, w - 44, h - 76, 10, 10));
            g.setColor(new Color(85, 92, 108, 160));
            g.setStroke(new BasicStroke(2f));
            g.draw(new RoundRectangle2D.Double(22, 58, w - 44, h - 76, 10, 10));

            g.setColor(new Color(175, 182, 196));
            g.setFont(fontCond.deriveFont(Font.BOLD, 17f));
            g.drawString("FLAT  b", 36, 80);
            drawRight(g, "#  SHARP", w - 36, 80);
            // Crisp vector center-tune triangle
            Path2D tri = new Path2D.Double();
            tri.moveTo(w * 0.5 - 7, 68);
            tri.lineTo(w * 0.5 + 7, 68);
            tri.lineTo(w * 0.5, 79);
            tri.closePath();
            g.setColor(new Color(75, 240, 120));
            g.fill(tri);
            g.setColor(new Color(130, 138, 152));
            g.setFont(fontCond.deriveFont(Font.BOLD, 14f));
            drawCentered(g, "CHROMATIC · A = 440Hz", w * 0.5f, h - 26);
        } else {
            boolean triangle = v.knobs.size() == 3;
            for (KnobDef k : v.knobs) {
                float cx = mapX(k.x, x0, x1, w);
                float cy = mapZ(k.z, z0, z1, h);
                // Label cleanly above knob
                g.setColor(ink);
                g.setFont(fontCond.deriveFont(Font.BOLD, triangle ? 22f : 19f));
                drawCentered(g, k.topLabel, cx, cy - (triangle ? 54f : 52f));

                // Radial calibration tick dots around the 270° knob arc
                double rTick = triangle ? 44.0 : 39.0;
                for (int t = 0; t <= 10; t++) {
                    double rad = Math.toRadians(135.0 + t * 27.0);
                    double tx = cx + Math.cos(rad) * rTick;
                    double ty = cy + Math.sin(rad) * rTick;
                    double dotR = (t == 0 || t == 5 || t == 10) ? 2.8 : 1.7;
                    g.setColor(new Color(ink.getRed(), ink.getGreen(), ink.getBlue(), (t == 0 || t == 5 || t == 10) ? 235 : 150));
                    g.fill(new Ellipse2D.Double(tx - dotR, ty - dotR, dotR * 2, dotR * 2));
                }

                // Bottom-left and bottom-right range marks cleanly BELOW the dots
                g.setColor(ink);
                g.setFont(fontCond.deriveFont(Font.BOLD, 14f));
                float markOffX = triangle ? 33f : 27f;
                float markY = cy + (triangle ? 52f : 50f);
                drawCentered(g, k.leftMark, cx - markOffX, markY);
                drawCentered(g, k.rightMark, cx + markOffX, markY);
            }
        }

        g.dispose();
        return img;
    }

    private static BufferedImage drawTreadPanel(PedalVariant v) {
        int w = 512, h = 512;
        BufferedImage img = noisy(w, h, v.caseRgb, 6, v.seed + 31);
        Graphics2D g = initG2(img);

        Color ink = new Color(v.treadInkRgb);
        g.setColor(ink);
        g.setStroke(new BasicStroke(5.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

        // Left ← OUTPUT arrow & Right INPUT ← arrow (matching iconic BOSS MT-2 tread.png!)
        drawLeftArrow(g, 36, 36, 30, 14);
        drawLeftArrow(g, 452, 36, 30, 14);

        g.setFont(fontCond.deriveFont(Font.BOLD, 30f));
        g.drawString("OUTPUT", 78, 47);
        drawRight(g, "INPUT", 436, 47);

        // Subtle horizontal hairline divider
        g.setColor(new Color(ink.getRed(), ink.getGreen(), ink.getBlue(), 95));
        g.setStroke(new BasicStroke(2f));
        g.drawLine(32, 66, w - 32, 66);

        // Bold crisp model wordmark & model code (above the recessed rubber pad!)
        g.setColor(ink);
        float titleSize = v.title.length() > 13 ? 48f : 56f;
        g.setFont(fontBold.deriveFont(Font.BOLD, titleSize));
        drawCentered(g, v.title, w * 0.5f, 134);

        g.setFont(fontCond.deriveFont(Font.BOLD, 42f));
        drawRight(g, v.code, w - 42, 184);

        g.dispose();
        return img;
    }

    private static BufferedImage drawRubberPad(PedalVariant v) {
        int w = 512, h = 256;
        BufferedImage img = noisy(w, h, 0x181A1C, 5, v.seed + 41);
        Graphics2D g = initG2(img);

        // Outer beveled rubber frame
        g.setColor(new Color(0x0D0E10));
        g.setStroke(new BasicStroke(10f));
        g.draw(new RoundRectangle2D.Double(4, 4, w - 8, h - 8, 22, 22));
        g.setColor(new Color(0x2E3034));
        g.setStroke(new BasicStroke(2.5f));
        g.draw(new RoundRectangle2D.Double(12, 12, w - 24, h - 24, 16, 16));

        // Embossed brand wordmark (subtle shadow + top highlight, identical tactile look to metal_zone/rubber.png!)
        g.setFont(fontBold.deriveFont(Font.BOLD, 54f));
        g.setColor(new Color(0x0A0B0D));
        drawCentered(g, "CMS", w * 0.5f + 3, 76 + 4);
        g.setColor(new Color(0x36383E));
        drawCentered(g, "CMS", w * 0.5f - 1, 76 - 1);
        g.setColor(new Color(0x212327));
        drawCentered(g, "CMS", w * 0.5f, 76);

        // Molded horizontal anti-slip rubber grip grooves across lower half
        for (int row = 0; row < 6; row++) {
            int ry = 108 + row * 22;
            g.setColor(new Color(0x0C0D0F));
            g.fillRoundRect(34, ry, w - 68, 9, 4, 4);
            g.setColor(new Color(0x292B2F));
            g.fillRect(36, ry + 9, w - 72, 2);
        }

        g.dispose();
        return img;
    }

    // =========================================================================
    // Exact BOSS-Compact 3D Geometry (matching tools/instruments/metal_zone/generate.py)
    // =========================================================================

    private static Geometry bodyModel() {
        Geometry mesh = new Geometry();
        // Rubber base pad
        deck(mesh, 4.16, 11.84, 0.74, 15.05, 0.37, new double[][]{{0.0, 0.14}, {0.19, 0.0}}, "black", "black");
        // Die-cast lower chassis
        deck(mesh, 4.10, 11.90, 0.57, 15.25, 0.43, new double[][]{
                {0.16, 0.24}, {0.39, 0.04}, {0.58, 0.0}, {3.06, 0.0}, {3.31, 0.13}
        }, "cast", "cast");
        // Elevated rear control deck housing
        deck(mesh, 4.12, 11.88, 0.61, 5.46, 0.42, new double[][]{
                {3.20, 0.11}, {3.42, 0.0}, {4.96, 0.0}, {5.15, 0.13}
        }, "cast", "cast");
        // Silkscreened control panel top plate
        deck(mesh, 4.24, 11.76, 0.76, 5.39, 0.24, new double[][]{{5.125, 0.01}, {5.19, 0.0}}, "seam", "controls");
        // Recessed treadle hinge seam
        deck(mesh, 4.16, 11.84, 5.32, 14.97, 0.32, new double[][]{{3.285, 0.0}, {3.40, 0.11}}, "seam", "seam");
        // Left (OUT) & Right (IN) 1/4" chrome jack nuts
        for (double[] side : new double[][]{{4.10, -1}, {11.90, 1}}) {
            roundPart(mesh, side[0], 2.39, 5.81, side[1] > 0 ? "+x" : "-x", new Object[][]{
                    {-0.02, 0.58, "washer"}, {0.09, 0.61, "washer"}, {0.19, 0.56, "steel"},
                    {0.30, 0.49, "steel"}, {0.344, 0.40, "steel"}, {0.344, 0.30, "steel"},
                    {0.205, 0.30, "washer"}
            }, 16, "black", false);
        }
        // Rear 9V DC barrel jack + center pin
        roundPart(mesh, 8.0, 2.84, 0.63, "-z", new Object[][]{
                {0.02, 0.42, "seam"}, {0.11, 0.36, "seam"},
                {0.14, 0.34, "washer"}, {0.14, 0.24, "washer"}, {0.092, 0.24, "black"}
        }, 16, "black", false);
        roundPart(mesh, 8.0, 2.84, 0.63, "-z", new Object[][]{
                {0.086, 0.10, "washer"}, {0.138, 0.084, "washer"}
        }, 12, "washer", false);
        // Front knurled battery-compartment thumbscrew
        roundPart(mesh, 8.0, 1.36, 15.01, "z", new Object[][]{
                {0.0, 0.44, "seam"}, {0.16, 0.43, "black"}, {0.43, 0.41, "black"}, {0.49, 0.34, "seam"}
        }, 32, "seam", true);
        return mesh;
    }

    private static Geometry treadModel() {
        Geometry mesh = new Geometry();
        deck(mesh, 4.01, 11.99, 5.37, 15.01, 0.39, new double[][]{
                {3.39, 0.13}, {3.51, 0.0}, {3.73, 0.0}, {3.88, 0.12}
        }, "cast", "tread");
        deck(mesh, 4.21, 11.79, 9.56, 14.63, 0.26, new double[][]{
                {3.874, 0.11}, {3.915, 0.0}, {4.014, 0.07}
        }, "seam", "rubber");
        return mesh;
    }

    private static Geometry knobModel() {
        Geometry mesh = new Geometry();
        roundPart(mesh, 8.0, 0.0, 8.0, "y", new Object[][]{
                {5.19, 0.64, "black"}, {5.34, 0.74, "cap_edge"}, {5.45, 0.75, "seam"},
                {6.10, 0.73, "cap"}, {6.48, 0.64, "cap"}, {6.72, 0.52, "cap"}, {6.82, 0.41, "cap"}
        }, 36, "cap", true);
        // Crisp ivory pointer line pointing toward -Z (12 o'clock at rotation 0°)
        double y = 6.825, tip = -0.385, start = -0.16, half = 0.055;
        mesh.face("white_pointer", new double[][]{
                {8 - half, y, 8 + tip}, {8 - half, y, 8 + start}, {8 + half, y, 8 + start}, {8 + half, y, 8 + tip}
        }, null);
        return mesh;
    }

    private static Geometry lensModel(boolean on) {
        Geometry mesh = new Geometry();
        String edge = on ? "lens_on_edge" : "lens_dark_edge";
        String cap = on ? "lens_on" : "lens_dark";
        roundPart(mesh, 8.0, 0.0, Z_LAMP, "y", new Object[][]{
                {5.19, 0.26, "seam"}, {5.235, 0.255, "seam"},
                {5.32, 0.218, edge}, {5.47, 0.20, edge}, {5.54, 0.137, cap}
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
        List<List<double[]>> rows = new ArrayList<>();
        boolean inverted = axis.equals("+x") || axis.equals("-x");
        int signX = axis.equals("+x") ? 1 : -1;

        for (Object[] ring : rings) {
            double h = ((Number) ring[0]).doubleValue();
            double rad = ((Number) ring[1]).doubleValue();
            List<double[]> row = new ArrayList<>(segments);
            for (int i = 0; i < segments; i++) {
                double ang = 2.0 * Math.PI * i / segments;
                double r = rad - (ribbed && (i % 2 == 1) ? 0.045 : 0.0);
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
                double[] a = last.get(i);
                double[] b = last.get((i + 1) % segments);
                double[][] pts = inverted ? new double[][]{center, a, b} : new double[][]{center, b, a};
                mesh.face(capMat, pts, null);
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

    // =========================================================================
    // Image Helpers
    // =========================================================================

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

    private static void savePng(Path file, BufferedImage img) throws IOException {
        ImageIO.write(img, "PNG", file.toFile());
    }
}
