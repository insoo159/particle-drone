package tw.particledrone;

import java.awt.Color;
import java.util.*;
import java.util.function.IntFunction;

/** 隊形：產生一組「相對座標點」，半徑約 1，之後由 Show 依大小縮放。 */
public final class Shapes {
    /** u=右、v=上、w=朝向觀眾的深度 */
    public record Pt(double u, double v, double w, int rgb) {}

    public static final List<String> NAMES = List.of("heart", "circle", "star", "sphere", "helix", "wave");

    public static List<Pt> byName(String name, int n) {
        return switch (name) {
            case "heart" -> layered(Shapes::heart, n);
            case "star" -> layered(Shapes::star, n);
            case "sphere" -> sphere(n);
            case "helix" -> helix(n);
            case "wave" -> wave(n);
            default -> layered(Shapes::circle, n);
        };
    }

    /** 台數很多時，把輪廓做成由外到內的多層，看起來是「填滿」的。 */
    static List<Pt> layered(IntFunction<List<Pt>> gen, int n) {
        if (n <= 240) return gen.apply(n);
        int layers = Math.min(14, (int) Math.ceil(n / 240.0));
        double[] sc = new double[layers];
        double sum = 0;
        for (int j = 0; j < layers; j++) { sc[j] = 1.0 - j * (0.88 / layers); sum += sc[j]; }
        List<Pt> out = new ArrayList<>();
        int used = 0;
        for (int j = 0; j < layers; j++) {
            int cnt = (j == layers - 1) ? n - used : (int) Math.round(n * sc[j] / sum);
            used += cnt;
            if (cnt <= 0) continue;
            for (Pt p : gen.apply(cnt)) out.add(new Pt(p.u() * sc[j], p.v() * sc[j], p.w(), p.rgb()));
        }
        return out;
    }

    static int hue(double h) {
        return Color.HSBtoRGB((float) (((h % 1) + 1) % 1), 1f, 1f) & 0xFFFFFF;
    }

