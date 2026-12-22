import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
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
 * Generates museum-grade NeoForge OBJ meshes, crisp high-resolution silkscreen textures,
 * MTL materials, blockstates, and baked OBJ item models for all 5 real-world Guitar Amplifiers,
 * 3 4x12 Speaker Cabinets, and the heavy-duty Speaker Cable item texture/model.
 *
 * Run from repository root:
 *   java tools/instruments/amps/GenerateGuitarAmps.java
 */
public final class GenerateGuitarAmps {
    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path ASSETS = ROOT.resolve("src/main/resources/assets/create_media_systems");
    private static final String MOD_ID = "create_media_systems";

    private static Font fontBold;
    private static Font fontRegular;
    private static Font fontCond;
    private static Font fontSerifItalic;

    // Shared high-detail standalone 3D hardware control parts (also baked into inventory.obj!)
    private static Geometry partKnobRoland;
    private static Geometry partKnobFender;
    private static Geometry partKnobMarshall;
    private static Geometry partKnobMesa;
    private static Geometry partKnobEvh;
    private static Geometry partToggleBase;
    private static Geometry partToggleBat;
    private static Geometry partRockerBezel;
    private static Geometry partRockerOn;
    private static Geometry partRockerOff;
    private static Geometry partJewelBezel;
    private static Geometry partJewelOn;
    private static Geometry partJewelOff;
    private static Geometry partLedBezel;
    private static Geometry partLedRed;
    private static Geometry partLedGreen;
    private static Geometry partLedOrange;
    private static Geometry partLedBlue;
    private static Geometry partLedOff;

    public static void main(String[] args) throws Exception {
        loadFonts();
        buildHardwareParts();
        buildRolandJc120();
        buildFenderTwinReverb();
        buildMarshallJcm800();
        buildMarshall1960a();
        buildMesaDualRectifier();
        buildMesaRectifier4x12();
        buildEvh5150iii();
        buildEvh5150iii4x12();
        buildSpeakerCableItem();
        System.out.println("Generated all 8 guitar amp/cabinet OBJ models, 18 high-detail hardware OBJ parts, silkscreen textures, blockstates, and item models!");
    }

    private static void loadFonts() {
        fontBold = loadFont(List.of("C:/Windows/Fonts/segoeuib.ttf", "C:/Windows/Fonts/arialbd.ttf"), Font.BOLD);
        fontRegular = loadFont(List.of("C:/Windows/Fonts/segoeui.ttf", "C:/Windows/Fonts/arial.ttf"), Font.PLAIN);
        fontCond = loadFont(List.of("C:/Windows/Fonts/bahnschrift.ttf", "C:/Windows/Fonts/segoeuib.ttf"), Font.BOLD);
        fontSerifItalic = loadFont(List.of("C:/Windows/Fonts/georgiab.ttf", "C:/Windows/Fonts/timesbi.ttf", "C:/Windows/Fonts/segoeuib.ttf"), Font.BOLD | Font.ITALIC);
    }

    private static Font loadFont(List<String> paths, int fallback) {
        for (String p : paths) {
            if (Files.exists(Path.of(p))) {
                try { return Font.createFont(Font.TRUETYPE_FONT, Path.of(p).toFile()); } catch (Exception ignored) {}
            }
        }
        return new Font("SansSerif", fallback, 16);
    }

    private static Font derive(Font f, float size, int style) {
        return f.deriveFont(style, size);
    }

    // =========================================================================
    // 1. Roland JC-120 Jazz Chorus (2x12 Stereo Solid-State Combo)
    // =========================================================================
    private static void buildRolandJc120() throws IOException {
        String id = "roland_jc_120";
        Path mDir = ASSETS.resolve("models/block/amp/" + id);
        Path tDir = ASSETS.resolve("textures/block/amp/" + id);
        Files.createDirectories(mDir);
        Files.createDirectories(tDir);

        double x0 = 0.3, x1 = 15.7, y0 = 0.0, y1 = 12.8, z0 = 4.4, z1 = 11.6;
        double bodyY0 = 0.55; // casters underneath!

        savePng(tDir.resolve("tolex.png"), tolexTexture(64, 64, 0x1A1C20, 9, 101));
        savePng(tDir.resolve("chrome.png"), brushedMetal(32, 32, 0xD2D8E0, 14, 4, 102));
        savePng(tDir.resolve("dark_metal.png"), brushedMetal(32, 32, 0x262930, 6, 3, 103));
        savePng(tDir.resolve("rubber.png"), tolexTexture(16, 16, 0x121316, 3, 104));
        savePng(tDir.resolve("knob_cap.png"), brushedMetal(32, 32, 0xDCE0E6, 10, 4, 105));
        savePng(tDir.resolve("grille.png"), drawJc120Grille(512, 340));
        savePng(tDir.resolve("panel.png"), drawJc120Panel(1024, 192, 0.75, 15.25));
        savePng(tDir.resolve("back.png"), drawAmpRear(512, 340, "KOLAND JC-120 JAZZ CHORUS", "120W STEREO · 2x12",
                new double[]{3.6, 6.2, 9.5, 12.3}, new String[]{"FX SEND", "FX RET", "LINE OUT", "EXT SPKR"},
                11.1, x0 + 0.5, x1 - 0.5, 1.2, y1 - 0.6));

        Geometry body = new Geometry();
        Geometry invExtras = new Geometry();

        // 4 rolling studio casters
        addCasters(body, x0 + 0.9, x1 - 0.9, z0 + 0.9, z1 - 0.9, bodyY0);
        // Main black tolex cabinet shell
        box(body, x0, bodyY0, z0, x1, y1, z1, "tolex");
        // Chrome protective corner caps on all 8 corners
        addCornerGuards(body, x0, x1, bodyY0, y1, z0, z1, 0.85, "chrome");
        // Top black strap handle + chrome mounts
        addTopHandle(body, 8.0, y1, (z0 + z1) * 0.5, 3.6, "rubber", "chrome");

        // Recessed front silver-cone 2x12 grille (y = 1.0..9.9)
        addFrontTexturedPlate(body, x0 + 0.55, x1 - 0.55, 1.0, 9.9, z1, 0.04, "grille", "dark_metal");
        // Recessed top brushed aluminum control panel (y = 10.1..12.25)
        addFrontTexturedPlate(body, 0.75, 15.25, 10.1, 12.25, z1, 0.05, "panel", "dark_metal");
        // Rear jack plate
        addBackTexturedPlate(body, x0 + 0.5, x1 - 0.5, 1.2, y1 - 0.6, z0, 0.04, "back", "dark_metal");

        // Front & Rear 3D chrome 1/4" jack nuts
        addJackFront(body, 1.35, 11.08, z1 + 0.05);
        addJackFront(body, 2.25, 11.08, z1 + 0.05);
        for (double rx : new double[]{3.6, 6.2, 9.5, 12.3}) addJackBack(body, rx, 11.1, z0 - 0.04);

        // Static inventory knobs & switches using the same high-detail OBJ parts!
        double[] knobXs = {4.25, 5.35, 6.45, 7.55, 8.65, 9.75, 10.85, 11.95};
        for (double kx : knobXs) invExtras.extendTransformed(partKnobRoland, kx, 11.08, z1 + 0.05, 0.42);
        invExtras.extendTransformed(partToggleBase, 3.15, 11.08, z1 + 0.05, 1.0);
        invExtras.extendTransformed(partToggleBat, 3.15, 11.08, z1 + 0.16, 1.0);
        invExtras.extendTransformed(partToggleBase, 13.05, 11.08, z1 + 0.05, 1.0);
        invExtras.extendTransformed(partToggleBat, 13.05, 11.08, z1 + 0.16, 1.0);
        invExtras.extendTransformed(partJewelBezel, 13.80, 11.08, z1 + 0.05, 0.19);
        invExtras.extendTransformed(partJewelOn, 13.80, 11.08, z1 + 0.05, 0.19);
        invExtras.extendTransformed(partRockerBezel, 14.45, 11.08, z1 + 0.05, 1.0);
        invExtras.extendTransformed(partRockerOn, 14.45, 11.08, z1 + 0.13, 1.0);

        writeAmpOutputs(id, mDir, body, invExtras, 0.64, 0.6);
    }

