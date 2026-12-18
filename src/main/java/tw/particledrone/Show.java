package tw.particledrone;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/** 無人機燈光秀：很多台無人機，每台是一顆發光的點，排成各種隊形。 */
public final class Show {
    public static final Map<UUID, Show> SHOWS = new HashMap<>();
    /** 指令方塊 / 主控台 / function 共用同一場表演。玩家則每人一場。 */
    public static final UUID CMD_KEY = new UUID(0L, 1L);

    public static UUID keyFor(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        return p != null ? p.getUUID() : CMD_KEY;
    }

    /** 找出這個指令要控制哪一場：先找自己的，沒有就用「座標表演 / 指令方塊表演」。 */
    public static Show lookup(CommandSourceStack src) {
        Show s = SHOWS.get(keyFor(src));
        return s != null ? s : SHOWS.get(CMD_KEY);
    }

    enum Phase { SPINUP, FLY, LAND }

    static final class Unit {
        Vec3 pos, home, tgt, wp;
        int rgb = 0x00FF66, tgtRgb = 0x00FF66;
        int delay;
        boolean moving;
    }

    record Scene(String kind, String arg) {}

    static final int SPINUP_TICKS = 60;
    static final int PARTICLES_PER_TICK = 700;   // 每 tick 每位玩家最多送幾顆粒子（台數多時自動降低刷新率）
    static final int MAX_LIGHTS = 48;
    static final int HOLD = 240;        // 每個隊形停留 12 秒（含變形時間）
    static final int FIRST_HOLD = 360;  // 第一個隊形多給時間起飛
    static final double VIEW_RANGE_SQ = 220.0 * 220.0;

    final UUID key;
    final ResourceKey<Level> dim;
    final List<Unit> units = new ArrayList<>();
    final Random rng = new Random();
    final Vec3 base;
    final Vec3 origin;          // 用來決定「自動面向」的觀眾位置
    boolean faceFixed;          // true = 正面方向由 yaw 指定，不跟著玩家
    Vec3 center;
    double faceX, faceZ;
    double size = 14;           // 隊形半徑（格）
    int textColor = 0xFFFFFF;
    double fsize = 14;          // 目前這個隊形實際使用的半徑
    double imageGap = 1.2;      // 圖片模式：相鄰兩台無人機的間距（格）
    Anim anim;                  // 動畫：每格只換各台無人機的顏色，位置不動
    int animIdx, animTimer;
    boolean animWait;           // 等隊形就位後才開始播放
    Unit[] slot = new Unit[0];  // 第 i 個隊形點 ↔ 哪一台無人機
    boolean trail;              // true = 用固定壽命的點（無殘影）
    float ledOverride = 0;      // >0 時固定光點大小

    Phase phase = Phase.SPINUP;
    int phaseAge, age;
    List<Shapes.Pt> current;

    boolean demo;
    List<Scene> demoList = new ArrayList<>();
    int demoIndex, sceneTimer;

    final Set<BlockPos> lights = new HashSet<>();

    public Show(UUID key, ServerLevel level, Vec3 origin, double yawDeg, int count, Vec3 centerOrNull) {
        this(key, level, origin, yawDeg, count, centerOrNull, null, null);
    }

