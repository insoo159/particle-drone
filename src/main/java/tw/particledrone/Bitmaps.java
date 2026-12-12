package tw.particledrone;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** 把文字 / 圖片轉成「一堆有顏色的點」。 */
public final class Bitmaps {
    public record Px(int x, int y, int rgb) {}
    public record Bitmap(int w, int h, List<Px> px) {}

    static final int MAX_TEXT_W = 400;

    public static Bitmap fromText(String text, int rgb) { return fromText(text, rgb, 20); }

    /** 文字：用 | 換行；fontSize 越大像素越多、越清楚。 */
    public static Bitmap fromText(String text, int rgb, int fontSize) {
        String[] lines = text.split("\\|");
        Font font = new Font(Font.DIALOG, Font.BOLD, Math.max(8, Math.min(64, fontSize)));
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = probe.createGraphics();
        g.setFont(font);
        FontMetrics fm = g.getFontMetrics();
        int w = 1;
        for (String l : lines) w = Math.max(w, fm.stringWidth(l));
        int lh = fm.getHeight();
        int h = Math.max(1, lh * lines.length);
        int asc = fm.getAscent();
        g.dispose();
        w = Math.min(w + 2, MAX_TEXT_W);

        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        g = img.createGraphics();
        g.setFont(font);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
        g.setColor(Color.WHITE);
        for (int i = 0; i < lines.length; i++) g.drawString(lines[i], 1, i * lh + asc);
        g.dispose();
        return fromImage(img, rgb);
    }

    public static CompletableFuture<Bitmap> loadImage(String src) { return loadImage(src, 80); }

    /** 固定縮到最長邊 maxDim 像素（單台無人機畫面用）。 */
    public static CompletableFuture<Bitmap> loadImage(String src, int maxDim) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return fromImage(smoothScale(readImage(src), maxDim), null);
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        });
    }

    /** 燈光秀用：自動找出「不超過 maxPixels 個點」的最大解析度，整張圖每個像素都用，不隨機丟點。 */
    public static CompletableFuture<Bitmap> loadImageFit(String src, int maxPixels) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                BufferedImage img = readImage(src);
                int lo = 4, hi = 700;
                Bitmap best = null;
                while (lo <= hi) {
                    int mid = (lo + hi) / 2;
                    Bitmap b = fromImage(smoothScale(img, mid), null);
                    if (b.px().size() <= maxPixels) { best = b; lo = mid + 1; } else hi = mid - 1;
                }
                if (best == null) best = fromImage(smoothScale(img, 4), null);
                return best;
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        });
    }

    private static BufferedImage readImage(String src) throws Exception {
        BufferedImage img;
        if (src.startsWith("http://") || src.startsWith("https://")) {
            HttpClient cl = HttpClient.newBuilder()
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(8)).build();
            HttpRequest rq = HttpRequest.newBuilder(URI.create(src))
                    .timeout(Duration.ofSeconds(15)).build();
            HttpResponse<InputStream> r = cl.send(rq, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = r.body()) {
                byte[] b = in.readNBytes(16 * 1024 * 1024);
                img = ImageIO.read(new ByteArrayInputStream(b));
            }
        } else {
            Path base = ParticleDroneMod.IMAGE_DIR.toAbsolutePath().normalize();
            Path p = base.resolve(src).normalize();
            if (!p.startsWith(base)) throw new IOException("路徑不合法");
            img = ImageIO.read(p.toFile());
        }
        if (img == null) throw new IOException("不支援的圖片格式（請用 png/jpg/gif）");
        return img;
    }

    /** 只縮小不放大；用區域平均，顏色比較準、邊緣比較乾淨。 */
    private static BufferedImage smoothScale(BufferedImage src, int maxDim) {
        int sw = src.getWidth(), sh = src.getHeight();
        if (maxDim >= Math.max(sw, sh)) return src;
        double r = (double) maxDim / Math.max(sw, sh);
        int w = Math.max(1, (int) Math.round(sw * r));
        int h = Math.max(1, (int) Math.round(sh * r));
        Image sc = src.getScaledInstance(w, h, Image.SCALE_AREA_AVERAGING);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(sc, 0, 0, null);
        g.dispose();
        return out;
    }

    private static Bitmap fromImage(BufferedImage img, Integer override) {
        List<Px> list = new ArrayList<>();
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int argb = img.getRGB(x, y);
                if (((argb >>> 24) & 0xFF) < 128) continue;
                list.add(new Px(x, y, override != null ? override : (argb & 0xFFFFFF)));
            }
        }
        return new Bitmap(img.getWidth(), img.getHeight(), list);
    }
}
