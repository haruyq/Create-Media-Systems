import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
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
 * Generates museum-grade NeoForge OBJ meshes, crisp high-resolution silkscreen PNG textures,
 * MTL definitions, blockstates, and inventory item models for all 3 CMS Isolated Power Supplies:
 *   1. power_supply_small  (oj_5)  - Stryvolt OJ-5 Mini Power Supply (5-out cobalt blue aluminum)
 *   2. power_supply        (va_08) - Vitalsound VA-08 Mk-II (8-out crimson red brushed aluminum)
 *   3. power_supply_large  (pp_12) - Voodoobox PP-12 Pro (12-out matte black & gold touring brick)
 *
 * Run from repository root:
 *   java tools/instruments/power_supplies/GeneratePowerSupplies.java
 */
public final class GeneratePowerSupplies {
    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path ASSETS = ROOT.resolve("src/main/resources/assets/create_media_systems");
    private static final String MOD_ID = "create_media_systems";

    private static final double[] OJ5_FRONT_X = {4.60, 6.30, 8.00, 9.70, 11.40};
    private static final double[] VA08_FRONT_X = {2.80, 4.28, 5.76, 7.24, 8.72, 10.20, 11.68, 13.16};
    private static final double[] PP12_FRONT_X = {1.75, 3.535, 5.32, 7.105, 8.89, 10.675, 12.46, 14.245};
    private static final double[] PP12_REAR_X = {2.10, 4.10, 6.10, 8.10};

    private static Font fontBold;
    private static Font fontRegular;
    private static Font fontCond;
    private static Font fontMono;

    public static void main(String[] args) throws Exception {
        loadFonts();
        buildOj5();
        buildVa08();
        buildPp12();
        System.out.println("Generated all 3 power supply OBJ models, silkscreen textures, blockstates, and item models.");
    }