    /**
     * padOrNull：起飛點座標（null = 依 origin 往前 4 格）。
     * faceYawOrNull：隊形正面朝向（Minecraft yaw：0=南 90=西 180=北 -90=東），null = 自動面向 origin。
     */
    public Show(UUID key, ServerLevel level, Vec3 origin, double yawDeg, int count,
                Vec3 centerOrNull, Vec3 padOrNull, Double faceYawOrNull) {
        this.key = key;
        this.origin = origin;
        dim = level.dimension();
        size = Math.max(14, Math.sqrt(count));   // 台數越多，隊形越大
        fsize = size;
        double gy = Math.toRadians(faceYawOrNull != null ? faceYawOrNull : yawDeg);
        double fx = -Math.sin(gy), fz = Math.cos(gy);
        double rx = -Math.cos(gy), rz = -Math.sin(gy);
        base = padOrNull != null ? new Vec3(padOrNull.x, padOrNull.y + 0.1, padOrNull.z)
                                 : new Vec3(origin.x + fx * 4, origin.y + 0.3, origin.z + fz * 4);
        center = centerOrNull != null ? centerOrNull
                : new Vec3(origin.x + fx * (30 + size), origin.y + 20 + size, origin.z + fz * (30 + size));

        if (faceYawOrNull != null) {
            faceFixed = true;
            faceX = fx;
            faceZ = fz;
        } else {
            double dx = origin.x - center.x, dz = origin.z - center.z;
            double len = Math.hypot(dx, dz);
            if (len < 1) { faceX = 0; faceZ = 1; } else { faceX = dx / len; faceZ = dz / len; }
        }

        int layers = Math.max(1, Math.min(10, (int) Math.ceil(count / 600.0)));
        int perLayer = (int) Math.ceil(count / (double) layers);
        int cols = (int) Math.ceil(Math.sqrt(perLayer));
        double sp = count > 300 ? 1.3 : 1.6;
        for (int i = 0; i < count; i++) {
            int layer = i / perLayer, k = i % perLayer;
            int gx = k % cols, gz = k / cols;
            double off = (gx - (cols - 1) / 2.0) * sp;
            Unit u = new Unit();
            u.pos = new Vec3(base.x + rx * off + fx * gz * sp, base.y + layer * 1.4, base.z + rz * off + fz * gz * sp);
            u.home = u.tgt = u.pos;
            units.add(u);
        }
        current = Shapes.circle(count);
    }

    /** yawDeg = null → 自動面向起點；否則固定正面朝向。 */
    public void setFacing(Double yawDeg) {
        if (yawDeg != null) {
            double y = Math.toRadians(yawDeg);
            faceX = -Math.sin(y);
            faceZ = Math.cos(y);
            faceFixed = true;
        } else {
            faceFixed = false;
            double dx = origin.x - center.x, dz = origin.z - center.z;
            double len = Math.hypot(dx, dz);
            if (len < 1) { faceX = 0; faceZ = 1; } else { faceX = dx / len; faceZ = dz / len; }
        }
        if (phase == Phase.FLY) applyFormation(current, false);
    }

    // ---------- 指令用 ----------

    public void cmdShape(String name) { demo = false; setShape(name); }
    public void cmdText(String text) { demo = false; setBitmap(Bitmaps.fromText(text, textColor, 40)); }
    public void cmdBitmap(Bitmaps.Bitmap bmp) { demo = false; setImage(bmp); }
    public int count() { return units.size(); }

    public void resize(double s) {
        size = s;
        fsize = s;
        if (phase == Phase.FLY) applyFormation(current, false);
    }

    public void startDemo(String text) {
        demoList.clear();
        for (String s : List.of("sphere", "heart", "star", "helix", "wave", "circle"))
            demoList.add(new Scene(s, ""));
        if (text != null && !text.isBlank()) demoList.add(new Scene("text", text));
        demo = true;
        demoIndex = 0;
        if (phase == Phase.SPINUP) {
            runSceneQuiet(demoList.get(demoIndex++ % demoList.size()));
        } else {
            runScene(demoList.get(demoIndex++ % demoList.size()));
            sceneTimer = holdTicks();
        }
    }

    public void stop() {
        demo = false;
        phase = Phase.LAND;
        phaseAge = 0;
        for (Unit u : units) {
            u.tgt = u.home;
            u.wp = null;
            u.tgtRgb = 0xFF4040;
            u.delay = rng.nextInt(40);
        }
    }

    // ---------- 隊形 ----------

    public void cmdAnim(Anim a) { demo = false; setAnim(a); }

    /** 動畫：排成 w×h 的點陣（每格 1 台），就位後每格只換顏色。 */
    private void setAnim(Anim a) {
        anim = a;
        animIdx = 0;
        animTimer = 0;
        animWait = true;
        fsize = Math.max(a.w, a.h) * Math.min(imageGap, 0.6) / 2.0;   // 動畫的點固定大小，間距縮小才看得到畫面
        current = Shapes.fromAnim(a);
        morph();
    }

