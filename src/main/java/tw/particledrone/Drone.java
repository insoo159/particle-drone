package tw.particledrone;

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

/** 一台完全由粒子組成的無人機（純伺服器端，沒有實體）。 */
public final class Drone {
    /** FOLLOW/STAY：貼身；SPINUP→CLIMB→CRUISE→HOVER：起飛到指定天空。 */
    public enum Mode { FOLLOW, STAY, SPINUP, CLIMB, CRUISE, HOVER }

    static final int SPINUP_TICKS = 50;
    static final int SCREEN_REFRESH = 6;
    static final double VIEW_RANGE_SQ = 160.0 * 160.0;

    final UUID owner;
    ResourceKey<Level> dim, lastDim;
    Vec3 pos, target;
    Mode mode = Mode.FOLLOW;
    Bitmaps.Bitmap screen;
    float pixel = 0.16f;          // 每個像素佔幾格（天空預設較大）
    int textColor = 0x55FFFF;
    Anim anim;                   // 動畫（GIF / 影片）；非 null 時優先於 screen
    int animIdx;
    int animDensity = 1;         // 動畫每個像素送幾顆粒子（/drone density，>1 會在格內隨機散開補滿空隙）
    int animPixels = 0;          // >0＝直接指定動畫總像素數（/drone animpixels），0＝用 animDim
    int animDim = 48;            // 動畫最長邊的粒子數（/drone animsize）
    String animSrc;              // 最近一次載入的動畫來源（改 animsize 時自動重載）
    int resolution = 80;         // 圖片最長邊像素；文字字體 = resolution/4
    double bs = 2.5;             // 機身放大倍率
    Double fixedYaw = null;      // null = 螢幕面向主人
    boolean useLight = true;     // 夜間補光（放隱形光源方塊）
    boolean strobe = true;       // 無人機閃光燈：每 10~20 秒雙閃一次
    final Random rng = new Random();
    int nextStrobe = 100 + rng.nextInt(100);
    int strobeStart = -1000;

    double rotor, rotorSpeed = 1.3;
    int age, phaseAge, hoverAge;
    double faceX = 0, faceZ = 1;

    final Set<BlockPos> lights = new HashSet<>();
    ResourceKey<Level> lightDim;

    public Drone(ServerPlayer p) {
        owner = p.getUUID();
        dim = lastDim = p.level().dimension();
        pos = target = p.position().add(0, 1.5, 0);
    }

    /** 不屬於任何玩家的無人機（指令方塊 / 主控台用）。key 通常是 Show.CMD_KEY。 */
    public Drone(UUID key, ServerLevel level, Vec3 where) {
        owner = key;
        dim = lastDim = level.dimension();
        pos = target = where;
    }

    /** 直接用座標起飛：從 pad 起飛，飛到 target，螢幕正面朝向 yawDeg（0=南 90=西 180=北 -90=東）。 */
    public static Drone launchAt(UUID key, ServerLevel level, Vec3 pad, Vec3 target, double yawDeg) {
        Drone d = new Drone(key, level, new Vec3(pad.x, pad.y + 0.4, pad.z));
        d.target = target;
        d.mode = Mode.SPINUP;
        d.rotorSpeed = 0.2;
        d.fixedYaw = yawDeg;
        return d;
    }

    /** 從玩家前方地面起飛，飛往 target。 */
    public static Drone launch(ServerPlayer p, Vec3 target) {
        Drone d = new Drone(p);
        double yaw = Math.toRadians(p.getYRot());
        d.pos = new Vec3(p.getX() - Math.sin(yaw) * 2.5, p.getY() + 0.4, p.getZ() + Math.cos(yaw) * 2.5);
        d.target = target;
        d.mode = Mode.SPINUP;
        d.rotorSpeed = 0.2;
        return d;
    }

    public void copySettingsFrom(Drone o) {
        screen = o.screen; anim = o.anim; pixel = o.pixel; textColor = o.textColor;
        fixedYaw = o.fixedYaw; useLight = o.useLight; bs = o.bs; strobe = o.strobe; resolution = o.resolution; animDim = o.animDim; animPixels = o.animPixels; animDensity = o.animDensity; animSrc = o.animSrc;
    }

    public void goTo(ServerPlayer p, Vec3 where) {
        goTo((ServerLevel) p.level(), where);
    }

    public void goTo(ServerLevel level, Vec3 where) {
        dim = level.dimension();
        target = where;
        mode = Mode.CRUISE;
        phaseAge = 0;
    }