    private static void loadFonts() {
        fontBold = loadTrueType(List.of(
                "C:/Windows/Fonts/segoeuib.ttf",
                "C:/Windows/Fonts/arialbd.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
        ), Font.BOLD);
        fontRegular = loadTrueType(List.of(
                "C:/Windows/Fonts/segoeui.ttf",
                "C:/Windows/Fonts/arial.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
        ), Font.PLAIN);
        fontCond = loadTrueType(List.of(
                "C:/Windows/Fonts/bahnschrift.ttf",
                "C:/Windows/Fonts/segoeuib.ttf",
                "C:/Windows/Fonts/arialbd.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
        ), Font.BOLD);
        fontMono = loadTrueType(List.of(
                "C:/Windows/Fonts/consolab.ttf",
                "C:/Windows/Fonts/segoeuib.ttf",
                "/usr/share/fonts/truetype/dejavu/DejaVuSansMono-Bold.ttf"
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

    private static Font derive(Font base, float size, int style) {
        return base.deriveFont(style, size);
    }

    // =========================================================================
    // 1. SMALL: Stryvolt OJ-5 (Cobalt Blue Anodized Aluminum, 5 Isolated Outputs)
    // =========================================================================
    private static void buildOj5() throws IOException {
        String variant = "oj_5";
        String blockId = "power_supply_small";
        Path modelsDir = ASSETS.resolve("models/block/power_supply/" + variant);
        Path texDir = ASSETS.resolve("textures/block/power_supply/" + variant);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        double x0 = 3.20, x1 = 12.80, z0 = 4.80, z1 = 11.20, h = 2.20;
        double capT = 0.24;

        // Shared small material swatches
        savePng(texDir.resolve("chassis.png"), brushedMetal(64, 64, 0x1D5FA8, 12, 4, 101));
        savePng(texDir.resolve("endcap.png"), powderCoat(32, 32, 0x262A32, 6, 102));
        savePng(texDir.resolve("faceplate.png"), powderCoat(32, 32, 0x181B21, 4, 103));
        savePng(texDir.resolve("rubber.png"), powderCoat(16, 16, 0x141619, 3, 104));
        savePng(texDir.resolve("steel.png"), brushedMetal(32, 32, 0xB8C2CC, 10, 5, 105));
        savePng(texDir.resolve("dark_metal.png"), powderCoat(16, 16, 0x2D323A, 4, 106));
        savePng(texDir.resolve("black.png"), powderCoat(16, 16, 0x0B0C0E, 2, 107));
        savePng(texDir.resolve("led_green.png"), solidGlow(16, 16, 0x4CFF88, 0x1CC958));
        savePng(texDir.resolve("led_green_rim.png"), solidGlow(16, 16, 0x1EC85B, 0x109641));

        // High-res Top Silkscreen (512 x 340, maps exactly to [x0+capT .. x1-capT] x [z0 .. z1])
        double topX0 = x0 + capT, topX1 = x1 - capT;
        savePng(texDir.resolve("top.png"), drawOj5Top(512, 340, topX0, topX1, z0, z1));
        // Front & Back recessed silkscreen faceplates
        double fpX0 = x0 + 0.45, fpX1 = x1 - 0.45, fpY0 = 0.36, fpY1 = h - 0.24;
        savePng(texDir.resolve("front.png"), drawOj5Front(512, 128, fpX0, fpX1, fpY0, fpY1));
        savePng(texDir.resolve("back.png"), drawOj5Back(512, 128, fpX0, fpX1, fpY0, fpY1));

        // 3D Geometry: body + emissive leds
        Geometry body = new Geometry();
        Geometry leds = new Geometry();

        // 4 sleek low-profile rubber feet
        addRubberFeet(body, x0 + 0.55, x1 - 0.55, z0 + 0.50, z1 - 0.50, 0.0, 0.12, 0.48);

        // Main extruded cobalt blue anodized shell
        deck(body, topX0, topX1, z0, z1, 0.22, new double[][]{
                {0.10, 0.14}, {0.26, 0.02}, {0.42, 0.0}, {h - 0.16, 0.0}, {h, 0.10}
        }, "chassis", "top", "chassis");

        // Bolted charcoal anodized aluminum end-caps on -X and +X
        deck(body, x0, topX0 + 0.02, z0 + 0.06, z1 - 0.06, 0.16, new double[][]{
                {0.12, 0.06}, {0.24, 0.0}, {h - 0.14, 0.0}, {h - 0.03, 0.06}
        }, "endcap", "endcap", "endcap");
        deck(body, topX1 - 0.02, x1, z0 + 0.06, z1 - 0.06, 0.16, new double[][]{
                {0.12, 0.06}, {0.24, 0.0}, {h - 0.14, 0.0}, {h - 0.03, 0.06}
        }, "endcap", "endcap", "endcap");

        // 4 stainless socket-head screws (2 per end-cap)
        for (double sz : new double[]{z0 + 1.05, z1 - 1.05}) {
            addHexBoltSide(body, x0, 1.12, sz, -1, 0.24);
            addHexBoltSide(body, x1, 1.12, sz, +1, 0.24);
        }

        // Front & Back dark recessed faceplate strips with crisp silkscreen
        addFrontPlate(body, fpX0, fpX1, fpY0, fpY1, z1, 0.025, "front", "faceplate");
        addBackPlate(body, fpX0, fpX1, fpY0, fpY1, z0, 0.025, "back", "faceplate");

        // 5 Front DC Output Barrel Jacks (exact match to PedalRegistry!) + 5 Top Emerald LEDs
        for (double jx : OJ5_FRONT_X) {
            addDcJack(body, jx, 1.05, z1 + 0.025, +1);
            addTopLed(body, leds, jx, h, z1 - 0.68, 0.16, "led_green", "led_green_rim");
        }
        // Rear 24V IN & 24V THRU expansion jacks + rear power status LED
        addDcJack(body, 5.20, 1.05, z0 - 0.025, -1);
        addDcJack(body, 7.20, 1.05, z0 - 0.025, -1);
        addTopLed(body, leds, 11.40, h, z0 + 0.65, 0.16, "led_green", "led_green_rim");

        writeVariantOutputs(variant, blockId, modelsDir, body, leds, 1.16, 3.0);
    }

    private static BufferedImage drawOj5Top(int w, int h, double x0, double x1, double z0, double z1) {
        BufferedImage img = brushedMetal(w, h, 0x1D5FA8, 14, 4, 111);
        Graphics2D g = initG2(img);

        // Subtle machined top chamfer highlight & hairline frame
        g.setColor(new Color(255, 255, 255, 34));
        g.setStroke(new BasicStroke(2f));
        g.draw(new RoundRectangle2D.Double(6, 6, w - 12, h - 12, 16, 16));

        // Subtle cobalt vertical sheen band
        g.setPaint(new GradientPaint(0, 0, new Color(110, 185, 255, 26), 0, h, new Color(8, 25, 55, 42)));
        g.fillRect(0, 0, w, h);

        // Rear labels: 24V IN & 24V THRU aligned with x=5.20, 7.20
        g.setColor(new Color(225, 238, 252, 225));
        g.setFont(derive(fontCond, 15f, Font.BOLD));
        drawUpArrow(g, mapX(5.20, x0, x1, w), 11, 5);
        drawUpArrow(g, mapX(7.20, x0, x1, w), 11, 5);
        drawCentered(g, "24V IN", mapX(5.20, x0, x1, w), 36);
        drawCentered(g, "24V THRU", mapX(7.20, x0, x1, w), 36);
        float pwrX = mapX(11.40, x0, x1, w);
        float pwrY = mapZ(z0 + 0.65, z0, z1, h);
        g.setColor(new Color(255, 255, 255, 130));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new Ellipse2D.Double(pwrX - 11, pwrY - 11, 22, 22));
        g.setColor(new Color(225, 238, 252, 225));
        g.setFont(derive(fontCond, 12f, Font.BOLD));
        drawCentered(g, "PWR", pwrX, pwrY + 25);

        // Crisp Strymon-homage minimalist brand block
        g.setColor(new Color(245, 249, 255));
        g.setFont(derive(fontBold, 44f, Font.BOLD));
        g.drawString("stryvolt", 34, 134);

        // Sleek badge for OJ-5
        g.setColor(new Color(245, 249, 255, 235));
        g.fill(new RoundRectangle2D.Double(342, 92, 134, 52, 10, 10));
        g.setColor(new Color(0x164984));
        g.setFont(derive(fontCond, 36f, Font.BOLD));
        drawCentered(g, "OJ-5", 342 + 67, 131);

        // Subtitle & polarity emblem
        g.setColor(new Color(216, 234, 252, 220));
        g.setFont(derive(fontCond, 15f, Font.BOLD));
        g.drawString("HIGH CURRENT ISOLATED DC POWER", 36, 164);
        drawPolaritySymbol(g, 412, 158, 1.05f, new Color(225, 238, 252));

        // Horizontal crisp divider line
        g.setColor(new Color(255, 255, 255, 135));
        g.setStroke(new BasicStroke(2f));
        g.drawLine(24, 186, w - 24, 186);

        // Aligned per-output silkscreen directly above the 5 jacks & LEDs
        for (int i = 0; i < OJ5_FRONT_X.length; i++) {
            float cx = mapX(OJ5_FRONT_X[i], x0, x1, w);
            // Vertical subtle column tick
            g.setColor(new Color(255, 255, 255, 65));
            g.setStroke(new BasicStroke(1.5f));
            g.drawLine(Math.round(cx), 186, Math.round(cx), 202);

            g.setColor(new Color(245, 250, 255));
            g.setFont(derive(fontCond, 24f, Font.BOLD));
            drawCentered(g, String.valueOf(i + 1), cx, 226);

            g.setColor(new Color(205, 228, 250));
            g.setFont(derive(fontCond, 13f, Font.BOLD));
            drawCentered(g, "9V DC", cx, 246);
            drawCentered(g, "500mA", cx, 262);

            // Subtle silkscreen ring around the 3D LED position
            float ledY = mapZ(z1 - 0.68, z0, z1, h);
            g.setColor(new Color(255, 255, 255, 120));
            g.setStroke(new BasicStroke(1.5f));
            g.draw(new Ellipse2D.Double(cx - 12, ledY - 12, 24, 24));
        }

        g.dispose();
        return img;
    }

    private static BufferedImage drawOj5Front(int w, int h, double x0, double x1, double y0, double y1) {
        BufferedImage img = powderCoat(w, h, 0x16191F, 4, 112);
        Graphics2D g = initG2(img);
        g.setColor(new Color(140, 175, 215, 70));
        g.setStroke(new BasicStroke(2f));
        g.drawRect(2, 2, w - 5, h - 5);

        g.setColor(new Color(230, 238, 248));
        for (int i = 0; i < OJ5_FRONT_X.length; i++) {
            float cx = mapX(OJ5_FRONT_X[i], x0, x1, w);
            g.setFont(derive(fontCond, 17f, Font.BOLD));
            drawCentered(g, "OUT " + (i + 1), cx, 24);
            g.setFont(derive(fontCond, 13f, Font.BOLD));
            g.setColor(new Color(155, 195, 235));
            drawCentered(g, "9V 500mA", cx, h - 10);
            g.setColor(new Color(230, 238, 248));
        }
        g.dispose();
        return img;
    }

    private static BufferedImage drawOj5Back(int w, int h, double x0, double x1, double y0, double y1) {
        BufferedImage img = powderCoat(w, h, 0x16191F, 4, 113);
        Graphics2D g = initG2(img);
        g.setColor(new Color(140, 175, 215, 70));
        g.setStroke(new BasicStroke(2f));
        g.drawRect(2, 2, w - 5, h - 5);

        // Remember back face maps x1 -> u=0 (left) and x0 -> u=1 (right)!
        float inX = mapBackX(5.20, x0, x1, w);
        float thruX = mapBackX(7.20, x0, x1, w);
        g.setColor(new Color(235, 242, 250));
        g.setFont(derive(fontCond, 16f, Font.BOLD));
        drawCentered(g, "24V IN", inX, 24);
        drawCentered(g, "24V THRU", thruX, 24);

        g.setColor(new Color(165, 192, 222));
        g.setFont(derive(fontCond, 14f, Font.BOLD));
        g.drawString("STRYVOLT OJ-5", 22, 48);
        g.setFont(derive(fontRegular, 12f, Font.PLAIN));
        g.drawString("ISOLATED 5x9V · 24W MAX", 22, 72);
        drawPolaritySymbol(g, 68, 98, 0.9f, new Color(210, 225, 240));

        g.dispose();
        return img;
    }

    // =========================================================================
    // 2. MEDIUM: Vitalsound VA-08 Mk-II (Crimson Red Brushed Aluminum, 8 Outputs)
    // =========================================================================
    private static void buildVa08() throws IOException {
        String variant = "va_08";
        String blockId = "power_supply";
        Path modelsDir = ASSETS.resolve("models/block/power_supply/" + variant);
        Path texDir = ASSETS.resolve("textures/block/power_supply/" + variant);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        double x0 = 1.80, x1 = 14.20, z0 = 4.20, z1 = 11.80, h = 2.85;
        double capT = 0.28;

        savePng(texDir.resolve("chassis.png"), brushedMetal(64, 64, 0xA81D26, 15, 4, 201));
        savePng(texDir.resolve("endcap.png"), powderCoat(32, 32, 0x1D1F25, 6, 202));
        savePng(texDir.resolve("faceplate.png"), powderCoat(32, 32, 0x15171C, 4, 203));
        savePng(texDir.resolve("rubber.png"), powderCoat(16, 16, 0x131417, 3, 204));
        savePng(texDir.resolve("steel.png"), brushedMetal(32, 32, 0xC2C8CE, 10, 5, 205));
        savePng(texDir.resolve("dark_metal.png"), powderCoat(16, 16, 0x2C3038, 4, 206));
        savePng(texDir.resolve("black.png"), powderCoat(16, 16, 0x0B0C0E, 2, 207));
        savePng(texDir.resolve("switch_cap.png"), powderCoat(16, 16, 0x262930, 5, 208));
        savePng(texDir.resolve("led_green.png"), solidGlow(16, 16, 0x4BFF84, 0x1EC854));
        savePng(texDir.resolve("led_green_rim.png"), solidGlow(16, 16, 0x1EC854, 0x118D3A));
        savePng(texDir.resolve("led_cyan.png"), solidGlow(16, 16, 0x5CE6FF, 0x1CA8DB));
        savePng(texDir.resolve("led_cyan_rim.png"), solidGlow(16, 16, 0x26B5E8, 0x1377A8));
        savePng(texDir.resolve("led_amber.png"), solidGlow(16, 16, 0xFFD24D, 0xE89515));
        savePng(texDir.resolve("led_amber_rim.png"), solidGlow(16, 16, 0xE89515, 0xB36808));

        double topX0 = x0 + capT, topX1 = x1 - capT;
        savePng(texDir.resolve("top.png"), drawVa08Top(640, 392, topX0, topX1, z0, z1));
        double fpX0 = x0 + 0.50, fpX1 = x1 - 0.50, fpY0 = 0.42, fpY1 = h - 0.28;
        savePng(texDir.resolve("front.png"), drawVa08Front(640, 148, fpX0, fpX1, fpY0, fpY1));
        savePng(texDir.resolve("back.png"), drawVa08Back(640, 148, fpX0, fpX1, fpY0, fpY1));

        Geometry body = new Geometry();
        Geometry leds = new Geometry();

        // 4 heavy rubber corner feet
        addRubberFeet(body, x0 + 0.65, x1 - 0.65, z0 + 0.55, z1 - 0.55, 0.0, 0.15, 0.55);

        // Extruded brushed metallic crimson-red anodized aluminum shell
        deck(body, topX0, topX1, z0, z1, 0.24, new double[][]{
                {0.13, 0.16}, {0.30, 0.02}, {0.48, 0.0}, {h - 0.18, 0.0}, {h, 0.11}
        }, "chassis", "top", "chassis");

        // Heavy matte-charcoal machined aluminum end-caps on -X and +X
        deck(body, x0, topX0 + 0.02, z0 + 0.06, z1 - 0.06, 0.18, new double[][]{
                {0.15, 0.06}, {0.28, 0.0}, {h - 0.15, 0.0}, {h - 0.03, 0.06}
        }, "endcap", "endcap", "endcap");
        deck(body, topX1 - 0.02, x1, z0 + 0.06, z1 - 0.06, 0.18, new double[][]{
                {0.15, 0.06}, {0.28, 0.0}, {h - 0.15, 0.0}, {h - 0.03, 0.06}
        }, "endcap", "endcap", "endcap");

        // 8 countersunk stainless steel socket screws (4 per end-cap, iconic VA-08 corners!)
        for (double sz : new double[]{z0 + 0.90, z1 - 0.90}) {
            for (double sy : new double[]{0.80, h - 0.72}) {
                addHexBoltSide(body, x0, sy, sz, -1, 0.22);
                addHexBoltSide(body, x1, sy, sz, +1, 0.22);
            }
        }

        // Front & Back dark recessed jack plates
        addFrontPlate(body, fpX0, fpX1, fpY0, fpY1, z1, 0.025, "front", "faceplate");
        addBackPlate(body, fpX0, fpX1, fpY0, fpY1, z0, 0.025, "back", "faceplate");

        // 8 Front DC Output Barrel Jacks (exact match to existing PedalRegistry x = 2.80 + i*1.48!)
        for (int i = 0; i < VA08_FRONT_X.length; i++) {
            double jx = VA08_FRONT_X[i];
            addDcJack(body, jx, 1.35, z1 + 0.025, +1);
            // Outputs 1-6: emerald green LEDs; Outputs 7-8 (variable 9/12/18V): vibrant cyan LEDs!
            String ledMat = i < 6 ? "led_green" : "led_cyan";
            String rimMat = i < 6 ? "led_green_rim" : "led_cyan_rim";
            addTopLed(body, leds, jx, h, z1 - 0.76, 0.17, ledMat, rimMat);
        }
        // Main top-right status power LED (amber-gold)
        addTopLed(body, leds, 13.05, h, z0 + 0.85, 0.19, "led_amber", "led_amber_rim");

        // Rear 12V DC IN jack (x = 3.30) + 2 miniature 3-position voltage slide switches (CH 7 at x=9.35, CH 8 at x=11.65)
        addDcJack(body, 3.30, 1.35, z0 - 0.025, -1);
        addRearSlideSwitch(body, 9.35, 1.40, z0 - 0.025, 0.96, 0.42, -0.18);
        addRearSlideSwitch(body, 11.65, 1.40, z0 - 0.025, 0.96, 0.42, +0.02);

        writeVariantOutputs(variant, blockId, modelsDir, body, leds, 1.05, 2.8);
    }

    private static BufferedImage drawVa08Top(int w, int h, double x0, double x1, double z0, double z1) {
        BufferedImage img = brushedMetal(w, h, 0xA81D26, 16, 4, 211);
        Graphics2D g = initG2(img);

        // Rich metallic crimson vertical lighting sheen + outer highlight hairline
        g.setPaint(new GradientPaint(0, 0, new Color(255, 130, 135, 30), 0, h, new Color(45, 5, 10, 48)));
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(255, 225, 225, 42));
        g.setStroke(new BasicStroke(2f));
        g.draw(new RoundRectangle2D.Double(6, 6, w - 12, h - 12, 16, 16));

        // Rear indicators aligned with 12V IN & voltage slide switches
        g.setColor(new Color(250, 240, 240, 225));
        g.setFont(derive(fontCond, 14f, Font.BOLD));
        drawUpArrow(g, mapX(3.30, x0, x1, w), 11, 5);
        drawCentered(g, "12V DC IN", mapX(3.30, x0, x1, w), 35);
        drawUpArrow(g, mapX(9.35, x0, x1, w), 11, 5);
        drawCentered(g, "CH7 9/12/18V", mapX(9.35, x0, x1, w), 35);
        drawUpArrow(g, mapX(11.65, x0, x1, w), 11, 5);
        drawCentered(g, "CH8 9/12/18V", mapX(11.65, x0, x1, w), 35);

        // Main power LED ring at (13.05, z0+0.85)
        float pwrX = mapX(13.05, x0, x1, w);
        float pwrY = mapZ(z0 + 0.85, z0, z1, h);
        g.setColor(new Color(255, 240, 235, 160));
        g.setStroke(new BasicStroke(1.8f));
        g.draw(new Ellipse2D.Double(pwrX - 13, pwrY - 13, 26, 26));
        g.setFont(derive(fontCond, 11f, Font.BOLD));
        drawCentered(g, "POWER", pwrX, pwrY + 25);

        // Iconic Vital Audio VA-08 Mk-II graphic layout
        g.setColor(new Color(250, 248, 248));
        g.setFont(derive(fontCond, 16f, Font.BOLD));
        g.drawString("POWER CARRIER", 32, 92);
        g.setFont(derive(fontBold, 46f, Font.BOLD));
        g.drawString("VITALSOUND", 30, 140);

        // VA-08 Mk-II framed model block on right
        g.setColor(new Color(24, 24, 28, 220));
        g.fill(new RoundRectangle2D.Double(374, 82, 226, 68, 10, 10));
        g.setColor(new Color(248, 248, 248, 210));
        g.setStroke(new BasicStroke(2.2f));
        g.draw(new RoundRectangle2D.Double(374, 82, 226, 68, 10, 10));
        g.setColor(new Color(252, 250, 250));
        g.setFont(derive(fontCond, 42f, Font.BOLD));
        g.drawString("VA-08", 390, 130);
        // Crimson pill for Mk-II
        g.setColor(new Color(0xCC2430));
        g.fill(new RoundRectangle2D.Double(514, 96, 74, 34, 6, 6));
        g.setColor(Color.WHITE);
        g.setFont(derive(fontCond, 20f, Font.BOLD));
        drawCentered(g, "Mk-II", 551, 120);

        // Sleek charcoal spec ribbon across center
        g.setColor(new Color(22, 22, 26, 210));
        g.fill(new RoundRectangle2D.Double(24, 168, w - 48, 34, 6, 6));
        g.setColor(new Color(242, 242, 244));
        g.setFont(derive(fontCond, 14f, Font.BOLD));
        g.drawString("ALL ISOLATED  ·  6×9V 500mA  +  2×9/12/18V 800mA", 38, 190);
        drawPolaritySymbol(g, w - 76, 185, 0.92f, new Color(242, 242, 244));

        // 6× Fixed 9V group bracket + 2× Variable 9/12/18V group bracket
        float x1c = mapX(VA08_FRONT_X[0], x0, x1, w);
        float x6c = mapX(VA08_FRONT_X[5], x0, x1, w);
        float x7c = mapX(VA08_FRONT_X[6], x0, x1, w);
        float x8c = mapX(VA08_FRONT_X[7], x0, x1, w);
        g.setColor(new Color(255, 240, 240, 190));
        g.setStroke(new BasicStroke(2f));
        g.drawLine(Math.round(x1c - 18), 224, Math.round(x6c + 18), 224);
        g.setFont(derive(fontCond, 14f, Font.BOLD));
        drawCentered(g, "9V DC · 500mA ISOLATED", (x1c + x6c) * 0.5f, 219);

        // Variable voltage highlight strip for CH 7 & 8
        g.setColor(new Color(24, 26, 32, 210));
        g.fill(new RoundRectangle2D.Double(x7c - 26, 208, (x8c - x7c) + 52, 22, 4, 4));
        g.setColor(new Color(115, 232, 255));
        drawCentered(g, "9V / 12V / 18V", (x7c + x8c) * 0.5f, 224);

        // Port numbers & LED rings directly aligned with VA08_FRONT_X
        float ledY = mapZ(z1 - 0.76, z0, z1, h);
        for (int i = 0; i < VA08_FRONT_X.length; i++) {
            float cx = mapX(VA08_FRONT_X[i], x0, x1, w);
            boolean variable = i >= 6;
            g.setColor(variable ? new Color(22, 24, 30, 220) : new Color(255, 255, 255, 235));
            g.fill(new RoundRectangle2D.Double(cx - 18, 242, 36, 34, 6, 6));
            g.setColor(variable ? new Color(115, 232, 255) : new Color(0x961620));
            g.setFont(derive(fontCond, 24f, Font.BOLD));
            drawCentered(g, String.valueOf(i + 1), cx, 268);

            g.setColor(new Color(255, 240, 240, 225));
            g.setFont(derive(fontCond, 12f, Font.BOLD));
            drawCentered(g, variable ? "800mA" : "500mA", cx, 294);

            g.setColor(variable ? new Color(115, 232, 255, 180) : new Color(255, 255, 255, 130));
            g.setStroke(new BasicStroke(1.6f));
            g.draw(new Ellipse2D.Double(cx - 12, ledY - 12, 24, 24));
        }

        g.dispose();
        return img;
    }

    private static BufferedImage drawVa08Front(int w, int h, double x0, double x1, double y0, double y1) {
        BufferedImage img = powderCoat(w, h, 0x15171C, 4, 212);
        Graphics2D g = initG2(img);
        // Thin crimson top pinstripe
        g.setColor(new Color(0xCC2632));
        g.fillRect(0, 0, w, 4);
        g.setColor(new Color(255, 255, 255, 45));
        g.drawRect(2, 5, w - 5, h - 7);

        for (int i = 0; i < VA08_FRONT_X.length; i++) {
            float cx = mapX(VA08_FRONT_X[i], x0, x1, w);
            boolean variable = i >= 6;
            g.setColor(variable ? new Color(115, 232, 255) : new Color(245, 245, 248));
            g.setFont(derive(fontCond, 18f, Font.BOLD));
            drawCentered(g, String.valueOf(i + 1), cx, 25);
            g.setFont(derive(fontCond, 11f, Font.BOLD));
            g.setColor(variable ? new Color(115, 232, 255) : new Color(205, 208, 215));
            drawCentered(g, variable ? "9/12/18V" : "9V 500mA", cx, h - 10);
        }
        g.dispose();
        return img;
    }

    private static BufferedImage drawVa08Back(int w, int h, double x0, double x1, double y0, double y1) {
        BufferedImage img = powderCoat(w, h, 0x15171C, 4, 213);
        Graphics2D g = initG2(img);
        g.setColor(new Color(0xCC2632));
        g.fillRect(0, 0, w, 4);

        // Back face maps x1 -> u=0 (left), x0 -> u=1 (right)
        float inX = mapBackX(3.30, x0, x1, w);
        float sw7X = mapBackX(9.35, x0, x1, w);
        float sw8X = mapBackX(11.65, x0, x1, w);

        g.setColor(new Color(245, 245, 248));
        g.setFont(derive(fontCond, 16f, Font.BOLD));
        drawCentered(g, "12V DC IN", inX, 26);
        g.setFont(derive(fontCond, 12f, Font.BOLD));
        g.setColor(new Color(195, 200, 210));
        drawCentered(g, "2000mA MIN", inX, h - 12);

        // Switch markings for CH 8 (left on back view) and CH 7 (next right)
        for (double[] pair : new double[][]{{sw8X, 8}, {sw7X, 7}}) {
            float sx = (float) pair[0];
            int ch = (int) pair[1];
            g.setColor(new Color(115, 232, 255));
            g.setFont(derive(fontCond, 14f, Font.BOLD));
            drawCentered(g, "CH " + ch + " VOLTAGE", sx, 26);
            g.setColor(new Color(235, 238, 244));
            g.setFont(derive(fontCond, 12f, Font.BOLD));
            drawCentered(g, "9V   12V   18V", sx, h - 14);
        }

        // Center serial plate
        float midX = w * 0.62f;
        g.setColor(new Color(230, 232, 238, 195));
        g.setFont(derive(fontCond, 14f, Font.BOLD));
        drawCentered(g, "VITALSOUND VA-08 Mk-II", midX, 54);
        g.setFont(derive(fontMono, 11f, Font.BOLD));
        g.setColor(new Color(170, 175, 185));
        drawCentered(g, "ALL ISOLATED · S/N 2408-CMS", midX, 78);
        drawPolaritySymbol(g, midX, 108, 0.9f, new Color(210, 215, 224));

        g.dispose();
        return img;
    }

    // =========================================================================
    // 3. LARGE: Voodoobox PP-12 Pro (Matte Black & Gold Touring Brick, 12 Outputs)
    // =========================================================================
    private static void buildPp12() throws IOException {
        String variant = "pp_12";
        String blockId = "power_supply_large";
        Path modelsDir = ASSETS.resolve("models/block/power_supply/" + variant);
        Path texDir = ASSETS.resolve("textures/block/power_supply/" + variant);
        Files.createDirectories(modelsDir);
        Files.createDirectories(texDir);

        double x0 = 0.40, x1 = 15.60, z0 = 3.50, z1 = 12.50, h = 3.05;

        savePng(texDir.resolve("chassis.png"), powderCoat(64, 64, 0x202227, 7, 301));
        savePng(texDir.resolve("trim_gold.png"), brushedMetal(32, 32, 0xD9A83B, 10, 4, 302));
        savePng(texDir.resolve("faceplate.png"), powderCoat(32, 32, 0x16181C, 5, 303));
        savePng(texDir.resolve("vent_dark.png"), powderCoat(16, 16, 0x090A0C, 2, 304));
        savePng(texDir.resolve("rubber.png"), powderCoat(16, 16, 0x121316, 3, 305));
        savePng(texDir.resolve("steel.png"), brushedMetal(32, 32, 0xC4CAD0, 10, 5, 306));
        savePng(texDir.resolve("brass.png"), brushedMetal(16, 16, 0xD4B055, 8, 4, 307));
        savePng(texDir.resolve("dark_metal.png"), powderCoat(16, 16, 0x2A2D34, 4, 308));
        savePng(texDir.resolve("black.png"), powderCoat(16, 16, 0x0A0B0D, 2, 309));
        savePng(texDir.resolve("dip_blue.png"), powderCoat(16, 16, 0x1E5CB8, 4, 310));
        savePng(texDir.resolve("dip_white.png"), powderCoat(16, 16, 0xECECE8, 2, 311));
        savePng(texDir.resolve("led_green.png"), solidGlow(16, 16, 0x4BFF84, 0x1CC652));
        savePng(texDir.resolve("led_green_rim.png"), solidGlow(16, 16, 0x1CC652, 0x0F8B38));
        savePng(texDir.resolve("led_blue.png"), solidGlow(16, 16, 0x5AD0FF, 0x1D8FE0));
        savePng(texDir.resolve("led_blue_rim.png"), solidGlow(16, 16, 0x1D8FE0, 0x105DA0));
        savePng(texDir.resolve("rocker_red.png"), solidGlow(16, 16, 0xFF3A30, 0xC81414));
        savePng(texDir.resolve("rocker_red_rim.png"), solidGlow(16, 16, 0xC81414, 0x8C0A0A));

        savePng(texDir.resolve("top.png"), drawPp12Top(768, 456, x0, x1, z0, z1));
        double fpX0 = x0 + 0.35, fpX1 = x1 - 0.35, fpY0 = 0.42, fpY1 = h - 0.28;
        savePng(texDir.resolve("front.png"), drawPp12Front(768, 160, fpX0, fpX1, fpY0, fpY1));
        savePng(texDir.resolve("back.png"), drawPp12Back(768, 160, fpX0, fpX1, fpY0, fpY1));

        Geometry body = new Geometry();
        Geometry leds = new Geometry();

        // 4 heavy touring rubber feet
        addRubberFeet(body, x0 + 0.70, x1 - 0.70, z0 + 0.65, z1 - 0.65, 0.0, 0.16, 0.62);

        // Main folded matte-black powder-coated touring steel chassis
        deck(body, x0, x1, z0, z1, 0.22, new double[][]{
                {0.14, 0.14}, {0.32, 0.02}, {0.50, 0.0}, {h - 0.16, 0.0}, {h, 0.10}
        }, "chassis", "top", "chassis");

        // Gold metallic side trim stripe accent (classic touring brick detail)
        box(body, x0 - 0.02, h - 0.56, z0 + 0.45, x0 + 0.02, h - 0.40, z1 - 0.45, "trim_gold");
        box(body, x1 - 0.02, h - 0.56, z0 + 0.45, x1 + 0.02, h - 0.40, z1 - 0.45, "trim_gold");

        // 4 stainless flanged top corner bolts + 4 side mounting bracket screws
        for (double bx : new double[]{x0 + 0.55, x1 - 0.55}) {
            for (double bz : new double[]{z0 + 0.55, z1 - 0.55}) {
                addTopBolt(body, bx, h, bz, 0.18);
            }
        }
        for (double sz : new double[]{z0 + 1.40, z1 - 1.40}) {
            addHexBoltSide(body, x0, 1.45, sz, -1, 0.22);
            addHexBoltSide(body, x1, 1.45, sz, +1, 0.22);
        }

        // 3D CNC Cooling Louvers on top-right-middle (two crisp rows of 6 recessed dark cooling slots!)
        for (int i = 0; i < 6; i++) {
            double lx = 10.65 + i * 0.68;
            addCoolingLouver(body, lx, lx + 0.44, h, 5.75, 7.15);
            addCoolingLouver(body, lx, lx + 0.44, h, 7.45, 8.85);
        }

        // Front & Rear recessed faceplates
        addFrontPlate(body, fpX0, fpX1, fpY0, fpY1, z1, 0.025, "front", "faceplate");
        addBackPlate(body, fpX0, fpX1, fpY0, fpY1, z0, 0.025, "back", "faceplate");

        // 8 Front DC Outputs (dc_1 .. dc_8) + 8 Top-Front Emerald LEDs
        for (double jx : PP12_FRONT_X) {
            addDcJack(body, jx, 1.45, z1 + 0.025, +1);
            addTopLed(body, leds, jx, h, z1 - 0.72, 0.17, "led_green", "led_green_rim");
        }

        // 4 Rear High-Current DC Outputs (dc_9 .. dc_12) + 4 Top-Rear Ice-Blue LEDs
        for (double jx : PP12_REAR_X) {
            addDcJack(body, jx, 1.45, z0 - 0.025, -1);
            addTopLed(body, leds, jx, h, z0 + 0.72, 0.17, "led_blue", "led_blue_rim");
        }

        // 3D Blue 4-Way Voltage DIP Switch Bank on rear (x = 9.35 .. 10.85)
        addRearDipBank(body, 9.35, 10.85, 1.15, 1.78, z0 - 0.025);

        // 3D Recessed 3-Prong IEC C14 AC Mains Socket on rear (x = 11.60 .. 13.30)
        addRearIecInlet(body, 11.60, 13.30, 0.88, 2.12, z0 - 0.025);

        // 3D Illuminated Ruby-Red Rocker Power Switch on rear (x = 13.85 .. 14.75)
        addRearRockerSwitch(body, leds, 13.85, 14.75, 0.92, 2.08, z0 - 0.025);

        writeVariantOutputs(variant, blockId, modelsDir, body, leds, 0.96, 2.6);
    }

    private static BufferedImage drawPp12Top(int w, int h, double x0, double x1, double z0, double z1) {
        BufferedImage img = powderCoat(w, h, 0x1D1F24, 6, 311);
        Graphics2D g = initG2(img);

        // Subtle satin metallic top-down sheen
        g.setPaint(new GradientPaint(0, 0, new Color(255, 255, 255, 16), 0, h, new Color(0, 0, 0, 32)));
        g.fillRect(0, 0, w, h);

        // Crisp metallic gold outer silkscreen border
        Color GOLD = new Color(0xE8B84A);
        Color IVORY = new Color(0xF0EEE6);
        Color CYAN = new Color(0x74D4FF);

        g.setColor(new Color(232, 184, 74, 150));
        g.setStroke(new BasicStroke(2.2f));
        g.draw(new RoundRectangle2D.Double(12, 12, w - 24, h - 24, 14, 14));

        // Rear outputs 9-12 top markings & LED rings (aligned with PP12_REAR_X)
        float rearLedY = mapZ(z0 + 0.72, z0, z1, h);
        for (int i = 0; i < PP12_REAR_X.length; i++) {
            float cx = mapX(PP12_REAR_X[i], x0, x1, w);
            g.setColor(CYAN);
            g.setStroke(new BasicStroke(1.6f));
            g.draw(new Ellipse2D.Double(cx - 11, rearLedY - 11, 22, 22));
            g.setFont(derive(fontCond, 20f, Font.BOLD));
            drawCentered(g, String.valueOf(9 + i), cx, rearLedY + 36);
            g.setColor(IVORY);
            g.setFont(derive(fontCond, 12f, Font.BOLD));
            drawCentered(g, i < 2 ? "9/12V" : "9/18V", cx, rearLedY + 52);
        }

        // Rear-right labels: DIP, AC MAINS, POWER
        g.setColor(new Color(116, 212, 255, 225));
        g.setFont(derive(fontCond, 13f, Font.BOLD));
        drawUpArrow(g, mapX(10.10, x0, x1, w), 19, 5);
        drawCentered(g, "VOLT DIP", mapX(10.10, x0, x1, w), 45);

        g.setColor(GOLD);
        drawUpArrow(g, mapX(12.45, x0, x1, w), 19, 5);
        drawCentered(g, "AC 100-240V~", mapX(12.45, x0, x1, w), 45);
        g.setColor(new Color(0xFF6B60));
        drawUpArrow(g, mapX(14.30, x0, x1, w), 19, 5);
        drawCentered(g, "POWER", mapX(14.30, x0, x1, w), 45);

        // Iconic Voodoo Lab / Truetone bold brand identity on middle-left (clear of the 3D louvers on right!)
        g.setColor(GOLD);
        g.fillRect(36, 134, 435, 5);

        g.setColor(IVORY);
        g.setFont(derive(fontBold, 48f, Font.BOLD));
        g.drawString("VOODOOBOX", 34, 192);

        g.setColor(GOLD);
        g.setFont(derive(fontCond, 26f, Font.BOLD));
        g.drawString("PEDAL POWER  PP-12 PRO", 36, 228);

        g.setColor(new Color(195, 198, 205));
        g.setFont(derive(fontCond, 14f, Font.BOLD));
        g.drawString("12 ISOLATED OUTPUTS  ·  HYBRID DC TRANSFORMER  ·  ZERO HUM", 36, 254);

        // Technical badge & polarity symbol
        drawPolaritySymbol(g, 82, 286, 1.05f, GOLD);
        g.setColor(new Color(185, 188, 196));
        g.setFont(derive(fontMono, 13f, Font.BOLD));
        g.drawString("500mA / CH   ·   HI-CURRENT REAR 9–12", 142, 291);

        // Subtle gold bracket around louver cooling zone on right
        float lvX0 = mapX(10.45, x0, x1, w);
        float lvX1 = mapX(14.70, x0, x1, w);
        float lvY0 = mapZ(5.55, z0, z1, h);
        float lvY1 = mapZ(9.05, z0, z1, h);
        g.setColor(new Color(232, 184, 74, 85));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new RoundRectangle2D.Double(lvX0, lvY0, lvX1 - lvX0, lvY1 - lvY0, 8, 8));
        g.setColor(new Color(232, 184, 74, 190));
        g.setFont(derive(fontCond, 11f, Font.BOLD));
        drawCentered(g, "THERMAL VENTING", (lvX0 + lvX1) * 0.5f, lvY0 - 6);

        // Divider above front 8 outputs
        g.setColor(new Color(232, 184, 74, 185));
        g.setStroke(new BasicStroke(2f));
        g.drawLine(28, 320, w - 28, 320);

        // Front 8 outputs labels & LED rings directly aligned with PP12_FRONT_X
        float frontLedY = mapZ(z1 - 0.72, z0, z1, h);
        for (int i = 0; i < PP12_FRONT_X.length; i++) {
            float cx = mapX(PP12_FRONT_X[i], x0, x1, w);
            g.setColor(GOLD);
            g.fill(new RoundRectangle2D.Double(cx - 17, 332, 34, 30, 5, 5));
            g.setColor(new Color(0x16181C));
            g.setFont(derive(fontCond, 22f, Font.BOLD));
            drawCentered(g, String.valueOf(i + 1), cx, 355);

            g.setColor(IVORY);
            g.setFont(derive(fontCond, 12f, Font.BOLD));
            drawCentered(g, i < 6 ? "9V 500mA" : "9/12V", cx, 378);

            g.setColor(new Color(232, 184, 74, 155));
            g.setStroke(new BasicStroke(1.6f));
            g.draw(new Ellipse2D.Double(cx - 11, frontLedY - 11, 22, 22));
        }

        g.dispose();
        return img;
    }