    private void tickAnim() {
        if (animWait) {
            if (age % 10 == 0) {
                boolean settled = true;
                for (Unit u : units) if (u.moving || u.wp != null || u.delay > 0) { settled = false; break; }
                if (settled) { animWait = false; animTimer = 0; }
            }
            return;
        }
        if (++animTimer >= anim.step) {
            animTimer = 0;
            animIdx = (animIdx + 1) % anim.frames();
            int[] f = anim.px[animIdx];
            for (int i = 0; i < f.length && i < slot.length; i++) {
                Unit u = slot[i];
                if (u == null) continue;
                int c = f[i] < 0 ? 0 : f[i];
                u.rgb = c;
                u.tgtRgb = c;
            }
        }
    }

    private void setShape(String name) {
        anim = null;
        fsize = size;
        current = Shapes.byName(name, units.size());
        morph();
    }

    /** 文字：像素太多時均勻取樣成 N 個點。 */
    private void setBitmap(Bitmaps.Bitmap bmp) {
        anim = null;
        fsize = size;
        current = Shapes.fromBitmap(bmp, units.size());
        morph();
    }

    /** 圖片：已經縮到剛好不超過 N 個像素，全部用上，排成整齊的點陣。 */
    private void setImage(Bitmaps.Bitmap bmp) {
        anim = null;
        fsize = Math.max(bmp.w(), bmp.h()) * imageGap / 2.0;
        current = Shapes.fromBitmap(bmp, units.size());
        morph();
    }

    private void morph() {
        if (phase != Phase.FLY) return;
        applyFormation(current, false);
        ServerLevel lvl = levelOrNull();
        if (lvl != null)
            lvl.playSound(null, center.x, center.y, center.z, SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.AMBIENT, 6f, 1f);
    }

    private MinecraftServer serverRef;

    private ServerLevel levelOrNull() {
        return serverRef == null ? null : serverRef.getLevel(dim);
    }

    private void runScene(Scene s) {
        if (s.kind().equals("text")) setBitmap(Bitmaps.fromText(s.arg(), textColor, 40));
        else setShape(s.kind());
    }

    /** 起飛前只設定「第一個隊形」，不播音效。 */
    private void runSceneQuiet(Scene s) {
        anim = null;
        fsize = size;
        if (s.kind().equals("text")) current = Shapes.fromBitmap(Bitmaps.fromText(s.arg(), textColor, 40), units.size());
        else current = Shapes.byName(s.kind(), units.size());
    }

    private void applyFormation(List<Shapes.Pt> pts, boolean fromGround) {
        int n = units.size();
        List<Shapes.Pt> list = new ArrayList<>(pts);
        if (list.size() < n) list.addAll(Shapes.halo(n - list.size()));
        while (list.size() > n) list.remove(list.size() - 1);

        double rx = faceZ, rz = -faceX;
        record T(Vec3 p, int rgb, double u, double v, int idx) {}
        List<T> ts = new ArrayList<>();
        slot = new Unit[n];
        for (int pi = 0; pi < list.size(); pi++) {
            Shapes.Pt p = list.get(pi);
            double u = p.u() * fsize, v = p.v() * fsize, w = p.w() * fsize;
            ts.add(new T(new Vec3(center.x + rx * u + faceX * w, center.y + v, center.z + rz * u + faceZ * w),
                    p.rgb(), u, v, pi));
        }
        ts.sort(Comparator.comparingDouble(T::u).thenComparingDouble(T::v));

        List<Unit> us = new ArrayList<>(units);
        us.sort(Comparator.comparingDouble((Unit x) -> (x.pos.x - center.x) * rx + (x.pos.z - center.z) * rz)
                .thenComparingDouble(x -> x.pos.y));

        for (int i = 0; i < n; i++) {
            Unit u = us.get(i);
            T t = ts.get(i);
            slot[t.idx()] = u;
            u.tgt = t.p();
            u.tgtRgb = t.rgb();
            u.delay = rng.nextInt(fromGround ? 45 + units.size() / 50 : 20 + units.size() / 250);
            u.wp = fromGround ? new Vec3(u.pos.x, t.p().y, u.pos.z) : null;  // 先垂直升空，再水平歸位
        }
    }

