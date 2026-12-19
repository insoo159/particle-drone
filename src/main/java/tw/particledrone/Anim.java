package tw.particledrone;

import org.w3c.dom.NodeList;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** 動畫（GIF / 影片）：每格都是 w×h 的顏色陣列。GIF 內建解碼；MP4 等影片需要 ffmpeg。 */
public final class Anim {
    public static final int STEP = 4;          // 每格停留 4 tick = 5 fps
    public static final int MAX_SECONDS = 12;  // 最多讀取 12 秒

    public final int w, h, step;
    /** [格][y*w+x] = 0xRRGGBB，-1 = 透明 */
    public final int[][] px;

    public Anim(int w, int h, int step, int[][] px) {
        this.w = w; this.h = h; this.step = step; this.px = px;
    }

    public int frames() { return px.length; }

    /** 這個顏色要不要畫（太暗＝背景，不畫）。 */
    public static boolean visible(int c) {
        if (c < 0) return false;
        return ((c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255)) / 10 >= 10;
    }

    /** 所有影格中「會被畫出來」的像素比例（0~100），用來提示畫面是不是太暗。 */
    public double litPercent() {
        long lit = 0, tot = 0;
        for (int[] f : px) for (int c : f) { tot++; if (visible(c)) lit++; }
        return tot == 0 ? 0 : 100.0 * lit / tot;
    }

    public static boolean isAnimSource(String src) {
        String s = src.toLowerCase(Locale.ROOT);
        int q = s.indexOf('?');
        if (q >= 0) s = s.substring(0, q);
        for (String ext : new String[]{".gif", ".mp4", ".webm", ".mov", ".mkv", ".avi", ".m4v"})
            if (s.endsWith(ext)) return true;
        return false;
    }

    /**
     * maxDim：最長邊像素上限；maxPixels：總像素上限（0 = 不限，燈光秀用台數）。
     */
    public static CompletableFuture<Anim> load(String src, int maxDim, int maxPixels) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                String lower = src.toLowerCase(Locale.ROOT);
                int q = lower.indexOf('?');
                if (q >= 0) lower = lower.substring(0, q);
                List<BufferedImage> frames;
                if (lower.endsWith(".gif")) frames = resample(decodeGif(readBytes(src)));
                else frames = decodeWithFfmpeg(src, 20 / STEP);
                if (frames.isEmpty()) throw new IOException("沒有讀到任何影格");