    public static List<Pt> heart(int n) {
        List<Pt> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double t = 2 * Math.PI * i / n;
            double x = 16 * Math.pow(Math.sin(t), 3);
            double y = 13 * Math.cos(t) - 5 * Math.cos(2 * t) - 2 * Math.cos(3 * t) - Math.cos(4 * t);
            l.add(new Pt(x / 17.0, y / 17.0 + 0.05, 0, i % 7 == 0 ? 0xFF8FB0 : 0xFF2060));
        }
        return l;
    }

    public static List<Pt> circle(int n) {
        List<Pt> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double t = 2 * Math.PI * i / n;
            l.add(new Pt(Math.cos(t), Math.sin(t), 0, hue((double) i / n)));
        }
        return l;
    }

    public static List<Pt> star(int n) {
        double[][] v = new double[10][2];
        for (int i = 0; i < 10; i++) {
            double r = (i % 2 == 0) ? 1.0 : 0.42;
            double a = Math.PI / 2 + i * Math.PI / 5;
            v[i][0] = r * Math.cos(a);
            v[i][1] = r * Math.sin(a);
        }
        double[] len = new double[10];
        double total = 0;
        for (int i = 0; i < 10; i++) {
            int j = (i + 1) % 10;
            len[i] = Math.hypot(v[j][0] - v[i][0], v[j][1] - v[i][1]);
            total += len[i];
        }
        List<Pt> l = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            double d = total * k / n;
            int i = 0;
            while (i < 9 && d > len[i]) { d -= len[i]; i++; }
            int j = (i + 1) % 10;
            double f = d / len[i];
            l.add(new Pt(v[i][0] + (v[j][0] - v[i][0]) * f, v[i][1] + (v[j][1] - v[i][1]) * f, 0, 0xFFD21F));
        }
        return l;
    }

    public static List<Pt> sphere(int n) {
        List<Pt> l = new ArrayList<>();
        double golden = Math.PI * (3 - Math.sqrt(5));
        for (int i = 0; i < n; i++) {
            double y = 1 - 2 * (i + 0.5) / n;
            double r = Math.sqrt(Math.max(0, 1 - y * y));
            double phi = i * golden;
            l.add(new Pt(r * Math.cos(phi), y, r * Math.sin(phi), hue((y + 1) / 2 * 0.8)));
        }
        return l;
    }

    public static List<Pt> helix(int n) {
        List<Pt> l = new ArrayList<>();
        int per = Math.max(1, (n + 1) / 2);
        double turns = Math.max(3.0, n / 150.0);
        for (int i = 0; i < n; i++) {
            int strand = i % 2, k = i / 2;
            double t = (double) k / Math.max(1, per - 1);
            double a = t * turns * 2 * Math.PI + strand * Math.PI;
            l.add(new Pt(0.6 * Math.cos(a), -1 + 2 * t, 0.6 * Math.sin(a), hue(t)));
        }
        return l;
    }

    public static List<Pt> wave(int n) {
        List<Pt> l = new ArrayList<>();
        int m = Math.max(2, (int) Math.ceil(Math.sqrt(n)));
        for (int i = 0; i < n; i++) {
            int gx = i % m, gz = i / m;
            double u = -1 + 2.0 * gx / (m - 1), w = -1 + 2.0 * gz / (m - 1);
            double v = 0.3 * Math.sin(3 * u) * Math.cos(3 * w);
            l.add(new Pt(u, v, w, hue(0.55 + v)));
        }
        return l;
    }

    /** 數量不夠排圖案時，多出來的無人機在下方排成一圈藍色光環。 */
    public static List<Pt> halo(int n) {
        List<Pt> l = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            double t = 2 * Math.PI * i / Math.max(1, n);
            l.add(new Pt(1.25 * Math.cos(t), -1.3, 1.25 * Math.sin(t), 0x3366FF));
        }
        return l;
    }

    /** 動畫第 0 格 → 全部像素（列優先），之後每格只換顏色。 */
    public static List<Pt> fromAnim(Anim a) {
        double norm = Math.max(a.w, a.h);
        List<Pt> l = new ArrayList<>(a.w * a.h);
        int[] f0 = a.px[0];
        for (int y = 0; y < a.h; y++)
            for (int x = 0; x < a.w; x++) {
                int c = f0[y * a.w + x];
                l.add(new Pt((x - a.w / 2.0) / norm * 2, (a.h / 2.0 - y) / norm * 2, 0, c < 0 ? 0 : c));
            }
        return l;
    }

    /** 文字 / 圖片 → n 個點（均勻取樣，保留原本顏色）。 */
    public static List<Pt> fromBitmap(Bitmaps.Bitmap bmp, int n) {
        List<Bitmaps.Px> src = bmp.px();
        List<Bitmaps.Px> chosen = src.size() <= n ? src : spread(src, n);
        double norm = Math.max(bmp.w(), bmp.h());
        List<Pt> l = new ArrayList<>();
        for (Bitmaps.Px p : chosen)
            l.add(new Pt((p.x() - bmp.w() / 2.0) / norm * 2, (bmp.h() / 2.0 - p.y()) / norm * 2, 0, p.rgb()));
        return l;
    }

    private static List<Bitmaps.Px> spread(List<Bitmaps.Px> src, int n) {
        List<Bitmaps.Px> shuf = new ArrayList<>(src);
        Collections.shuffle(shuf, new Random(7));
        if (shuf.size() > 20000) shuf = new ArrayList<>(shuf.subList(0, 20000));
        double lo = 0, hi = 200;
        for (int it = 0; it < 10; it++) {
            double mid = (lo + hi) / 2;
            if (greedy(shuf, mid).size() >= n) lo = mid; else hi = mid;
        }
        List<Bitmaps.Px> best = greedy(shuf, lo);
        return best.subList(0, Math.min(n, best.size()));
    }

    /** 用格子加速的均勻取樣（點很多時也很快）。 */
    private static List<Bitmaps.Px> greedy(List<Bitmaps.Px> pts, double d) {
        List<Bitmaps.Px> acc = new ArrayList<>();
        if (d < 0.5) { acc.addAll(pts); return acc; }
        double d2 = d * d;
        Map<Long, List<Bitmaps.Px>> grid = new HashMap<>();
        for (Bitmaps.Px p : pts) {
            int cx = (int) Math.floor(p.x() / d), cy = (int) Math.floor(p.y() / d);
            boolean ok = true;
            outer:
            for (int gx = cx - 1; gx <= cx + 1; gx++) {
                for (int gy = cy - 1; gy <= cy + 1; gy++) {
                    List<Bitmaps.Px> cell = grid.get(cellKey(gx, gy));
                    if (cell == null) continue;
                    for (Bitmaps.Px a : cell) {
                        double dx = a.x() - p.x(), dy = a.y() - p.y();
                        if (dx * dx + dy * dy < d2) { ok = false; break outer; }
                    }
                }
            }
            if (ok) {
                grid.computeIfAbsent(cellKey(cx, cy), k -> new ArrayList<>()).add(p);
                acc.add(p);
            }
        }
        return acc;
    }

    private static long cellKey(int x, int y) {
        return ((long) x << 32) ^ (y & 0xFFFFFFFFL);
    }
}