    // ---------- 每 tick ----------

    /** 回傳 false 代表表演結束，可移除。 */
    public boolean tick(MinecraftServer server) {
        serverRef = server;
        ServerLevel lvl = server.getLevel(dim);
        if (lvl == null) { clearLights(server); return false; }
        if (!key.equals(CMD_KEY) && server.getPlayerList().getPlayer(key) == null) { clearLights(server); return false; }
        age++;
        phaseAge++;

        switch (phase) {
            case SPINUP -> {
                if (phaseAge == 1) broadcast(lvl, "3");
                if (phaseAge == 20) broadcast(lvl, "2");
                if (phaseAge == 40) broadcast(lvl, "1");
                for (Unit u : units) u.rgb = ((age / 5) % 2 == 0) ? 0x00FF66 : 0x006633;
                if (age % 4 == 0) {
                    double spread = Math.sqrt(units.size()) * 0.7;
                    lvl.sendParticles(ParticleTypes.CLOUD, base.x, base.y, base.z, 8, spread, 0.05, spread, 0.02);
                }
                if (phaseAge >= SPINUP_TICKS) {
                    broadcast(lvl, "起飛！");
                    phase = Phase.FLY;
                    phaseAge = 0;
                    for (Unit u : units) u.rgb = 0xFFFFFF;
                    applyFormation(current, true);
                    if (demo) sceneTimer = holdTicks() + 120;
                    lvl.playSound(null, base.x, base.y, base.z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.AMBIENT, 6f, 0.7f);
                }
            }
            case FLY -> {
                if (demo && --sceneTimer <= 0) {
                    runScene(demoList.get(demoIndex++ % demoList.size()));
                    sceneTimer = holdTicks();
                }
                moveAll(0.6 + ext() * 0.012);
                if (anim != null) tickAnim();
            }
            case LAND -> {
                moveAll(0.5 + ext() * 0.012);
                if (allHome() || phaseAge > 900) { clearLights(server); return false; }
            }
        }

        render(lvl);
        if (age % 10 == 0) updateLights(lvl);
        return true;
    }

    private double ext() { return Math.max(size, fsize); }

    private int holdTicks() { return (int) (HOLD + Math.max(0, ext() - 14) * 2); }

    private void moveAll(double maxSpeed) {
        for (Unit u : units) {
            u.rgb = lerp(u.rgb, u.tgtRgb, 0.08);
            if (u.delay > 0) { u.delay--; continue; }
            Vec3 goal = u.wp != null ? u.wp : u.tgt;
            Vec3 d = goal.subtract(u.pos);
            double dist = d.length();
            if (dist < 0.12) {
                u.pos = goal;
                if (u.wp != null) u.wp = null;
                else if (u.moving) { u.moving = false; u.rgb = 0xFFFFFF; }   // 到位時閃一下白光
                continue;
            }
            double sp = Math.min(dist, Math.min(maxSpeed, Math.max(0.08, dist * 0.07)));
            u.pos = u.pos.add(d.scale(sp / dist));
            u.moving = true;
        }
    }

    private boolean allHome() {
        for (Unit u : units) if (u.pos.distanceToSqr(u.home) > 0.09) return false;
        return true;
    }