    private static BufferedImage drawPp12Front(int w, int h, double x0, double x1, double y0, double y1) {
        BufferedImage img = powderCoat(w, h, 0x16181C, 5, 312);
        Graphics2D g = initG2(img);
        Color GOLD = new Color(0xE8B84A);
        g.setColor(GOLD);
        g.fillRect(0, 0, w, 4);
        g.fillRect(0, h - 3, w, 3);

        for (int i = 0; i < PP12_FRONT_X.length; i++) {
            float cx = mapX(PP12_FRONT_X[i], x0, x1, w);
            g.setColor(GOLD);
            g.setFont(derive(fontCond, 20f, Font.BOLD));
            drawCentered(g, String.valueOf(i + 1), cx, 28);
            g.setColor(new Color(228, 226, 218));
            g.setFont(derive(fontCond, 12f, Font.BOLD));
            drawCentered(g, i < 6 ? "9V DC" : "9V/12V", cx, h - 12);
        }
        g.dispose();
        return img;
    }

    private static BufferedImage drawPp12Back(int w, int h, double x0, double x1, double y0, double y1) {
        BufferedImage img = powderCoat(w, h, 0x16181C, 5, 313);
        Graphics2D g = initG2(img);
        Color GOLD = new Color(0xE8B84A);
        Color CYAN = new Color(0x74D4FF);
        g.setColor(GOLD);
        g.fillRect(0, 0, w, 4);
        g.fillRect(0, h - 3, w, 3);

        // Remember back face maps x1 -> u=0 (left), x0 -> u=1 (right)!
        for (int i = 0; i < PP12_REAR_X.length; i++) {
            float cx = mapBackX(PP12_REAR_X[i], x0, x1, w);
            g.setColor(CYAN);
            g.setFont(derive(fontCond, 20f, Font.BOLD));
            drawCentered(g, String.valueOf(9 + i), cx, 28);
            g.setColor(new Color(228, 226, 218));
            g.setFont(derive(fontCond, 12f, Font.BOLD));
            drawCentered(g, i < 2 ? "9/12V 500mA" : "9/18V 500mA", cx, h - 12);
        }

        float dipX = mapBackX(10.10, x0, x1, w);
        g.setColor(CYAN);
        g.setFont(derive(fontCond, 14f, Font.BOLD));
        drawCentered(g, "VOLTAGE", dipX, 26);
        g.setColor(new Color(225, 225, 220));
        g.setFont(derive(fontCond, 11f, Font.BOLD));
        drawCentered(g, "9  10  11  12", dipX, h - 12);

        float iecX = mapBackX(12.45, x0, x1, w);
        g.setColor(GOLD);
        g.setFont(derive(fontCond, 12f, Font.BOLD));
        drawCentered(g, "AC 100-240V~", iecX, 24);
        g.setColor(new Color(210, 208, 200));
        g.setFont(derive(fontCond, 11f, Font.BOLD));
        drawCentered(g, "50/60Hz · 40W", iecX, h - 11);

        float pwrX = mapBackX(14.30, x0, x1, w);
        g.setColor(new Color(0xFF6B60));
        g.setFont(derive(fontCond, 14f, Font.BOLD));
        drawCentered(g, "POWER", pwrX, 24);
        g.setColor(new Color(235, 235, 232));
        g.setFont(derive(fontCond, 12f, Font.BOLD));
        drawCentered(g, "I / O", pwrX, h - 11);

        g.dispose();
        return img;
    }