    public void tick(MinecraftServer server) {
        boolean global = owner.equals(Show.CMD_KEY);   // 全域無人機：不需要玩家
        ServerPlayer p = global ? null : server.getPlayerList().getPlayer(owner);
        if (!global && p == null) return;
        age++;
        phaseAge++;

        if (mode == Mode.FOLLOW && p != null) {
            dim = p.level().dimension();
            double yaw = Math.toRadians(p.getYRot());
            double fx = -Math.sin(yaw), fz = Math.cos(yaw);
            double rx = -Math.cos(yaw), rz = -Math.sin(yaw);
            target = new Vec3(p.getX() + rx * 1.8 + fx * 1.0, p.getY() + 1.2, p.getZ() + rz * 1.8 + fz * 1.0);
        }
        if (!dim.equals(lastDim)) { pos = target; lastDim = dim; }

        ServerLevel lvl = server.getLevel(dim);
        if (lvl == null) return;

        List<ServerPlayer> viewers = new ArrayList<>();
        for (ServerPlayer sp : lvl.players())
            if (sp.distanceToSqr(pos) < VIEW_RANGE_SQ) viewers.add(sp);

        switch (mode) {
            case FOLLOW, STAY -> smoothMove();
            case SPINUP -> tickSpinup(lvl, p);
            case CLIMB -> tickClimb(lvl, viewers);
            case CRUISE -> tickCruise(lvl, viewers);
            case HOVER -> hoverAge++;
        }

        // 螢幕朝向
        if (fixedYaw != null) {
            double y = Math.toRadians(fixedYaw);
            faceX = -Math.sin(y); faceZ = Math.cos(y);
        } else if (p != null) {
            double tx = p.getX() - pos.x, tz = p.getZ() - pos.z;
            double len = Math.hypot(tx, tz);
            if (len > 1.0) { faceX = tx / len; faceZ = tz / len; }
        }

        // 閃光燈（防撞燈風格：雙閃），間隔 200~400 tick = 10~20 秒
        if (strobe && mode != Mode.SPINUP) {
            if (age >= nextStrobe) { strobeStart = age; nextStrobe = age + 200 + rng.nextInt(201); }
            int dt = age - strobeStart;
            if (dt == 0 || dt == 6) strobe(lvl, viewers);
        }

        boolean showScreen = (screen != null || anim != null) && (mode == Mode.FOLLOW || mode == Mode.STAY || mode == Mode.HOVER);
        if (age % 2 == 0) {
            drawBody(lvl, viewers);
            updateLights(lvl, showScreen);
        }
        if (showScreen && anim != null) {
            if (age % anim.step == 0) drawAnim(lvl, viewers);
        } else if (showScreen && age % SCREEN_REFRESH == 0) {
            drawScreen(lvl, viewers);
        }
    }

    // ---------- 飛行 ----------

    private void smoothMove() {
        Vec3 d = target.subtract(pos);
        double dist = d.length();
        if (dist > 48) pos = target;
        else if (dist > 0.01) {
            double step = Math.min(0.8, Math.min(dist, Math.max(0.05, dist * 0.12)));
            pos = pos.add(d.scale(step / dist));
        }
    }

    private void tickSpinup(ServerLevel lvl, ServerPlayer p) {
        rotorSpeed = 0.2 + 1.1 * Math.min(1.0, phaseAge / (double) SPINUP_TICKS);
        if (phaseAge == 1) broadcast(lvl, "3");
        if (phaseAge == 18) broadcast(lvl, "2");
        if (phaseAge == 35) broadcast(lvl, "1");
        if (age % 2 == 0)
            lvl.sendParticles(ParticleTypes.CLOUD, pos.x, pos.y - 0.3, pos.z, 4, bs * 0.4, 0.05, bs * 0.4, 0.03);
        if (phaseAge >= SPINUP_TICKS) {
            broadcast(lvl, "起飛！");
            mode = Mode.CLIMB;
            phaseAge = 0;
            lvl.playSound(null, pos.x, pos.y, pos.z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.AMBIENT, 4f, 0.8f);
        }
    }

    private void tickClimb(ServerLevel lvl, List<ServerPlayer> vs) {
        rotorSpeed = 1.5;
        double dy = target.y - pos.y;
        if (Math.abs(dy) < 0.15) {
            pos = new Vec3(pos.x, target.y, pos.z);
            mode = Mode.CRUISE;
            phaseAge = 0;
            return;
        }
        double sp = Math.min(1.2, 0.04 + phaseAge * 0.025);          // 加速
        sp = Math.min(sp, Math.max(0.15, Math.abs(dy) * 0.1));       // 接近目標減速
        pos = pos.add(0, Math.signum(dy) * Math.min(sp, Math.abs(dy)), 0);
        thrust(lvl, vs);
    }