    private static BufferedImage drawJc120Grille(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Random rng = new Random(110);
        // Tight dark-silver industrial Roland mesh weave
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                boolean wx = ((x / 2) & 1) == 0;
                boolean wy = ((y / 2) & 1) == 0;
                int v = (wx ^ wy) ? 46 : 30;
                v += rng.nextInt(9) - 4;
                img.setRGB(x, y, (v << 16) | ((v + 2) << 8) | (v + 5));
            }
        }
        Graphics2D g = initG2(img);
        // Subtle twin 12" dark speaker cones + ICONIC GLEAMING SILVER DUST CAPS visible behind cloth!
        for (double frac : new double[]{0.27, 0.73}) {
            double cx = w * frac, cy = h * 0.52;
            double coneR = h * 0.35;
            g.setColor(new Color(14, 16, 20, 145));
            g.fill(new Ellipse2D.Double(cx - coneR, cy - coneR, coneR * 2, coneR * 2));
            g.setColor(new Color(28, 32, 38, 110));
            g.setStroke(new BasicStroke(4f));
            g.draw(new Ellipse2D.Double(cx - coneR * 0.85, cy - coneR * 0.85, coneR * 1.7, coneR * 1.7));
            // Gleaming silver aluminum dome dust cap
            double capR = h * 0.135;
            g.setPaint(new GradientPaint((float) (cx - capR), (float) (cy - capR), new Color(235, 240, 248, 220),
                    (float) (cx + capR), (float) (cy + capR), new Color(118, 126, 138, 210)));
            g.fill(new Ellipse2D.Double(cx - capR, cy - capR, capR * 2, capR * 2));
            g.setColor(new Color(255, 255, 255, 95));
            g.fill(new Ellipse2D.Double(cx - capR * 0.45, cy - capR * 0.52, capR * 0.6, capR * 0.35));
        }
        // Subtle mesh overlay over cones so speakers sit authentically BEHIND the grille
        g.setColor(new Color(38, 42, 48, 55));
        for (int y = 0; y < h; y += 4) g.drawLine(0, y, w, y);
        // Classic bright Roland blue horizontal stripe along bottom & top accent
        g.setColor(new Color(0x1E82E8));
        g.fillRect(0, 6, w, 5);
        g.fillRect(0, h - 11, w, 5);

        // Iconic Roland badge top-left + JC-120 plaque bottom-right
        g.setColor(new Color(18, 20, 24, 235));
        g.fillRoundRect(16, 20, 128, 36, 4, 4);
        g.setColor(new Color(215, 224, 234));
        g.setStroke(new BasicStroke(2f));
        g.drawRoundRect(16, 20, 128, 36, 4, 4);
        g.setFont(derive(fontBold, 24f, Font.BOLD));
        drawCentered(g, "Koland", 80, 46);

        g.setColor(new Color(18, 20, 24, 235));
        g.fillRoundRect(w - 196, h - 52, 180, 32, 4, 4);
        g.setColor(new Color(0x3AA0FF));
        g.setFont(derive(fontCond, 19f, Font.BOLD));
        drawCentered(g, "JAZZ CHORUS-120", w - 106, h - 30);

        g.dispose();
        return img;
    }

    private static BufferedImage drawJc120Panel(int w, int h, double x0, double x1) {
        BufferedImage img = brushedMetal(w, h, 0xCDD4DC, 12, 3, 111);
        Graphics2D g = initG2(img);
        // Signature bright Roland Blue top & bottom framing stripes!
        g.setColor(new Color(0x1770D6));
        g.fillRect(0, 0, w, 14);
        g.fillRect(0, h - 10, w, 10);
        // Dark crisp section divider lines
        g.setColor(new Color(28, 32, 38));
        g.setStroke(new BasicStroke(2f));
        g.drawLine(0, 18, w, 18);
        g.drawLine(0, h - 14, w, h - 14);

        g.setFont(derive(fontCond, 16f, Font.BOLD));
        drawCentered(g, "HIGH", mapX(1.35, x0, x1, w), 42);
        drawCentered(g, "LOW", mapX(2.25, x0, x1, w), 42);
        drawCentered(g, "BRI", mapX(3.15, x0, x1, w), 42);

        String[] names = {"VOL", "TREBLE", "MIDDLE", "BASS", "DIST", "REVERB", "SPEED", "DEPTH"};
        double[] xs = {4.25, 5.35, 6.45, 7.55, 8.65, 9.75, 10.85, 11.95};
        for (int i = 0; i < names.length; i++) {
            float cx = mapX(xs[i], x0, x1, w);
            g.setColor(new Color(18, 22, 28));
            g.setFont(derive(fontCond, 15.5f, Font.BOLD));
            drawCentered(g, names[i], cx, 42);
            drawDialTicksModel(g, xs[i], 11.08, 0.49, x0, x1, 10.10, 12.25, w, h, new Color(30, 34, 42));
        }
        g.setColor(new Color(0x0E5CB8));
        g.setFont(derive(fontCond, 17f, Font.BOLD));
        drawCentered(g, "CHORUS", mapX(13.05, x0, x1, w), 42);
        drawCentered(g, "VIB / OFF", mapX(13.05, x0, x1, w), h - 20);
        g.setColor(new Color(180, 24, 24));
        drawCentered(g, "POWER", mapX(14.45, x0, x1, w), 42);
        g.dispose();
        return img;
    }

    // =========================================================================
    // 2. Fender '65 Twin Reverb (2x12 Blackface All-Tube Combo)
    // =========================================================================
    private static void buildFenderTwinReverb() throws IOException {
        String id = "fender_twin_reverb";
        Path mDir = ASSETS.resolve("models/block/amp/" + id);
        Path tDir = ASSETS.resolve("textures/block/amp/" + id);
        Files.createDirectories(mDir);
        Files.createDirectories(tDir);

        double x0 = 0.8, x1 = 15.2, y0 = 0.0, y1 = 11.4, z0 = 4.6, z1 = 11.4;
        double bodyY0 = 0.32;

        savePng(tDir.resolve("tolex.png"), tolexTexture(64, 64, 0x16171A, 8, 201));
        savePng(tDir.resolve("chrome.png"), brushedMetal(32, 32, 0xDAE0E8, 15, 4, 202));
        savePng(tDir.resolve("dark_metal.png"), brushedMetal(32, 32, 0x1E2025, 5, 3, 203));
        savePng(tDir.resolve("rubber.png"), tolexTexture(16, 16, 0x101114, 3, 204));
        savePng(tDir.resolve("grille.png"), drawTwinGrille(512, 320));
        savePng(tDir.resolve("panel.png"), drawTwinPanel(1024, 192, 1.15, 14.85));
        savePng(tDir.resolve("back.png"), drawTwinBack(512, 320, x0 + 0.5, x1 - 0.5, 0.85, y1 - 0.55, 9.9));
        savePng(tDir.resolve("jewel.png"), radialGlow(32, 32, 0xFF5538, 0x990A08));

        Geometry body = new Geometry();
        Geometry invExtras = new Geometry();

        // 4 rubber feet
        addRubberFeet(body, x0 + 0.9, x1 - 0.9, z0 + 0.9, z1 - 0.9, bodyY0);
        // Main black tolex shell
        box(body, x0, bodyY0, z0, x1, y1, z1, "tolex");
        // Chrome corner protectors
        addCornerGuards(body, x0, x1, bodyY0, y1, z0, z1, 0.72, "chrome");
        // Iconic Fender chrome tilt-back legs on both left & right sides!
        box(body, x0 - 0.14, 1.6, 7.6, x0 + 0.02, 8.8, 8.2, "chrome");
        box(body, x1 - 0.02, 1.6, 7.6, x1 + 0.14, 8.8, 8.2, "chrome");
        // Black Fender dogbone top handle
        addTopHandle(body, 8.0, y1, (z0 + z1) * 0.5, 3.2, "rubber", "chrome");

        // Iconic silver sparkle grille cloth (y = 0.85..8.75)
        addFrontTexturedPlate(body, x0 + 0.5, x1 - 0.5, 0.85, 8.75, z1, 0.04, "grille", "dark_metal");
        // Classic Blackface control panel (y = 9.0..10.95)
        addFrontTexturedPlate(body, 1.15, 14.85, 9.0, 10.95, z1, 0.05, "panel", "dark_metal");
        // Open-back Twin Reverb rear showing dual 12" Jensen speakers + top tube chassis
        addBackTexturedPlate(body, x0 + 0.5, x1 - 0.5, 0.85, y1 - 0.55, z0, 0.04, "back", "tolex");

        // Front & rear 1/4" jacks
        addJackFront(body, 1.85, 9.65, z1 + 0.05);
        addJackFront(body, 2.75, 9.65, z1 + 0.05);
        addJackBack(body, 6.0, 9.9, z0 - 0.04);
        addJackBack(body, 10.0, 9.9, z0 - 0.04);

        // Inventory skirted knobs, switches & diamond-cut ruby jewel lamp
        double[] kxs = {4.70, 5.80, 6.90, 8.00, 9.15, 10.30, 11.45};
        for (double kx : kxs) invExtras.extendTransformed(partKnobFender, kx, 9.65, z1 + 0.05, 0.40);
        for (double tx : new double[]{3.65, 12.50, 13.30}) {
            invExtras.extendTransformed(partToggleBase, tx, 9.65, z1 + 0.05, 1.0);
            invExtras.extendTransformed(partToggleBat, tx, 9.65, z1 + 0.16, 1.0);
        }
        invExtras.extendTransformed(partJewelBezel, 14.25, 9.65, z1 + 0.05, 0.26);
        invExtras.extendTransformed(partJewelOn, 14.25, 9.65, z1 + 0.05, 0.26);

        writeAmpOutputs(id, mDir, body, invExtras, 0.68, 0.9);
    }

    private static BufferedImage drawTwinGrille(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Random rng = new Random(210);
        // Classic Fender silver-black-turquoise sparkle weave
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int pattern = ((x + y) % 6 == 0 || (x - y + 600) % 6 == 0) ? 165 : ((x % 3 == 0) ? 128 : 88);
                int sparkle = rng.nextInt(26) - 10;
                int r = Math.clamp(pattern + sparkle, 45, 225);
                int g = Math.clamp(pattern + sparkle + 2, 48, 228);
                int b = Math.clamp(pattern + sparkle + 8, 55, 236);
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        Graphics2D g = initG2(img);
        // Faint twin 12" Jensen shadows behind sparkle cloth
        for (double frac : new double[]{0.28, 0.72}) {
            double cx = w * frac, cy = h * 0.52, r = h * 0.34;
            g.setColor(new Color(20, 24, 30, 58));
            g.fill(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
        }
        // Subtle black perimeter piping border
        g.setColor(new Color(22, 24, 28));
        g.setStroke(new BasicStroke(6f));
        g.drawRect(3, 3, w - 6, h - 6);
        // Iconic tilted chrome/silver script logo in top-left!
        g.translate(36, 66);
        g.rotate(Math.toRadians(-10));
        g.setFont(derive(fontSerifItalic, 44f, Font.BOLD | Font.ITALIC));
        g.setColor(new Color(18, 20, 24, 200));
        g.drawString("Bender", 3, 3);
        g.setColor(new Color(242, 246, 252));
        g.drawString("Bender", 0, 0);
        g.setStroke(new BasicStroke(3f));
        g.drawLine(8, 10, 128, 10);
        g.dispose();
        return img;
    }

    private static BufferedImage drawTwinPanel(int w, int h, double x0, double x1) {
        BufferedImage img = brushedMetal(w, h, 0x16181D, 5, 2, 211);
        Graphics2D g = initG2(img);
        // Classic white Blackface box graphics!
        g.setColor(new Color(235, 238, 242));
        g.setStroke(new BasicStroke(2.5f));
        g.drawRect(8, 8, w - 16, h - 16);
        g.drawLine(8, 46, w - 8, 46);

        g.setFont(derive(fontSerifItalic, 23f, Font.BOLD | Font.ITALIC));
        g.drawString("Twin Reverb-Amp", 24, 35);
        g.setFont(derive(fontCond, 17.5f, Font.BOLD));
        drawCentered(g, "VIBRATO CHANNEL", w * 0.52f, 34);

        // All labels sit crisply at baseline y=68, leaving generous clearance above knobs centered at y=9.65 (py=128, top=84)
        g.setFont(derive(fontCond, 16f, Font.BOLD));
        drawCentered(g, "VIB", mapX(1.85, x0, x1, w), 68);
        drawCentered(g, "NORM", mapX(2.75, x0, x1, w), 68);
        drawCentered(g, "BRIGHT", mapX(3.65, x0, x1, w), 68);

        String[] names = {"VOLUME", "TREBLE", "MIDDLE", "BASS", "REVERB", "SPEED", "INTENSITY"};
        double[] xs = {4.70, 5.80, 6.90, 8.00, 9.15, 10.30, 11.45};
        for (int i = 0; i < names.length; i++) {
            float cx = mapX(xs[i], x0, x1, w);
            g.setColor(new Color(238, 240, 244));
            g.setFont(derive(fontCond, 16.5f, Font.BOLD));
            drawCentered(g, names[i], cx, 68);
        }
        g.setColor(new Color(238, 240, 244));
        g.setFont(derive(fontCond, 15f, Font.BOLD));
        drawCentered(g, "STBY", mapX(12.50, x0, x1, w), 68);
        drawCentered(g, "PWR", mapX(13.30, x0, x1, w), 68);
        g.dispose();
        return img;
    }

    private static BufferedImage drawTwinBack(int w, int h, double x0, double x1, double y0, double y1, double jackY) {
        BufferedImage img = tolexTexture(w, h, 0x16171A, 6, 212);
        Graphics2D g = initG2(img);
        // Open-back dark speaker cavity revealing twin Jensen speaker magnets!
        g.setColor(new Color(14, 15, 18));
        g.fillRect(24, 96, w - 48, h - 130);
        for (double frac : new double[]{0.29, 0.71}) {
            double cx = w * frac, cy = h * 0.60;
            g.setColor(new Color(44, 48, 56));
            g.fill(new Ellipse2D.Double(cx - 70, cy - 70, 140, 140));
            g.setColor(new Color(128, 134, 144));
            g.fill(new Ellipse2D.Double(cx - 32, cy - 32, 64, 64));
            g.setColor(new Color(220, 175, 50));
            g.fill(new Ellipse2D.Double(cx - 18, cy - 18, 36, 36));
        }
        // Top black rear chassis strip with exact 3D jack alignment (remember back X is mirrored!)
        g.setColor(new Color(26, 28, 34));
        g.fillRect(16, 10, w - 32, 76);
        float jackPy = mapY(jackY, y0, y1, h);
        float lineX = mapBackX(6.0, x0, x1, w);
        float spkrX = mapBackX(10.0, x0, x1, w);
        g.setColor(new Color(190, 196, 206));
        g.setStroke(new BasicStroke(2f));
        g.drawOval(Math.round(lineX) - 11, Math.round(jackPy) - 11, 22, 22);
        g.drawOval(Math.round(spkrX) - 11, Math.round(jackPy) - 11, 22, 22);
        g.setFont(derive(fontCond, 15f, Font.BOLD));
        g.setColor(new Color(0x88D8FF));
        drawCentered(g, "LINE OUT", lineX, jackPy + 30);
        g.setColor(new Color(0xFF9448));
        drawCentered(g, "EXT SPEAKER", spkrX, jackPy + 30);
        g.dispose();
        return img;
    }

    // =========================================================================
    // 3. Marshall JCM800 2203 (100W Master Volume Head)
    // =========================================================================
    private static void buildMarshallJcm800() throws IOException {
        String id = "marshall_jcm800";
        Path mDir = ASSETS.resolve("models/block/amp/" + id);
        Path tDir = ASSETS.resolve("textures/block/amp/" + id);
        Files.createDirectories(mDir);
        Files.createDirectories(tDir);

        double x0 = 0.4, x1 = 15.6, y0 = 0.0, y1 = 6.6, z0 = 4.8, z1 = 11.2;
        double bodyY0 = 0.25;

        savePng(tDir.resolve("tolex.png"), tolexTexture(64, 64, 0x151618, 8, 301));
        savePng(tDir.resolve("piping.png"), tolexTexture(16, 16, 0xECEAE2, 3, 302));
        savePng(tDir.resolve("gold.png"), brushedMetal(64, 64, 0xD2A94C, 16, 4, 303));
        savePng(tDir.resolve("dark_metal.png"), brushedMetal(32, 32, 0x202226, 5, 3, 304));
        savePng(tDir.resolve("chrome.png"), brushedMetal(32, 32, 0xCED4DC, 12, 4, 305));
        savePng(tDir.resolve("rubber.png"), tolexTexture(16, 16, 0x101114, 3, 306));
        savePng(tDir.resolve("rocker_red.png"), radialGlow(32, 32, 0xFF3E30, 0xB81410));
        savePng(tDir.resolve("grille.png"), drawMarshallHeadGrille(512, 160));
        savePng(tDir.resolve("panel.png"), drawJcm800Panel(1024, 192, 0.85, 15.15));
        savePng(tDir.resolve("back.png"), drawAmpRear(512, 220, "MARSHMALL JCM 800 · MODEL 2203 · 100W", "4x EL34 · 3x ECC83",
                new double[]{3.5, 5.7, 8.1, 10.6, 12.8}, new String[]{"FX SEND", "FX RET", "LINE OUT", "SPKR 1", "SPKR 2"},
                2.1, x0 + 0.5, x1 - 0.5, 0.75, y1 - 0.65));

        Geometry body = new Geometry();
        Geometry invExtras = new Geometry();

        addRubberFeet(body, x0 + 0.9, x1 - 0.9, z0 + 0.8, z1 - 0.8, bodyY0);
        box(body, x0, bodyY0, z0, x1, y1, z1, "tolex");
        // Iconic white piping frame around front face!
        addPipingFrame(body, x0 + 0.25, x1 - 0.25, bodyY0 + 0.25, y1 - 0.25, z1 + 0.015, 0.14, "piping");
        // Top black handle with gold caps
        addTopHandle(body, 8.0, y1, (z0 + z1) * 0.5, 3.8, "dark_metal", "gold");

        // Upper black Marshall grille + white script logo + JCM800 plaque (y = 3.25..6.15)
        addFrontTexturedPlate(body, 0.85, 15.15, 3.25, 6.15, z1, 0.04, "grille", "dark_metal");
        // Lower brushed gold faceplate (y = 0.75..3.05)
        addFrontTexturedPlate(body, 0.85, 15.15, 0.75, 3.05, z1, 0.05, "panel", "gold");
        // Rear gold/black jack plate
        addBackTexturedPlate(body, x0 + 0.5, x1 - 0.5, 0.75, y1 - 0.65, z0, 0.04, "back", "dark_metal");

        // Front High/Low jacks + Rear FX/Line/Speaker jacks
        addJackFront(body, 13.70, 2.25, z1 + 0.05);
        addJackFront(body, 13.70, 1.45, z1 + 0.05);
        for (double rx : new double[]{3.5, 5.7, 8.1, 10.6, 12.8}) addJackBack(body, rx, 2.1, z0 - 0.04);

        // Inventory gold-top Marshall knobs + illuminated concave red rockers + diamond jewel!
        double[] kxs = {5.25, 6.65, 8.05, 9.45, 10.85, 12.25};
        for (double kx : kxs) invExtras.extendTransformed(partKnobMarshall, kx, 1.88, z1 + 0.05, 0.48);
        for (double rx : new double[]{1.75, 2.95}) {
            invExtras.extendTransformed(partRockerBezel, rx, 1.88, z1 + 0.05, 1.0);
            invExtras.extendTransformed(partRockerOn, rx, 1.88, z1 + 0.13, 1.0);
        }
        invExtras.extendTransformed(partJewelBezel, 4.05, 1.88, z1 + 0.05, 0.23);
        invExtras.extendTransformed(partJewelOn, 4.05, 1.88, z1 + 0.05, 0.23);

        writeAmpOutputs(id, mDir, body, invExtras, 0.68, 2.4);
    }

    private static BufferedImage drawMarshallHeadGrille(int w, int h) {
        BufferedImage img = basketweaveGrille(w, h, 0x1A1B1E, 310);
        Graphics2D g = initG2(img);
        // Classic centered white Marshall script logo
        g.setFont(derive(fontSerifItalic, 66f, Font.BOLD | Font.ITALIC));
        g.setColor(new Color(10, 10, 12, 220));
        drawCentered(g, "Marshmall", w * 0.5f + 3, h * 0.66f + 3);
        g.setColor(new Color(246, 245, 240));
        drawCentered(g, "Marshmall", w * 0.5f, h * 0.66f);

        // Iconic JCM800 gold/black badge in bottom-right corner
        g.setColor(new Color(16, 16, 18));
        g.fillRect(w - 134, h - 38, 120, 28);
        g.setColor(new Color(0xD8B04C));
        g.setStroke(new BasicStroke(2f));
        g.drawRect(w - 134, h - 38, 120, 28);
        g.setFont(derive(fontCond, 19f, Font.BOLD));
        drawCentered(g, "JCM 800", w - 74, h - 18);
        g.dispose();
        return img;
    }

    private static BufferedImage drawJcm800Panel(int w, int h, double x0, double x1) {
        BufferedImage img = brushedMetal(w, h, 0xD4AC4E, 14, 4, 311);
        Graphics2D g = initG2(img);
        Color INK = new Color(18, 16, 14);
        g.setColor(INK);
        g.setStroke(new BasicStroke(3f));
        g.drawRect(8, 8, w - 16, h - 16);

        g.setFont(derive(fontCond, 18f, Font.BOLD));
        drawCentered(g, "POWER", mapX(1.75, x0, x1, w), 38);
        drawCentered(g, "STANDBY", mapX(2.95, x0, x1, w), 38);
        drawCentered(g, "MAINS", mapX(4.05, x0, x1, w), 38);

        String[] names = {"PRESENCE", "BASS", "MIDDLE", "TREBLE", "MASTER", "PREAMP"};
        double[] xs = {5.25, 6.65, 8.05, 9.45, 10.85, 12.25};
        for (int i = 0; i < names.length; i++) {
            float cx = mapX(xs[i], x0, x1, w);
            g.setColor(INK);
            g.setFont(derive(fontCond, 19f, Font.BOLD));
            drawCentered(g, names[i], cx, 38);
            drawDialTicksModel(g, xs[i], 1.88, 0.56, x0, x1, 0.75, 3.05, w, h, INK);
        }

        float jx = mapX(13.70, x0, x1, w);
        g.setFont(derive(fontCond, 17f, Font.BOLD));
        drawCentered(g, "HIGH", jx, 38);
        drawCentered(g, "LOW", jx, h - 18);
        g.setFont(derive(fontCond, 14f, Font.BOLD));
        g.drawString("MK 2 MASTER MODEL 100W LEAD", 24, h - 18);
        g.dispose();
        return img;
    }

    // =========================================================================
    // 4. Marshall 1960A 4x12 Slanted Speaker Cabinet
    // =========================================================================
    private static void buildMarshall1960a() throws IOException {
        String id = "marshall_1960a";
        Path mDir = ASSETS.resolve("models/block/amp/" + id);
        Path tDir = ASSETS.resolve("textures/block/amp/" + id);
        Files.createDirectories(mDir);
        Files.createDirectories(tDir);

        double x0 = 0.3, x1 = 15.7, y0 = 0.0, y1 = 16.0, z0 = 3.6, z1 = 12.4;
        double bodyY0 = 0.55;
        double midY = 8.6;
        double topZ1 = 11.45; // Authentic slanted 1960A top baffle!

        savePng(tDir.resolve("tolex.png"), tolexTexture(64, 64, 0x161719, 8, 401));
        savePng(tDir.resolve("piping.png"), tolexTexture(16, 16, 0xEAE8E0, 3, 402));
        savePng(tDir.resolve("dark_metal.png"), brushedMetal(32, 32, 0x202226, 5, 3, 403));
        savePng(tDir.resolve("chrome.png"), brushedMetal(32, 32, 0xCED4DC, 12, 4, 404));
        savePng(tDir.resolve("rubber.png"), tolexTexture(16, 16, 0x101114, 3, 405));
        savePng(tDir.resolve("grille_top.png"), drawMarshall1960GrilleTop(512, 260));
        savePng(tDir.resolve("grille_bot.png"), drawMarshall1960GrilleBot(512, 260));
        savePng(tDir.resolve("back.png"), drawCabRear(512, 512, "MARSHMALL 1960A", "300W RMS · 4x12 CELESTIO G12T-75",
                6.5, 9.5, 7.8, x0 + 0.5, x1 - 0.5, bodyY0 + 0.6, y1 - 0.6));

        Geometry body = new Geometry();
        addCasters(body, x0 + 1.0, x1 - 1.0, z0 + 1.0, z1 - 1.2, bodyY0);
        // Slanted 4x12 Cabinet Prism (vertical lower half + angled upper baffle!)
        addSlantedCabinetBody(body, x0, x1, bodyY0, midY, y1, z0, z1, topZ1, "tolex");
        // Lower straight baffle grille + Upper angled baffle grille (interpolated along exact slant plane!)
        double topPlateY0 = midY + 0.12;
        double topPlateY1 = y1 - 0.6;
        double topPlateZ0 = z1 + (topZ1 - z1) * ((topPlateY0 - midY) / (y1 - midY));
        double topPlateZ1 = z1 + (topZ1 - z1) * ((topPlateY1 - midY) / (y1 - midY));
        addFrontTexturedPlate(body, x0 + 0.6, x1 - 0.6, bodyY0 + 0.6, midY - 0.12, z1, 0.05, "grille_bot", "dark_metal");
        addSlantedFrontPlate(body, x0 + 0.6, x1 - 0.6, topPlateY0, topPlateY1, topPlateZ0, topPlateZ1, 0.06, "grille_top");
        // Crisp white piping line across the slant crease & borders
        box(body, x0 + 0.55, midY - 0.12, z1 - 0.02, x1 - 0.55, midY + 0.12, z1 + 0.06, "piping");
        // Recessed side handles
        box(body, x0 - 0.06, 7.2, 6.8, x0 + 0.04, 9.4, 9.2, "dark_metal");
        box(body, x1 - 0.04, 7.2, 6.8, x1 + 0.06, 9.4, 9.2, "dark_metal");
        // Rear jackplate + SPEAKER IN & THRU jacks
        addBackTexturedPlate(body, x0 + 0.5, x1 - 0.5, bodyY0 + 0.6, y1 - 0.6, z0, 0.04, "back", "dark_metal");
        addJackBack(body, 6.5, 7.8, z0 - 0.04);
        addJackBack(body, 9.5, 7.8, z0 - 0.04);

        writeAmpOutputs(id, mDir, body, new Geometry(), 0.56, -0.3);
    }

    private static BufferedImage drawMarshall1960GrilleTop(int w, int h) {
        BufferedImage img = basketweaveGrille(w, h, 0x1D1E22, 410);
        Graphics2D g = initG2(img);
        drawDualSpeakerShadows(g, w, h, 0.52);
        // Classic white border piping
        g.setColor(new Color(236, 234, 226));
        g.setStroke(new BasicStroke(5f));
        g.drawRect(4, 4, w - 8, h - 8);
        // Large white Marshall script logo centered
        g.setFont(derive(fontSerifItalic, 72f, Font.BOLD | Font.ITALIC));
        g.setColor(new Color(8, 8, 10, 220));
        drawCentered(g, "Marshmall", w * 0.5f + 3, h * 0.56f + 3);
        g.setColor(new Color(246, 245, 240));
        drawCentered(g, "Marshmall", w * 0.5f, h * 0.56f);
        // Iconic 1960 corner diagonal badge in top-right!
        g.setColor(new Color(14, 14, 16));
        g.fillRect(w - 92, 16, 74, 26);
        g.setColor(new Color(0xDEC064));
        g.setStroke(new BasicStroke(2f));
        g.drawRect(w - 92, 16, 74, 26);
        g.setFont(derive(fontCond, 18f, Font.BOLD));
        drawCentered(g, "1960", w - 55, 35);
        g.dispose();
        return img;
    }

    private static BufferedImage drawMarshall1960GrilleBot(int w, int h) {
        BufferedImage img = basketweaveGrille(w, h, 0x1D1E22, 411);
        Graphics2D g = initG2(img);
        drawDualSpeakerShadows(g, w, h, 0.50);
        g.setColor(new Color(236, 234, 226));
        g.setStroke(new BasicStroke(5f));
        g.drawRect(4, 4, w - 8, h - 8);
        g.dispose();
        return img;
    }

    // =========================================================================
    // 5. Mesa/Boogie Dual Rectifier (3-Channel Solo Head — Chrome Diamond Plate)
    // =========================================================================
    private static void buildMesaDualRectifier() throws IOException {
        String id = "mesa_dual_rectifier";
        Path mDir = ASSETS.resolve("models/block/amp/" + id);
        Path tDir = ASSETS.resolve("textures/block/amp/" + id);
        Files.createDirectories(mDir);
        Files.createDirectories(tDir);

        double x0 = 0.8, x1 = 15.2, y0 = 0.0, y1 = 6.2, z0 = 4.6, z1 = 11.4;
        double bodyY0 = 0.25;

        savePng(tDir.resolve("tolex.png"), tolexTexture(64, 64, 0x131417, 7, 501));
        savePng(tDir.resolve("chrome.png"), brushedMetal(32, 32, 0xCFD6DF, 16, 5, 502));
        savePng(tDir.resolve("dark_metal.png"), brushedMetal(32, 32, 0x1D1F24, 6, 3, 503));
        savePng(tDir.resolve("rubber.png"), tolexTexture(16, 16, 0x111215, 3, 504));
        savePng(tDir.resolve("vent.png"), drawMesaVent(512, 128));
        savePng(tDir.resolve("panel.png"), drawMesaDiamondPanel(1024, 256, 1.15, 14.85));
        savePng(tDir.resolve("back.png"), drawAmpRear(512, 220, "MISO/BOOGIE DUAL RECTIFIER SOLO HEAD", "100W · 4x6L6 · 2x5U4G",
                new double[]{3.5, 5.7, 8.1, 10.6, 12.8}, new String[]{"FX SEND", "FX RET", "SLAVE OUT", "SPKR 1", "SPKR 2"},
                2.0, x0 + 0.5, x1 - 0.5, 0.75, y1 - 0.65));
        savePng(tDir.resolve("led_red.png"), radialGlow(32, 32, 0xFF3E30, 0xB80808));

        Geometry body = new Geometry();
        Geometry invExtras = new Geometry();

        addRubberFeet(body, x0 + 0.85, x1 - 0.85, z0 + 0.85, z1 - 0.85, bodyY0);
        box(body, x0, bodyY0, z0, x1, y1, z1, "tolex");
        addCornerGuards(body, x0, x1, bodyY0, y1, z0, z1, 0.72, "dark_metal");
        addTopHandle(body, 8.0, y1, (z0 + z1) * 0.5, 3.6, "rubber", "dark_metal");

        // Upper perforated vent window with warm glowing vacuum tube silhouettes + MESA/BOOGIE emblem!
        addFrontTexturedPlate(body, 1.15, 14.85, 3.85, 5.75, z1, 0.04, "vent", "dark_metal");
        // Iconic brushed chrome DIAMOND PLATE front control fascia (y = 0.75..3.70)
        addFrontTexturedPlate(body, 1.15, 14.85, 0.75, 3.70, z1, 0.05, "panel", "chrome");
        // Rear jackplate
        addBackTexturedPlate(body, x0 + 0.5, x1 - 0.5, 0.75, y1 - 0.65, z0, 0.04, "back", "dark_metal");

        // Front input + rear jacks
        addJackFront(body, 1.75, 1.72, z1 + 0.05);
        for (double rx : new double[]{3.5, 5.7, 8.1, 10.6, 12.8}) addJackBack(body, rx, 2.0, z0 - 0.04);

        // Inventory knurled chrome knobs, toggles & jewel/channel LEDs
        double[] topKxs = {4.15, 5.40, 6.65, 7.90, 9.15, 10.40, 11.75};
        for (double kx : topKxs) invExtras.extendTransformed(partKnobMesa, kx, 2.68, z1 + 0.05, 0.40);
        invExtras.extendTransformed(partKnobMesa, 11.75, 1.72, z1 + 0.05, 0.40);
        double[][] toggles = {{2.90, 2.68}, {4.80, 1.72}, {6.80, 1.72}, {13.15, 1.72}, {14.15, 1.72}};
        for (double[] t : toggles) {
            invExtras.extendTransformed(partToggleBase, t[0], t[1], z1 + 0.05, 1.0);
            invExtras.extendTransformed(partToggleBat, t[0], t[1], z1 + 0.16, 1.0);
        }
        invExtras.extendTransformed(partLedBezel, 2.90, 1.72, z1 + 0.05, 0.15);
        invExtras.extendTransformed(partLedRed, 2.90, 1.72, z1 + 0.05, 0.15);
        invExtras.extendTransformed(partJewelBezel, 13.65, 2.68, z1 + 0.05, 0.23);
        invExtras.extendTransformed(partJewelOn, 13.65, 2.68, z1 + 0.05, 0.23);

        writeAmpOutputs(id, mDir, body, invExtras, 0.68, 2.4);
    }

    private static BufferedImage drawMesaVent(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = initG2(img);
        g.setColor(new Color(14, 14, 16));
        g.fillRect(0, 0, w, h);
        // Subtle warm amber 6L6 vacuum tube glow behind the dark mesh!
        for (double frac : new double[]{0.22, 0.34, 0.66, 0.78}) {
            float cx = (float) (w * frac);
            g.setColor(new Color(255, 122, 32, 62));
            g.fill(new Ellipse2D.Double(cx - 24, h * 0.24, 48, h * 0.66));
            g.setColor(new Color(255, 195, 95, 88));
            g.fill(new Ellipse2D.Double(cx - 8, h * 0.40, 16, h * 0.34));
        }
        // Heavy black expanded-metal mesh bars
        g.setColor(new Color(22, 24, 28, 215));
        g.setStroke(new BasicStroke(2.5f));
        for (int x = -h; x < w + h; x += 12) {
            g.drawLine(x, 0, x + h, h);
            g.drawLine(x + h, 0, x, h);
        }
        // Bold chrome MESA / BOOGIE nameplate centered!
        g.setColor(new Color(16, 17, 20));
        g.fillRect(w / 2 - 118, h / 2 - 24, 236, 48);
        g.setColor(new Color(225, 230, 238));
        g.setStroke(new BasicStroke(3f));
        g.drawRect(w / 2 - 118, h / 2 - 24, 236, 48);
        g.setFont(derive(fontCond, 28f, Font.BOLD));
        drawCentered(g, "MISO / BOOGIE", w * 0.5f, h * 0.5f + 10);
        g.dispose();
        return img;
    }

    private static BufferedImage drawMesaDiamondPanel(int w, int h, double x0, double x1) {
        BufferedImage img = brushedMetal(w, h, 0xBCC5D0, 16, 4, 511);
        Graphics2D g = initG2(img);
        // Iconic raised chrome DIAMOND-PLATE tread pattern!
        for (int row = 0; row < h + 28; row += 28) {
            for (int col = 0; col < w + 28; col += 28) {
                int cx = col + ((row / 28) % 2 == 0 ? 0 : 14);
                boolean diag = (((row / 28) + (col / 28)) & 1) == 0;
                g.setStroke(new BasicStroke(4.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.setColor(new Color(242, 246, 252, 165));
                if (diag) g.drawLine(cx - 6, row - 6, cx + 6, row + 6);
                else g.drawLine(cx - 6, row + 6, cx + 6, row - 6);
                g.setColor(new Color(62, 68, 78, 125));
                if (diag) g.drawLine(cx - 5, row - 3, cx + 7, row + 9);
                else g.drawLine(cx - 5, row + 9, cx + 7, row - 3);
            }
        }
        // Dark contrasting silkscreen legend strips cleanly framing the 2-row diamond-plate controls
        g.setColor(new Color(14, 16, 20, 222));
        g.fillRoundRect(16, 10, w - 32, 30, 4, 4);
        g.fillRoundRect(16, h - 40, w - 32, 30, 4, 4);
        Color WHITE = new Color(242, 246, 252);
        g.setColor(WHITE);
        g.setFont(derive(fontCond, 16.5f, Font.BOLD));

        drawCentered(g, "CH 1/2/3", mapX(2.90, x0, x1, w), 31);
        String[] topNames = {"GAIN", "TREBLE", "MID", "BASS", "PRESENCE", "MASTER", "OUTPUT"};
        double[] topXs = {4.15, 5.40, 6.65, 7.90, 9.15, 10.40, 11.75};
        for (int i = 0; i < topNames.length; i++) {
            float cx = mapX(topXs[i], x0, x1, w);
            g.setColor(WHITE);
            g.setFont(derive(fontCond, 16.5f, Font.BOLD));
            drawCentered(g, topNames[i], cx, 31);
            drawDialTicksModel(g, topXs[i], 2.68, 0.45, x0, x1, 0.75, 3.70, w, h, new Color(24, 26, 32));
        }
        drawDialTicksModel(g, 11.75, 1.72, 0.45, x0, x1, 0.75, 3.70, w, h, new Color(24, 26, 32));

        g.setColor(WHITE);
        g.setFont(derive(fontCond, 16.5f, Font.BOLD));
        drawCentered(g, "PILOT", mapX(13.65, x0, x1, w), 31);

        g.setColor(WHITE);
        g.setFont(derive(fontCond, 15.5f, Font.BOLD));
        drawCentered(g, "INPUT", mapX(1.75, x0, x1, w), h - 19);
        drawCentered(g, "CH LED", mapX(2.90, x0, x1, w), h - 19);
        drawCentered(g, "DIODE / TUBE", mapX(4.80, x0, x1, w), h - 19);
        drawCentered(g, "SPONGY / BOLD", mapX(6.80, x0, x1, w), h - 19);
        drawCentered(g, "DUAL RECTIFIER", mapX(9.30, x0, x1, w), h - 19);
        drawCentered(g, "SOLO", mapX(11.75, x0, x1, w), h - 19);
        drawCentered(g, "STBY", mapX(13.15, x0, x1, w), h - 19);
        drawCentered(g, "PWR", mapX(14.15, x0, x1, w), h - 19);
        g.dispose();
        return img;
    }

    // =========================================================================
    // 6. Mesa/Boogie Rectifier 4x12 Oversized Cabinet
    // =========================================================================
    private static void buildMesaRectifier4x12() throws IOException {
        String id = "mesa_rectifier_4x12";
        Path mDir = ASSETS.resolve("models/block/amp/" + id);
        Path tDir = ASSETS.resolve("textures/block/amp/" + id);
        Files.createDirectories(mDir);
        Files.createDirectories(tDir);

        double x0 = 0.2, x1 = 15.8, y0 = 0.0, y1 = 16.0, z0 = 3.5, z1 = 12.5;
        double bodyY0 = 0.55;

        savePng(tDir.resolve("tolex.png"), tolexTexture(64, 64, 0x121316, 7, 601));
        savePng(tDir.resolve("dark_metal.png"), brushedMetal(32, 32, 0x1E2025, 5, 3, 602));
        savePng(tDir.resolve("chrome.png"), brushedMetal(32, 32, 0xC8D0DA, 12, 4, 603));
        savePng(tDir.resolve("rubber.png"), tolexTexture(16, 16, 0x0F1012, 3, 604));
        savePng(tDir.resolve("grille.png"), drawMesaCabGrille(512, 512));
        savePng(tDir.resolve("back.png"), drawCabRear(512, 512, "MISO RECTIFIER 4x12 OS", "240W · 4x12 CELESTIO VINTAGE 30",
                6.5, 9.5, 7.6, x0 + 0.5, x1 - 0.5, bodyY0 + 0.6, y1 - 0.6));

        Geometry body = new Geometry();
        addCasters(body, x0 + 1.0, x1 - 1.0, z0 + 1.0, z1 - 1.0, bodyY0);
        box(body, x0, bodyY0, z0, x1, y1, z1, "tolex");
        // Heavy armored leather/steel corner guards
        addCornerGuards(body, x0, x1, bodyY0, y1, z0, z1, 1.05, "dark_metal");
        // Front oversized black twisted-jute grille
        addFrontTexturedPlate(body, x0 + 0.6, x1 - 0.6, bodyY0 + 0.6, y1 - 0.6, z1, 0.05, "grille", "dark_metal");
        // Recessed side handles
        box(body, x0 - 0.06, 7.0, 6.8, x0 + 0.04, 9.4, 9.2, "dark_metal");
        box(body, x1 - 0.04, 7.0, 6.8, x1 + 0.06, 9.4, 9.2, "dark_metal");
        // Rear jackplate
        addBackTexturedPlate(body, x0 + 0.5, x1 - 0.5, bodyY0 + 0.6, y1 - 0.6, z0, 0.04, "back", "dark_metal");
        addJackBack(body, 6.5, 7.6, z0 - 0.04);
        addJackBack(body, 9.5, 7.6, z0 - 0.04);

        writeAmpOutputs(id, mDir, body, new Geometry(), 0.55, -0.3);
    }

    private static BufferedImage drawMesaCabGrille(int w, int h) {
        BufferedImage img = basketweaveGrille(w, h, 0x15161A, 610);
        Graphics2D g = initG2(img);
        // Subtle 4x12 V30 cone silhouettes behind black jute cloth
        for (double fy : new double[]{0.27, 0.71}) drawDualSpeakerShadows(g, w, h, fy);
        // Subtle dark-silver border piping
        g.setColor(new Color(95, 102, 112));
        g.setStroke(new BasicStroke(4f));
        g.drawRect(6, 6, w - 12, h - 12);
        // Iconic bottom-center silver-on-black MESA ENGINEERING badge!
        g.setColor(new Color(14, 15, 18));
        g.fillRect(w / 2 - 114, h - 76, 228, 48);
        g.setColor(new Color(225, 232, 240));
        g.setStroke(new BasicStroke(3f));
        g.drawRect(w / 2 - 114, h - 76, 228, 48);
        g.setFont(derive(fontCond, 24f, Font.BOLD));
        drawCentered(g, "MISO", w * 0.5f, h - 52);
        g.setFont(derive(fontCond, 14f, Font.BOLD));
        drawCentered(g, "ENGINEERING", w * 0.5f, h - 34);
        g.dispose();
        return img;
    }

    // =========================================================================
    // 7. EVH 5150III 100W 3-Channel Head
    // =========================================================================
    private static void buildEvh5150iii() throws IOException {
        String id = "evh_5150iii";
        Path mDir = ASSETS.resolve("models/block/amp/" + id);
        Path tDir = ASSETS.resolve("textures/block/amp/" + id);
        Files.createDirectories(mDir);
        Files.createDirectories(tDir);

        double x0 = 0.4, x1 = 15.6, y0 = 0.0, y1 = 6.4, z0 = 4.6, z1 = 11.4;
        double bodyY0 = 0.25;

        savePng(tDir.resolve("tolex.png"), tolexTexture(64, 64, 0x151619, 7, 701));
        savePng(tDir.resolve("dark_metal.png"), brushedMetal(32, 32, 0x1E2025, 5, 3, 702));
        savePng(tDir.resolve("chrome.png"), brushedMetal(32, 32, 0xD2D8E0, 12, 4, 703));
        savePng(tDir.resolve("rubber.png"), tolexTexture(16, 16, 0x101114, 3, 705));
        savePng(tDir.resolve("ivory.png"), brushedMetal(32, 32, 0xF0EEE6, 6, 2, 704));
        savePng(tDir.resolve("grille.png"), drawEvhHeadGrille(512, 160));
        savePng(tDir.resolve("panel.png"), drawEvhPanel(1024, 192, 0.75, 15.25));
        savePng(tDir.resolve("back.png"), drawAmpRear(512, 220, "EHV 5150III · 100W 3-CHANNEL HEAD", "8x ECC83S · 4x 6L6",
                new double[]{3.5, 5.7, 8.1, 10.6, 12.8}, new String[]{"FX SEND", "FX RET", "PRE OUT", "SPKR 1", "SPKR 2"},
                2.0, x0 + 0.5, x1 - 0.5, 0.75, y1 - 0.65));
        savePng(tDir.resolve("led_blue.png"), radialGlow(32, 32, 0x60B2FF, 0x1655D8));
        savePng(tDir.resolve("led_red.png"), radialGlow(32, 32, 0xFF4A38, 0xAA0C08));

        Geometry body = new Geometry();
        Geometry invExtras = new Geometry();

        addRubberFeet(body, x0 + 0.85, x1 - 0.85, z0 + 0.85, z1 - 0.85, bodyY0);
        box(body, x0, bodyY0, z0, x1, y1, z1, "tolex");
        addCornerGuards(body, x0, x1, bodyY0, y1, z0, z1, 0.65, "dark_metal");
        addTopHandle(body, 8.0, y1, (z0 + z1) * 0.5, 3.8, "dark_metal", "chrome");

        // Upper black perforated steel grille with iconic EVH stripes & emblem!
        addFrontTexturedPlate(body, 0.75, 15.25, 3.25, 5.95, z1, 0.04, "grille", "dark_metal");
        // Lower stark white/ivory steel fascia (y = 0.75..3.10)
        addFrontTexturedPlate(body, 0.75, 15.25, 0.75, 3.10, z1, 0.05, "panel", "ivory");
        // Rear jackplate
        addBackTexturedPlate(body, x0 + 0.5, x1 - 0.5, 0.75, y1 - 0.65, z0, 0.04, "back", "dark_metal");

        addJackFront(body, 1.45, 1.85, z1 + 0.05);
        for (double rx : new double[]{3.5, 5.7, 8.1, 10.6, 12.8}) addJackBack(body, rx, 2.0, z0 - 0.04);

        // Inventory sculpted cream chicken-head knobs, toggles & blue/red jewel lamps!
        double[] kxs = {3.85, 5.10, 6.35, 7.60, 8.85, 10.10, 11.35};
        for (double kx : kxs) invExtras.extendTransformed(partKnobEvh, kx, 1.85, z1 + 0.05, 0.45);
        for (double tx : new double[]{2.60, 12.75, 13.75}) {
            invExtras.extendTransformed(partToggleBase, tx, 1.85, z1 + 0.05, 1.0);
            invExtras.extendTransformed(partToggleBat, tx, 1.85, z1 + 0.16, 1.0);
        }
        invExtras.extendTransformed(partLedBezel, 2.60, 1.24, z1 + 0.05, 0.15);
        invExtras.extendTransformed(partLedBlue, 2.60, 1.24, z1 + 0.05, 0.15);
        invExtras.extendTransformed(partJewelBezel, 14.65, 1.85, z1 + 0.05, 0.24);
        invExtras.extendTransformed(partJewelOn, 14.65, 1.85, z1 + 0.05, 0.24);

        writeAmpOutputs(id, mDir, body, invExtras, 0.68, 2.4);
    }

    private static BufferedImage drawEvhHeadGrille(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = initG2(img);
        g.setColor(new Color(18, 19, 22));
        g.fillRect(0, 0, w, h);
        // Perforated steel grille dots
        g.setColor(new Color(34, 37, 42));
        for (int y = 4; y < h; y += 7) {
            for (int x = 4; x < w; x += 7) {
                g.fillRect(x, y, 3, 3);
            }
        }
        // Subtle signature diagonal EVH stripe accents in brushed steel!
        g.setColor(new Color(195, 200, 208, 120));
        g.setStroke(new BasicStroke(7f));
        g.drawLine(36, h, 148, 0);
        g.setStroke(new BasicStroke(3f));
        g.drawLine(62, h, 174, 0);
        g.setStroke(new BasicStroke(7f));
        g.drawLine(w - 148, h, w - 36, 0);
        // Bold chrome EVH emblem centered!
        g.setColor(new Color(14, 15, 18));
        g.fillRoundRect(w / 2 - 74, h / 2 - 34, 148, 68, 10, 10);
        g.setColor(new Color(235, 238, 244));
        g.setStroke(new BasicStroke(4f));
        g.drawRoundRect(w / 2 - 74, h / 2 - 34, 148, 68, 10, 10);
        g.setFont(derive(fontBold, 44f, Font.BOLD | Font.ITALIC));
        drawCentered(g, "EHV", w * 0.5f, h * 0.5f + 16);
        g.dispose();
        return img;
    }

    private static BufferedImage drawEvhPanel(int w, int h, double x0, double x1) {
        BufferedImage img = brushedMetal(w, h, 0xF0EEE8, 5, 2, 711);
        Graphics2D g = initG2(img);
        Color INK = new Color(16, 18, 22);
        g.setColor(INK);
        g.setStroke(new BasicStroke(3f));
        g.drawRect(8, 8, w - 16, h - 16);
        g.fillRect(8, 8, w - 16, 10);

        g.setFont(derive(fontCond, 18f, Font.BOLD));
        drawCentered(g, "INPUT", mapX(1.45, x0, x1, w), 42);
        drawCentered(g, "CH", mapX(2.60, x0, x1, w), 42);
        // Subtle Green/Blue/Red channel legend dots neatly below the 3D channel LED
        float chX = mapX(2.60, x0, x1, w);
        g.setColor(new Color(0x1EC838)); g.fillOval((int) chX - 18, h - 22, 8, 8);
        g.setColor(new Color(0x2078FF)); g.fillOval((int) chX - 4, h - 22, 8, 8);
        g.setColor(new Color(0xE82222)); g.fillOval((int) chX + 10, h - 22, 8, 8);

        String[] names = {"GAIN", "LOW", "MID", "HIGH", "VOLUME", "PRES", "RESON"};
        double[] xs = {3.85, 5.10, 6.35, 7.60, 8.85, 10.10, 11.35};
        for (int i = 0; i < names.length; i++) {
            float cx = mapX(xs[i], x0, x1, w);
            g.setColor(INK);
            g.setFont(derive(fontCond, 16.5f, Font.BOLD));
            drawCentered(g, names[i], cx, 42);
            drawDialTicksModel(g, xs[i], 1.85, 0.52, x0, x1, 0.75, 3.10, w, h, INK);
        }
        g.setColor(INK);
        g.setFont(derive(fontCond, 17f, Font.BOLD));
        drawCentered(g, "STBY", mapX(12.75, x0, x1, w), 42);
        drawCentered(g, "POWER", mapX(13.75, x0, x1, w), 42);
        g.setFont(derive(fontBold, 15f, Font.BOLD | Font.ITALIC));
        g.drawString("5150 III", w - 92, h - 18);
        g.dispose();
        return img;
    }

    // =========================================================================
    // 8. EVH 5150III 4x12 Cabinet
    // =========================================================================
    private static void buildEvh5150iii4x12() throws IOException {
        String id = "evh_5150iii_4x12";
        Path mDir = ASSETS.resolve("models/block/amp/" + id);
        Path tDir = ASSETS.resolve("textures/block/amp/" + id);
        Files.createDirectories(mDir);
        Files.createDirectories(tDir);

        double x0 = 0.3, x1 = 15.7, y0 = 0.0, y1 = 16.0, z0 = 3.6, z1 = 12.4;
        double bodyY0 = 0.55;

        savePng(tDir.resolve("tolex.png"), tolexTexture(64, 64, 0x151619, 7, 801));
        savePng(tDir.resolve("dark_metal.png"), brushedMetal(32, 32, 0x1E2025, 5, 3, 802));
        savePng(tDir.resolve("chrome.png"), brushedMetal(32, 32, 0xD2D8E0, 12, 4, 803));
        savePng(tDir.resolve("rubber.png"), tolexTexture(16, 16, 0x101114, 3, 804));
        savePng(tDir.resolve("grille.png"), drawEvhCabGrille(512, 512));
        savePng(tDir.resolve("back.png"), drawCabRear(512, 512, "EHV 5150III 4x12", "100W · 4x12 CELESTIO G12EHV",
                6.5, 9.5, 7.8, x0 + 0.5, x1 - 0.5, bodyY0 + 0.6, y1 - 0.6));

        Geometry body = new Geometry();
        addCasters(body, x0 + 1.0, x1 - 1.0, z0 + 1.0, z1 - 1.0, bodyY0);
        box(body, x0, bodyY0, z0, x1, y1, z1, "tolex");
        addCornerGuards(body, x0, x1, bodyY0, y1, z0, z1, 0.90, "dark_metal");
        addFrontTexturedPlate(body, x0 + 0.6, x1 - 0.6, bodyY0 + 0.6, y1 - 0.6, z1, 0.05, "grille", "dark_metal");
        box(body, x0 - 0.06, 7.2, 6.8, x0 + 0.04, 9.4, 9.2, "dark_metal");
        box(body, x1 - 0.04, 7.2, 6.8, x1 + 0.06, 9.4, 9.2, "dark_metal");
        addBackTexturedPlate(body, x0 + 0.5, x1 - 0.5, bodyY0 + 0.6, y1 - 0.6, z0, 0.04, "back", "dark_metal");
        addJackBack(body, 6.5, 7.8, z0 - 0.04);
        addJackBack(body, 9.5, 7.8, z0 - 0.04);

        writeAmpOutputs(id, mDir, body, new Geometry(), 0.56, -0.3);
    }

    private static BufferedImage drawEvhCabGrille(int w, int h) {
        BufferedImage img = basketweaveGrille(w, h, 0x18191D, 810);
        Graphics2D g = initG2(img);
        for (double fy : new double[]{0.27, 0.71}) drawDualSpeakerShadows(g, w, h, fy);
        // Subtle white/silver border piping
        g.setColor(new Color(220, 222, 228));
        g.setStroke(new BasicStroke(5f));
        g.drawRect(5, 5, w - 10, h - 10);
        // Bold EVH emblem badge centered near top
        g.setColor(new Color(14, 15, 18));
        g.fillRoundRect(w / 2 - 86, 48, 172, 74, 12, 12);
        g.setColor(new Color(240, 242, 246));
        g.setStroke(new BasicStroke(4f));
        g.drawRoundRect(w / 2 - 86, 48, 172, 74, 12, 12);
        g.setFont(derive(fontBold, 48f, Font.BOLD | Font.ITALIC));
        drawCentered(g, "EHV", w * 0.5f, 102);
        // Iconic 5150III corner badge bottom-right
        g.setColor(new Color(240, 238, 232));
        g.fillRect(w - 128, h - 46, 108, 28);
        g.setColor(new Color(16, 18, 22));
        g.setFont(derive(fontBold, 19f, Font.BOLD | Font.ITALIC));
        drawCentered(g, "5150 III", w - 74, h - 25);
        g.dispose();
        return img;
    }

    // =========================================================================
    // 9. Speaker Cable Item Texture (16x16 crisp coiled heavy-duty 14AWG cable)
    // =========================================================================
    private static void buildSpeakerCableItem() throws IOException {
        Path tex = ASSETS.resolve("textures/item/speaker_cable.png");
        Files.createDirectories(tex.getParent());
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        // Thick coiled black speaker jacket with bold red-gold heavy-duty 1/4" plugs
        g.setColor(new Color(0x1D1F24));
        g.setStroke(new BasicStroke(2.2f));
        g.drawOval(3, 4, 10, 8);
        g.setColor(new Color(0x323640));
        g.setStroke(new BasicStroke(1.2f));
        g.drawOval(4, 5, 8, 6);
        // Heavy-duty black/gold plug boots & tips
        g.setColor(new Color(0xCC3A28));
        g.fillRect(2, 11, 3, 2);
        g.fillRect(11, 11, 3, 2);
        g.setColor(new Color(0xE6C25A));
        g.fillRect(1, 12, 2, 2);
        g.fillRect(13, 12, 2, 2);
        g.dispose();
        ImageIO.write(img, "PNG", tex.toFile());

        String itemJson = """
                {
                  "parent": "minecraft:item/generated",
                  "textures": {
                    "layer0": "%s:item/speaker_cable"
                  }
                }
                """.formatted(MOD_ID);
        Files.writeString(ASSETS.resolve("models/item/speaker_cable.json"), itemJson, StandardCharsets.UTF_8);
    }

    // =========================================================================
    // Shared Rear Panel & Texture Generators
    // =========================================================================
    private static BufferedImage drawAmpRear(int w, int h, String title, String subtitle,
                                             double[] jackXs, String[] labels, double jackY,
                                             double x0, double x1, double y0, double y1) {
        BufferedImage img = tolexTexture(w, h, 0x16171A, 5, 901);
        Graphics2D g = initG2(img);
        // Brushed dark steel rear chassis panel
        g.setColor(new Color(24, 26, 32));
        g.fillRect(16, 16, w - 32, h - 32);
        g.setColor(new Color(95, 102, 112));
        g.setStroke(new BasicStroke(2f));
        g.drawRect(16, 16, w - 32, h - 32);

        float jackPy = mapY(jackY, y0, y1, h);
        boolean jacksAtTop = jackPy < h * 0.45f;
        float titleY = jacksAtTop ? h * 0.56f : 44f;
        float subY = titleY + 22f;

        g.setColor(new Color(235, 232, 224));
        g.setFont(derive(fontCond, 19f, Font.BOLD));
        drawCentered(g, title, w * 0.5f, titleY);
        g.setColor(new Color(170, 176, 188));
        g.setFont(derive(fontCond, 14f, Font.BOLD));
        drawCentered(g, subtitle, w * 0.5f, subY);

        float labelY = jacksAtTop ? (jackPy + 30f) : Math.min(h - 24f, jackPy + 28f);
        for (int i = 0; i < jackXs.length; i++) {
            float cx = mapBackX(jackXs[i], x0, x1, w);
            boolean isSpkr = labels[i].contains("SPKR");
            g.setColor(new Color(190, 196, 206));
            g.setStroke(new BasicStroke(2f));
            g.drawOval(Math.round(cx) - 11, Math.round(jackPy) - 11, 22, 22);
            g.setColor(isSpkr ? new Color(0xFF9448) : new Color(0x88D8FF));
            g.setFont(derive(fontCond, 12.5f, Font.BOLD));
            drawCentered(g, labels[i], cx, labelY);
        }
        g.dispose();
        return img;
    }

    private static BufferedImage drawCabRear(int w, int h, String title, String subtitle,
                                             double inX, double thruX, double jackY,
                                             double x0, double x1, double y0, double y1) {
        BufferedImage img = tolexTexture(w, h, 0x151619, 6, 902);
        Graphics2D g = initG2(img);
        float jackPy = mapY(jackY, y0, y1, h);
        // Center recessed steel jack dish plate aligned vertically around the actual 3D jacks!
        int pw = 248, ph = 188;
        int px = (w - pw) / 2;
        int py = Math.round(jackPy - 116);
        g.setColor(new Color(24, 26, 30));
        g.fillRoundRect(px, py, pw, ph, 10, 10);
        g.setColor(new Color(140, 146, 156));
        g.setStroke(new BasicStroke(3f));
        g.drawRoundRect(px, py, pw, ph, 10, 10);

        g.setColor(new Color(238, 236, 228));
        g.setFont(derive(fontCond, 21f, Font.BOLD));
        drawCentered(g, title, w * 0.5f, py + 38);
        g.setColor(new Color(175, 180, 190));
        g.setFont(derive(fontCond, 12.5f, Font.BOLD));
        drawCentered(g, subtitle, w * 0.5f, py + 58);

        float ix = mapBackX(inX, x0, x1, w);
        float tx = mapBackX(thruX, x0, x1, w);
        g.setColor(new Color(190, 196, 206));
        g.setStroke(new BasicStroke(2f));
        g.drawOval(Math.round(ix) - 11, Math.round(jackPy) - 11, 22, 22);
        g.drawOval(Math.round(tx) - 11, Math.round(jackPy) - 11, 22, 22);
        g.setColor(new Color(0xFF9648));
        g.setFont(derive(fontCond, 14.5f, Font.BOLD));
        drawCentered(g, "SPKR IN", ix, jackPy + 34);
        g.setColor(new Color(0xFFD278));
        drawCentered(g, "THRU", tx, jackPy + 34);
        g.dispose();
        return img;
    }

    private static BufferedImage basketweaveGrille(int w, int h, int baseRgb, long seed) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Random rng = new Random(seed);
        int br = (baseRgb >> 16) & 255, bg = (baseRgb >> 8) & 255, bb = baseRgb & 255;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int cell = (((x / 3) + (y / 3)) & 1) == 0 ? 10 : -8;
                int weave = ((x % 3 == 0) || (y % 3 == 0)) ? 6 : -4;
                int n = rng.nextInt(9) - 4;
                int r = Math.clamp(br + cell + weave + n, 6, 255);
                int g = Math.clamp(bg + cell + weave + n, 6, 255);
                int b = Math.clamp(bb + cell + weave + n, 6, 255);
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static void drawDualSpeakerShadows(Graphics2D g, int w, int h, double cyFrac) {
        for (double fx : new double[]{0.28, 0.72}) {
            double cx = w * fx, cy = h * cyFrac, r = Math.min(w, h) * 0.21;
            g.setColor(new Color(6, 7, 10, 95));
            g.fill(new Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
            g.setColor(new Color(20, 22, 28, 70));
            g.fill(new Ellipse2D.Double(cx - r * 0.35, cy - r * 0.35, r * 0.7, r * 0.7));
        }
    }

    private static void drawDialTicksModel(Graphics2D g, double mx, double my, double radiusModel,
                                           double x0, double x1, double y0, double y1, int w, int h, Color col) {
        float cx = mapX(mx, x0, x1, w);
        float cy = mapY(my, y0, y1, h);
        double rx = radiusModel * w / (x1 - x0);
        double ry = radiusModel * h / (y1 - y0);
        g.setColor(col);
        g.setStroke(new BasicStroke(2.2f));
        for (int i = 0; i <= 10; i++) {
            double ang = Math.toRadians(225 - i * 27.0);
            double inner = 0.88, outer = (i % 5 == 0 ? 1.07 : 1.00);
            g.draw(new Line2D.Double(cx + Math.cos(ang) * rx * inner, cy - Math.sin(ang) * ry * inner,
                    cx + Math.cos(ang) * rx * outer, cy - Math.sin(ang) * ry * outer));
        }
    }

    // =========================================================================
    // 3D Geometry Builders (1/16-block model units)
    // =========================================================================
    private static void addCasters(Geometry mesh, double x0, double x1, double z0, double z1, double height) {
        for (double x : new double[]{x0, x1}) {
            for (double z : new double[]{z0, z1}) {
                box(mesh, x - 0.38, height - 0.14, z - 0.38, x + 0.38, height, z + 0.38, "chrome");
                box(mesh, x - 0.18, 0.0, z - 0.26, x + 0.18, height - 0.10, z + 0.26, "rubber");
            }
        }
    }

    private static void addRubberFeet(Geometry mesh, double x0, double x1, double z0, double z1, double height) {
        for (double x : new double[]{x0, x1}) {
            for (double z : new double[]{z0, z1}) {
                box(mesh, x - 0.35, 0.0, z - 0.35, x + 0.35, height, z + 0.35, "rubber");
            }
        }
    }

    private static void addCornerGuards(Geometry mesh, double x0, double x1, double y0, double y1,
                                        double z0, double z1, double s, String mat) {
        double e = 0.04;
        for (double cx : new double[]{x0, x1}) {
            double gx0 = cx == x0 ? x0 - e : x1 - s;
            double gx1 = cx == x0 ? x0 + s : x1 + e;
            for (double cy : new double[]{y0, y1}) {
                double gy0 = cy == y0 ? y0 - e : y1 - s;
                double gy1 = cy == y0 ? y0 + s : y1 + e;
                for (double cz : new double[]{z0, z1}) {
                    double gz0 = cz == z0 ? z0 - e : z1 - s;
                    double gz1 = cz == z0 ? z0 + s : z1 + e;
                    box(mesh, gx0, gy0, gz0, gx1, gy1, gz1, mat);
                }
            }
        }
    }

    private static void addTopHandle(Geometry mesh, double cx, double topY, double cz, double width, String strapMat, String capMat) {
        double hw = width * 0.5;
        box(mesh, cx - hw - 0.35, topY, cz - 0.36, cx - hw + 0.15, topY + 0.34, cz + 0.36, capMat);
        box(mesh, cx + hw - 0.15, topY, cz - 0.36, cx + hw + 0.35, topY + 0.34, cz + 0.36, capMat);
        box(mesh, cx - hw, topY + 0.18, cz - 0.24, cx + hw, topY + 0.42, cz + 0.24, strapMat);
    }

    private static void addPipingFrame(Geometry mesh, double x0, double x1, double y0, double y1, double z, double t, String mat) {
        box(mesh, x0, y1 - t, z - 0.02, x1, y1, z + 0.05, mat);
        box(mesh, x0, y0, z - 0.02, x1, y0 + t, z + 0.05, mat);
        box(mesh, x0, y0, z - 0.02, x0 + t, y1, z + 0.05, mat);
        box(mesh, x1 - t, y0, z - 0.02, x1, y1, z + 0.05, mat);
    }

    private static void addSlantedCabinetBody(Geometry mesh, double x0, double x1, double y0, double midY, double y1,
                                              double z0, double z1, double topZ1, String mat) {
        // Lower vertical half
        box(mesh, x0, y0, z0, x1, midY, z1, mat);
        // Upper slanted trapezoid prism: back at z0, front slopes from (midY, z1) -> (y1, topZ1)
        // Top
        mesh.face(mat, new double[][]{{x0, y1, z0}, {x0, y1, topZ1}, {x1, y1, topZ1}, {x1, y1, z0}}, null);
        // Back (-Z)
        mesh.face(mat, new double[][]{{x1, y1, z0}, {x1, midY, z0}, {x0, midY, z0}, {x0, y1, z0}}, null);
        // Slanted Front (+Z)
        mesh.face(mat, new double[][]{{x0, y1, topZ1}, {x0, midY, z1}, {x1, midY, z1}, {x1, y1, topZ1}}, null);
        // Right (+X)
        mesh.face(mat, new double[][]{{x1, y1, topZ1}, {x1, midY, z1}, {x1, midY, z0}, {x1, y1, z0}}, null);
        // Left (-X)
        mesh.face(mat, new double[][]{{x0, y1, z0}, {x0, midY, z0}, {x0, midY, z1}, {x0, y1, topZ1}}, null);
    }

    private static void addFrontTexturedPlate(Geometry mesh, double x0, double x1, double y0, double y1,
                                              double zBase, double thick, String faceMat, String edgeMat) {
        double zOut = zBase + thick;
        double[][] uvs = {{0, 0}, {0, 1}, {1, 1}, {1, 0}}; // NeoForge OBJ default flip_v=false: v=0 is image top (y1)
        mesh.face(faceMat, new double[][]{{x0, y1, zOut}, {x0, y0, zOut}, {x1, y0, zOut}, {x1, y1, zOut}}, uvs);
        mesh.face(edgeMat, new double[][]{{x0, y1, zBase}, {x0, y1, zOut}, {x1, y1, zOut}, {x1, y1, zBase}}, null);
        mesh.face(edgeMat, new double[][]{{x0, y0, zOut}, {x0, y0, zBase}, {x1, y0, zBase}, {x1, y0, zOut}}, null);
        mesh.face(edgeMat, new double[][]{{x0, y1, zBase}, {x0, y0, zBase}, {x0, y0, zOut}, {x0, y1, zOut}}, null);
        mesh.face(edgeMat, new double[][]{{x1, y1, zOut}, {x1, y0, zOut}, {x1, y0, zBase}, {x1, y1, zBase}}, null);
    }

    private static void addSlantedFrontPlate(Geometry mesh, double x0, double x1, double y0, double y1,
                                             double zBot, double zTop, double offset, String faceMat) {
        double zb = zBot + offset, zt = zTop + offset;
        double[][] uvs = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        mesh.face(faceMat, new double[][]{{x0, y1, zt}, {x0, y0, zb}, {x1, y0, zb}, {x1, y1, zt}}, uvs);
    }

    private static void addBackTexturedPlate(Geometry mesh, double x0, double x1, double y0, double y1,
                                             double zBase, double thick, String faceMat, String edgeMat) {
        double zOut = zBase - thick;
        double[][] uvs = {{0, 0}, {0, 1}, {1, 1}, {1, 0}};
        mesh.face(faceMat, new double[][]{{x1, y1, zOut}, {x1, y0, zOut}, {x0, y0, zOut}, {x0, y1, zOut}}, uvs);
        mesh.face(edgeMat, new double[][]{{x0, y1, zOut}, {x0, y1, zBase}, {x1, y1, zBase}, {x1, y1, zOut}}, null);
        mesh.face(edgeMat, new double[][]{{x0, y0, zBase}, {x0, y0, zOut}, {x1, y0, zOut}, {x1, y0, zBase}}, null);
    }

    private static void addJackFront(Geometry mesh, double cx, double cy, double z) {
        addRadialRingZ(mesh, cx, cy, z, z + 0.04, 0.28, 0.28, 16, "chrome");
        addRadialRingZ(mesh, cx, cy, z + 0.04, z + 0.14, 0.24, 0.22, 6, "chrome"); // authentic hex nut!
        addRadialRingZ(mesh, cx, cy, z + 0.14, z + 0.18, 0.17, 0.16, 16, "chrome");
        addRadialRingZ(mesh, cx, cy, z + 0.15, z + 0.185, 0.12, 0.12, 16, "dark_metal");
    }

    private static void addJackBack(Geometry mesh, double cx, double cy, double z) {
        addRadialRingZ(mesh, cx, cy, z - 0.04, z, 0.28, 0.28, 16, "chrome");
        addRadialRingZ(mesh, cx, cy, z - 0.14, z - 0.04, 0.22, 0.24, 6, "chrome");
        addRadialRingZ(mesh, cx, cy, z - 0.18, z - 0.14, 0.16, 0.17, 16, "chrome");
        addRadialRingZ(mesh, cx, cy, z - 0.185, z - 0.15, 0.12, 0.12, 16, "dark_metal");
    }

    // =========================================================================
    // Museum-Grade Standalone 3D Hardware Parts (Knobs, Toggles, Rockers, Jewels, LEDs)
    // =========================================================================
    private static void buildHardwareParts() throws IOException {
        Path mDir = ASSETS.resolve("models/block/amp/parts");
        Path tDir = ASSETS.resolve("textures/block/amp/parts");
        Files.createDirectories(mDir);
        Files.createDirectories(tDir);

        // High-resolution procedural hardware textures
        savePng(tDir.resolve("black_flute.png"), tolexTexture(64, 64, 0x1D1F24, 5, 9501));
        savePng(tDir.resolve("black_gloss.png"), brushedMetal(64, 64, 0x16171B, 4, 2, 9502));
        savePng(tDir.resolve("chrome_machined.png"), brushedMetal(64, 64, 0xD8DFE8, 18, 4, 9503));
        savePng(tDir.resolve("brass_polished.png"), brushedMetal(64, 64, 0xDEC064, 18, 4, 9504));
        savePng(tDir.resolve("ivory_gloss.png"), brushedMetal(64, 64, 0xF3EFE4, 5, 2, 9505));
        savePng(tDir.resolve("pointer_white.png"), brushedMetal(16, 16, 0xF6F7FA, 2, 1, 9506));
        savePng(tDir.resolve("pointer_black.png"), brushedMetal(16, 16, 0x101216, 2, 1, 9507));
        savePng(tDir.resolve("cap_roland_silver.png"), drawSpunMetalCap(256, 0xE2E7EE, 0xAEB6C2, 0x101216, true, 0.86));
        savePng(tDir.resolve("cap_marshall_gold.png"), drawSpunMetalCap(256, 0xE8C45C, 0xB68B2C, 0x12100E, true, 0.88));
        savePng(tDir.resolve("cap_mesa_chrome.png"), drawSpunMetalCap(256, 0xDDE4EE, 0x9CA6B4, 0x121418, true, 0.84));
        savePng(tDir.resolve("knurl_chrome.png"), drawKnurledChromeTexture(256, 128));
        savePng(tDir.resolve("skirt_fender.png"), drawFenderNumberedSkirt(256));
        savePng(tDir.resolve("rocker_on.png"), drawRockerTexture(128, true));
        savePng(tDir.resolve("rocker_off.png"), drawRockerTexture(128, false));
        savePng(tDir.resolve("jewel_on.png"), drawJewelTexture(128, true));
        savePng(tDir.resolve("jewel_off.png"), drawJewelTexture(128, false));
        savePng(tDir.resolve("led_red.png"), drawLedGlassTexture(64, 0xFF6B58, 0xE01414, true));
        savePng(tDir.resolve("led_green.png"), drawLedGlassTexture(64, 0x7CFF8A, 0x16C832, true));
        savePng(tDir.resolve("led_orange.png"), drawLedGlassTexture(64, 0xFFD060, 0xE86C0A, true));
        savePng(tDir.resolve("led_blue.png"), drawLedGlassTexture(64, 0x82D2FF, 0x1666F0, true));
        savePng(tDir.resolve("led_off.png"), drawLedGlassTexture(64, 0x464B54, 0x1E2026, false));

        // 1. Roland JC-120 Silver-Top Fluted Knob (unit radius = 1.0, height = 0.86)
        partKnobRoland = buildKnobRolandSilver();
        // 2. Fender '65 Twin Reverb 6-Lobe Scalloped Numbered-Skirt Knob
        partKnobFender = buildKnobFenderSkirted();
        // 3. Marshall JCM800 Flared Fluted Skirt + Spun-Gold Cap Knob
        partKnobMarshall = buildKnobMarshallGold();
        // 4. Mesa/Boogie Dual Rectifier Machined Diamond-Knurled Chrome Knob
        partKnobMesa = buildKnobMesaKnurled();
        // 5. EVH 5150III Sculpted Vintage Cream Dakaware Chicken-Head Knob
        partKnobEvh = buildKnobEvhChickenHead();
        // 6. Toggle Switch Base (Washer + Hex Nut + Bushing) & Smooth Lathed Teardrop Bat
        partToggleBase = buildToggleBase();
        partToggleBat = buildToggleBat();
        // 7. Illuminated Marshall/Roland Concave-Face Rocker Switch
        partRockerBezel = buildRockerBezel();
        partRockerOn = buildRockerPaddle("parts/rocker_on");
        partRockerOff = buildRockerPaddle("parts/rocker_off");
        // 8. Diamond-Cut Multi-Faceted Pilot Jewel Lamp
        partJewelBezel = buildJewelBezel();
        partJewelOn = buildJewelDome("parts/jewel_on");
        partJewelOff = buildJewelDome("parts/jewel_off");
        // 9. Panel-Mount Chrome LED Bezel & Glossy Hemispherical LED Domes
        partLedBezel = buildLedBezel();
        partLedRed = buildLedDome("parts/led_red");
        partLedGreen = buildLedDome("parts/led_green");
        partLedOrange = buildLedDome("parts/led_orange");
        partLedBlue = buildLedDome("parts/led_blue");
        partLedOff = buildLedDome("parts/led_off");

        Map<String, Geometry> allParts = new LinkedHashMap<>();
        allParts.put("knob_roland_silver", partKnobRoland);
        allParts.put("knob_fender_skirted", partKnobFender);
        allParts.put("knob_marshall_gold", partKnobMarshall);
        allParts.put("knob_mesa_knurled", partKnobMesa);
        allParts.put("knob_evh_chicken_head", partKnobEvh);
        allParts.put("toggle_base", partToggleBase);
        allParts.put("toggle_bat", partToggleBat);
        allParts.put("rocker_bezel", partRockerBezel);
        allParts.put("rocker_paddle_on", partRockerOn);
        allParts.put("rocker_paddle_off", partRockerOff);
        allParts.put("jewel_bezel", partJewelBezel);
        allParts.put("jewel_on", partJewelOn);
        allParts.put("jewel_off", partJewelOff);
        allParts.put("led_bezel", partLedBezel);
        allParts.put("led_red", partLedRed);
        allParts.put("led_green", partLedGreen);
        allParts.put("led_orange", partLedOrange);
        allParts.put("led_blue", partLedBlue);
        allParts.put("led_off", partLedOff);

        TreeSet<String> usedMats = new TreeSet<>();
        for (var entry : allParts.entrySet()) {
            for (Face f : entry.getValue().faces) usedMats.add(f.material);
            entry.getValue().write(mDir.resolve(entry.getKey() + ".obj"), "parts.mtl");
            Files.writeString(mDir.resolve(entry.getKey() + ".json"),
                    objJson(MOD_ID + ":models/block/amp/parts/" + entry.getKey() + ".obj",
                            MOD_ID + ":block/amp/parts/chrome_machined", null, 0, 0),
                    StandardCharsets.UTF_8);
        }

        StringBuilder mtl = new StringBuilder();
        for (String m : usedMats) {
            String texName = m.startsWith("parts/") ? m.substring("parts/".length()) : m;
            Path png = tDir.resolve(texName + ".png");
            if (!Files.exists(png)) throw new IOException("Missing hardware part texture: " + png);
            mtl.append("newmtl ").append(m).append("\nKd 1.0 1.0 1.0\nmap_Kd ")
                    .append(MOD_ID).append(":block/amp/parts/").append(texName).append("\n\n");
        }
        Files.writeString(mDir.resolve("parts.mtl"), mtl.toString().trim() + "\n", StandardCharsets.US_ASCII);
    }

    private static Geometry buildKnobRolandSilver() {
        Geometry g = new Geometry();
        // Flared bottom satin skirt (r=1.04 -> 0.96)
        addLatheBand(g, 0.00, 0.14, 1.04, 0.96, 24, 0.0, 0.0, "parts/black_gloss", false);
        // Sculpted 20-flute vertical grip barrel (40 angular steps alternating peaks/valleys!)
        addFlutedBand(g, 0.14, 0.72, 0.96, 0.89, 0.055, 20, "parts/black_flute");
        // Smooth chamfered shoulder up to silver top cap
        addLatheBand(g, 0.72, 0.80, 0.89, 0.78, 24, 0.0, 0.0, "parts/black_gloss", false);
        // Slightly raised brushed silver aluminum top plate with radial cap UV!
        addLatheBand(g, 0.80, 0.86, 0.78, 0.75, 24, 0.0, 0.0, "parts/chrome_machined", false);
        addDiskCapZ(g, 0.86, 0.75, 24, "parts/cap_roland_silver");
        // Subtle 3D inlaid pointer bar on top + vertical bevel tick on front rim
        box(g, -0.055, 0.12, 0.855, 0.055, 0.73, 0.885, "parts/pointer_black");
        return g;
    }

    private static Geometry buildKnobFenderSkirted() {
        Geometry g = new Geometry();
        // Iconic flared numbered Fender Blackface skirt (1-10 silkscreen mapped radially!)
        addSkirtFrustum(g, 0.00, 0.28, 1.12, 0.84, 24, "parts/skirt_fender");
        // Authentic 6-lobe deeply scalloped Fender grip body (36 segments = 6 smooth finger valleys!)
        addFlutedBand(g, 0.26, 0.80, 0.83, 0.67, 0.11, 6, "parts/black_gloss");
        // Domed top bevel + flat gloss cap
        addLatheBand(g, 0.80, 0.86, 0.67, 0.56, 24, 0.0, 0.0, "parts/black_gloss", false);
        addDiskCapZ(g, 0.86, 0.56, 24, "parts/black_gloss");
        // Crisp iconic ivory-white Fender pointer line across top & running down the front slope!
        box(g, -0.055, 0.04, 0.845, 0.055, 0.57, 0.885, "parts/pointer_white");
        double[][] slopePts = {
                {-0.055, 0.57, 0.875}, {-0.055, 0.82, 0.28},
                {0.055, 0.82, 0.28}, {0.055, 0.57, 0.875}
        };
        g.face("parts/pointer_white", slopePts, null);
        box(g, -0.055, 0.78, 0.25, 0.055, 0.85, 0.34, "parts/pointer_white");
        return g;
    }

    private static Geometry buildKnobMarshallGold() {
        Geometry g = new Geometry();
        // Flared matte-black base skirt
        addLatheBand(g, 0.00, 0.18, 1.06, 0.90, 24, 0.0, 0.0, "parts/black_gloss", false);
        // Tapered 24-flute ribbed Marshall grip barrel
        addFlutedBand(g, 0.18, 0.74, 0.90, 0.80, 0.045, 24, "parts/black_flute");
        // Stepped gleaming polished brass collar + spun-gold top cap!
        addLatheBand(g, 0.74, 0.82, 0.80, 0.75, 24, 0.0, 0.0, "parts/brass_polished", false);
        addLatheBand(g, 0.82, 0.87, 0.75, 0.72, 24, 0.0, 0.0, "parts/brass_polished", false);
        addDiskCapZ(g, 0.87, 0.72, 24, "parts/cap_marshall_gold");
        // Crisp inlaid black pointer stripe
        box(g, -0.055, 0.10, 0.865, 0.055, 0.70, 0.895, "parts/pointer_black");
        return g;
    }

    private static Geometry buildKnobMesaKnurled() {
        Geometry g = new Geometry();
        // Machined bottom chamfer ring
        addLatheBand(g, 0.00, 0.10, 0.96, 0.94, 24, 0.0, 0.0, "parts/chrome_machined", false);
        // Solid cylindrical barrel with wrapped diamond-knurled stainless texture!
        addLatheBand(g, 0.10, 0.76, 0.94, 0.94, 24, 0.0, 0.0, "parts/knurl_chrome", true);
        // Machined 45-degree beveled chrome top rim
        addLatheBand(g, 0.76, 0.85, 0.94, 0.82, 24, 0.0, 0.0, "parts/chrome_machined", false);
        // Spun stainless steel top face + deep enameled black indicator line & front notch!
        addDiskCapZ(g, 0.85, 0.82, 24, "parts/cap_mesa_chrome");
        box(g, -0.06, 0.10, 0.845, 0.06, 0.81, 0.878, "parts/pointer_black");
        box(g, -0.05, 0.80, 0.52, 0.05, 0.965, 0.84, "parts/pointer_black");
        return g;
    }

    private static Geometry buildKnobEvhChickenHead() {
        Geometry g = new Geometry();
        // Circular cream base collar
        addLatheBand(g, 0.00, 0.14, 0.66, 0.62, 20, 0.0, 0.0, "parts/ivory_gloss", false);
        // Authentic 2D sculpted Dakaware chicken-head contour extruded with beveled top crest!
        // Counter-clockwise outline in XY plane (nose pointing cleanly to +Y = 1.15, rounded tail at -Y = -0.62)
        double[][] contour = {
                {0.00, 1.16},   // sharp beak tip (+Y)
                {-0.18, 0.82},  // left beak flank
                {-0.30, 0.42},  // left cheek
                {-0.46, 0.16},  // left hub shoulder
                {-0.56, -0.14}, // left rear bulge
                {-0.46, -0.44}, // left rear curve
                {-0.22, -0.60}, // left tail
                {0.00, -0.64},  // tail center
                {0.22, -0.60},  // right tail
                {0.46, -0.44},  // right rear curve
                {0.56, -0.14},  // right rear bulge
                {0.46, 0.16},   // right hub shoulder
                {0.30, 0.42},   // right cheek
                {0.18, 0.82}    // right beak flank
        };
        int n = contour.length;
        double zBase = 0.12, zMid = 0.64, zTop = 0.84;
        // Extruded vertical-tapered walls (base -> mid) & sculpted beveled upper crest (mid -> top)
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double[] a = contour[i], b = contour[j];
            // Taper gently inward as Z rises for molded Bakelite draft angle
            double sMid = 0.88, sTop = 0.56;
            double[] a0 = {a[0], a[1], zBase}, b0 = {b[0], b[1], zBase};
            double[] a1 = {a[0] * sMid, a[1] * sMid, zMid}, b1 = {b[0] * sMid, b[1] * sMid, zMid};
            double[] a2 = {a[0] * sTop, a[1] * sTop, zTop}, b2 = {b[0] * sTop, b[1] * sTop, zTop};
            g.face("parts/ivory_gloss", new double[][]{a0, b0, b1, a1}, null);
            g.face("parts/ivory_gloss", new double[][]{a1, b1, b2, a2}, null);
        }
        // Top cap fan from center (0, 0.08, zTop + 0.03)
        double[] center = {0.0, 0.08, zTop + 0.03};
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double[] a2 = {contour[i][0] * 0.56, contour[i][1] * 0.56, zTop};
            double[] b2 = {contour[j][0] * 0.56, contour[j][1] * 0.56, zTop};
            g.face("parts/ivory_gloss", new double[][]{center, a2, b2}, null);
        }
        // Crisp dark pointer ridge running along the beak spine & subtle brass hub detail
        box(g, -0.045, 0.12, zTop - 0.01, 0.045, 0.66, zTop + 0.045, "parts/pointer_black");
        addLatheBand(g, zTop + 0.02, zTop + 0.04, 0.11, 0.11, 10, 0.0, 0.0, "parts/brass_polished", false);
        addDiskCapZ(g, zTop + 0.04, 0.11, 10, "parts/brass_polished");
        return g;
    }

    private static Geometry buildToggleBase() {
        Geometry g = new Geometry();
        // Chrome dress washer
        addLatheBand(g, 0.00, 0.035, 0.25, 0.24, 16, 0.0, 0.0, "parts/chrome_machined", false);
        addDiskCapZ(g, 0.035, 0.24, 16, "parts/chrome_machined");
        // Authentic 6-sided chrome hex nut!
        addLatheBand(g, 0.035, 0.125, 0.20, 0.195, 6, 0.0, 0.0, "parts/chrome_machined", false);
        addDiskCapZ(g, 0.125, 0.195, 6, "parts/chrome_machined");
        // Threaded center collar
        addLatheBand(g, 0.125, 0.165, 0.12, 0.11, 14, 0.0, 0.0, "parts/chrome_machined", false);
        addDiskCapZ(g, 0.165, 0.11, 14, "parts/black_flute");
        return g;
    }

    private static Geometry buildToggleBat() {
        Geometry g = new Geometry();
        // Smooth lathed chrome teardrop toggle handle (narrow neck -> gently flaring bat -> spherical tip!)
        double[][] profile = {
                {0.00, 0.055},
                {0.10, 0.062},
                {0.24, 0.088},
                {0.34, 0.105},
                {0.40, 0.098},
                {0.44, 0.062},
                {0.46, 0.012}
        };
        for (int i = 0; i + 1 < profile.length; i++) {
            addLatheBand(g, profile[i][0], profile[i + 1][0], profile[i][1], profile[i + 1][1],
                    14, 0.0, 0.0, "parts/chrome_machined", false);
        }
        addDiskCapZ(g, 0.46, 0.012, 14, "parts/chrome_machined");
        return g;
    }

    private static Geometry buildRockerBezel() {
        Geometry g = new Geometry();
        // Beveled matte-black switch bezel frame (4 perimeter rails leaving recessed center pocket)
        double ow = 0.34, oh = 0.45, iw = 0.27, ih = 0.38, d = 0.11;
        box(g, -ow, ih, 0.0, ow, oh, d, "parts/black_gloss");
        box(g, -ow, -oh, 0.0, ow, -ih, d, "parts/black_gloss");
        box(g, -ow, -ih, 0.0, -iw, ih, d, "parts/black_gloss");
        box(g, iw, -ih, 0.0, ow, ih, d, "parts/black_gloss");
        box(g, -iw, -ih, 0.0, iw, ih, 0.03, "parts/black_flute");
        return g;
    }

    private static Geometry buildRockerPaddle(String mat) {
        Geometry g = new Geometry();
        // Concave-curved front ruby-red paddle (6 vertical slices curving gently outward at top & bottom!)
        double hw = 0.25, hh = 0.36;
        int slices = 6;
        for (int i = 0; i < slices; i++) {
            double t0 = -1.0 + 2.0 * i / slices;
            double t1 = -1.0 + 2.0 * (i + 1) / slices;
            double y0 = t0 * hh, y1 = t1 * hh;
            // Subtle ergonomic concave saddle dip in center (0.20) flaring to 0.26 at top/bottom lips
            double z0 = 0.20 + 0.065 * t0 * t0;
            double z1 = 0.20 + 0.065 * t1 * t1;
            double v0 = 0.5 - 0.5 * t0, v1 = 0.5 - 0.5 * t1;
            // Curved front face (+Z)
            g.face(mat, new double[][]{{-hw, y1, z1}, {-hw, y0, z0}, {hw, y0, z0}, {hw, y1, z1}},
                    new double[][]{{0, v1}, {0, v0}, {1, v0}, {1, v1}});
            // Left & right sculpted flanks
            g.face(mat, new double[][]{{-hw, y1, 0}, {-hw, y0, 0}, {-hw, y0, z0}, {-hw, y1, z1}}, null);
            g.face(mat, new double[][]{{hw, y1, z1}, {hw, y0, z0}, {hw, y0, 0}, {hw, y1, 0}}, null);
        }
        // Top & bottom end lips
        double zEnd = 0.265;
        g.face(mat, new double[][]{{-hw, hh, 0}, {-hw, hh, zEnd}, {hw, hh, zEnd}, {hw, hh, 0}}, null);
        g.face(mat, new double[][]{{-hw, -hh, zEnd}, {-hw, -hh, 0}, {hw, -hh, 0}, {hw, -hh, zEnd}}, null);
        return g;
    }

    private static Geometry buildJewelBezel() {
        Geometry g = new Geometry();
        // Stepped machined chrome pilot-lamp collar with fine outer chamfer
        addLatheBand(g, 0.00, 0.14, 1.28, 1.24, 16, 0.0, 0.0, "parts/chrome_machined", false);
        addLatheBand(g, 0.14, 0.24, 1.24, 1.06, 16, 0.0, 0.0, "parts/chrome_machined", false);
        addDiskCapZ(g, 0.24, 1.06, 16, "parts/chrome_machined");
        return g;
    }

    private static Geometry buildJewelDome(String mat) {
        Geometry g = new Geometry();
        // Authentic 16-faceted diamond-cut crystal dome (3 faceted crown rings!)
        addLatheBand(g, 0.20, 0.44, 1.00, 0.84, 12, 0.0, 0.0, mat, false);
        addLatheBand(g, 0.44, 0.66, 0.84, 0.50, 12, 0.0, 0.0, mat, false);
        addLatheBand(g, 0.66, 0.78, 0.50, 0.22, 8, 0.0, 0.0, mat, false);
        addDiskCapZ(g, 0.78, 0.22, 8, mat);
        return g;
    }

    private static Geometry buildLedBezel() {
        Geometry g = new Geometry();
        addLatheBand(g, 0.00, 0.14, 1.26, 1.12, 16, 0.0, 0.0, "parts/chrome_machined", false);
        addDiskCapZ(g, 0.14, 1.12, 16, "parts/chrome_machined");
        return g;
    }

    private static Geometry buildLedDome(String mat) {
        Geometry g = new Geometry();
        // Smooth hemispherical glossy glass LED lens with planar radial UV mapping (one continuous glossy highlight!)
        addPlanarDomeBand(g, 0.12, 0.34, 0.96, 0.90, 16, mat);
        addPlanarDomeBand(g, 0.34, 0.54, 0.90, 0.68, 16, mat);
        addPlanarDomeBand(g, 0.54, 0.68, 0.68, 0.32, 16, mat);
        addDiskCapZ(g, 0.68, 0.32, 16, mat);
        return g;
    }

    private static void addPlanarDomeBand(Geometry g, double z0, double z1, double r0, double r1, int sides, String mat) {
        for (int i = 0; i < sides; i++) {
            int j = (i + 1) % sides;
            double a = i * Math.PI * 2.0 / sides;
            double b = j * Math.PI * 2.0 / sides;
            double ca = Math.cos(a), sa = Math.sin(a);
            double cb = Math.cos(b), sb = Math.sin(b);
            g.face(mat,
                    new double[][]{{ca * r0, sa * r0, z0}, {cb * r0, sb * r0, z0}, {cb * r1, sb * r1, z1}, {ca * r1, sa * r1, z1}},
                    new double[][]{
                            {0.5 + 0.46 * ca * r0, 0.5 - 0.46 * sa * r0},
                            {0.5 + 0.46 * cb * r0, 0.5 - 0.46 * sb * r0},
                            {0.5 + 0.46 * cb * r1, 0.5 - 0.46 * sb * r1},
                            {0.5 + 0.46 * ca * r1, 0.5 - 0.46 * sa * r1}
                    });
        }
    }

    private static void addRadialRingZ(Geometry mesh, double cx, double cy, double z0, double z1,
                                       double r0, double r1, int sides, String mat) {
        double[][] ring0 = new double[sides][3];
        double[][] ring1 = new double[sides][3];
        for (int i = 0; i < sides; i++) {
            double a = i * Math.PI * 2.0 / sides;
            ring0[i] = new double[]{cx + Math.cos(a) * r0, cy + Math.sin(a) * r0, z0};
            ring1[i] = new double[]{cx + Math.cos(a) * r1, cy + Math.sin(a) * r1, z1};
        }
        for (int i = 0; i < sides; i++) {
            int j = (i + 1) % sides;
            mesh.face(mat, new double[][]{ring0[i], ring0[j], ring1[j], ring1[i]}, null);
        }
        for (int i = 1; i + 1 < sides; i++) {
            mesh.face(mat, new double[][]{ring1[0], ring1[i], ring1[i + 1]}, null);
            mesh.face(mat, new double[][]{ring0[0], ring0[i + 1], ring0[i]}, null);
        }
    }

    private static void addLatheBand(Geometry g, double z0, double z1, double r0, double r1, int sides,
                                     double phase0, double phase1, String mat, boolean wrapCylUv) {
        for (int i = 0; i < sides; i++) {
            int j = (i + 1) % sides;
            double a0 = i * Math.PI * 2.0 / sides + phase0;
            double b0 = j * Math.PI * 2.0 / sides + phase0;
            double a1 = i * Math.PI * 2.0 / sides + phase1;
            double b1 = j * Math.PI * 2.0 / sides + phase1;
            double[][] pts = {
                    {Math.cos(a0) * r0, Math.sin(a0) * r0, z0},
                    {Math.cos(b0) * r0, Math.sin(b0) * r0, z0},
                    {Math.cos(b1) * r1, Math.sin(b1) * r1, z1},
                    {Math.cos(a1) * r1, Math.sin(a1) * r1, z1}
            };
            double[][] uvs = null;
            if (wrapCylUv) {
                double u0 = (double) i / sides;
                double u1 = (double) (i + 1) / sides;
                uvs = new double[][]{{u0, 1}, {u1, 1}, {u1, 0}, {u0, 0}};
            }
            g.face(mat, pts, uvs);
        }
    }

    private static void addFlutedBand(Geometry g, double z0, double z1, double rBot, double rTop,
                                      double amp, int flutes, String mat) {
        int steps = flutes * 4;
        for (int i = 0; i < steps; i++) {
            int j = (i + 1) % steps;
            double a = i * Math.PI * 2.0 / steps;
            double b = j * Math.PI * 2.0 / steps;
            double fa = Math.cos(flutes * a);
            double fb = Math.cos(flutes * b);
            double r0a = rBot + amp * fa, r0b = rBot + amp * fb;
            double r1a = rTop + amp * fa, r1b = rTop + amp * fb;
            g.face(mat, new double[][]{
                    {Math.cos(a) * r0a, Math.sin(a) * r0a, z0},
                    {Math.cos(b) * r0b, Math.sin(b) * r0b, z0},
                    {Math.cos(b) * r1b, Math.sin(b) * r1b, z1},
                    {Math.cos(a) * r1a, Math.sin(a) * r1a, z1}
            }, null);
        }
    }

    private static void addSkirtFrustum(Geometry g, double z0, double z1, double rBot, double rTop, int sides, String mat) {
        // Maps outer skirt bevel radially onto a circular skirt PNG (radius rBot -> 0.49, rTop -> 0.34)
        for (int i = 0; i < sides; i++) {
            int j = (i + 1) % sides;
            double a = i * Math.PI * 2.0 / sides;
            double b = j * Math.PI * 2.0 / sides;
            double ca = Math.cos(a), sa = Math.sin(a);
            double cb = Math.cos(b), sb = Math.sin(b);
            double[][] pts = {
                    {ca * rBot, sa * rBot, z0},
                    {cb * rBot, sb * rBot, z0},
                    {cb * rTop, sb * rTop, z1},
                    {ca * rTop, sa * rTop, z1}
            };
            double[][] uvs = {
                    {0.5 + 0.48 * ca, 0.5 - 0.48 * sa},
                    {0.5 + 0.48 * cb, 0.5 - 0.48 * sb},
                    {0.5 + 0.31 * cb, 0.5 - 0.31 * sb},
                    {0.5 + 0.31 * ca, 0.5 - 0.31 * sa}
            };
            g.face(mat, pts, uvs);
        }
    }

    private static void addDiskCapZ(Geometry g, double z, double r, int sides, String mat) {
        double[] center = {0, 0, z};
        double[] centerUv = {0.5, 0.5};
        for (int i = 0; i < sides; i++) {
            int j = (i + 1) % sides;
            double a = i * Math.PI * 2.0 / sides;
            double b = j * Math.PI * 2.0 / sides;
            double ca = Math.cos(a), sa = Math.sin(a);
            double cb = Math.cos(b), sb = Math.sin(b);
            g.face(mat,
                    new double[][]{center, {ca * r, sa * r, z}, {cb * r, sb * r, z}},
                    new double[][]{centerUv, {0.5 + 0.49 * ca, 0.5 - 0.49 * sa}, {0.5 + 0.49 * cb, 0.5 - 0.49 * sb}});
        }
    }

    private static BufferedImage drawSpunMetalCap(int size, int lightRgb, int darkRgb, int pointerRgb,
                                                  boolean hasPointer, double pointerLen) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        int lr = (lightRgb >> 16) & 255, lg = (lightRgb >> 8) & 255, lb = lightRgb & 255;
        int dr = (darkRgb >> 16) & 255, dg = (darkRgb >> 8) & 255, db = darkRgb & 255;
        double c = size * 0.5;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double dx = (x - c) / c, dy = (y - c) / c;
                double dist = Math.hypot(dx, dy);
                double ang = Math.atan2(dy, dx);
                // Authentic anisotropic conical spun-metal sheen + fine concentric lathe rings!
                double cone = 0.5 + 0.5 * Math.cos(2.0 * (ang + 0.55));
                double ring = 0.5 + 0.5 * Math.sin(dist * 95.0);
                double bevel = dist > 0.88 ? Math.max(0.0, 1.0 - (dist - 0.88) * 4.5) : 1.0;
                double t = Math.clamp((0.68 * cone + 0.14 * ring + 0.18 * (1.0 - dist * 0.35)) * bevel, 0.0, 1.0);
                int r = Math.clamp((int) Math.round(dr + (lr - dr) * t), 0, 255);
                int g = Math.clamp((int) Math.round(dg + (lg - dg) * t), 0, 255);
                int b = Math.clamp((int) Math.round(db + (lb - db) * t), 0, 255);
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        Graphics2D g = initG2(img);
        // Subtle chamfered rim highlight
        g.setColor(new Color(255, 255, 255, 65));
        g.setStroke(new BasicStroke(3f));
        g.drawOval(8, 8, size - 16, size - 16);
        if (hasPointer) {
            int pw = Math.max(8, size / 18);
            int topY = (int) Math.round(c - c * pointerLen);
            int botY = (int) Math.round(c - c * 0.12);
            g.setColor(new Color(pointerRgb));
            g.fillRoundRect((size - pw) / 2, topY, pw, botY - topY, 3, 3);
        }
        g.dispose();
        return img;
    }

    private static BufferedImage drawKnurledChromeTexture(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        // High-precision cross-hatched diamond knurling for Mesa/Boogie Dual Rectifier knobs!
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double d1 = Math.abs(Math.sin((x + y) * Math.PI / 8.0));
                double d2 = Math.abs(Math.sin((x - y) * Math.PI / 8.0));
                double facet = Math.min(d1, d2);
                double shade = 0.28 + 0.72 * Math.pow(facet, 0.65);
                // Vertical metallic gradient
                double vGrad = 0.88 + 0.12 * Math.sin(y * Math.PI / h);
                int v = Math.clamp((int) Math.round(238 * shade * vGrad), 28, 248);
                img.setRGB(x, y, (v << 16) | (Math.min(255, v + 3) << 8) | Math.min(255, v + 8));
            }
        }
        return img;
    }

    private static BufferedImage drawFenderNumberedSkirt(int size) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = initG2(img);
        g.setColor(new Color(18, 20, 24));
        g.fillRect(0, 0, size, size);
        double c = size * 0.5;
        // Subtle glossy skirt specular ring
        g.setColor(new Color(44, 48, 56));
        g.setStroke(new BasicStroke(6f));
        g.drawOval(16, 16, size - 32, size - 32);
        // Classic white 1..10 numerals around the skirt bevel!
        g.setColor(new Color(238, 240, 246));
        g.setFont(derive(fontBold, 16f, Font.BOLD));
        for (int n = 1; n <= 10; n++) {
            double deg = 225.0 - (n - 1) * 30.0;
            double rad = Math.toRadians(deg);
            double r = size * 0.40;
            double x = c + Math.cos(rad) * r;
            double y = c - Math.sin(rad) * r;
            var oldTx = g.getTransform();
            g.translate(x, y);
            g.rotate(Math.toRadians(90.0 - deg));
            drawCentered(g, Integer.toString(n), 0, 5);
            g.setTransform(oldTx);
        }
        g.dispose();
        return img;
    }

    private static BufferedImage drawRockerTexture(int size, boolean lit) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        double c = size * 0.5;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double dx = (x - c) / c, dy = (y - c) / c;
                double d = Math.min(1.0, Math.hypot(dx * 0.95, dy * 0.72));
                int r, g, b;
                if (lit) {
                    // Warm glowing internal incandescent bulb core inside ruby rocker!
                    double glow = Math.pow(1.0 - d, 1.35);
                    r = Math.clamp((int) Math.round(188 + 67 * glow), 0, 255);
                    g = Math.clamp((int) Math.round(22 + 130 * glow * glow), 0, 255);
                    b = Math.clamp((int) Math.round(16 + 48 * glow * glow), 0, 255);
                } else {
                    double sheen = Math.pow(1.0 - d, 1.8);
                    r = Math.clamp((int) Math.round(92 + 54 * sheen), 0, 255);
                    g = Math.clamp((int) Math.round(12 + 14 * sheen), 0, 255);
                    b = Math.clamp((int) Math.round(12 + 12 * sheen), 0, 255);
                }
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static BufferedImage drawJewelTexture(int size, boolean lit) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        double c = size * 0.5;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double dx = (x - c) / c, dy = (y - c) / c;
                double dist = Math.min(1.0, Math.hypot(dx, dy));
                double ang = Math.atan2(dy, dx);
                // Diamond-cut crystal facet sparkle modulation
                double facet = 0.85 + 0.15 * Math.cos(ang * 12.0 + dist * 6.0);
                int r, g, b;
                if (lit) {
                    double hot = Math.pow(1.0 - dist, 1.4) * facet;
                    r = Math.clamp((int) Math.round(195 + 60 * hot), 0, 255);
                    g = Math.clamp((int) Math.round(28 + 195 * hot * hot), 0, 255);
                    b = Math.clamp((int) Math.round(18 + 115 * hot * hot * hot), 0, 255);
                } else {
                    double gl = Math.pow(1.0 - dist, 1.6) * facet;
                    r = Math.clamp((int) Math.round(68 + 62 * gl), 0, 255);
                    g = Math.clamp((int) Math.round(8 + 14 * gl), 0, 255);
                    b = Math.clamp((int) Math.round(10 + 14 * gl), 0, 255);
                }
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static BufferedImage drawLedGlassTexture(int size, int coreRgb, int rimRgb, boolean lit) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        int cr = (coreRgb >> 16) & 255, cg = (coreRgb >> 8) & 255, cb = coreRgb & 255;
        int rr = (rimRgb >> 16) & 255, rg = (rimRgb >> 8) & 255, rb = rimRgb & 255;
        double c = size * 0.5;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double dx = (x - c) / c, dy = (y - c) / c;
                double t = Math.min(1.0, Math.hypot(dx, dy));
                double spec = Math.exp(-16.0 * (Math.pow(dx + 0.26, 2) + Math.pow(dy + 0.26, 2)));
                double mix = Math.pow(1.0 - t, lit ? 1.1 : 1.5);
                int r = Math.clamp((int) Math.round(rr + (cr - rr) * mix + (lit ? 95 : 55) * spec), 0, 255);
                int g = Math.clamp((int) Math.round(rg + (cg - rg) * mix + (lit ? 95 : 55) * spec), 0, 255);
                int b = Math.clamp((int) Math.round(rb + (cb - rb) * mix + (lit ? 95 : 55) * spec), 0, 255);
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static void box(Geometry mesh, double x0, double y0, double z0, double x1, double y1, double z1, String mat) {
        mesh.face(mat, new double[][]{{x0, y1, z0}, {x0, y1, z1}, {x1, y1, z1}, {x1, y1, z0}}, null);
        mesh.face(mat, new double[][]{{x0, y0, z1}, {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}}, null);
        mesh.face(mat, new double[][]{{x0, y1, z1}, {x0, y0, z1}, {x1, y0, z1}, {x1, y1, z1}}, null);
        mesh.face(mat, new double[][]{{x1, y1, z0}, {x1, y0, z0}, {x0, y0, z0}, {x0, y1, z0}}, null);
        mesh.face(mat, new double[][]{{x1, y1, z1}, {x1, y0, z1}, {x1, y0, z0}, {x1, y1, z0}}, null);
        mesh.face(mat, new double[][]{{x0, y1, z0}, {x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}}, null);
    }

    // =========================================================================
    // Output Writer: OBJ + MTL + JSON + Blockstate + Baked Item Model
    // =========================================================================
    private static void writeAmpOutputs(String id, Path mDir, Geometry body, Geometry invExtras,
                                        double guiScale, double guiY) throws IOException {
        String texPrefix = MOD_ID + ":block/amp/" + id + "/";
        String partsTexPrefix = MOD_ID + ":block/amp/parts/";
        String modelPrefix = MOD_ID + ":models/block/amp/" + id + "/";
        String mtlFile = id + ".mtl";
        Path tDir = ASSETS.resolve("textures/block/amp/" + id);
        Path partsTDir = ASSETS.resolve("textures/block/amp/parts");

        body.write(mDir.resolve("body.obj"), mtlFile);
        Geometry inv = new Geometry();
        inv.extend(body);
        inv.extend(invExtras);
        inv.write(mDir.resolve("inventory.obj"), mtlFile);

        TreeSet<String> mats = new TreeSet<>();
        for (Face f : inv.faces) mats.add(f.material);
        StringBuilder mtl = new StringBuilder();
        for (String m : mats) {
            if (m.startsWith("parts/")) {
                String pName = m.substring("parts/".length());
                Path png = partsTDir.resolve(pName + ".png");
                if (!Files.exists(png)) throw new IOException("Missing shared part texture for " + id + ": " + png);
                mtl.append("newmtl ").append(m).append("\nKd 1.0 1.0 1.0\nmap_Kd ").append(partsTexPrefix).append(pName).append("\n\n");
            } else {
                Path png = tDir.resolve(m + ".png");
                if (!Files.exists(png)) throw new IOException("Missing amp texture for " + id + ": " + png);
                mtl.append("newmtl ").append(m).append("\nKd 1.0 1.0 1.0\nmap_Kd ").append(texPrefix).append(m).append("\n\n");
            }
        }
        Files.writeString(mDir.resolve(mtlFile), mtl.toString().trim() + "\n", StandardCharsets.US_ASCII);

        Files.writeString(mDir.resolve("body.json"), objJson(modelPrefix + "body.obj", texPrefix + "tolex", null, 0, 0), StandardCharsets.UTF_8);

        String blockstate = """
                {
                  "variants": {
                    "facing=south": { "model": "%s:block/amp/%s/body", "y": 0 },
                    "facing=west":  { "model": "%s:block/amp/%s/body", "y": 90 },
                    "facing=north": { "model": "%s:block/amp/%s/body", "y": 180 },
                    "facing=east":  { "model": "%s:block/amp/%s/body", "y": 270 }
                  }
                }
                """.formatted(MOD_ID, id, MOD_ID, id, MOD_ID, id, MOD_ID, id);
        Files.writeString(ASSETS.resolve("blockstates/" + id + ".json"), blockstate, StandardCharsets.UTF_8);

        Files.writeString(ASSETS.resolve("models/item/" + id + ".json"),
                objJson(modelPrefix + "inventory.obj", texPrefix + "tolex", "minecraft:block/block", guiScale, guiY),
                StandardCharsets.UTF_8);
    }

    private static String objJson(String objModel, String particleTex, String parent, double guiScale, double guiY) {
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
                      "rotation": [24, 212, 0],
                      "translation": [0, %.2f, 0],
                      "scale": [%.2f, %.2f, %.2f]
                    },
                    "ground": {
                      "translation": [0, 2.0, 0],
                      "scale": [0.48, 0.48, 0.48]
                    },
                    "fixed": {
                      "rotation": [0, 180, 0],
                      "translation": [0, 0, -1.5],
                      "scale": [0.78, 0.78, 0.78]
                    },
                    "thirdperson_righthand": {
                      "rotation": [65, 160, 0],
                      "translation": [0, 1.5, 0],
                      "scale": [0.42, 0.42, 0.42]
                    },
                    "firstperson_righthand": {
                      "rotation": [0, 155, 0],
                      "translation": [0, 1.0, 0],
                      "scale": [0.44, 0.44, 0.44]
                    }
                  }
                }
                """, objModel, particleTex, parent, guiY, guiScale, guiScale, guiScale);
    }

    // =========================================================================
    // Low-Level OBJ & Procedural Texture Utilities
    // =========================================================================
    private record Face(String material, double[][] points, double[][] uvs) {}

    private static final class Geometry {
        final List<Face> faces = new ArrayList<>();

        void face(String material, double[][] points, double[][] uvs) {
            if (uvs == null) {
                double[][] def = {{0.1, 0.1}, {0.9, 0.1}, {0.9, 0.9}, {0.1, 0.9}};
                uvs = new double[points.length][2];
                for (int i = 0; i < points.length; i++) uvs[i] = def[i % def.length];
            }
            faces.add(new Face(material, points, uvs));
        }

        void extend(Geometry other) { faces.addAll(other.faces); }

        void extendTransformed(Geometry other, double tx, double ty, double tz, double scale) {
            for (Face f : other.faces) {
                double[][] pts = new double[f.points.length][3];
                for (int i = 0; i < f.points.length; i++) {
                    pts[i][0] = f.points[i][0] * scale + tx;
                    pts[i][1] = f.points[i][1] * scale + ty;
                    pts[i][2] = f.points[i][2] * scale + tz;
                }
                faces.add(new Face(f.material, pts, f.uvs));
            }
        }

        void write(Path path, String mtlLib) throws IOException {
            Map<String, Integer> verts = new LinkedHashMap<>();
            Map<String, Integer> uvs = new LinkedHashMap<>();
            List<String> lines = new ArrayList<>();
            String last = null;
            for (Face f : faces) {
                if (!f.material.equals(last)) { lines.add("usemtl " + f.material); last = f.material; }
                StringBuilder sb = new StringBuilder("f");
                for (int i = 0; i < f.points.length; i++) {
                    double[] p = f.points[i], t = f.uvs[i];
                    String vk = String.format(Locale.ROOT, "%.6f %.6f %.6f", p[0] / 16.0, p[1] / 16.0, p[2] / 16.0);
                    String tk = String.format(Locale.ROOT, "%.6f %.6f", t[0], t[1]);
                    int vi = verts.computeIfAbsent(vk, k -> verts.size() + 1);
                    int ti = uvs.computeIfAbsent(tk, k -> uvs.size() + 1);
                    sb.append(' ').append(vi).append('/').append(ti);
                }
                lines.add(sb.toString());
            }
            StringBuilder out = new StringBuilder();
            out.append("# Generated by GenerateGuitarAmps.java\nmtllib ").append(mtlLib).append("\ng amp\n");
            for (String v : verts.keySet()) out.append("v ").append(v).append('\n');
            for (String t : uvs.keySet()) out.append("vt ").append(t).append('\n');
            for (String l : lines) out.append(l).append('\n');
            Files.writeString(path, out.toString(), StandardCharsets.US_ASCII);
        }
    }

    private static BufferedImage tolexTexture(int w, int h, int baseRgb, int amp, long seed) {
        Random rng = new Random(seed);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int br = (baseRgb >> 16) & 255, bg = (baseRgb >> 8) & 255, bb = baseRgb & 255;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                // Organic pebbled levant tolex micro-grain
                double pebble = Math.sin(x * 1.15 + Math.cos(y * 0.9)) * Math.cos(y * 1.25) * (amp * 0.65);
                int n = rng.nextInt(amp + 1) - amp / 2;
                int d = (int) Math.round(pebble + n);
                int r = Math.clamp(br + d, 0, 255);
                int g = Math.clamp(bg + d, 0, 255);
                int b = Math.clamp(bb + d, 0, 255);
                img.setRGB(x, y, (r << 16) | (g << 8) | b);
            }
        }
        return img;
    }

    private static BufferedImage brushedMetal(int w, int h, int baseRgb, int streak, int grain, long seed) {
        Random rng = new Random(seed);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int br = (baseRgb >> 16) & 255, bg = (baseRgb >> 8) & 255, bb = baseRgb & 255;
        for (int y = 0; y < h; y++) {
            int row = rng.nextInt(streak * 2 + 1) - streak;
            double band = Math.sin(y * 0.07) * (streak * 0.35);
            for (int x = 0; x < w; x++) {
                int micro = rng.nextInt(grain * 2 + 1) - grain;
                int d = (int) Math.round(row * 0.65 + band + micro);
                img.setRGB(x, y, (Math.clamp(br + d, 0, 255) << 16) | (Math.clamp(bg + d, 0, 255) << 8) | Math.clamp(bb + d, 0, 255));
            }
        }
        return img;
    }

    private static BufferedImage radialGlow(int w, int h, int centerRgb, int edgeRgb) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        int cr = (centerRgb >> 16) & 255, cg = (centerRgb >> 8) & 255, cb = centerRgb & 255;
        int er = (edgeRgb >> 16) & 255, eg = (edgeRgb >> 8) & 255, eb = edgeRgb & 255;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                double t = Math.min(1.0, Math.hypot((x - w * 0.5) / (w * 0.5), (y - h * 0.5) / (h * 0.5)));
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
        return g;
    }

    private static float mapX(double x, double x0, double x1, int w) {
        return (float) ((x - x0) / (x1 - x0) * w);
    }

    private static float mapBackX(double x, double x0, double x1, int w) {
        return (float) ((x1 - x) / (x1 - x0) * w);
    }

    private static float mapY(double y, double y0, double y1, int h) {
        return (float) ((y1 - y) / (y1 - y0) * h);
    }

    private static void drawCentered(Graphics2D g, String text, float cx, float y) {
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, cx - fm.stringWidth(text) * 0.5f, y);
    }

    private static void savePng(Path p, BufferedImage img) throws IOException {
        ImageIO.write(img, "PNG", p.toFile());
    }
}