    // =========================================================================
    // Output Writer: OBJ + MTL + Block Models + Blockstate + Baked Item Model
    // =========================================================================
    private static void writeVariantOutputs(String variant, String blockId, Path modelsDir,
                                            Geometry body, Geometry leds,
                                            double guiScale, double guiY) throws IOException {
        String texPrefix = MOD_ID + ":block/power_supply/" + variant + "/";
        String modelPrefix = MOD_ID + ":models/block/power_supply/" + variant + "/";
        String mtlFile = variant + ".mtl";

        body.write(modelsDir.resolve("body.obj"), mtlFile);
        leds.write(modelsDir.resolve("leds.obj"), mtlFile);

        Geometry inventory = new Geometry();
        inventory.extend(body);
        inventory.extend(leds);
        inventory.write(modelsDir.resolve("inventory.obj"), mtlFile);

        // Collect every material referenced across body + leds
        TreeSet<String> materials = new TreeSet<>();
        for (Face f : body.faces) materials.add(f.material);
        for (Face f : leds.faces) materials.add(f.material);

        StringBuilder mtl = new StringBuilder();
        for (String mat : materials) {
            mtl.append("newmtl ").append(mat).append("\n");
            mtl.append("Kd 1.0 1.0 1.0\n");
            mtl.append("map_Kd ").append(texPrefix).append(mat).append("\n\n");
        }
        Files.writeString(modelsDir.resolve(mtlFile), mtl.toString().trim() + "\n", StandardCharsets.US_ASCII);

        // Standalone OBJ JSONs for blockstate (body) & BER (body + leds)
        Files.writeString(modelsDir.resolve("body.json"), objModelJson(modelPrefix + "body.obj", texPrefix + "chassis", null, 0, 0), StandardCharsets.UTF_8);
        Files.writeString(modelsDir.resolve("leds.json"), objModelJson(modelPrefix + "leds.obj", texPrefix + "chassis", null, 0, 0), StandardCharsets.UTF_8);

        // Blockstate (identical rotation convention to boss_mt_2.json!)
        String blockstate = """
                {
                  "variants": {
                    "facing=south": {
                      "model": "%s:block/power_supply/%s/body",
                      "y": 0
                    },
                    "facing=west": {
                      "model": "%s:block/power_supply/%s/body",
                      "y": 90
                    },
                    "facing=north": {
                      "model": "%s:block/power_supply/%s/body",
                      "y": 180
                    },
                    "facing=east": {
                      "model": "%s:block/power_supply/%s/body",
                      "y": 270
                    }
                  }
                }
                """.formatted(MOD_ID, variant, MOD_ID, variant, MOD_ID, variant, MOD_ID, variant);
        Files.writeString(ASSETS.resolve("blockstates/" + blockId + ".json"), blockstate, StandardCharsets.UTF_8);

        // Baked NeoForge OBJ Item Model (same crisp pipeline as models/item/boss_mt_2.json!)
        Files.writeString(ASSETS.resolve("models/item/" + blockId + ".json"),
                objModelJson(modelPrefix + "inventory.obj", texPrefix + "chassis", "minecraft:block/block", guiScale, guiY),
                StandardCharsets.UTF_8);
    }