    private static int lerp(int a, int b, double t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    private void broadcast(ServerLevel lvl, String s) {
        for (ServerPlayer sp : lvl.players())
            if (sp.distanceToSqr(base) < 100 * 100) sp.displayClientMessage(Component.literal(s), true);
    }

    // ---------- 繪製 ----------

    private void render(ServerLevel lvl) {
        List<ServerPlayer> vs = new ArrayList<>();
        for (ServerPlayer sp : lvl.players())
            if (sp.distanceToSqr(center) < VIEW_RANGE_SQ || sp.distanceToSqr(base) < 100 * 100) vs.add(sp);
        if (vs.isEmpty()) return;

        int n = units.size();
        int ppt = Math.max(PARTICLES_PER_TICK, n / 9);
        if (anim != null) ppt = Math.max(ppt, Math.min(n / anim.step, 1500));   // 動畫要跟上換格速度
        int interval = Math.max(3, (int) Math.ceil(n / (double) ppt));  // 每台每幾 tick 畫一次
        float ledSize = ledOverride > 0 ? ledOverride : (n > 1500 ? 1.0f : 1.5f);
        boolean useTrail = anim != null || trail;
        for (int i = age % interval; i < n; i += interval) {
            Unit u = units.get(i);
            double bob = (u.moving || phase == Phase.SPINUP) ? 0 : Math.sin(age * 0.1 + i) * 0.12;
            double x = u.pos.x, y = u.pos.y + bob, z = u.pos.z;
            if (anim != null && !Anim.visible(u.rgb))
                continue;   // 動畫中太暗的點不畫
            emit(lvl, vs, Fx.led(u.rgb, ledSize, useTrail, x, y, z, interval + 2), x, y, z, 1, 0, 0, 0, 0);
            if (u.wp != null && u.delay <= 0)   // 垂直升空時噴尾跡
                emit(lvl, vs, ParticleTypes.END_ROD, x, y - 0.3, z, 0, 0, -1, 0, 0.25);
        }
    }

    private static void emit(ServerLevel lvl, List<ServerPlayer> vs, ParticleOptions o,
                             double x, double y, double z, int n, double dx, double dy, double dz, double sp) {
        for (ServerPlayer p : vs) lvl.sendParticles(p, o, true, true, x, y, z, n, dx, dy, dz, sp);
    }

    // ---------- 夜間補光（每 8 格一格光源，位置固定不閃）----------

    private void updateLights(ServerLevel lvl) {
        Map<BlockPos, Integer> counts = new HashMap<>();
        for (Unit u : units) {
            BlockPos c = new BlockPos(Math.floorDiv((int) Math.floor(u.pos.x), 8),
                    Math.floorDiv((int) Math.floor(u.pos.y), 8), Math.floorDiv((int) Math.floor(u.pos.z), 8));
            counts.merge(c, 1, Integer::sum);
        }
        List<Map.Entry<BlockPos, Integer>> es = new ArrayList<>(counts.entrySet());
        es.sort((x, y) -> {
            int c = Integer.compare(y.getValue(), x.getValue());
            return c != 0 ? c : Long.compare(x.getKey().asLong(), y.getKey().asLong());
        });
        Set<BlockPos> want = new HashSet<>();
        for (int i = 0; i < es.size() && i < MAX_LIGHTS; i++) {
            BlockPos c = es.get(i).getKey();
            want.add(new BlockPos(c.getX() * 8 + 4, c.getY() * 8 + 4, c.getZ() * 8 + 4));
        }
        Iterator<BlockPos> it = lights.iterator();
        while (it.hasNext()) {
            BlockPos bp = it.next();
            if (!want.contains(bp)) { removeLight(lvl, bp); it.remove(); }
        }
        for (BlockPos bp : want) {
            if (lights.contains(bp)) continue;
            if (lvl.isInWorldBounds(bp) && lvl.hasChunkAt(bp) && lvl.getBlockState(bp).isAir()) {
                lvl.setBlock(bp, Blocks.LIGHT.defaultBlockState(), 2);
                lights.add(bp);
            }
        }
    }

    private static void removeLight(ServerLevel lvl, BlockPos bp) {
        if (lvl.hasChunkAt(bp) && lvl.getBlockState(bp).is(Blocks.LIGHT))
            lvl.setBlock(bp, Blocks.AIR.defaultBlockState(), 2);
    }

    public void clearLights(MinecraftServer server) {
        ServerLevel lvl = server.getLevel(dim);
        if (lvl != null) for (BlockPos bp : lights) removeLight(lvl, bp);
        lights.clear();
    }
}
