// Secreto TV Store brand assets: one geometry, exported as SVG masters, PNGs and Android resources.
// Original artwork by SecretoTools. Zellige-inspired geometry is drawn here from first principles
// (eight-pointed stars on a square lattice); no external images are used.
//
// Run from the repository root with the JDK (no extra libraries):
//   java branding/Generate.java
// Outputs: branding/svg/*.svg, branding/png/*.png, app/src/main/res/{mipmap-*,drawable-*,drawable}/...
import java.awt.*;
import java.awt.font.GlyphVector;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;

public class Generate {
    // Palette (docs/BRANDING.md)
    static final Color EMERALD = new Color(0x0B2B28), TEAL = new Color(0x0F766E), MINT = new Color(0x5EEAD4),
            SAGE = new Color(0x3F6F55), OFFWHITE = new Color(0xF5F5F0), EMERALD_DEEP = new Color(0x071E1C);

    /** A drawable element: a shape filled or stroked with a colour. */
    record El(Shape shape, Color color, float stroke) {}

    static final class Scene {
        final double w, h; final List<El> els = new ArrayList<>(); Shape clip;
        Scene(double w, double h) { this.w = w; this.h = h; }
        Scene fill(Shape s, Color c) { els.add(new El(s, c, 0)); return this; }
        Scene stroke(Shape s, Color c, double width) { els.add(new El(s, c, (float) width)); return this; }
    }

    // ------------------------------------------------------------------ geometry

