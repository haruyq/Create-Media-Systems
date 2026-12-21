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
 * Generates real-world faithful NeoForge OBJ meshes & high-resolution TrueType silkscreen textures
 * for 8 industry-standard guitar pedals spanning Delay, Reverb, Graphic EQ, Overdrive, Noise Gate,
 * Phaser, Fuzz, and Filter Distortion:
 *   1. digital_delay_pedal    (dd_8)     - BOSS DD-8 Digital Delay
 *   2. reverb_pedal           (rv_6)     - BOSS RV-6 Reverb
 *   3. graphic_eq_pedal       (ge_7)     - BOSS GE-7 Equalizer (8 real 3D interactive vertical sliders!)
 *   4. blues_driver_pedal     (bd_2)     - BOSS BD-2 Blues Driver
 *   5. noise_suppressor_pedal (ns_2)     - BOSS NS-2 Noise Suppressor
 *   6. phase_90_pedal         (phase_90) - MXR M101 Phase 90 (bespoke orange 1-knob enclosure + chrome stomp switch)
 *   7. big_muff_pedal         (big_muff) - Electro-Harmonix Nano Big Muff Pi (bespoke brushed steel + chrome stomp switch)
 *   8. rat_2_pedal            (rat_2)    - ProCo RAT 2 (bespoke matte-black steel + side rails + LED inside 'A' of RAT)
 *
 * Run from repository root:
 *   java tools/instruments/pedals/GenerateStandardPedals.java
 */
public final class GenerateStandardPedals {
    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path ASSETS = ROOT.resolve("src/main/resources/assets/create_media_systems");
    private static final String MOD_ID = "create_media_systems";
    private static final double Z_LAMP = 1.48;

    private static Font fontBold;
    private static Font fontCond;
    private static Font fontRegular;
    private static Font fontSerif;
    private static Font fontScript;

    private static final double[] GE7_SLIDER_X = {4.92, 5.72, 6.52, 7.32, 8.12, 8.92, 9.72, 10.95};
    private static final String[] GE7_LABELS = {"100", "200", "400", "800", "1.6k", "3.2k", "6.4k", "Level"};