    private static String objModelJson(String objModel, String particleTex, String parent, double guiScale, double guiY) {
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
        return String.format(Locale.ROOT, """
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
                      "rotation": [38, 206, 0],
                      "translation": [0, %.2f, 0],
                      "scale": [%.2f, %.2f, %.2f]
                    },
                    "ground": {
                      "translation": [0, 2.2, 0],
                      "scale": [0.68, 0.68, 0.68]
                    },
                    "fixed": {
                      "rotation": [90, 0, 0],
                      "translation": [0, 0, -2.5],
                      "scale": [0.95, 0.95, 0.95]
                    },
                    "thirdperson_righthand": {
                      "rotation": [70, 45, 0],
                      "translation": [0, 2.5, 0],
                      "scale": [0.55, 0.55, 0.55]
                    },
                    "thirdperson_lefthand": {
                      "rotation": [70, 45, 0],
                      "translation": [0, 2.5, 0],
                      "scale": [0.55, 0.55, 0.55]
                    },
                    "firstperson_righthand": {
                      "rotation": [0, 45, 0],
                      "translation": [0, 3.2, 0],
                      "scale": [0.52, 0.52, 0.52]
                    },
                    "firstperson_lefthand": {
                      "rotation": [0, 225, 0],
                      "translation": [0, 3.2, 0],
                      "scale": [0.52, 0.52, 0.52]
                    }
                  }
                }
                """, objModel, particleTex, parent, guiY, guiScale, guiScale, guiScale);
    }