    static Shape square(double cx, double cy, double r, double angleDeg) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(angleDeg + 45 + 90 * i);
            double x = cx + r * Math.cos(a), y = cy + r * Math.sin(a);
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.closePath();
        return p;
    }

    /** Eight-pointed star (khatam): union of two squares, tips at distance r. */
    static Area star(double cx, double cy, double r) {
        Area a = new Area(square(cx, cy, r, 0));
        a.add(new Area(square(cx, cy, r, 45)));
        return a;
    }

    /** Sharper eight-pointed star: 16 vertices alternating between r and r * inner. */
    static Shape pointedStar(double cx, double cy, double r, double inner) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < 16; i++) {
            double a = Math.toRadians(22.5 * i), rr = i % 2 == 0 ? r : r * inner;
            double x = cx + rr * Math.cos(a), y = cy + rr * Math.sin(a);
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.closePath();
        return p;
    }

    static Shape octagon(double cx, double cy, double r) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(22.5 + 45 * i);
            double x = cx + r * Math.cos(a), y = cy + r * Math.sin(a);
            if (i == 0) p.moveTo(x, y); else p.lineTo(x, y);
        }
        p.closePath();
        return p;
    }

    /**
     * Zellige linework over [x0,y0,x1,y1]: primary stars on the lattice of period p, secondary stars at the cell
     * centres, axis bands joining neighbouring primary stars and diagonal bands joining primary to secondary stars.
     * Returns one path (stroke it).
     */
    static Path2D zellige(double x0, double y0, double x1, double y1, double p, double ox, double oy) {
        double R = 0.32 * p, r2 = 0.16 * p, inner = 0.15 * p;
        Path2D path = new Path2D.Double();
        int i0 = (int) Math.floor((x0 - ox) / p) - 1, i1 = (int) Math.ceil((x1 - ox) / p) + 1;
        int j0 = (int) Math.floor((y0 - oy) / p) - 1, j1 = (int) Math.ceil((y1 - oy) / p) + 1;
        double d = Math.sqrt(0.5);
        for (int i = i0; i <= i1; i++) for (int j = j0; j <= j1; j++) {
            double cx = ox + i * p, cy = oy + j * p;
            path.append(pointedStar(cx, cy, R, 0.62), false);
            path.append(octagon(cx, cy, inner), false);
            double sx = cx + p / 2, sy = cy + p / 2;
            path.append(star(sx, sy, r2), false);
            // axis bands to the right and down
            path.append(new Line2D.Double(cx + R, cy, cx + p - R, cy), false);
            path.append(new Line2D.Double(cx, cy + R, cx, cy + p - R), false);
            // diagonal bands from the primary star tips to the secondary star tips around this cell centre
            double[][] corners = {{0, 0}, {p, 0}, {0, p}, {p, p}};
            for (double[] c : corners) {
                double px = cx + c[0], py = cy + c[1];
                double ux = Math.signum(sx - px), uy = Math.signum(sy - py);
                path.append(new Line2D.Double(px + ux * R * d, py + uy * R * d, sx - ux * r2 * d, sy - uy * r2 * d), false);
            }
        }
        return path;
    }

    /** The Secreto TV Store symbol in the 108x108 adaptive-icon space: a TV with app tiles, one tile an 8-point star. */
    static void symbol(Scene s, AffineTransform t, Color frame, Color tileA, Color tileB, Color stand) {
        double sw = 4;
        RoundRectangle2D tv = new RoundRectangle2D.Double(29, 34, 50, 32, 9, 9);
        s.stroke(t.createTransformedShape(tv), frame, sw * Math.sqrt(Math.abs(t.getDeterminant())));
        s.fill(t.createTransformedShape(new RoundRectangle2D.Double(44, 71, 20, 3.6, 3.6, 3.6)), stand);
        double gx = 34.5, gy = 39.5, tw = 18, th = 9.5, gap = 3;
        s.fill(t.createTransformedShape(new RoundRectangle2D.Double(gx, gy, tw, th, 3.5, 3.5)), tileA);
        s.fill(t.createTransformedShape(new RoundRectangle2D.Double(gx, gy + th + gap, tw, th, 3.5, 3.5)), tileB);
        s.fill(t.createTransformedShape(new RoundRectangle2D.Double(gx + tw + gap, gy + th + gap, tw, th, 3.5, 3.5)), tileB);
        s.fill(t.createTransformedShape(star(gx + tw + gap + tw / 2, gy + th / 2, 6.2)), tileB);
    }

    static AffineTransform scale(double k) { return AffineTransform.getScaleInstance(k, k); }

    static AffineTransform around(double k, double cx, double cy, double px, double py) {
        AffineTransform t = AffineTransform.getTranslateInstance(px, py);
        t.scale(k, k);
        t.translate(-cx, -cy);
        return t;
    }

    static Color alpha(Color c, double a) { return new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(255 * a)); }

    // ------------------------------------------------------------------ scenes

    /** Adaptive background, 108 units. */
    static Scene background(double size) {
        Scene s = new Scene(size, size);
        double k = size / 108;
        s.fill(new Rectangle2D.Double(0, 0, size, size), EMERALD);
        s.stroke(zellige(0, 0, size, size, 36 * k, 0, 0), alpha(TEAL, 0.55), 1.1 * k);
        return s;
    }

    static Scene foreground(double size) {
        Scene s = new Scene(size, size);
        symbol(s, scale(size / 108), MINT, OFFWHITE, MINT, MINT);
        return s;
    }

    /** Legacy square / round icon: background + enlarged symbol, clipped. */
    static Scene legacy(double size, boolean round) {
        Scene s = new Scene(size, size);
        double k = size / 108;
        Shape clip = round ? new Ellipse2D.Double(0, 0, size, size)
                : new RoundRectangle2D.Double(0, 0, size, size, size * 0.44, size * 0.44);
        s.clip = clip;
        s.fill(new Rectangle2D.Double(0, 0, size, size), EMERALD);
        s.stroke(zellige(0, 0, size, size, 36 * k, 0, 0), alpha(TEAL, 0.55), 1.1 * k);
        symbol(s, around(k * (round ? 1.38 : 1.5), 54, 54, size / 2, size / 2), MINT, OFFWHITE, MINT, MINT);
        return s;
    }

    /** In-app mark: rounded square with the symbol, 108 units. */
    static Scene mark(boolean dark) {
        Scene s = new Scene(108, 108);
        s.fill(new RoundRectangle2D.Double(4, 4, 100, 100, 40, 40), dark ? MINT : TEAL);
        Color fg = dark ? EMERALD : OFFWHITE;
        symbol(s, around(1.62, 54, 54, 54, 54), fg, fg, fg, fg);
        return s;
    }

    static Font geist;

    static Shape text(String str, double sizePx, double x, double baseline, double embolden) {
        Font f = geist.deriveFont((float) sizePx);
        Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        GlyphVector gv = f.createGlyphVector(g.getFontRenderContext(), str);
        Area a = new Area(gv.getOutline((float) x, (float) baseline));
        if (embolden > 0) a.add(new Area(new BasicStroke((float) embolden, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND).createStrokedShape(a)));
        return a;
    }

    static double textWidth(String str, double sizePx) {
        Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        return geist.deriveFont((float) sizePx).createGlyphVector(g.getFontRenderContext(), str).getVisualBounds().getWidth();
    }

    /** Wordmark background shared by the banner and the social preview. */
    static void brandWall(Scene s, double period, double lineAlpha, double lw) {
        s.fill(new Rectangle2D.Double(0, 0, s.w, s.h), EMERALD);
        s.stroke(zellige(0, 0, s.w, s.h, period, s.w * 0.5, s.h * 0.5), alpha(TEAL, lineAlpha), lw);
        // darker band on the right keeps the wordmark contrast high
        s.fill(new Rectangle2D.Double(s.w * 0.36, 0, s.w * 0.64, s.h), alpha(EMERALD_DEEP, 0.55));
    }

    static Scene banner() {
        Scene s = new Scene(320, 180);
        brandWall(s, 60, 0.5, 1.0);
        // symbol tile on the left
        s.fill(new RoundRectangle2D.Double(18, 40, 100, 100, 30, 30), alpha(EMERALD_DEEP, 0.85));
        s.stroke(new RoundRectangle2D.Double(18, 40, 100, 100, 30, 30), alpha(MINT, 0.35), 1.5);
        symbol(s, around(1.55, 54, 54, 68, 90), MINT, OFFWHITE, MINT, MINT);
        s.fill(text("Secreto", 40, 134, 86, 1.6), OFFWHITE);
        s.fill(text("TV Store", 40, 134, 128, 1.6), MINT);
        return s;
    }

    static Scene social() {
        Scene s = new Scene(1280, 640);
        brandWall(s, 160, 0.55, 2.0);
        s.fill(new RoundRectangle2D.Double(110, 170, 300, 300, 84, 84), alpha(EMERALD_DEEP, 0.9));
        s.stroke(new RoundRectangle2D.Double(110, 170, 300, 300, 84, 84), alpha(MINT, 0.35), 3);
        symbol(s, around(4.6, 54, 54, 260, 320), MINT, OFFWHITE, MINT, MINT);
        s.fill(text("Secreto TV Store", 86, 480, 296, 3.0), OFFWHITE);
        s.fill(text("Android TV & Google TV", 44, 484, 376, 0.8), MINT);
        s.fill(text("Discover. Install. Update.", 40, 484, 440, 0), alpha(OFFWHITE, 0.8));
        s.fill(text("by SecretoTools", 30, 484, 520, 0), alpha(OFFWHITE, 0.55));
        return s;
    }

    /** Seamless in-app pattern tile (white on transparent; the app tints it). 160 px at xhdpi. */
    static Scene appTile() {
        Scene s = new Scene(160, 160);
        s.stroke(zellige(0, 0, 160, 160, 160, 0, 0), Color.WHITE, 1.6);
        return s;
    }

    /** Remouse Multilingual catalog icon: the app's own vector icon (mohamedlalah/remouse ic_launcher.xml), on a dark tile. */
    static Scene remouse() {
        Scene s = new Scene(512, 512);
        s.fill(new Rectangle2D.Double(0, 0, 512, 512), new Color(0x0D1B2A));
        AffineTransform t = around(8.2, 24, 24, 256, 256);
        Color c = new Color(0x00D4FF);
        Area ring = new Area(new Ellipse2D.Double(4, 4, 40, 40));
        ring.subtract(new Area(new Ellipse2D.Double(8, 8, 32, 32)));
        s.fill(t.createTransformedShape(ring), c);
        s.fill(t.createTransformedShape(new Ellipse2D.Double(14, 14, 20, 20)), c);
        Path2D cross = new Path2D.Double();
        cross.moveTo(24, 4); cross.lineTo(24, 14); cross.moveTo(24, 34); cross.lineTo(24, 44);
        cross.moveTo(4, 24); cross.lineTo(14, 24); cross.moveTo(34, 24); cross.lineTo(44, 24);
        s.stroke(t.createTransformedShape(cross), c, 2 * 8.2);
        return s;
    }

    // ------------------------------------------------------------------ output

    static BufferedImage render(Scene s, int pw, int ph) {
        BufferedImage img = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.scale(pw / s.w, ph / s.h);
        if (s.clip != null) g.setClip(s.clip);
        for (El e : s.els) {
            g.setColor(e.color());
            if (e.stroke() > 0) {
                g.setStroke(new BasicStroke(e.stroke(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.draw(e.shape());
            } else g.fill(e.shape());
        }
        g.dispose();
        return img;
    }

    static String pathData(Shape shape) {
        StringBuilder b = new StringBuilder();
        double[] c = new double[6];
        for (PathIterator it = shape.getPathIterator(null); !it.isDone(); it.next()) {
            switch (it.currentSegment(c)) {
                case PathIterator.SEG_MOVETO -> b.append('M').append(n(c[0])).append(',').append(n(c[1]));
                case PathIterator.SEG_LINETO -> b.append('L').append(n(c[0])).append(',').append(n(c[1]));
                case PathIterator.SEG_QUADTO -> b.append('Q').append(n(c[0])).append(',').append(n(c[1])).append(' ').append(n(c[2])).append(',').append(n(c[3]));
                case PathIterator.SEG_CUBICTO -> b.append('C').append(n(c[0])).append(',').append(n(c[1])).append(' ').append(n(c[2])).append(',').append(n(c[3])).append(' ').append(n(c[4])).append(',').append(n(c[5]));
                case PathIterator.SEG_CLOSE -> b.append('Z');
            }
        }
        return b.toString();
    }

    static String n(double v) {
        String s = String.format(Locale.ROOT, "%.2f", v);
        s = s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
        return s.equals("-0") ? "0" : s;
    }

    static String hex(Color c) { return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue()); }

    static String svg(Scene s) {
        StringBuilder b = new StringBuilder();
        b.append("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ").append(n(s.w)).append(' ').append(n(s.h))
         .append("\" width=\"").append(n(s.w)).append("\" height=\"").append(n(s.h)).append("\">\n");
        b.append("<!-- Secreto TV Store brand master, generated by branding/Generate.java -->\n");
        if (s.clip != null) b.append("<clipPath id=\"c\"><path d=\"").append(pathData(s.clip)).append("\"/></clipPath>\n<g clip-path=\"url(#c)\">\n");
        for (El e : s.els) {
            String op = e.color().getAlpha() < 255 ? " opacity=\"" + n(e.color().getAlpha() / 255.0) + "\"" : "";
            if (e.stroke() > 0)
                b.append("<path d=\"").append(pathData(e.shape())).append("\" fill=\"none\" stroke=\"").append(hex(e.color()))
                 .append("\" stroke-width=\"").append(n(e.stroke())).append("\" stroke-linecap=\"round\" stroke-linejoin=\"round\"").append(op).append("/>\n");
            else
                b.append("<path d=\"").append(pathData(e.shape())).append("\" fill=\"").append(hex(e.color())).append('"').append(op).append("/>\n");
        }
        if (s.clip != null) b.append("</g>\n");
        return b.append("</svg>\n").toString();
    }

    static String androidColor(Color c) { return String.format("#%02X%02X%02X%02X", c.getAlpha(), c.getRed(), c.getGreen(), c.getBlue()); }

    /** Android VectorDrawable (fills and strokes only, no clip). */
    static String vector(Scene s, double dp) {
        StringBuilder b = new StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!-- Generated by branding/Generate.java. Do not edit by hand. -->\n");
        b.append("<vector xmlns:android=\"http://schemas.android.com/apk/res/android\"\n    android:width=\"").append(n(dp)).append("dp\" android:height=\"").append(n(dp))
         .append("dp\"\n    android:viewportWidth=\"").append(n(s.w)).append("\" android:viewportHeight=\"").append(n(s.h)).append("\">\n");
        for (El e : s.els) {
            if (e.stroke() > 0)
                b.append("    <path android:strokeColor=\"").append(androidColor(e.color())).append("\" android:strokeWidth=\"").append(n(e.stroke()))
                 .append("\" android:strokeLineCap=\"round\" android:strokeLineJoin=\"round\"\n        android:pathData=\"").append(pathData(e.shape())).append("\" />\n");
            else
                b.append("    <path android:fillColor=\"").append(androidColor(e.color())).append("\"\n        android:pathData=\"").append(pathData(e.shape())).append("\" />\n");
        }
        return b.append("</vector>\n").toString();
    }

    static Path root;

    static void png(Scene s, int w, int h, String rel) throws IOException {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        ImageIO.write(render(s, w, h), "png", p.toFile());
    }

    static void write(String rel, String content) throws IOException {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }

    /** One page showing every asset together, for review. */
    static void sheet() throws IOException {
        int W = 1600, H = 1180;
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(new Color(0x121211)); g.fillRect(0, 0, W, H);
        Font label = geist.deriveFont(18f), title = geist.deriveFont(Font.PLAIN, 34f);
        g.setFont(title); g.setColor(OFFWHITE); g.drawString("Secreto TV Store \u2014 brand assets", 60, 70);
        java.util.function.BiConsumer<String, int[]> cap = (t, xy) -> { g.setFont(label); g.setColor(new Color(0x9C9C96)); g.drawString(t, xy[0], xy[1]); };
        g.drawImage(render(legacy(108, false), 256, 256), 60, 110, null); cap.accept("Icon 512 (legacy)", new int[]{60, 395});
        g.drawImage(render(legacy(108, true), 160, 160), 350, 110, null); cap.accept("Round", new int[]{350, 300});
        g.drawImage(render(background(108), 160, 160), 540, 110, null); cap.accept("Adaptive background", new int[]{540, 300});
        BufferedImage fg = render(foreground(108), 160, 160);
        g.setColor(new Color(0x2E2E2B)); g.fillRect(730, 110, 160, 160); g.drawImage(fg, 730, 110, null);
        g.setColor(new Color(0xFF5EEAD4 & 0x66FFFFFF, true)); g.drawOval(730 + 80 - 53, 110 + 80 - 53, 106, 106);
        cap.accept("Adaptive foreground + 66dp safe zone", new int[]{730, 300});
        g.drawImage(render(mark(false), 96, 96), 1150, 110, null); g.drawImage(render(mark(true), 96, 96), 1270, 110, null);
        cap.accept("In-app mark (light / dark)", new int[]{1150, 235});
        for (int i = 0; i < 4; i++) { int sz = new int[]{48, 72, 96, 144}[i]; int x = new int[]{1150, 1210, 1290, 1400}[i]; g.drawImage(render(legacy(108, false), sz, sz), x, 270 + (144 - sz), null); }
        cap.accept("mdpi \u2192 xxhdpi", new int[]{1150, 440});
        g.drawImage(render(banner(), 640, 360), 60, 470, null); cap.accept("TV banner 320\u00d7180 (shown 2\u00d7)", new int[]{60, 855});
        g.drawImage(render(social(), 800, 400), 740, 470, null); cap.accept("GitHub social preview 1280\u00d7640", new int[]{740, 895});
        // pattern swatch as it appears in the app (dark, 7%)
        BufferedImage tile = render(appTile(), 160, 160);
        g.setColor(new Color(0x121211)); g.fillRect(60, 900, 640, 220);
        Graphics2D t = (Graphics2D) g.create(60, 900, 640, 220);
        t.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.6f));
        t.setPaint(new GradientPaint(0, 0, EMERALD, 0, 220, new Color(0x121211))); t.fillRect(0, 0, 640, 220);
        t.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.07f));
        BufferedImage mint = new BufferedImage(160, 160, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 160; y++) for (int x = 0; x < 160; x++) mint.setRGB(x, y, (tile.getRGB(x, y) & 0xFF000000) | 0x5EEAD4);
        for (int y = 0; y < 220; y += 80) for (int x = 0; x < 640; x += 80) t.drawImage(mint, x, y, 80, 80, null);
        t.dispose();
        cap.accept("In-app Zellige wall (dark theme, 7%)", new int[]{60, 1150});
        int[][] sw = {{0x0B2B28}, {0x0F766E}, {0x5EEAD4}, {0x3F6F55}, {0xF5F5F0}};
        String[] names = {"#0B2B28", "#0F766E", "#5EEAD4", "#3F6F55", "#F5F5F0"};
        for (int i = 0; i < 5; i++) { g.setColor(new Color(sw[i][0])); g.fillRoundRect(740 + i * 160, 960, 140, 110, 18, 18); cap.accept(names[i], new int[]{740 + i * 160, 1100}); }
        g.dispose();
        ImageIO.write(img, "png", root.resolve("branding/preview-sheet.png").toFile());
    }

    public static void main(String[] args) throws Exception {
        root = Paths.get(args.length > 0 ? args[0] : ".").toAbsolutePath().normalize();
        geist = Font.createFont(Font.TRUETYPE_FONT, root.resolve("app/src/main/res/font/geist.ttf").toFile());

        // SVG masters
        write("branding/svg/icon-background.svg", svg(background(108)));
        write("branding/svg/icon-foreground.svg", svg(foreground(108)));
        write("branding/svg/icon.svg", svg(legacy(108, false)));
        write("branding/svg/icon-round.svg", svg(legacy(108, true)));
        write("branding/svg/mark.svg", svg(mark(false)));
        write("branding/svg/mark-dark.svg", svg(mark(true)));
        write("branding/svg/banner.svg", svg(banner()));
        write("branding/svg/social-preview.svg", svg(social()));
        write("branding/svg/zellige-tile.svg", svg(appTile()));

        // Release PNGs
        png(legacy(108, false), 512, 512, "branding/png/icon-512.png");
        png(background(108), 432, 432, "branding/png/adaptive-background-432.png");
        png(foreground(108), 432, 432, "branding/png/adaptive-foreground-432.png");
        png(banner(), 320, 180, "branding/png/tv-banner-320x180.png");
        png(social(), 1280, 640, "branding/png/social-preview-1280x640.png");
        png(remouse(), 512, 512, "catalog/production/art/remouse-multilingual.png");

        // Android resources
        String[][] dens = {{"mdpi", "1"}, {"hdpi", "1.5"}, {"xhdpi", "2"}, {"xxhdpi", "3"}, {"xxxhdpi", "4"}};
        for (String[] d : dens) {
            double k = Double.parseDouble(d[1]);
            int icon = (int) Math.round(48 * k), layer = (int) Math.round(108 * k);
            png(legacy(108, false), icon, icon, "app/src/main/res/mipmap-" + d[0] + "/ic_launcher.png");
            png(legacy(108, true), icon, icon, "app/src/main/res/mipmap-" + d[0] + "/ic_launcher_round.png");
            png(foreground(108), layer, layer, "app/src/main/res/mipmap-" + d[0] + "/ic_launcher_foreground.png");
            png(background(108), layer, layer, "app/src/main/res/mipmap-" + d[0] + "/ic_launcher_background.png");
        }
        String adaptive = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<adaptive-icon xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
                + "    <background android:drawable=\"@mipmap/ic_launcher_background\" />\n    <foreground android:drawable=\"@mipmap/ic_launcher_foreground\" />\n</adaptive-icon>\n";
        write("app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml", adaptive);
        write("app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml", adaptive);
        png(banner(), 320, 180, "app/src/main/res/drawable-xhdpi/banner.png");
        png(banner(), 640, 360, "app/src/main/res/drawable-xxxhdpi/banner.png");
        png(legacy(108, false), 224, 224, "app/src/main/res/drawable-xhdpi/splash_icon.png");
        png(legacy(108, false), 448, 448, "app/src/main/res/drawable-xxxhdpi/splash_icon.png");
        png(appTile(), 160, 160, "app/src/main/res/drawable-nodpi/zellige_tile.png");
        write("app/src/main/res/drawable/mark.xml", vector(mark(false), 108));
        write("app/src/main/res/drawable/mark_dark.xml", vector(mark(true), 108));
        sheet();
        System.out.println("brand assets written under " + root);
    }
}