    public static void main(String[] args) throws Exception {
        loadFonts();
        buildBossDd8();
        buildBossRv6();
        buildBossGe7();
        buildBossBd2();
        buildBossNs2();
        buildMxrPhase90();
        buildEhxBigMuff();
        buildProCoRat2();
        System.out.println("Generated all 8 real-world industry-standard pedal OBJ models, textures, blockstates, and item models.");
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
        fontSerif = loadTrueType(List.of(
                "C:/Windows/Fonts/georgia.ttf",
                "C:/Windows/Fonts/times.ttf",
                "C:/Windows/Fonts/segoeui.ttf"
        ), Font.PLAIN);
        fontScript = loadTrueType(List.of(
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
    // 1. BOSS DD-8 Digital Delay (dd_8)
    // =========================================================================

    private static void buildBossDd8() throws IOException {
        String id = "digital_delay_pedal", dir = "dd_8";
        Path modelsDir = ASSETS.resolve("models/block/compact_pedal/" + dir);
        Path texDir = ASSETS.resolve("textures/block/compact_pedal/" + dir);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        int bodyRgb = 0xE6E2D4;
        long seed = 601L;
        writeBossBaseTextures(texDir, bodyRgb, 0x1EB5EC, true, false, seed);
        savePng(texDir.resolve("controls.png"), drawDd8Controls(seed));
        savePng(texDir.resolve("tread.png"), drawDd8Tread(bodyRgb, seed));
        savePng(texDir.resolve("rubber.png"), drawRealBossRubberPad(seed + 41));

        Geometry body = bossBodyModel(false);
        Geometry tread = bossTreadModel();
        Geometry knob = bossKnobModel(5.19, 0.75, 6.82, false, true);
        Geometry checkOn = lensModel(8.0, Z_LAMP, 5.19, true);
        Geometry checkOff = lensModel(8.0, Z_LAMP, 5.19, false);

        Map<String, Geometry> parts = new LinkedHashMap<>();
        parts.put("body", body);
        parts.put("tread", tread);
        parts.put("knob", knob);
        parts.put("check_on", checkOn);
        parts.put("check_off", checkOff);

        Geometry inv = new Geometry();
        inv.extend(body, 0, 0, 0);
        inv.extend(tread, 0, 0, 0);
        inv.extend(checkOff, 0, 0, 0);
        double[][] ks = {{5.05, 50}, {7.02, 42}, {8.98, 58}, {10.95, 5}};
        for (double[] k : ks) inv.extend(knob, k[0] - 8.0, 2.95 - 8.0, 135.0 - 2.7 * k[1]);
        writePedalOutputs(id, dir, modelsDir, parts, inv);
    }

    private static BufferedImage drawDd8Controls(long seed) {
        int w = 512, h = 256;
        double x0 = 4.24, x1 = 11.76, z0 = 0.76, z1 = 5.39;
        BufferedImage img = noisy(w, h, 0x15161A, 3, seed + 21);
        Graphics2D g = initG2(img);
        g.setColor(new Color(0x3B3E44));
        g.setStroke(new BasicStroke(3f));
        g.draw(new RoundRectangle2D.Double(4, 4, w - 8, h - 8, 12, 12));

        Color white = new Color(0xF0F2F4);
        g.setColor(white);
        g.setFont(fontCond.deriveFont(Font.BOLD, 20f));
        drawCentered(g, "CHECK", w * 0.5f, 24);

        float cy = mapZ(2.95, z0, z1, h);
        double[] xs = {5.05, 7.02, 8.98};
        String[] labels = {"E.LEVEL", "FEEDBACK", "TIME"};
        for (int i = 0; i < 3; i++) {
            float cx = mapX(xs[i], x0, x1, w);
            g.setFont(fontCond.deriveFont(Font.BOLD, 20f));
            drawCentered(g, labels[i], cx, 66);
            g.fill(new Ellipse2D.Double(cx - 32, cy + 44, 7, 7));
            g.fill(new Ellipse2D.Double(cx + 25, cy + 44, 7, 7));
        }

        // Rightmost DD-8 multi-mode legends around knob 4
        float xMod = mapX(10.95, x0, x1, w);
        g.setFont(fontCond.deriveFont(Font.BOLD, 12f));
        drawRight(g, "LOOP", w - 16, 22);
        drawRight(g, "ANALOG", w - 22, 36);
        drawRight(g, "STANDARD", w - 34, 50);
        g.drawString("TAPE", xMod - 64, 64);
        g.drawString("WARM", xMod - 72, 78);

        g.setFont(fontCond.deriveFont(Font.BOLD, 11.5f));
        g.drawString("REVERSE", xMod - 98, h - 42);
        g.drawString("+RV", xMod - 52, h - 26);
        g.drawString("SHIM", xMod - 40, h - 12);
        g.drawString("MOD", xMod - 6, h - 42);
        g.drawString("WARP", xMod + 2, h - 26);
        drawRight(g, "GLT", w - 16, h - 12);

        g.setStroke(new BasicStroke(1.6f));
        g.draw(new Line2D.Double(xMod, 54, xMod, cy - 36));
        g.draw(new Line2D.Double(xMod + 22, 40, xMod + 22, cy - 28));
        g.draw(new Line2D.Double(xMod - 28, 66, xMod - 18, cy - 32));
        g.draw(new Line2D.Double(xMod - 50, h - 54, xMod - 34, cy + 20));
        g.draw(new Line2D.Double(xMod - 24, h - 38, xMod - 20, cy + 32));
        g.draw(new Line2D.Double(xMod + 26, h - 36, xMod + 22, cy + 28));

        // Bottom-left real DD-8 legend
        g.setFont(fontCond.deriveFont(Font.BOLD, 12.5f));
        g.setColor(new Color(0xD8DCE0));
        g.drawString("STOP LOOP: PRESS TWICE", 18, h - 36);
        g.drawString("SET TEMPO: HOLD", 18, h - 18);

        g.dispose();
        return img;
    }

    private static BufferedImage drawDd8Tread(int bodyRgb, long seed) {
        int w = 512, h = 512;
        BufferedImage img = noisy(w, h, bodyRgb, 6, seed + 31);
        Graphics2D g = initG2(img);
        Color blue = new Color(0x133A90);
        drawStereoBossJacks(g, bodyRgb, blue, "TEMPO/EXP");
        drawSingleTitle(g, "Digital Delay", "DD-8", w, 166, 208, blue, 48f);
        g.dispose();
        return img;
    }

    // =========================================================================
    // 2. BOSS RV-6 Reverb (rv_6)
    // =========================================================================

    private static void buildBossRv6() throws IOException {
        String id = "reverb_pedal", dir = "rv_6";
        Path modelsDir = ASSETS.resolve("models/block/compact_pedal/" + dir);
        Path texDir = ASSETS.resolve("textures/block/compact_pedal/" + dir);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        int bodyRgb = 0x373A3E;
        long seed = 602L;
        writeBossBaseTextures(texDir, bodyRgb, 0x1E2023, false, false, seed);
        savePng(texDir.resolve("controls.png"), drawRv6Controls(seed));
        savePng(texDir.resolve("tread.png"), drawRv6Tread(bodyRgb, seed));
        savePng(texDir.resolve("rubber.png"), drawRealBossRubberPad(seed + 41));

        Geometry body = bossBodyModel(false);
        Geometry tread = bossTreadModel();
        Geometry knob = bossKnobModel(5.19, 0.75, 6.82, false, false);
        Geometry checkOn = lensModel(8.0, Z_LAMP, 5.19, true);
        Geometry checkOff = lensModel(8.0, Z_LAMP, 5.19, false);

        Map<String, Geometry> parts = new LinkedHashMap<>();
        parts.put("body", body);
        parts.put("tread", tread);
        parts.put("knob", knob);
        parts.put("check_on", checkOn);
        parts.put("check_off", checkOff);

        Geometry inv = new Geometry();
        inv.extend(body, 0, 0, 0);
        inv.extend(tread, 0, 0, 0);
        inv.extend(checkOff, 0, 0, 0);
        double[][] ks = {{5.05, 45}, {7.02, 55}, {8.98, 55}, {10.95, 25}};
        for (double[] k : ks) inv.extend(knob, k[0] - 8.0, 2.95 - 8.0, 135.0 - 2.7 * k[1]);
        writePedalOutputs(id, dir, modelsDir, parts, inv);
    }

    private static BufferedImage drawRv6Controls(long seed) {
        int w = 512, h = 256;
        double x0 = 4.24, x1 = 11.76, z0 = 0.76, z1 = 5.39;
        // Iconic brushed titanium-silver control faceplate of the real BOSS RV-6!
        BufferedImage img = brushedSilver(w, h, 0xAAA7A0, seed + 21);
        Graphics2D g = initG2(img);
        g.setColor(new Color(0x4A4C50));
        g.setStroke(new BasicStroke(3.5f));
        g.draw(new RoundRectangle2D.Double(4, 4, w - 8, h - 8, 12, 12));

        Color ink = new Color(0x181A1D);
        g.setColor(ink);
        g.setFont(fontCond.deriveFont(Font.BOLD, 20f));
        drawCentered(g, "CHECK", w * 0.5f, 24);

        float cy = mapZ(2.95, z0, z1, h);
        double[] xs = {5.05, 7.02, 8.98};
        String[] labels = {"E.LEVEL", "TONE", "TIME"};
        for (int i = 0; i < 3; i++) {
            float cx = mapX(xs[i], x0, x1, w);
            g.setFont(fontCond.deriveFont(Font.BOLD, 21f));
            drawCentered(g, labels[i], cx, 66);
            g.fill(new Ellipse2D.Double(cx - 32, cy + 44, 7, 7));
            g.fill(new Ellipse2D.Double(cx + 25, cy + 44, 7, 7));
        }

        // RV-6 right mode selector silkscreen (MODULATE / SPRING / PLATE / HALL / ROOM / +DELAY / SHIMMER / DYNAMIC)
        float xMod = mapX(10.95, x0, x1, w);
        g.setFont(fontCond.deriveFont(Font.BOLD, 12.5f));
        drawRight(g, "MODULATE", w - 18, 22);
        drawRight(g, "SPRING", w - 34, 37);
        drawRight(g, "PLATE", w - 50, 52);
        g.drawString("HALL", xMod - 68, 66);
        g.drawString("ROOM", xMod - 76, 80);

        g.setFont(fontCond.deriveFont(Font.BOLD, 12f));
        g.drawString("+DELAY", xMod - 28, h - 46);
        g.drawString("SHIMMER", xMod - 38, h - 30);
        g.drawString("DYNAMIC", xMod - 48, h - 14);

        g.setStroke(new BasicStroke(1.8f));
        g.draw(new Line2D.Double(xMod - 6, 56, xMod - 6, cy - 36));
        g.draw(new Line2D.Double(xMod + 20, 41, xMod + 20, cy - 30));
        g.draw(new Line2D.Double(xMod + 38, 26, xMod + 38, cy - 18));
        g.draw(new Line2D.Double(xMod - 52, h - 22, xMod - 52, cy + 8));
        g.draw(new Line2D.Double(xMod - 52, cy + 8, xMod - 38, cy + 8));

        g.dispose();
        return img;
    }

    private static BufferedImage drawRv6Tread(int bodyRgb, long seed) {
        int w = 512, h = 512;
        BufferedImage img = noisy(w, h, bodyRgb, 8, seed + 31);
        Graphics2D g = initG2(img);
        Color silver = new Color(0xE8EAEF);
        drawStereoBossJacks(g, bodyRgb, silver, "EXP");
        drawSingleTitle(g, "Reverb", "RV-6", w, 166, 208, silver, 58f);
        g.dispose();
        return img;
    }

    // =========================================================================
    // 3. BOSS GE-7 Equalizer (ge_7) — 8 REAL 3D VERTICAL SLIDERS!
    // =========================================================================

    private static void buildBossGe7() throws IOException {
        String id = "graphic_eq_pedal", dir = "ge_7";
        Path modelsDir = ASSETS.resolve("models/block/compact_pedal/" + dir);
        Path texDir = ASSETS.resolve("textures/block/compact_pedal/" + dir);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        int bodyRgb = 0xBCB5AD;
        long seed = 603L;
        writeBossBaseTextures(texDir, bodyRgb, 0xECECE6, true, false, seed);
        savePng(texDir.resolve("slider_cap.png"), noisy(32, 32, 0xEAEAE2, 3, seed + 17));
        savePng(texDir.resolve("slider_groove.png"), noisy(16, 16, 0x3A3C40, 2, seed + 18));
        savePng(texDir.resolve("controls.png"), drawGe7Controls(seed));
        savePng(texDir.resolve("tread.png"), drawSimpleBossTread(bodyRgb, 0x16171A, "Equalizer", null, "GE-7", seed));
        savePng(texDir.resolve("rubber.png"), drawRealBossRubberPad(seed + 41));

        Geometry body = bossBodyModel(false);
        Geometry tread = bossTreadModel();
        Geometry slider = ge7SliderCapModel();
        // Real BOSS GE-7 LED sits upper-right between 6.4k and Level!
        Geometry checkOn = lensModel(10.35, 1.25, 5.19, true);
        Geometry checkOff = lensModel(10.35, 1.25, 5.19, false);

        Map<String, Geometry> parts = new LinkedHashMap<>();
        parts.put("body", body);
        parts.put("tread", tread);
        parts.put("knob", slider); // Slider cap loaded via standard knob slot!
        parts.put("check_on", checkOn);
        parts.put("check_off", checkOff);

        Geometry inv = new Geometry();
        inv.extend(body, 0, 0, 0);
        inv.extend(tread, 0, 0, 0);
        inv.extend(checkOff, 0, 0, 0);
        for (double sx : GE7_SLIDER_X) {
            inv.extend(slider, sx - 8.0, 3.30 - 8.0, 0);
        }
        writePedalOutputs(id, dir, modelsDir, parts, inv);
    }

    private static Geometry ge7SliderCapModel() {
        Geometry mesh = new Geometry();
        // Compact rounded pill-shaped white BOSS fader cap centered at (8, 0, 8), sitting on y=5.19..5.90
        deck(mesh, 7.72, 8.28, 7.66, 8.34, 0.22, new double[][]{
                {5.19, 0.08}, {5.30, 0.02}, {5.76, 0.0}, {5.90, 0.09}
        }, "slider_cap", "slider_cap");
        // Subtle dark tactile grip stripe across top center of slider
        mesh.face("slider_groove", new double[][]{
                {7.78, 5.906, 7.96}, {7.78, 5.906, 8.04}, {8.22, 5.906, 8.04}, {8.22, 5.906, 7.96}
        }, null);
        return mesh;
    }

    private static BufferedImage drawGe7Controls(long seed) {
        int w = 512, h = 256;
        double x0 = 4.24, x1 = 11.76, z0 = 0.76, z1 = 5.39;
        BufferedImage img = noisy(w, h, 0x151619, 3, seed + 21);
        Graphics2D g = initG2(img);

        g.setColor(new Color(0x46484E));
        g.setStroke(new BasicStroke(3f));
        g.draw(new RoundRectangle2D.Double(4, 4, w - 8, h - 8, 12, 12));

        Color white = new Color(0xEAECE8);
        float yTop = mapZ(2.20, z0, z1, h);
        float yMid = mapZ(3.30, z0, z1, h);
        float yBot = mapZ(4.40, z0, z1, h);

        // Draw scale numbers (+15 / 0 / -15) on far left
        g.setColor(white);
        g.setFont(fontCond.deriveFont(Font.BOLD, 14f));
        g.drawString("+15", 8, yTop + 5);
        g.drawString("0", 18, yMid + 5);
        g.drawString("-15", 8, yBot + 5);

        // Vertical divider line separating the 7 EQ bands from the Level slider!
        float divX = mapX(10.35, x0, x1, w);
        g.setStroke(new BasicStroke(2.2f));
        g.draw(new Line2D.Double(divX, yTop - 10, divX, yBot + 24));

        // 8 dark recessed vertical slider slots + white horizontal dB hash marks + top frequency labels
        for (int i = 0; i < GE7_SLIDER_X.length; i++) {
            float sx = mapX(GE7_SLIDER_X[i], x0, x1, w);

            // Top angled leader line & frequency label matching real GE-7
            g.setColor(white);
            g.setFont(fontCond.deriveFont(Font.BOLD, 15.5f));
            drawCentered(g, GE7_LABELS[i], sx + (i < 7 ? 4 : 0), 26);
            g.setStroke(new BasicStroke(1.6f));
            g.draw(new Line2D.Double(sx - 12, 31, sx + 14, 31));
            g.draw(new Line2D.Double(sx - 12, 31, sx, 44));

            // Horizontal scale tick bars between slots (5 levels: +15, +7.5, 0, -7.5, -15)
            for (int step = 0; step < 5; step++) {
                float ty = yTop + step * (yBot - yTop) / 4f;
                g.setColor(step == 2 ? white : new Color(0xA6AAA4));
                g.setStroke(new BasicStroke(step == 2 ? 2.2f : 1.5f));
                g.draw(new Line2D.Double(sx - 22, ty, sx + 22, ty));
            }

            // Deep black recessed fader track slot
            g.setColor(new Color(0x060708));
            g.fill(new RoundRectangle2D.Double(sx - 6, yTop - 16, 12, (yBot - yTop) + 32, 5, 5));
            g.setColor(new Color(0x2E3136));
            g.setStroke(new BasicStroke(1.4f));
            g.draw(new RoundRectangle2D.Double(sx - 6, yTop - 16, 12, (yBot - yTop) + 32, 5, 5));
        }

        // White scale dots on far right next to Level slider
        for (int step = 0; step < 5; step++) {
            float ty = yTop + step * (yBot - yTop) / 4f;
            g.setColor(white);
            g.fill(new Ellipse2D.Double(w - 18, ty - 2.5, 5, 5));
        }

        g.dispose();
        return img;
    }

    // =========================================================================
    // 4. BOSS BD-2 Blues Driver (bd_2)
    // =========================================================================

    private static void buildBossBd2() throws IOException {
        String id = "blues_driver_pedal", dir = "bd_2";
        Path modelsDir = ASSETS.resolve("models/block/compact_pedal/" + dir);
        Path texDir = ASSETS.resolve("textures/block/compact_pedal/" + dir);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        int bodyRgb = 0x165382;
        int goldInk = 0xF4A900;
        long seed = 604L;
        writeBossBaseTextures(texDir, bodyRgb, 0xCDB789, false, true, seed);
        savePng(texDir.resolve("controls.png"), drawBd2Controls(bodyRgb, goldInk, seed));
        savePng(texDir.resolve("tread.png"), drawSimpleBossTread(bodyRgb, goldInk, "Blues", "Driver", "BD-2", seed));
        savePng(texDir.resolve("rubber.png"), drawRealBossRubberPad(seed + 41));

        Geometry body = bossBodyModel(true);
        Geometry tread = bossTreadModel();
        Geometry knob = bossKnobModel(5.19, 0.94, 6.90, true, false);
        Geometry knobSmall = bossKnobModel(5.19, 0.70, 6.68, true, false);
        Geometry checkOn = lensModel(8.0, Z_LAMP, 5.19, true);
        Geometry checkOff = lensModel(8.0, Z_LAMP, 5.19, false);

        Map<String, Geometry> parts = new LinkedHashMap<>();
        parts.put("body", body);
        parts.put("tread", tread);
        parts.put("knob", knob);
        parts.put("knob_small", knobSmall);
        parts.put("check_on", checkOn);
        parts.put("check_off", checkOff);

        Geometry inv = new Geometry();
        inv.extend(body, 0, 0, 0);
        inv.extend(tread, 0, 0, 0);
        inv.extend(checkOff, 0, 0, 0);
        inv.extend(knob, 5.38 - 8.0, 2.42 - 8.0, 135.0 - 2.7 * 60);
        inv.extend(knobSmall, 8.00 - 8.0, 3.92 - 8.0, 135.0 - 2.7 * 55);
        inv.extend(knob, 10.62 - 8.0, 2.42 - 8.0, 135.0 - 2.7 * 50);
        writePedalOutputs(id, dir, modelsDir, parts, inv);
    }

    private static BufferedImage drawBd2Controls(int bodyRgb, int inkRgb, long seed) {
        int w = 512, h = 256;
        double x0 = 4.24, x1 = 11.76, z0 = 0.76, z1 = 5.39;
        BufferedImage img = noisy(w, h, bodyRgb, 6, seed + 21);
        Graphics2D g = initG2(img);
        Color ink = new Color(inkRgb);
        g.setColor(ink);
        g.setFont(fontCond.deriveFont(Font.BOLD, 19f));
        drawCentered(g, "CHECK", w * 0.5f, 24);

        // Outer large LEVEL & GAIN + 12 o'clock dots + bottom dots
        for (Object[] k : new Object[][]{{5.38, "LEVEL"}, {10.62, "GAIN"}}) {
            float cx = mapX((double) k[0], x0, x1, w);
            float cy = mapZ(2.42, z0, z1, h);
            g.fill(new Ellipse2D.Double(cx - 4.5, cy - 72, 9, 9));
            g.fill(new Ellipse2D.Double(cx - 56, cy + 56, 9, 9));
            g.fill(new Ellipse2D.Double(cx + 47, cy + 56, 9, 9));
            g.setFont(fontCond.deriveFont(Font.BOLD, 28f));
            drawCentered(g, (String) k[1], cx, cy + 98f);
        }
        // Center smaller TONE label above center knob
        float cxM = mapX(8.0, x0, x1, w), cyM = mapZ(3.92, z0, z1, h);
        g.setFont(fontCond.deriveFont(Font.BOLD, 25f));
        drawCentered(g, "TONE", cxM, cyM - 52f);

        g.dispose();
        return img;
    }

    // =========================================================================
    // 5. BOSS NS-2 Noise Suppressor (ns_2)
    // =========================================================================

    private static void buildBossNs2() throws IOException {
        String id = "noise_suppressor_pedal", dir = "ns_2";
        Path modelsDir = ASSETS.resolve("models/block/compact_pedal/" + dir);
        Path texDir = ASSETS.resolve("textures/block/compact_pedal/" + dir);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        int bodyRgb = 0xE8EAED;
        long seed = 605L;
        writeBossBaseTextures(texDir, bodyRgb, 0xF2F4F0, true, false, seed);
        savePng(texDir.resolve("controls.png"), drawNs2Controls(seed));
        savePng(texDir.resolve("tread.png"), drawNs2Tread(bodyRgb, seed));
        savePng(texDir.resolve("rubber.png"), drawRealBossRubberPad(seed + 41));

        Geometry body = bossBodyModel(false);
        Geometry tread = bossTreadModel();
        Geometry knob = bossKnobModel(5.19, 0.75, 6.82, false, true);
        Geometry checkOn = lensModel(8.0, Z_LAMP, 5.19, true);
        Geometry checkOff = lensModel(8.0, Z_LAMP, 5.19, false);

        Map<String, Geometry> parts = new LinkedHashMap<>();
        parts.put("body", body);
        parts.put("tread", tread);
        parts.put("knob", knob);
        parts.put("check_on", checkOn);
        parts.put("check_off", checkOff);

        Geometry inv = new Geometry();
        inv.extend(body, 0, 0, 0);
        inv.extend(tread, 0, 0, 0);
        inv.extend(checkOff, 0, 0, 0);
        double[][] ks = {{6.95, 35}, {8.95, 30}, {10.95, 15}};
        for (double[] k : ks) inv.extend(knob, k[0] - 8.0, 2.95 - 8.0, 135.0 - 2.7 * k[1]);
        writePedalOutputs(id, dir, modelsDir, parts, inv);
    }

    private static BufferedImage drawNs2Controls(long seed) {
        int w = 512, h = 256;
        double x0 = 4.24, x1 = 11.76, z0 = 0.76, z1 = 5.39;
        BufferedImage img = noisy(w, h, 0x222529, 3, seed + 21);
        Graphics2D g = initG2(img);
        g.setColor(new Color(0x4A4E55));
        g.setStroke(new BasicStroke(3f));
        g.draw(new RoundRectangle2D.Double(4, 4, w - 8, h - 8, 12, 12));

        Color white = new Color(0xF0F2F4);
        g.setColor(white);
        g.setFont(fontCond.deriveFont(Font.BOLD, 19f));
        drawCentered(g, "CHECK/MUTE", w * 0.5f + 22, 24);

        float cy = mapZ(2.95, z0, z1, h);

        // Iconic left-side REDUCTION indicator LED & label
        float xRed = mapX(5.05, x0, x1, w);
        g.setColor(new Color(0x6E1418));
        g.fill(new Ellipse2D.Double(xRed - 12, cy - 12, 24, 24));
        g.setColor(new Color(0xC62628));
        g.fill(new Ellipse2D.Double(xRed - 8, cy - 8, 16, 16));
        g.setColor(white);
        g.setStroke(new BasicStroke(2f));
        g.draw(new Line2D.Double(xRed, cy + 16, xRed, cy + 54));
        g.setFont(fontCond.deriveFont(Font.BOLD, 17f));
        drawCentered(g, "REDUCTION", xRed + 10, cy + 76);

        // 3 offset white-capped knobs: THRESHOLD, DECAY, MODE
        float xThr = mapX(6.95, x0, x1, w);
        float xDec = mapX(8.95, x0, x1, w);
        float xMod = mapX(10.95, x0, x1, w);
        g.setFont(fontCond.deriveFont(Font.BOLD, 18f));
        drawCentered(g, "THRESHOLD", xThr, 68);
        drawCentered(g, "DECAY", xDec, 68);
        drawCentered(g, "MODE", xMod, cy + 76);

        for (float kx : new float[]{xThr, xDec}) {
            g.fill(new Ellipse2D.Double(kx - 32, cy + 44, 7, 7));
            g.fill(new Ellipse2D.Double(kx + 25, cy + 44, 7, 7));
            g.setFont(fontCond.deriveFont(Font.BOLD, 14f));
            drawCentered(g, "MIN", kx - 28, cy + 68);
            drawCentered(g, "MAX", kx + 28, cy + 68);
        }

        // MODE top labels: REDUCTION / MUTE
        g.setFont(fontCond.deriveFont(Font.BOLD, 13f));
        drawRight(g, "REDUCTION", xMod + 2, 54);
        drawCentered(g, "MUTE", xMod + 10, 38);
        g.setStroke(new BasicStroke(1.8f));
        g.draw(new Line2D.Double(xMod - 22, 58, xMod - 22, cy - 30));
        g.draw(new Line2D.Double(xMod + 6, 42, xMod + 6, cy - 36));

        g.dispose();
        return img;
    }

    private static BufferedImage drawNs2Tread(int bodyRgb, long seed) {
        int w = 512, h = 512;
        BufferedImage img = noisy(w, h, bodyRgb, 5, seed + 31);
        Graphics2D g = initG2(img);
        Color ink = new Color(0x2A2E34);
        g.setColor(ink);
        g.setStroke(new BasicStroke(5.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        drawLeftArrow(g, 28, 32, 30, 12);
        drawLeftArrow(g, 28, 68, 30, 12);
        drawLeftArrow(g, 454, 32, 30, 12);
        drawLeftArrow(g, 454, 68, 30, 12);
        g.setFont(fontCond.deriveFont(Font.BOLD, 28f));
        g.drawString("OUTPUT", 68, 42);
        g.drawString("SEND", 68, 78);
        drawRight(g, "INPUT", 442, 42);
        drawRight(g, "RETURN", 442, 78);

        drawTwoLineTitle(g, "Noise", "Suppressor", "NS-2", w, 120, 160, 204, ink, 46f, 42f);
        g.dispose();
        return img;
    }

    // =========================================================================
    // 6. MXR M101 Phase 90 (phase_90) — BESPOKE SAFETY-ORANGE 1-KNOB BOX!
    // =========================================================================

    private static void buildMxrPhase90() throws IOException {
        String id = "phase_90_pedal", dir = "phase_90";
        Path modelsDir = ASSETS.resolve("models/block/compact_pedal/" + dir);
        Path texDir = ASSETS.resolve("textures/block/compact_pedal/" + dir);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        int mxrOrange = 0xF0661A;
        long seed = 606L;

        savePng(texDir.resolve("cast.png"), noisy(32, 32, mxrOrange, 9, seed + 1));
        savePng(texDir.resolve("seam.png"), noisy(16, 16, 0x9C3D0C, 3, seed + 2));
        savePng(texDir.resolve("black.png"), noisy(16, 16, 0x101113, 2, seed + 3));
        savePng(texDir.resolve("steel.png"), noisy(16, 16, 0xC8CED4, 7, seed + 4));
        savePng(texDir.resolve("washer.png"), noisy(16, 16, 0x868C92, 5, seed + 5));
        savePng(texDir.resolve("cap.png"), noisy(16, 16, 0x151618, 2, seed + 6));
        savePng(texDir.resolve("cap_edge.png"), noisy(16, 16, 0x2B2D31, 3, seed + 7));
        savePng(texDir.resolve("pointer.png"), noisy(16, 16, 0xF5F6F2, 1, seed + 8));
        savePng(texDir.resolve("lens_dark.png"), noisy(16, 16, 0x8C1418, 4, seed + 9));
        savePng(texDir.resolve("lens_dark_edge.png"), noisy(16, 16, 0x580C10, 4, seed + 10));
        savePng(texDir.resolve("lens_on.png"), noisy(16, 16, 0xFF3E30, 4, seed + 11));
        savePng(texDir.resolve("lens_on_edge.png"), noisy(16, 16, 0xCC1A18, 3, seed + 12));
        savePng(texDir.resolve("controls.png"), drawPhase90Faceplate(mxrOrange, seed));

        // Authentic compact MXR 1590B die-cast shell (4.65..11.35 x 1.15..14.65, height 3.85)
        Geometry body = new Geometry();
        deck(body, 4.74, 11.26, 1.24, 14.56, 0.42, new double[][]{{0.0, 0.12}, {0.18, 0.0}}, "black", "black");
        deck(body, 4.65, 11.35, 1.15, 14.65, 0.48, new double[][]{
                {0.16, 0.16}, {0.38, 0.03}, {0.60, 0.0}, {3.64, 0.0}, {3.85, 0.14}
        }, "cast", "controls");
        // Side 1/4" jacks (IN right +X, OUT left -X at z = 7.20)
        addSideJacks(body, 4.65, 11.35, 1.95, 7.20);
        addRearDcJack(body, 8.0, 1.95, 1.20);
        // Chrome hex mounting nut & threaded collar for the 3PDT stomp switch at (8.0, 10.85)
        addChromeStompCollar(body, 8.0, 3.85, 10.85);

        Geometry tread = chromeStompPlungerModel(8.0, 3.85, 10.85);
        // Single giant fluted MXR black knob (r = 1.58, height 3.85..5.65)
        Geometry knob = mxrGiantKnobModel(3.85, 1.58, 5.65);
        Geometry checkOn = lensModel(8.0, 8.55, 3.85, true);
        Geometry checkOff = lensModel(8.0, 8.55, 3.85, false);

        Map<String, Geometry> parts = new LinkedHashMap<>();
        parts.put("body", body);
        parts.put("tread", tread);
        parts.put("knob", knob);
        parts.put("check_on", checkOn);
        parts.put("check_off", checkOff);

        Geometry inv = new Geometry();
        inv.extend(body, 0, 0, 0);
        inv.extend(tread, 0, 0, 0);
        inv.extend(checkOff, 0, 0, 0);
        inv.extend(knob, 0, 3.65 - 8.0, 135.0 - 2.7 * 38);
        writePedalOutputs(id, dir, modelsDir, parts, inv);
    }

    private static BufferedImage drawPhase90Faceplate(int orangeRgb, long seed) {
        int w = 512, h = 1024;
        double z0 = 1.15, z1 = 14.65;
        BufferedImage img = noisy(w, h, orangeRgb, 9, seed + 21);
        Graphics2D g = initG2(img);

        Color black = new Color(0x141416);
        g.setColor(black);

        // SPEED label right below giant knob (knob center z=3.65, r=1.58 -> bottom ~5.23)
        float speedY = mapZ(5.82, z0, z1, h);
        g.setFont(fontBold.deriveFont(Font.BOLD, 34f));
        drawCentered(g, "SPEED", w * 0.5f, speedY);

        // Iconic MXR rounded-rectangle boxed block logo!
        float boxY = mapZ(6.35, z0, z1, h);
        float boxH = 108f;
        g.setStroke(new BasicStroke(11f));
        g.draw(new RoundRectangle2D.Double(110, boxY, w - 220, boxH, 34, 34));
        AffineTransform save = g.getTransform();
        g.translate(w * 0.5, boxY + 80);
        g.scale(1.24, 0.94);
        g.setFont(fontBold.deriveFont(Font.BOLD, 78f));
        drawCentered(g, "MXR", 0, 0);
        g.setTransform(save);

        // Vertical OUTPUT (left edge) & INPUT (right edge) around z = 7.20
        float jackY = mapZ(7.20, z0, z1, h);
        g.setFont(fontBold.deriveFont(Font.BOLD, 30f));
        AffineTransform leftT = g.getTransform();
        g.translate(52, jackY);
        g.rotate(-Math.PI / 2.0);
        drawCentered(g, "OUTPUT", 0, 0);
        g.setTransform(leftT);

        AffineTransform rightT = g.getTransform();
        g.translate(w - 52, jackY);
        g.rotate(Math.PI / 2.0);
        drawCentered(g, "INPUT", 0, 0);
        g.setTransform(rightT);

        // Iconic lowercase "phase 90" across bottom!
        float botY = mapZ(13.55, z0, z1, h);
        AffineTransform bSave = g.getTransform();
        g.translate(w * 0.5, botY);
        g.scale(1.10, 0.95);
        g.setFont(fontBold.deriveFont(Font.BOLD, 64f));
        drawCentered(g, "phase 90", 0, 0);
        g.setTransform(bSave);

        g.dispose();
        return img;
    }

    private static Geometry mxrGiantKnobModel(double baseY, double maxR, double topY) {
        Geometry mesh = new Geometry();
        double h = topY - baseY;
        roundPart(mesh, 8.0, 0.0, 8.0, "y", new Object[][]{
                {baseY, maxR * 0.96, "black"},
                {baseY + h * 0.14, maxR, "cap"},
                {baseY + h * 0.55, maxR * 0.94, "cap"},
                {baseY + h * 0.85, maxR * 0.84, "cap_edge"},
                {topY, maxR * 0.72, "cap"}
        }, 16, "cap", true, false); // 8-lobed classic MXR fluted silhouette!
        double y = topY + 0.008, half = 0.075;
        mesh.face("pointer", new double[][]{
                {8 - half, y, 8 - maxR * 0.68}, {8 - half, y, 8 - maxR * 0.08},
                {8 + half, y, 8 - maxR * 0.08}, {8 + half, y, 8 - maxR * 0.68}
        }, null);
        return mesh;
    }

    // =========================================================================
    // 7. Electro-Harmonix Nano Big Muff Pi (big_muff) — BRUSHED STEEL + RED/BLACK!
    // =========================================================================

    private static void buildEhxBigMuff() throws IOException {
        String id = "big_muff_pedal", dir = "big_muff";
        Path modelsDir = ASSETS.resolve("models/block/compact_pedal/" + dir);
        Path texDir = ASSETS.resolve("textures/block/compact_pedal/" + dir);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        int silverRgb = 0xC8CCD0;
        long seed = 607L;

        savePng(texDir.resolve("cast.png"), brushedSilver(64, 64, silverRgb, seed + 1));
        savePng(texDir.resolve("seam.png"), noisy(16, 16, 0x7A7E84, 3, seed + 2));
        savePng(texDir.resolve("black.png"), noisy(16, 16, 0x101113, 2, seed + 3));
        savePng(texDir.resolve("steel.png"), noisy(16, 16, 0xD2D6DC, 6, seed + 4));
        savePng(texDir.resolve("washer.png"), noisy(16, 16, 0x868C92, 5, seed + 5));
        savePng(texDir.resolve("cap.png"), noisy(16, 16, 0x17181B, 2, seed + 6));
        savePng(texDir.resolve("cap_edge.png"), noisy(16, 16, 0x2F3236, 3, seed + 7));
        savePng(texDir.resolve("pointer.png"), noisy(16, 16, 0xF4F5F2, 1, seed + 8));
        savePng(texDir.resolve("lens_dark.png"), noisy(16, 16, 0x8C1814, 4, seed + 9));
        savePng(texDir.resolve("lens_dark_edge.png"), noisy(16, 16, 0x58100C, 4, seed + 10));
        savePng(texDir.resolve("lens_on.png"), noisy(16, 16, 0xFF6228, 4, seed + 11));
        savePng(texDir.resolve("lens_on_edge.png"), noisy(16, 16, 0xD62618, 3, seed + 12));
        savePng(texDir.resolve("controls.png"), drawBigMuffFaceplate(seed));

        Geometry body = new Geometry();
        deck(body, 4.54, 11.46, 1.14, 14.66, 0.42, new double[][]{{0.0, 0.12}, {0.18, 0.0}}, "black", "black");
        deck(body, 4.45, 11.55, 1.05, 14.75, 0.50, new double[][]{
                {0.16, 0.16}, {0.38, 0.03}, {0.60, 0.0}, {3.74, 0.0}, {3.95, 0.14}
        }, "cast", "controls");
        addSideJacks(body, 4.45, 11.55, 2.00, 7.60);
        addRearDcJack(body, 8.0, 2.00, 1.10);
        addChromeStompCollar(body, 8.0, 3.95, 10.85);

        Geometry tread = chromeStompPlungerModel(8.0, 3.95, 10.85);
        Geometry knob = smoothBlackPointerKnob(3.95, 0.94, 5.60);
        // Authentic EHX LED sits to the right of the chrome footswitch!
        Geometry checkOn = lensModel(9.65, 10.85, 3.95, true);
        Geometry checkOff = lensModel(9.65, 10.85, 3.95, false);

        Map<String, Geometry> parts = new LinkedHashMap<>();
        parts.put("body", body);
        parts.put("tread", tread);
        parts.put("knob", knob);
        parts.put("check_on", checkOn);
        parts.put("check_off", checkOff);

        Geometry inv = new Geometry();
        inv.extend(body, 0, 0, 0);
        inv.extend(tread, 0, 0, 0);
        inv.extend(checkOff, 0, 0, 0);
        inv.extend(knob, 5.85 - 8.0, 2.75 - 8.0, 135.0 - 2.7 * 60);
        inv.extend(knob, 8.00 - 8.0, 4.75 - 8.0, 135.0 - 2.7 * 52);
        inv.extend(knob, 10.15 - 8.0, 2.75 - 8.0, 135.0 - 2.7 * 70);
        writePedalOutputs(id, dir, modelsDir, parts, inv);
    }

    private static BufferedImage drawBigMuffFaceplate(long seed) {
        int w = 512, h = 1024;
        double x0 = 4.45, x1 = 11.55, z0 = 1.05, z1 = 14.75;
        BufferedImage img = brushedSilver(w, h, 0xCACED2, seed + 21);
        Graphics2D g = initG2(img);

        Color black = new Color(0x101114);
        Color red = new Color(0xC61B20);

        // Jet-black lower half panel (matching Nano Big Muff Pi!)
        float splitY = mapZ(8.65, z0, z1, h);
        g.setColor(black);
        g.fill(new RoundRectangle2D.Double(32, splitY, w - 64, h - splitY - 34, 18, 18));

        // Thin black outer frame line wrapping upper brushed silver half
        g.setColor(black);
        g.setStroke(new BasicStroke(6f));
        g.draw(new RoundRectangle2D.Double(32, 32, w - 64, splitY - 12, 18, 18));

        // Erase side frame gaps behind AMP / INPUT labels
        g.setColor(new Color(0xCACED2));
        g.fillRect(24, (int) mapZ(6.75, z0, z1, h), 20, 128);
        g.fillRect(w - 44, (int) mapZ(6.75, z0, z1, h), 20, 128);

        // Top "9VDC" legend
        g.setColor(black);
        g.setFont(fontBold.deriveFont(Font.BOLD, 24f));
        drawCentered(g, "9VDC", w * 0.5f, 76);

        // Knob labels: VOL, SUSTAIN, TONE
        g.setFont(fontBold.deriveFont(Font.BOLD, 28f));
        drawCentered(g, "VOL", mapX(5.85, x0, x1, w), mapZ(4.15, z0, z1, h));
        drawCentered(g, "SUSTAIN", mapX(10.15, x0, x1, w), mapZ(4.15, z0, z1, h));
        drawCentered(g, "TONE", mapX(8.00, x0, x1, w), mapZ(6.15, z0, z1, h));

        // Red italic "Nano" script above BIG MUFF
        g.setColor(red);
        g.setFont(fontScript.deriveFont(Font.BOLD | Font.ITALIC, 44f));
        g.drawString("Nano", 64, mapZ(6.28, z0, z1, h));

        // Iconic CRIMSON-RED block banner + bold silver "BIG MUFF" typography!
        float bannerY = mapZ(6.50, z0, z1, h);
        g.setColor(red);
        g.fill(new RoundRectangle2D.Double(66, bannerY, w - 132, 114, 14, 14));
        g.setColor(new Color(0xDCDEE2));
        AffineTransform bmSave = g.getTransform();
        g.translate(w * 0.5, bannerY + 90);
        g.scale(0.84, 1.15);
        g.setFont(fontBold.deriveFont(Font.BOLD, 84f));
        drawCentered(g, "BIG MUFF", 0, 0);
        g.setTransform(bmSave);

        // Red dividing stripe + iconic circular silver medallion holding the bold red "π" symbol!
        g.setColor(red);
        g.setStroke(new BasicStroke(7f));
        g.draw(new Line2D.Double(32, splitY - 10, w - 32, splitY - 10));
        float piCx = mapX(9.30, x0, x1, w);
        float piCy = splitY + 14f;
        g.setColor(new Color(0xCACED2));
        g.fill(new Ellipse2D.Double(piCx - 66, piCy - 66, 132, 132));
        g.setColor(red);
        g.setStroke(new BasicStroke(6f));
        g.draw(new Ellipse2D.Double(piCx - 58, piCy - 58, 116, 116));
        drawBigPiSymbol(g, piCx, piCy, 34f, red);

        // Vertical AMP (left) & INPUT (right)
        g.setColor(black);
        g.setFont(fontBold.deriveFont(Font.BOLD, 24f));
        float jackY = mapZ(7.60, z0, z1, h);
        AffineTransform lt = g.getTransform();
        g.translate(36, jackY);
        g.rotate(-Math.PI / 2.0);
        drawCentered(g, "AMP", 0, 0);
        g.setTransform(lt);
        AffineTransform rt = g.getTransform();
        g.translate(w - 36, jackY);
        g.rotate(-Math.PI / 2.0);
        drawCentered(g, "INPUT", 0, 0);
        g.setTransform(rt);

        // Iconic silver "electro-harmonix / NEW YORK CITY, USA" on black lower panel!
        g.setColor(new Color(0xD2D6DC));
        g.setFont(fontSerif.deriveFont(Font.PLAIN, 48f));
        drawCentered(g, "electro-harmonix", w * 0.5f, h - 106);
        g.setFont(fontRegular.deriveFont(Font.BOLD, 22f));
        drawCentered(g, "NEW YORK CITY, USA", w * 0.5f, h - 66);

        g.dispose();
        return img;
    }

    /** Crisp vector Greek Pi symbol (zero missing-glyph risk!). */
    private static void drawBigPiSymbol(Graphics2D g, float cx, float cy, float s, Color color) {
        g.setColor(color);
        g.setStroke(new BasicStroke(12f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        // Gently waved top bar
        Path2D top = new Path2D.Double();
        top.moveTo(cx - s, cy - s * 0.45);
        top.curveTo(cx - s * 0.4, cy - s * 0.95, cx + s * 0.4, cy - s * 0.25, cx + s, cy - s * 0.65);
        g.draw(top);
        // Left & right sweeping legs
        Path2D left = new Path2D.Double();
        left.moveTo(cx - s * 0.40, cy - s * 0.55);
        left.quadTo(cx - s * 0.40, cy + s * 0.55, cx - s * 0.68, cy + s * 0.80);
        g.draw(left);
        Path2D right = new Path2D.Double();
        right.moveTo(cx + s * 0.36, cy - s * 0.50);
        right.quadTo(cx + s * 0.32, cy + s * 0.65, cx + s * 0.66, cy + s * 0.72);
        g.draw(right);
    }

    // =========================================================================
    // 8. ProCo RAT 2 (rat_2) — MATTE-BLACK STEEL BOX + LED INSIDE THE 'A' OF RAT!
    // =========================================================================

    private static void buildProCoRat2() throws IOException {
        String id = "rat_2_pedal", dir = "rat_2";
        Path modelsDir = ASSETS.resolve("models/block/compact_pedal/" + dir);
        Path texDir = ASSETS.resolve("textures/block/compact_pedal/" + dir);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        int ratBlack = 0x16171A;
        long seed = 608L;

        savePng(texDir.resolve("cast.png"), noisy(32, 32, ratBlack, 6, seed + 1));
        savePng(texDir.resolve("seam.png"), noisy(16, 16, 0x0C0D0F, 2, seed + 2));
        savePng(texDir.resolve("black.png"), noisy(16, 16, 0x0A0B0C, 2, seed + 3));
        savePng(texDir.resolve("steel.png"), noisy(16, 16, 0xCED4DA, 6, seed + 4));
        savePng(texDir.resolve("washer.png"), noisy(16, 16, 0x82888E, 5, seed + 5));
        savePng(texDir.resolve("cap.png"), noisy(16, 16, 0x1B1C20, 4, seed + 6));
        savePng(texDir.resolve("cap_edge.png"), noisy(16, 16, 0x35383E, 4, seed + 7));
        savePng(texDir.resolve("pointer.png"), noisy(16, 16, 0xE6E8E4, 1, seed + 8));
        savePng(texDir.resolve("lens_dark.png"), noisy(16, 16, 0x7A1614, 4, seed + 9));
        savePng(texDir.resolve("lens_dark_edge.png"), noisy(16, 16, 0x4E0E0C, 4, seed + 10));
        savePng(texDir.resolve("lens_on.png"), noisy(16, 16, 0xFF5632, 4, seed + 11));
        savePng(texDir.resolve("lens_on_edge.png"), noisy(16, 16, 0xD82818, 3, seed + 12));
        savePng(texDir.resolve("controls.png"), drawRat2Faceplate(seed));

        // Authentic boxy matte-black steel ProCo RAT 2 chassis with raised side guard walls!
        Geometry body = new Geometry();
        deck(body, 3.55, 12.45, 1.65, 14.15, 0.25, new double[][]{{0.0, 0.10}, {0.20, 0.0}}, "black", "black");
        deck(body, 3.40, 12.60, 1.50, 14.30, 0.26, new double[][]{
                {0.18, 0.10}, {0.38, 0.0}, {4.24, 0.0}, {4.35, 0.06}
        }, "cast", "controls");
        // Iconic raised steel side guard lips flanking left & right edges (exact rat2.jpg silhouette!)
        deck(body, 3.40, 3.74, 1.50, 14.30, 0.12, new double[][]{{4.30, 0.0}, {4.62, 0.04}}, "cast", "cast");
        deck(body, 12.26, 12.60, 1.50, 14.30, 0.12, new double[][]{{4.30, 0.0}, {4.62, 0.04}}, "cast", "cast");

        // Top/Rear-mounted 1/4" OUT (left x=5.80) & IN (right x=10.20) + center 9V DC jack!
        for (double jx : new double[]{5.80, 10.20}) {
            roundPart(body, jx, 2.30, 1.50, "-z", new Object[][]{
                    {-0.02, 0.56, "washer"}, {0.10, 0.60, "washer"}, {0.20, 0.54, "steel"},
                    {0.32, 0.47, "steel"}, {0.36, 0.38, "steel"}, {0.36, 0.28, "steel"},
                    {0.20, 0.28, "washer"}
            }, 16, "black", false, false);
        }
        addRearDcJack(body, 8.0, 2.30, 1.55);
        addChromeStompCollar(body, 8.0, 4.35, 11.40);

        Geometry tread = chromeStompPlungerModel(8.0, 4.35, 11.40);
        Geometry knob = smoothBlackPointerKnob(4.35, 0.88, 6.02);
        // Iconic ProCo RAT 2 red LED centered RIGHT INSIDE THE TRIANGLE OF THE 'A' IN "RAT"!
        Geometry checkOn = lensModel(8.0, 8.04, 4.35, true);
        Geometry checkOff = lensModel(8.0, 8.04, 4.35, false);

        Map<String, Geometry> parts = new LinkedHashMap<>();
        parts.put("body", body);
        parts.put("tread", tread);
        parts.put("knob", knob);
        parts.put("check_on", checkOn);
        parts.put("check_off", checkOff);

        Geometry inv = new Geometry();
        inv.extend(body, 0, 0, 0);
        inv.extend(tread, 0, 0, 0);
        inv.extend(checkOff, 0, 0, 0);
        inv.extend(knob, 5.30 - 8.0, 4.85 - 8.0, 135.0 - 2.7 * 65);
        inv.extend(knob, 8.00 - 8.0, 4.85 - 8.0, 135.0 - 2.7 * 45);
        inv.extend(knob, 10.70 - 8.0, 4.85 - 8.0, 135.0 - 2.7 * 60);
        writePedalOutputs(id, dir, modelsDir, parts, inv);
    }

    private static BufferedImage drawRat2Faceplate(long seed) {
        int w = 640, h = 896;
        double x0 = 3.40, x1 = 12.60, z0 = 1.50, z1 = 14.30;
        BufferedImage img = noisy(w, h, 0x131417, 5, seed + 21);
        Graphics2D g = initG2(img);

        Color white = new Color(0xF2F5F4);
        g.setColor(white);

        // 3 iconic white-bordered header boxes across top: DISTORTION | FILTER | VOLUME
        float boxX0 = mapX(4.02, x0, x1, w);
        float boxX1 = mapX(11.98, x0, x1, w);
        float boxW = boxX1 - boxX0;
        float boxY = mapZ(2.25, z0, z1, h);
        float boxH = 74f;
        g.setStroke(new BasicStroke(5.5f));
        g.draw(new RoundRectangle2D.Double(boxX0, boxY, boxW, boxH, 4, 4));
        g.draw(new Line2D.Double(boxX0 + boxW / 3f, boxY, boxX0 + boxW / 3f, boxY + boxH));
        g.draw(new Line2D.Double(boxX0 + boxW * 2f / 3f, boxY, boxX0 + boxW * 2f / 3f, boxY + boxH));

        g.setFont(fontCond.deriveFont(Font.BOLD, 30f));
        drawCentered(g, "DISTORTION", boxX0 + boxW / 6f, boxY + 49);
        drawCentered(g, "FILTER", boxX0 + boxW / 2f, boxY + 49);
        drawCentered(g, "VOLUME", boxX0 + boxW * 5f / 6f, boxY + 49);

        // 3 iconic ProCo white radial scale arcs around DISTORTION / FILTER / VOLUME!
        float knobY = mapZ(4.85, z0, z1, h);
        for (double kx : new double[]{5.30, 8.00, 10.70}) {
            float cx = mapX(kx, x0, x1, w);
            double rOut = 80.0, rIn = 52.0;
            g.setStroke(new BasicStroke(5.0f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(new Arc2D.Double(cx - rOut, knobY - rOut, rOut * 2, rOut * 2, -45, 270, Arc2D.OPEN));
            for (int t = 0; t <= 6; t++) {
                double rad = Math.toRadians(135.0 + t * 45.0);
                g.draw(new Line2D.Double(
                        cx + Math.cos(rad) * rIn, knobY + Math.sin(rad) * rIn,
                        cx + Math.cos(rad) * rOut, knobY + Math.sin(rad) * rOut));
            }
        }

        // Iconic white-bordered bold "R A T" centerpiece with 'A' centered right over LED at (8.00, 8.15)!
        float ratCy = mapZ(8.02, z0, z1, h);
        float rx0 = mapX(4.95, x0, x1, w), rx1 = mapX(11.05, x0, x1, w);
        g.setStroke(new BasicStroke(5.5f));
        g.draw(new RoundRectangle2D.Double(rx0, ratCy - 66, rx1 - rx0, 132, 4, 4));

        AffineTransform save = g.getTransform();
        g.translate(w * 0.5, ratCy + 42);
        g.scale(1.42, 1.02);
        g.setFont(fontBold.deriveFont(Font.BOLD, 114f));
        drawCentered(g, "R A T", 0, 0);
        g.setTransform(save);

        g.dispose();
        return img;
    }

    // =========================================================================
    // Shared BOSS & Stompbox Hardware Helpers
    // =========================================================================

    private static void writeBossBaseTextures(Path texDir, int bodyRgb, int knobTopRgb,
                                              boolean blackPointer, boolean spunMetal, long seed) throws IOException {
        savePng(texDir.resolve("cast.png"), noisy(32, 32, bodyRgb, 6, seed + 1));
        savePng(texDir.resolve("seam.png"), noisy(16, 16, shade(bodyRgb, 0.56f), 3, seed + 2));
        savePng(texDir.resolve("black.png"), noisy(16, 16, 0x0E0F12, 2, seed + 3));
        savePng(texDir.resolve("steel.png"), noisy(16, 16, 0xB2B9BF, 7, seed + 4));
        savePng(texDir.resolve("washer.png"), noisy(16, 16, 0x6A7076, 5, seed + 5));
        savePng(texDir.resolve("cap.png"), noisy(16, 16, 0x1B1D20, 3, seed + 6));
        savePng(texDir.resolve("cap_edge.png"), noisy(16, 16, 0x34373C, 4, seed + 7));
        savePng(texDir.resolve("pointer.png"), noisy(16, 16, blackPointer ? 0x15171A : 0xF0F2EE, 1, seed + 8));
        savePng(texDir.resolve("knob_top.png"), drawKnobTopDisc(knobTopRgb, spunMetal, blackPointer, seed + 14));
        savePng(texDir.resolve("lens_dark.png"), noisy(16, 16, 0x8C1418, 4, seed + 9));
        savePng(texDir.resolve("lens_dark_edge.png"), noisy(16, 16, 0x580C10, 4, seed + 10));
        savePng(texDir.resolve("lens_on.png"), noisy(16, 16, 0xFF4238, 4, seed + 11));
        savePng(texDir.resolve("lens_on_edge.png"), noisy(16, 16, 0xCC1A18, 3, seed + 12));
    }

    private static void drawStereoBossJacks(Graphics2D g, int bodyRgb, Color ink, String extraRightLabel) {
        g.setColor(ink);
        g.setStroke(new BasicStroke(5.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        // Left: ← OUTPUT [B] / ← OUTPUT [A] (MONO)
        drawLeftArrow(g, 24, 30, 28, 11);
        drawLeftArrow(g, 24, 66, 28, 11);
        g.setFont(fontCond.deriveFont(Font.BOLD, 25f));
        g.drawString("OUTPUT", 62, 39);
        g.drawString("OUTPUT", 62, 75);
        drawBadge(g, 164, 17, "B", ink, new Color(bodyRgb));
        drawBadge(g, 164, 53, "A", ink, new Color(bodyRgb));
        g.setColor(ink);
        g.setFont(fontCond.deriveFont(Font.BOLD, 16f));
        g.drawString("(MONO)", 62, 95);

        // Right: INPUT [B] ← / INPUT [A] (MONO) ← / extraRightLabel ←
        drawLeftArrow(g, 460, 30, 28, 11);
        drawLeftArrow(g, 460, 66, 28, 11);
        drawLeftArrow(g, 460, 106, 24, 9);
        g.setFont(fontCond.deriveFont(Font.BOLD, 25f));
        drawRight(g, "INPUT", 418, 39);
        drawRight(g, "INPUT", 418, 75);
        drawBadge(g, 424, 17, "B", ink, new Color(bodyRgb));
        drawBadge(g, 424, 53, "A", ink, new Color(bodyRgb));
        g.setColor(ink);
        g.setFont(fontCond.deriveFont(Font.BOLD, 16f));
        drawRight(g, "(MONO)", 418, 95);
        g.setFont(fontCond.deriveFont(Font.BOLD, 19f));
        drawRight(g, extraRightLabel, 450, 113);
    }

    private static void drawBadge(Graphics2D g, int x, int y, String letter, Color bg, Color fg) {
        g.setColor(bg);
        g.fill(new RoundRectangle2D.Double(x, y, 26, 26, 4, 4));
        g.setColor(fg);
        g.setFont(fontBold.deriveFont(Font.BOLD, 20f));
        drawCentered(g, letter, x + 13, y + 20);
    }

    private static BufferedImage drawSimpleBossTread(int bodyRgb, int inkRgb, String line1, String line2, String code, long seed) {
        int w = 512, h = 512;
        BufferedImage img = noisy(w, h, bodyRgb, 6, seed + 31);
        Graphics2D g = initG2(img);
        Color ink = new Color(inkRgb);
        g.setColor(ink);
        g.setStroke(new BasicStroke(6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        drawLeftArrow(g, 28, 36, 32, 14);
        drawLeftArrow(g, 452, 36, 32, 14);
        g.setFont(fontCond.deriveFont(Font.BOLD, 31f));
        g.drawString("OUTPUT", 72, 47);
        drawRight(g, "INPUT", 440, 47);
        if (line2 != null) {
            drawTwoLineTitle(g, line1, line2, code, w, 114, 158, 202, ink, 52f, 50f);
        } else {
            drawSingleTitle(g, line1, code, w, 146, 202, ink, 56f);
        }
        g.dispose();
        return img;
    }

    private static void drawSingleTitle(Graphics2D g, String title, String code, int w, float y1, float yCode, Color ink, float size) {
        g.setColor(ink);
        AffineTransform save = g.getTransform();
        g.setFont(fontBold.deriveFont(Font.BOLD, size));
        g.translate(w * 0.5, y1);
        g.scale(1.10, 0.92);
        drawCentered(g, title, 0, 0);
        g.setTransform(save);

        g.setFont(fontCond.deriveFont(Font.BOLD, 42f));
        drawRight(g, code, w - 42, yCode);
    }

    private static void drawTwoLineTitle(Graphics2D g, String l1, String l2, String code, int w,
                                         float y1, float y2, float yCode, Color ink, float s1, float s2) {
        g.setColor(ink);
        AffineTransform save = g.getTransform();
        g.setFont(fontBold.deriveFont(Font.BOLD, s1));
        g.translate(58, y1);
        g.scale(1.16, 0.90);
        g.drawString(l1, 0, 0);
        g.setTransform(save);

        g.setFont(fontBold.deriveFont(Font.BOLD, s2));
        g.translate(w - 44, y2);
        g.scale(1.10, 0.92);
        drawRight(g, l2, 0, 0);
        g.setTransform(save);

        g.setFont(fontCond.deriveFont(Font.BOLD, 38f));
        drawRight(g, code, w - 42, yCode);
    }

    private static BufferedImage drawRealBossRubberPad(long seed) {
        int w = 512, h = 256;
        BufferedImage img = noisy(w, h, 0x1A1C1E, 5, seed);
        Graphics2D g = initG2(img);

        g.setColor(new Color(0x0D0E10));
        g.setStroke(new BasicStroke(10f));
        g.draw(new RoundRectangle2D.Double(4, 4, w - 8, h - 8, 22, 22));
        g.setColor(new Color(0x2E3034));
        g.setStroke(new BasicStroke(2.5f));
        g.draw(new RoundRectangle2D.Double(12, 12, w - 24, h - 24, 16, 16));

        drawBossIcon(g, 94, 38, 52, new Color(0x090A0C), 3, 4);
        drawBossIcon(g, 94, 38, 52, new Color(0x393C40), -1, -1);
        drawBossIcon(g, 94, 38, 52, new Color(0x25272A), 0, 0);

        AffineTransform save = g.getTransform();
        g.setFont(fontBold.deriveFont(Font.BOLD, 66f));
        g.translate(298 + 4, 86 + 5);
        g.scale(1.36, 0.86);
        g.setColor(new Color(0x090A0B));
        drawCentered(g, "BOSS", 0, 0);
        g.setTransform(save);
        g.translate(298 - 2, 86 - 2);
        g.scale(1.36, 0.86);
        g.setColor(new Color(0x3B3E42));
        drawCentered(g, "BOSS", 0, 0);
        g.setTransform(save);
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

    private static BufferedImage drawKnobTopDisc(int rgb, boolean spunMetal, boolean matteColor, long seed) {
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
                if (spunMetal) {
                    double bow = Math.cos(2.0 * (ang - 0.65));
                    double rings = Math.sin(dist * 46.0) * 0.03;
                    shade = (float) (0.86 + 0.24 * bow + rings - 0.10 * dist * dist);
                } else if (matteColor) {
                    shade = (float) (0.98 - dx * 0.0018 - dy * 0.0018 - 0.08 * dist * dist);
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

    private static BufferedImage brushedSilver(int w, int h, int baseRgb, long seed) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Random rng = new Random(seed);
        int br = (baseRgb >> 16) & 255, bg = (baseRgb >> 8) & 255, bb = baseRgb & 255;
        for (int y = 0; y < h; y++) {
            int streak = rng.nextInt(9) - 4;
            for (int x = 0; x < w; x++) {
                int fine = rng.nextInt(5) - 2 + streak;
                int r = Math.clamp(br + fine, 0, 255);
                int g = Math.clamp(bg + fine, 0, 255);
                int b = Math.clamp(bb + fine, 0, 255);
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    // =========================================================================
    // 3D Hardware Geometry Builders
    // =========================================================================

    private static void addSideJacks(Geometry body, double xMin, double xMax, double y, double z) {
        for (double[] side : new double[][]{{xMin, -1}, {xMax, 1}}) {
            roundPart(body, side[0], y, z, side[1] > 0 ? "+x" : "-x", new Object[][]{
                    {-0.02, 0.56, "washer"}, {0.09, 0.60, "washer"}, {0.19, 0.54, "steel"},
                    {0.30, 0.47, "steel"}, {0.34, 0.38, "steel"}, {0.34, 0.28, "steel"},
                    {0.20, 0.28, "washer"}
            }, 16, "black", false, false);
        }
    }

    private static void addRearDcJack(Geometry body, double x, double y, double z) {
        roundPart(body, x, y, z, "-z", new Object[][]{
                {0.02, 0.42, "seam"}, {0.11, 0.36, "seam"},
                {0.14, 0.34, "washer"}, {0.14, 0.24, "washer"}, {0.09, 0.24, "black"}
        }, 16, "black", false, false);
        roundPart(body, x, y, z, "-z", new Object[][]{
                {0.086, 0.10, "washer"}, {0.138, 0.084, "washer"}
        }, 12, "washer", false, false);
    }

    /** 6-sided chrome hex mounting nut + threaded collar for MXR / EHX / ProCo 3PDT metal footswitches! */
    private static void addChromeStompCollar(Geometry body, double cx, double baseY, double cz) {
        // Washer ring
        roundPart(body, cx, 0.0, cz, "y", new Object[][]{
                {baseY, 1.04, "washer"}, {baseY + 0.09, 1.04, "steel"}
        }, 20, "steel", false, false);
        // Classic 6-sided chrome hex nut!
        roundPart(body, cx, 0.0, cz, "y", new Object[][]{
                {baseY + 0.08, 0.94, "steel"}, {baseY + 0.32, 0.92, "steel"}, {baseY + 0.38, 0.80, "washer"}
        }, 6, "washer", false, false);
        // Threaded barrel collar
        roundPart(body, cx, 0.0, cz, "y", new Object[][]{
                {baseY + 0.36, 0.68, "washer"}, {baseY + 0.56, 0.68, "steel"}
        }, 18, "black", false, false);
    }

    /** Moving chrome metal plunger cap (`tread.obj`) that depresses smoothly downward when stomped! */
    private static Geometry chromeStompPlungerModel(double cx, double baseY, double cz) {
        Geometry mesh = new Geometry();
        roundPart(mesh, cx, 0.0, cz, "y", new Object[][]{
                {baseY + 0.44, 0.58, "washer"},
                {baseY + 0.56, 0.60, "steel"},
                {baseY + 1.12, 0.60, "steel"},
                {baseY + 1.24, 0.52, "steel"}
        }, 24, "steel", false, false);
        return mesh;
    }

    private static Geometry smoothBlackPointerKnob(double baseY, double maxR, double topY) {
        Geometry mesh = new Geometry();
        double h = topY - baseY;
        roundPart(mesh, 8.0, 0.0, 8.0, "y", new Object[][]{
                {baseY, maxR, "black"},
                {baseY + h * 0.14, maxR * 0.98, "cap_edge"},
                {baseY + h * 0.78, maxR * 0.86, "cap"},
                {baseY + h * 0.94, maxR * 0.78, "cap_edge"},
                {topY, maxR * 0.72, "cap"}
        }, 32, "cap", false, false);
        double y = topY + 0.008, half = 0.055;
        mesh.face("pointer", new double[][]{
                {8 - half, y, 8 - maxR * 0.70}, {8 - half, y, 8 - maxR * 0.14},
                {8 + half, y, 8 - maxR * 0.14}, {8 + half, y, 8 - maxR * 0.70}
        }, null);
        return mesh;
    }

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
        addSideJacks(mesh, 4.10, 11.90, 2.39, 5.81);
        addRearDcJack(mesh, 8.0, 2.84, 0.63);
        roundPart(mesh, 8.0, 1.36, 15.01, "z", new Object[][]{
                {0.0, 0.44, "seam"}, {0.16, 0.43, "black"}, {0.43, 0.41, "black"}, {0.49, 0.34, "seam"}
        }, 32, "seam", true, false);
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

    private static Geometry bossKnobModel(double baseY, double maxR, double topY, boolean spunMetal, boolean matteColor) {
        Geometry mesh = new Geometry();
        double h = topY - baseY;
        double topR = matteColor ? maxR * 0.78 : (spunMetal ? maxR * 0.62 : maxR * 0.56);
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
        if (spunMetal) {
            double yTop = topY + 0.008;
            double ySkirt = baseY + h * 0.78;
            mesh.face("pointer", new double[][]{
                    {8 - half, ySkirt, 8 - maxR * 0.94},
                    {8 - half, yTop, 8 - topR * 0.96},
                    {8 + half, yTop, 8 - topR * 0.96},
                    {8 + half, ySkirt, 8 - maxR * 0.94}
            }, null);
        } else {
            double y = topY + 0.007;
            mesh.face("pointer", new double[][]{
                    {8 - half, y, 8 - topR * 0.96}, {8 - half, y, 8 - topR * 0.18},
                    {8 + half, y, 8 - topR * 0.18}, {8 + half, y, 8 - topR * 0.96}
            }, null);
        }
        return mesh;
    }

    private static Geometry lensModel(double xLamp, double zLamp, double baseY, boolean on) {
        Geometry mesh = new Geometry();
        String edge = on ? "lens_on_edge" : "lens_dark_edge";
        String cap = on ? "lens_on" : "lens_dark";
        roundPart(mesh, xLamp, 0.0, zLamp, "y", new Object[][]{
                {baseY, 0.26, "seam"}, {baseY + 0.045, 0.255, "seam"},
                {baseY + 0.13, 0.218, edge}, {baseY + 0.28, 0.20, edge}, {baseY + 0.35, 0.137, cap}
        }, 20, cap, false, false);
        return mesh;
    }

    // =========================================================================
    // Output Writer & OBJ/Math Primitives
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
            out.append("# Generated by tools/instruments/pedals/GenerateStandardPedals.java\n");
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
        for (int r = 0; r < rows.size() - 1; r++) strip(mesh, rows.get(r), rows.get(r + 1), sideMat, false);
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
                                  Object[][] rings, int segments, String capMat, boolean ribbed, boolean polarCapUv) {
        List<List<double[]>> rows = new ArrayList<>();
        boolean inverted = axis.equals("+x") || axis.equals("-x");
        int signX = axis.equals("+x") ? 1 : -1;

        for (int ri = 0; ri < rings.length; ri++) {
            Object[] ring = rings[ri];
            double h = ((Number) ring[0]).doubleValue();
            double rad = ((Number) ring[1]).doubleValue();
            boolean flute = ribbed && !(polarCapUv && ri == rings.length - 1);
            List<double[]> row = new ArrayList<>(segments);
            for (int i = 0; i < segments; i++) {
                double ang = 2.0 * Math.PI * i / segments;
                double r = rad - (flute && (i % 2 == 1) ? 0.055 : 0.0);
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

    private static void savePng(Path file, BufferedImage img) throws IOException {
        ImageIO.write(img, "PNG", file.toFile());
    }
}