    // =========================================================================
    // 3D Hardware Component Builders
    // =========================================================================

    private static void addRubberFeet(Geometry mesh, double x0, double x1, double z0, double z1,
                                      double y0, double y1, double radius) {
        for (double fx : new double[]{x0, x1}) {
            for (double fz : new double[]{z0, z1}) {
                roundPart(mesh, fx, y0, fz, "y", new Object[][]{
                        {0.0, radius * 0.85, "rubber"},
                        {y1 - y0, radius, "rubber"}
                }, 12, "rubber", false);
            }
        }
    }

    /** Recessed 2.1mm center-negative DC barrel jack with outer collar, dark socket bore, and steel center pin. */
    private static void addDcJack(Geometry mesh, double x, double y, double zSurface, int dirZ) {
        String axis = dirZ > 0 ? "z" : "-z";
        // Outer black molded barrel bushing + recessed bore
        roundPart(mesh, x, y, zSurface, axis, new Object[][]{
                {0.00, 0.34, "dark_metal"},
                {0.06, 0.34, "dark_metal"},
                {0.105, 0.30, "steel"},
                {0.105, 0.22, "black"},
                {0.02, 0.22, "black"}
        }, 16, "black", false);
        // Center steel pin inside the barrel socket
        roundPart(mesh, x, y, zSurface, axis, new Object[][]{
                {0.02, 0.085, "steel"},
                {0.10, 0.072, "steel"}
        }, 10, "steel", false);
    }