                BufferedImage f0 = frames.get(0);
                int[] d = fitDims(f0.getWidth(), f0.getHeight(), maxDim, maxPixels);
                int[][] px = new int[frames.size()][];
                for (int i = 0; i < px.length; i++) px[i] = toRgb(scaleExact(frames.get(i), d[0], d[1]));
                autoLevel(px);
                return new Anim(d[0], d[1], STEP, px);
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        });
    }

    // ---------- 自動提亮 ----------

    /** 粒子在遊戲裡看起來比螢幕暗很多；整體偏暗的影片把亮度拉高（最多 4 倍），讓畫面看得見。 */
    private static void autoLevel(int[][] px) {
        int[] hist = new int[256];
        long total = 0;
        for (int[] f : px) for (int c : f) {
            if (c < 0) continue;
            int m = Math.max(c >> 16 & 255, Math.max(c >> 8 & 255, c & 255));
            hist[m]++; total++;
        }
        if (total == 0) return;
        long acc = 0; int peak = 255;
        for (int i = 0; i < 256; i++) { acc += hist[i]; if (acc >= total * 0.99) { peak = i; break; } }
        if (peak >= 200) return;
        double gain = Math.min(4.0, 230.0 / Math.max(peak, 1));
        for (int[] f : px)
            for (int i = 0; i < f.length; i++) {
                int c = f[i];
                if (c < 0) continue;
                int r = Math.min(255, (int) ((c >> 16 & 255) * gain));
                int g = Math.min(255, (int) ((c >> 8 & 255) * gain));
                int b = Math.min(255, (int) ((c & 255) * gain));
                f[i] = (r << 16) | (g << 8) | b;
            }
    }

    // ---------- 尺寸 ----------

    private static int[] fitDims(int sw, int sh, int maxDim, int maxPixels) {
        double k = Math.min(1.0, (double) maxDim / Math.max(sw, sh));
        int w = Math.max(1, (int) Math.round(sw * k));
        int h = Math.max(1, (int) Math.round(sh * k));
        if (maxPixels > 0 && (long) w * h > maxPixels) {
            double k2 = Math.sqrt((double) maxPixels / ((double) w * h));
            w = Math.max(1, (int) Math.floor(w * k2));
            h = Math.max(1, (int) Math.floor(h * k2));
        }
        return new int[]{w, h};
    }

    private static BufferedImage scaleExact(BufferedImage src, int w, int h) {
        if (src.getWidth() == w && src.getHeight() == h) return src;
        Image sc = src.getScaledInstance(w, h, Image.SCALE_AREA_AVERAGING);
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(sc, 0, 0, null);
        g.dispose();
        return out;
    }

    private static int[] toRgb(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int argb = img.getRGB(x, y);
                out[y * w + x] = ((argb >>> 24) & 0xFF) < 128 ? -1 : (argb & 0xFFFFFF);
            }
        return out;
    }

    // ---------- 讀檔 ----------

    private static Path resolveLocal(String name) throws IOException {
        for (Path dir : List.of(ParticleDroneMod.VIDEO_DIR, ParticleDroneMod.IMAGE_DIR)) {
            Path base = dir.toAbsolutePath().normalize();
            Path p = base.resolve(name).normalize();
            if (p.startsWith(base) && Files.isRegularFile(p)) return p;
        }
        throw new IOException("找不到檔案：" + name + "（請放在 config/particledrone/videos/）");
    }

    private static byte[] readBytes(String src) throws Exception {
        if (src.startsWith("http://") || src.startsWith("https://")) {
            HttpClient cl = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                    .connectTimeout(Duration.ofSeconds(8)).build();
            HttpRequest rq = HttpRequest.newBuilder(URI.create(src)).timeout(Duration.ofSeconds(30)).build();
            HttpResponse<InputStream> r = cl.send(rq, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = r.body()) {
                return in.readNBytes(32 * 1024 * 1024);
            }
        }
        return Files.readAllBytes(resolveLocal(src));
    }

    // ---------- GIF ----------

    private record TimedFrame(BufferedImage img, int delayCs) {}

    private static BufferedImage copy(BufferedImage src) {
        BufferedImage c = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = c.createGraphics();
        g.drawImage(src, 0, 0, null);
        g.dispose();
        return c;
    }

    private static int attr(NodeList l, String name, int def) {
        if (l.getLength() == 0) return def;
        try {
            return Integer.parseInt(((IIOMetadataNode) l.item(0)).getAttribute(name));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static List<TimedFrame> decodeGif(byte[] data) throws IOException {
        ImageReader reader = ImageIO.getImageReadersByFormatName("gif").next();
        List<TimedFrame> frames = new ArrayList<>();
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            reader.setInput(in, false);
            int n = reader.getNumImages(true);
            int lw = 0, lh = 0;
            IIOMetadata sm = reader.getStreamMetadata();
            if (sm != null) {
                IIOMetadataNode root = (IIOMetadataNode) sm.getAsTree("javax_imageio_gif_stream_1.0");
                NodeList l = root.getElementsByTagName("LogicalScreenDescriptor");
                lw = attr(l, "logicalScreenWidth", 0);
                lh = attr(l, "logicalScreenHeight", 0);
            }
            BufferedImage canvas = null;
            for (int i = 0; i < n && frames.size() < 600; i++) {
                BufferedImage fr = reader.read(i);
                IIOMetadataNode root = (IIOMetadataNode) reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
                NodeList desc = root.getElementsByTagName("ImageDescriptor");
                NodeList gce = root.getElementsByTagName("GraphicControlExtension");
                int left = attr(desc, "imageLeftPosition", 0), top = attr(desc, "imageTopPosition", 0);
                int delay = attr(gce, "delayTime", 10);
                String disp = gce.getLength() == 0 ? "none" : ((IIOMetadataNode) gce.item(0)).getAttribute("disposalMethod");

                if (canvas == null) {
                    if (lw <= 0) lw = fr.getWidth() + left;
                    if (lh <= 0) lh = fr.getHeight() + top;
                    canvas = new BufferedImage(lw, lh, BufferedImage.TYPE_INT_ARGB);
                }
                BufferedImage before = "restoreToPrevious".equals(disp) ? copy(canvas) : null;
                Graphics2D g = canvas.createGraphics();
                g.drawImage(fr, left, top, null);
                g.dispose();
                frames.add(new TimedFrame(copy(canvas), delay <= 1 ? 10 : delay));

                if ("restoreToBackgroundColor".equals(disp)) {
                    Graphics2D g2 = canvas.createGraphics();
                    g2.setComposite(AlphaComposite.Clear);
                    g2.fillRect(left, top, fr.getWidth(), fr.getHeight());
                    g2.dispose();
                } else if (before != null) {
                    canvas = before;
                }
            }
        } finally {
            reader.dispose();
        }
        return frames;
    }

    /** 依時間重新取樣成固定間隔（STEP tick）的影格，最多 MAX_SECONDS 秒。 */
    private static List<BufferedImage> resample(List<TimedFrame> fr) {
        int n = fr.size();
        double[] start = new double[n];
        double t = 0;
        for (int i = 0; i < n; i++) {
            start[i] = t;
            t += Math.max(2.0, fr.get(i).delayCs() * 0.2);   // 1 cs = 0.2 tick
        }
        double total = Math.min(t, MAX_SECONDS * 20.0);
        int count = Math.max(1, (int) Math.ceil(total / STEP));
        List<BufferedImage> out = new ArrayList<>();
        int idx = 0;
        for (int k = 0; k < count; k++) {
            double T = k * (double) STEP;
            while (idx + 1 < n && start[idx + 1] <= T) idx++;
            out.add(fr.get(idx).img());
        }
        return out;
    }

    // ---------- 影片（ffmpeg）----------

    private static boolean works(String exe) {
        try {
            Process p = new ProcessBuilder(exe, "-version").redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            if (!p.waitFor(10, TimeUnit.SECONDS)) { p.destroyForcibly(); return false; }
            return p.exitValue() == 0;
        } catch (Exception e) {
            return false;
        }
    }

    /** 診斷用：回傳實際使用的 ffmpeg 路徑與版本。 */
    public static String ffmpegInfo() {
        String exe = ffmpegPath();
        try {
            Process p = new ProcessBuilder(exe, "-version").redirectErrorStream(true).start();
            String first = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).split("\\R")[0];
            p.waitFor(10, TimeUnit.SECONDS);
            return exe + " → " + first;
        } catch (Exception e) {
            return "找不到可用的 ffmpeg（試過：" + exe + "）";
        }
    }

    /** 先看 ffmpeg.txt，再試 PATH，最後試常見安裝位置（winget / scoop / choco / homebrew / apt）。 */
    private static String ffmpegPath() {
        try {
            Path f = ParticleDroneMod.IMAGE_DIR.getParent().resolve("ffmpeg.txt");
            if (Files.isRegularFile(f))
                for (String line : Files.readAllLines(f)) {
                    String t = line.trim();
                    if (t.startsWith("\uFEFF")) t = t.substring(1).trim();
                    if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) t = t.substring(1, t.length() - 1);
                    if (!t.isEmpty()) return t;
                }
        } catch (Exception ignored) {}
        if (works("ffmpeg")) return "ffmpeg";
        List<String> guesses = new ArrayList<>();
        String local = System.getenv("LOCALAPPDATA"), home = System.getProperty("user.home");
        if (local != null) guesses.add(local + "\\Microsoft\\WinGet\\Links\\ffmpeg.exe");
        if (home != null) {
            guesses.add(home + "\\scoop\\shims\\ffmpeg.exe");
            guesses.add(home + "/.local/bin/ffmpeg");
        }
        guesses.addAll(List.of("C:\\ffmpeg\\bin\\ffmpeg.exe", "C:\\ProgramData\\chocolatey\\bin\\ffmpeg.exe",
                "C:\\Program Files\\ffmpeg\\bin\\ffmpeg.exe", "/opt/homebrew/bin/ffmpeg",
                "/usr/local/bin/ffmpeg", "/usr/bin/ffmpeg", "/snap/bin/ffmpeg"));
        for (String g : guesses) if (Files.isRegularFile(Path.of(g)) && works(g)) return g;
        return "ffmpeg";
    }

    private static List<BufferedImage> decodeWithFfmpeg(String src, int fps) throws Exception {
        boolean url = src.startsWith("http://") || src.startsWith("https://");
        String input = url ? src : resolveLocal(src).toString();
        Path tmp = Files.createTempDirectory("particledrone");
        try {
            List<String> cmd = new ArrayList<>(List.of(ffmpegPath(), "-nostdin", "-v", "error", "-y"));
            if (url) cmd.addAll(List.of("-protocol_whitelist", "http,https,tcp,tls,crypto"));
            cmd.addAll(List.of("-i", input, "-t", String.valueOf(MAX_SECONDS),
                    "-vf", "fps=" + fps + ",scale=320:320:force_original_aspect_ratio=decrease",
                    "-f", "image2", tmp.resolve("%05d.png").toString()));
            Path log = tmp.resolve("log.txt");
            Process pr;
            try {
                pr = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            } catch (IOException e) {
                throw new IOException("找不到 ffmpeg。請安裝 ffmpeg 並加入 PATH，或在 config/particledrone/ffmpeg.txt 寫入 ffmpeg 的完整路徑");
            }
            if (!pr.waitFor(120, TimeUnit.SECONDS)) {
                pr.destroyForcibly();
                throw new IOException("ffmpeg 轉換逾時");
            }
            if (pr.exitValue() != 0) {
                String msg = Files.exists(log) ? Files.readString(log) : "";
                if (msg.length() > 200) msg = msg.substring(msg.length() - 200);
                throw new IOException("ffmpeg 失敗：" + msg.trim());
            }
            List<Path> files;
            try (Stream<Path> s = Files.list(tmp)) {
                files = s.filter(p -> p.toString().endsWith(".png")).sorted().toList();
            }
            List<BufferedImage> out = new ArrayList<>();
            for (Path p : files) {
                BufferedImage img = ImageIO.read(p.toFile());
                if (img != null) out.add(img);
            }
            return out;
        } finally {
            try (Stream<Path> s = Files.walk(tmp)) {
                s.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            } catch (Exception ignored) {}
        }
    }
}