    private void tickCruise(ServerLevel lvl, List<ServerPlayer> vs) {
        rotorSpeed = 1.3;
        Vec3 d = target.subtract(pos);
        double dist = d.length();
        if (dist < 0.15) {
            pos = target;
            mode = Mode.HOVER;
            hoverAge = 0;
            lvl.playSound(null, pos.x, pos.y, pos.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT, 4f, 1.0f);
            return;
        }
        double step = Math.min(dist, Math.min(1.0, Math.max(0.12, dist * 0.06)));
        pos = pos.add(d.scale(step / dist));
        thrust(lvl, vs);
    }

    private void thrust(ServerLevel lvl, List<ServerPlayer> vs) {
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 4 + i * Math.PI / 2;
            emit(lvl, vs, ParticleTypes.FLAME,
                    pos.x + Math.cos(a) * 0.5 * bs, pos.y - 0.1 * bs, pos.z + Math.sin(a) * 0.5 * bs,
                    0, 0, -1, 0, 0.3);
        }
        emit(lvl, vs, ParticleTypes.END_ROD, pos.x, pos.y - 0.2 * bs, pos.z, 0, 0, -1, 0, 0.4);
    }

    private void broadcast(ServerLevel lvl, String s) {
        for (ServerPlayer sp : lvl.players())
            if (sp.distanceToSqr(pos) < 100 * 100) sp.displayClientMessage(Component.literal(s), true);
    }

    // ---------- 繪製 ----------

    private void drawBody(ServerLevel lvl, List<ServerPlayer> vs) {
        double cx = pos.x, cy = pos.y + Math.sin(age * 0.15) * 0.08 * bs, cz = pos.z;
        float s = (float) Math.min(4.0, 0.5 * bs * 0.7);
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                dust(lvl, vs, cx + dx * 0.07 * bs, cy, cz + dz * 0.07 * bs, 0x777777, s * 1.2f);

        rotor += rotorSpeed;
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 4 + i * Math.PI / 2;
            double ax = Math.cos(a), az = Math.sin(a);
            for (int k = 1; k <= 4; k++)
                dust(lvl, vs, cx + ax * 0.12 * bs * k, cy, cz + az * 0.12 * bs * k, 0xAAAAAA, s);
            double hx = cx + ax * 0.5 * bs, hz = cz + az * 0.5 * bs;
            for (int j = 0; j < 3; j++) {
                double r = rotor + j * (2 * Math.PI / 3);
                double ox = Math.cos(r) * 0.22 * bs, oz = Math.sin(r) * 0.22 * bs;
                dust(lvl, vs, hx + ox, cy + 0.06 * bs, hz + oz, 0xFFFFFF, s);
                dust(lvl, vs, hx - ox, cy + 0.06 * bs, hz - oz, 0xFFFFFF, s);
            }
        }
        dust(lvl, vs, cx + faceX * 0.15 * bs, cy + 0.05 * bs, cz + faceZ * 0.15 * bs, 0x00FF55, s * 1.4f);
        dust(lvl, vs, cx - faceX * 0.15 * bs, cy + 0.05 * bs, cz - faceZ * 0.15 * bs, 0xFF2222, s * 1.4f);
    }

    private void strobe(ServerLevel lvl, List<ServerPlayer> vs) {
        double y = pos.y + 0.15 * bs;
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 4 + i * Math.PI / 2;
            double x = pos.x + Math.cos(a) * 0.5 * bs, z = pos.z + Math.sin(a) * 0.5 * bs;
            emit(lvl, vs, new DustParticleOptions(0xFFFFFF, 4.0f), x, y, z, 3, 0.05, 0.05, 0.05, 0);
            emit(lvl, vs, ParticleTypes.END_ROD, x, y, z, 4, 0.3, 0.3, 0.3, 0.02);
        }
        emit(lvl, vs, ParticleTypes.END_ROD, pos.x, pos.y + 0.2 * bs, pos.z, 6, 0.4, 0.4, 0.4, 0.03);
    }

    private int dispW() { return anim != null ? anim.w : screen.w(); }
    private int dispH() { return anim != null ? anim.h : screen.h(); }
    /** 動畫的點固定約 0.26 格，所以 scale 乘 2.5 當間距（預設 0.16 → 0.4，與以前相同）；scale 改了立刻生效。 */
    private double dispPixel() { return anim != null ? pixel * ANIM_SCALE : pixel; }
    private static final double ANIM_SCALE = 2.5;

    /** 動畫：每格用「固定壽命」的點，換格時舊的剛好消失，不會有殘影。 */
    private void drawAnim(ServerLevel lvl, List<ServerPlayer> vs) {
        double rx = faceZ, rz = -faceX;
        double ps = dispPixel();
        double baseY = pos.y + 0.6 * bs;
        int[] f = anim.px[animIdx];
        animIdx = (animIdx + 1) % anim.frames();
        for (int y = 0; y < anim.h; y++) {
            for (int x = 0; x < anim.w; x++) {
                int c = f[y * anim.w + x];
                if (!Anim.visible(c)) continue;   // 太暗的不畫
                double u = (x - anim.w / 2.0) * ps, v = (anim.h - y) * ps;
                double cx = pos.x + rx * u, cy = baseY + v, cz = pos.z + rz * u;
                for (int k = 0; k < animDensity; k++) {
                    double px = cx, py = cy, pz = cz;
                    if (k > 0) {   // 第 2 顆起在這一格內隨機散開
                        var rnd = java.util.concurrent.ThreadLocalRandom.current();
                        double ju = (rnd.nextDouble() - 0.5) * ps, jv = (rnd.nextDouble() - 0.5) * ps;
                        px += rx * ju; py += jv; pz += rz * ju;
                    }
                    emit(lvl, vs, Fx.led(c, 1f, true, px, py, pz, anim.step + 1), px, py, pz, 1, 0, 0, 0, 0);
                }
            }
        }
    }

    private void drawScreen(ServerLevel lvl, List<ServerPlayer> vs) {
        double rx = faceZ, rz = -faceX;              // 面向觀看者時的「右邊」
        double baseY = pos.y + 0.6 * bs;
        float size = (float) Math.min(4.0, Math.max(0.3, pixel * 6.0));
        double reveal = (mode == Mode.HOVER) ? Math.min(1.0, hoverAge / 50.0) : 1.0; // 到位後由上往下展開
        int maxRow = (int) Math.ceil(screen.h() * reveal);
        for (Bitmaps.Px p : screen.px()) {
            if (p.y() >= maxRow) continue;
            double u = (p.x() - screen.w() / 2.0) * pixel;
            double v = (screen.h() - p.y()) * pixel;
            dust(lvl, vs, pos.x + rx * u, baseY + v, pos.z + rz * u, p.rgb(), size);
        }
    }

    // ---------- 夜間補光 ----------

    private void updateLights(ServerLevel lvl, boolean screenVisible) {
        MinecraftServer server = lvl.getServer();
        if (lightDim != null && !lightDim.equals(dim)) clearLights(server);
        lightDim = dim;

        Set<BlockPos> want = new HashSet<>();
        if (useLight) {
            want.add(BlockPos.containing(pos.x, pos.y + 0.3 * bs, pos.z));
            if (screenVisible) {
                double cy = pos.y + 0.6 * bs + dispH() * dispPixel() / 2;
                double hw = dispW() * dispPixel() / 2 * 0.7;
                double rx = faceZ, rz = -faceX;
                want.add(BlockPos.containing(pos.x, cy, pos.z));
                want.add(BlockPos.containing(pos.x + rx * hw, cy, pos.z + rz * hw));
                want.add(BlockPos.containing(pos.x - rx * hw, cy, pos.z - rz * hw));
            }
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

    /** 收回無人機、玩家離線、伺服器關閉時呼叫，把補光方塊清掉。 */
    public void clearLights(MinecraftServer server) {
        ServerLevel lvl = lightDim == null ? null : server.getLevel(lightDim);
        if (lvl != null) for (BlockPos bp : lights) removeLight(lvl, bp);
        lights.clear();
    }

    // ---------- 送粒子（遠距離也看得到）----------

    private static void dust(ServerLevel lvl, List<ServerPlayer> vs, double x, double y, double z, int rgb, float size) {
        emit(lvl, vs, new DustParticleOptions(rgb, size), x, y, z, 1, 0, 0, 0, 0);
    }

    private static void emit(ServerLevel lvl, List<ServerPlayer> vs, ParticleOptions o,
                             double x, double y, double z, int n, double dx, double dy, double dz, double sp) {
        for (ServerPlayer p : vs) lvl.sendParticles(p, o, true, true, x, y, z, n, dx, dy, dz, sp);
    }
}