    /** Machined chrome/dark bezel (in body) + domed glowing LED lens (in leds). */
    private static void addTopLed(Geometry body, Geometry leds, double x, double yTop, double z,
                                  double r, String ledMat, String rimMat) {
        roundPart(body, x, yTop, z, "y", new Object[][]{
                {0.00, r * 1.38, "dark_metal"},
                {0.04, r * 1.32, "steel"},
                {0.055, r * 1.05, "dark_metal"}
        }, 16, "dark_metal", false);
        roundPart(leds, x, yTop, z, "y", new Object[][]{
                {0.04, r * 1.00, rimMat},
                {0.11, r * 0.94, rimMat},
                {0.16, r * 0.65, ledMat}
        }, 16, ledMat, false);
    }

    /** Side-mounted stainless socket-head hex screw on an end-cap (-1 = -X face, +1 = +X face). */
    private static void addHexBoltSide(Geometry mesh, double xSurface, double y, double z, int dirX, double r) {
        roundPart(mesh, xSurface, y, z, dirX > 0 ? "+x" : "-x", new Object[][]{
                {0.00, r * 1.08, "dark_metal"},
                {0.055, r * 0.98, "steel"},
                {0.070, r * 0.80, "steel"},
                {0.070, r * 0.44, "black"},
                {0.030, r * 0.44, "black"}
        }, 12, "black", false);
    }

    /** Top-mounted flanged countersunk hex screw. */
    private static void addTopBolt(Geometry mesh, double x, double yTop, double z, double r) {
        roundPart(mesh, x, yTop, z, "y", new Object[][]{
                {0.00, r * 1.15, "dark_metal"},
                {0.045, r * 1.00, "steel"},
                {0.060, r * 0.78, "steel"},
                {0.060, r * 0.42, "black"},
                {0.025, r * 0.42, "black"}
        }, 12, "black", false);
    }

    /** Front (+Z) silkscreen faceplate strip with thin dark border. */
    private static void addFrontPlate(Geometry mesh, double x0, double x1, double y0, double y1,
                                      double zSurface, double thick, String faceMat, String edgeMat) {
        double zOut = zSurface + thick;
        // Front textured quad (+Z normal: CCW from +Z -> top-left, bottom-left, bottom-right, top-right)
        mesh.face(faceMat, new double[][]{
                {x0, y1, zOut}, {x0, y0, zOut}, {x1, y0, zOut}, {x1, y1, zOut}
        }, new double[][]{
                {0, 0}, {0, 1}, {1, 1}, {1, 0}
        });
        // 4 subtle bevel edges
        mesh.face(edgeMat, new double[][]{{x0, y1, zSurface}, {x0, y1, zOut}, {x1, y1, zOut}, {x1, y1, zSurface}}, null);
        mesh.face(edgeMat, new double[][]{{x0, y0, zOut}, {x0, y0, zSurface}, {x1, y0, zSurface}, {x1, y0, zOut}}, null);
        mesh.face(edgeMat, new double[][]{{x0, y1, zSurface}, {x0, y0, zSurface}, {x0, y0, zOut}, {x0, y1, zOut}}, null);
        mesh.face(edgeMat, new double[][]{{x1, y1, zOut}, {x1, y0, zOut}, {x1, y0, zSurface}, {x1, y1, zSurface}}, null);
    }

    /** Back (-Z) silkscreen faceplate strip (u=0 at x1, u=1 at x0 when standing behind looking +Z). */
    private static void addBackPlate(Geometry mesh, double x0, double x1, double y0, double y1,
                                     double zSurface, double thick, String faceMat, String edgeMat) {
        double zOut = zSurface - thick;
        mesh.face(faceMat, new double[][]{
                {x1, y1, zOut}, {x1, y0, zOut}, {x0, y0, zOut}, {x0, y1, zOut}
        }, new double[][]{
                {0, 0}, {0, 1}, {1, 1}, {1, 0}
        });
        mesh.face(edgeMat, new double[][]{{x0, y1, zOut}, {x0, y1, zSurface}, {x1, y1, zSurface}, {x1, y1, zOut}}, null);
        mesh.face(edgeMat, new double[][]{{x0, y0, zSurface}, {x0, y0, zOut}, {x1, y0, zOut}, {x1, y0, zSurface}}, null);
        mesh.face(edgeMat, new double[][]{{x0, y1, zOut}, {x0, y0, zOut}, {x0, y0, zSurface}, {x0, y1, zSurface}}, null);
        mesh.face(edgeMat, new double[][]{{x1, y1, zSurface}, {x1, y0, zSurface}, {x1, y0, zOut}, {x1, y1, zOut}}, null);
    }

    /** 3D miniature 3-position voltage slide switch on the -Z rear panel. */
    private static void addRearSlideSwitch(Geometry mesh, double cx, double cy, double zSurface,
                                           double w, double h, double sliderOffsetX) {
        double hw = w * 0.5, hh = h * 0.5;
        // Dark outer bezel + recessed black slot
        box(mesh, cx - hw, cy - hh, zSurface - 0.05, cx + hw, cy + hh, zSurface + 0.01, "dark_metal");
        box(mesh, cx - hw + 0.09, cy - hh + 0.08, zSurface - 0.06, cx + hw - 0.09, cy + hh - 0.08, zSurface - 0.04, "black");
        // Protruding tactile switch slider toggle
        double sx = cx + sliderOffsetX;
        box(mesh, sx - 0.14, cy - hh + 0.09, zSurface - 0.19, sx + 0.14, cy + hh - 0.09, zSurface - 0.04, "steel");
    }

    /** 3D CNC top cooling louver slot (recessed dark slot + chamfered raised fin rib). */
    private static void addCoolingLouver(Geometry mesh, double x0, double x1, double yTop, double z0, double z1) {
        // Dark interior vent opening sitting slightly above lid surface
        box(mesh, x0 + 0.04, yTop - 0.01, z0 + 0.04, x1 - 0.04, yTop + 0.025, z1 - 0.04, "vent_dark");
        // Raised metallic chamfered louver rim along the right/back edge
        box(mesh, x0, yTop, z0, x0 + 0.07, yTop + 0.06, z1, "dark_metal");
        box(mesh, x1 - 0.07, yTop, z0, x1, yTop + 0.06, z1, "dark_metal");
        box(mesh, x0, yTop, z0, x1, yTop + 0.06, z0 + 0.06, "dark_metal");
        box(mesh, x0, yTop, z1 - 0.06, x1, yTop + 0.06, z1, "dark_metal");
    }

    /** 3D Blue 4-way DIP switch block on the -Z rear panel. */
    private static void addRearDipBank(Geometry mesh, double x0, double x1, double y0, double y1, double zSurface) {
        box(mesh, x0, y0, zSurface - 0.09, x1, y1, zSurface + 0.01, "dip_blue");
        double span = (x1 - x0) - 0.22;
        double pitch = span / 4.0;
        for (int i = 0; i < 4; i++) {
            double sx0 = x0 + 0.11 + i * pitch + 0.05;
            double sx1 = sx0 + pitch - 0.10;
            // Recessed tiny slot
            box(mesh, sx0, y0 + 0.12, zSurface - 0.10, sx1, y1 - 0.12, zSurface - 0.08, "black");
            // Tiny crisp white DIP toggle nub (alternating down/up for realistic look)
            boolean up = (i == 2);
            double ty0 = up ? (y0 + y1) * 0.5 : y0 + 0.14;
            double ty1 = up ? y1 - 0.14 : (y0 + y1) * 0.5;
            box(mesh, sx0 + 0.02, ty0, zSurface - 0.16, sx1 - 0.02, ty1, zSurface - 0.08, "dip_white");
        }
    }

    /** 3D Recessed 3-prong IEC C14 AC mains socket on the -Z rear panel. */
    private static void addRearIecInlet(Geometry mesh, double x0, double x1, double y0, double y1, double zSurface) {
        double cx = (x0 + x1) * 0.5;
        double cy = (y0 + y1) * 0.5;
        // Molded black flange frame
        box(mesh, x0, y0, zSurface - 0.08, x1, y1, zSurface + 0.01, "dark_metal");
        // Deep dark recessed cavity
        box(mesh, x0 + 0.15, y0 + 0.14, zSurface - 0.095, x1 - 0.15, y1 - 0.14, zSurface - 0.075, "black");
        // 3 metallic brass/silver rectangular IEC C14 pins (Ground top-center, Live/Neutral lower-left/right)
        box(mesh, cx - 0.07, cy + 0.10, zSurface - 0.18, cx + 0.07, cy + 0.36, zSurface - 0.07, "brass");
        box(mesh, cx - 0.44, cy - 0.32, zSurface - 0.18, cx - 0.30, cy - 0.06, zSurface - 0.07, "brass");
        box(mesh, cx + 0.30, cy - 0.32, zSurface - 0.18, cx + 0.44, cy - 0.06, zSurface - 0.07, "brass");
    }

    /** 3D Illuminated ruby-red rocker mains power switch on the -Z rear panel. */
    private static void addRearRockerSwitch(Geometry body, Geometry leds,
                                            double x0, double x1, double y0, double y1, double zSurface) {
        // Snap-in black outer bezel
        box(body, x0, y0, zSurface - 0.08, x1, y1, zSurface + 0.01, "dark_metal");
        box(body, x0 + 0.10, y0 + 0.10, zSurface - 0.09, x1 - 0.10, y1 - 0.10, zSurface - 0.07, "black");

        // Angled translucent glowing ruby-red rocker paddle (switched ON: top depressed, bottom angled outward!)
        double px0 = x0 + 0.12, px1 = x1 - 0.12;
        double py0 = y0 + 0.12, py1 = y1 - 0.12;
        double zTop = zSurface - 0.14;
        double zBot = zSurface - 0.28;
        double zBase = zSurface - 0.07;

        // Front glowing rocker face (normal pointing -Z / slightly downward)
        leds.face("rocker_red", new double[][]{
                {px1, py1, zTop}, {px1, py0, zBot}, {px0, py0, zBot}, {px0, py1, zTop}
        }, null);
        // Top, bottom, left, right sides of the glowing rocker paddle
        leds.face("rocker_red_rim", new double[][]{{px0, py1, zTop}, {px0, py1, zBase}, {px1, py1, zBase}, {px1, py1, zTop}}, null);
        leds.face("rocker_red_rim", new double[][]{{px0, py0, zBase}, {px0, py0, zBot}, {px1, py0, zBot}, {px1, py0, zBase}}, null);
        leds.face("rocker_red_rim", new double[][]{{px0, py1, zTop}, {px0, py0, zBot}, {px0, py0, zBase}, {px0, py1, zBase}}, null);
        leds.face("rocker_red_rim", new double[][]{{px1, py1, zBase}, {px1, py0, zBase}, {px1, py0, zBot}, {px1, py1, zTop}}, null);
    }

    // =========================================================================
    // Core OBJ Geometry Engine (matching tools/instruments/metal_zone/generate.py)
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

        void extend(Geometry other) {
            faces.addAll(other.faces);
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
            out.append("# Generated by tools/instruments/power_supplies/GeneratePowerSupplies.java\n");
            out.append("mtllib ").append(mtlLib).append("\n");
            out.append("g power_supply\n");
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
        double r = Math.max(0.03, radius - inset);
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
                             double[][] rings, String sideMat, String topMat, String bottomMat) {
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
        // Bottom cap (-Y) and Top cap (+Y) with exact planar (u, v) mapping
        capDeck(mesh, rows.get(0), x0, x1, z0, z1, bottomMat, false);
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
                double r = rad - (ribbed && (i % 2 == 1) ? 0.04 : 0.0);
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

    private static void box(Geometry mesh, double x0, double y0, double z0, double x1, double y1, double z1, String mat) {
        // +Y top
        mesh.face(mat, new double[][]{{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}}, null);
        // -Y bottom
        mesh.face(mat, new double[][]{{x0, y0, z1}, {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}}, null);
        // +Z front
        mesh.face(mat, new double[][]{{x0, y1, z1}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}}, null);
        // -Z back
        mesh.face(mat, new double[][]{{x1, y1, z0}, {x1, y0, z0}, {x0, y0, z0}, {x0, y1, z0}}, null);
        // +X right
        mesh.face(mat, new double[][]{{x1, y1, z1}, {x1, y0, z1}, {x1, y0, z0}, {x1, y1, z0}}, null);
        // -X left
        mesh.face(mat, new double[][]{{x0, y1, z0}, {x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}}, null);
    }

    // =========================================================================
    // Procedural Texture & Vector Silkscreen Helpers
    // =========================================================================

    private static BufferedImage brushedMetal(int w, int h, int baseRgb, int streakAmp, int grainAmp, long seed) {
        Random rng = new Random(seed);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int br = (baseRgb >> 16) & 255;
        int bg = (baseRgb >> 8) & 255;
        int bb = baseRgb & 255;
        for (int y = 0; y < h; y++) {
            int rowStreak = rng.nextInt(streakAmp * 2 + 1) - streakAmp;
            double bandWave = Math.sin(y * 0.08) * (streakAmp * 0.35);
            for (int x = 0; x < w; x++) {
                int micro = rng.nextInt(grainAmp * 2 + 1) - grainAmp;
                double subtleX = Math.sin(x * 0.025 + y * 0.3) * (streakAmp * 0.25);
                int delta = (int) Math.round(rowStreak * 0.65 + bandWave + subtleX + micro);
                int r = Math.clamp(br + delta, 0, 255);
                int g = Math.clamp(bg + delta, 0, 255);
                int b = Math.clamp(bb + delta, 0, 255);
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static BufferedImage powderCoat(int w, int h, int baseRgb, int grainAmp, long seed) {
        Random rng = new Random(seed);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int br = (baseRgb >> 16) & 255;
        int bg = (baseRgb >> 8) & 255;
        int bb = baseRgb & 255;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int delta = rng.nextInt(grainAmp * 2 + 1) - grainAmp;
                if (rng.nextInt(24) == 0) delta += grainAmp;
                int r = Math.clamp(br + delta, 0, 255);
                int g = Math.clamp(bg + delta, 0, 255);
                int b = Math.clamp(bb + delta, 0, 255);
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static BufferedImage solidGlow(int w, int h, int centerRgb, int edgeRgb) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int cr = (centerRgb >> 16) & 255, cg = (centerRgb >> 8) & 255, cb = centerRgb & 255;
        int er = (edgeRgb >> 16) & 255, eg = (edgeRgb >> 8) & 255, eb = edgeRgb & 255;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double dx = (x - w * 0.5) / (w * 0.5);
                double dy = (y - h * 0.5) / (h * 0.5);
                double t = Math.min(1.0, Math.hypot(dx, dy));
                int r = Math.clamp((int) Math.round(cr + (er - cr) * t), 0, 255);
                int g = Math.clamp((int) Math.round(cg + (eg - cg) * t), 0, 255);
                int b = Math.clamp((int) Math.round(cb + (eb - cb) * t), 0, 255);
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static Graphics2D initG2(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        return g;
    }

    private static float mapX(double modelX, double x0, double x1, int imgW) {
        return (float) ((modelX - x0) / (x1 - x0) * imgW);
    }

    private static float mapBackX(double modelX, double x0, double x1, int imgW) {
        return (float) ((x1 - modelX) / (x1 - x0) * imgW);
    }

    private static float mapZ(double modelZ, double z0, double z1, int imgH) {
        return (float) ((modelZ - z0) / (z1 - z0) * imgH);
    }

    private static void drawCentered(Graphics2D g, String text, float cx, float baselineY) {
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, cx - fm.stringWidth(text) * 0.5f, baselineY);
    }

    private static void drawUpArrow(Graphics2D g, float cx, float topY, float size) {
        g.setStroke(new BasicStroke(2f));
        g.draw(new Line2D.Double(cx, topY, cx - size, topY + size));
        g.draw(new Line2D.Double(cx, topY, cx + size, topY + size));
    }

    /** Crisp vector center-negative guitar pedal polarity symbol: (+)--(●--(-) */
    private static void drawPolaritySymbol(Graphics2D g, float cx, float cy, float scale, Color col) {
        g.setColor(col);
        g.setStroke(new BasicStroke(1.6f * scale, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        double r = 6.5 * scale;
        double span = 24.0 * scale;
        // Left (+) circle
        g.draw(new Ellipse2D.Double(cx - span - r, cy - r, 2 * r, 2 * r));
        g.draw(new Line2D.Double(cx - span - 3.2 * scale, cy, cx - span + 3.2 * scale, cy));
        g.draw(new Line2D.Double(cx - span, cy - 3.2 * scale, cx - span, cy + 3.2 * scale));
        // Line from (+) to outer C-arc
        g.draw(new Line2D.Double(cx - span + r, cy, cx - 7.5 * scale, cy));
        // Outer open C-arc (facing right)
        g.draw(new Arc2D.Double(cx - 7.5 * scale, cy - 7.5 * scale, 15 * scale, 15 * scale, 52, 256, Arc2D.OPEN));
        // Center solid dot connected right to (-)
        g.fill(new Ellipse2D.Double(cx - 2.6 * scale, cy - 2.6 * scale, 5.2 * scale, 5.2 * scale));
        g.draw(new Line2D.Double(cx + 2.6 * scale, cy, cx + span - r, cy));
        // Right (-) circle
        g.draw(new Ellipse2D.Double(cx + span - r, cy - r, 2 * r, 2 * r));
        g.draw(new Line2D.Double(cx + span - 3.2 * scale, cy, cx + span + 3.2 * scale, cy));
    }

    private static void savePng(Path file, BufferedImage img) throws IOException {
        ImageIO.write(img, "PNG", file.toFile());
    }
}
