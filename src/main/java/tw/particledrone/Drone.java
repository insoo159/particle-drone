package tw.particledrone;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** 一台完全由粒子組成的無人機（純伺服器端，沒有實體）。 */
public final class Drone {
    public enum Mode { FOLLOW, STAY }

    static final int SCREEN_REFRESH = 6; // 每幾 tick 重畫一次螢幕（dust 粒子壽命是隨機的）

    final UUID owner;
    ResourceKey<Level> dim, lastDim;
    Vec3 pos, target;
    Mode mode = Mode.FOLLOW;
    Bitmaps.Bitmap screen;
    float pixel = 0.07f;      // 每個像素佔幾格
    int textColor = 0x55FFFF;
    double rotor;
    int age;

    public Drone(ServerPlayer p) {
        owner = p.getUUID();
        dim = lastDim = p.level().dimension();
        pos = target = p.position().add(0, 1.5, 0);
    }

    public void goTo(ServerPlayer p, Vec3 where) {
        dim = p.level().dimension();
        target = where;
        mode = Mode.STAY;
    }

    public void tick(MinecraftServer server) {
        ServerPlayer p = server.getPlayerList().getPlayer(owner);
        if (p == null) return;
        age++;

        if (mode == Mode.FOLLOW) {
            dim = p.level().dimension();
            double yaw = Math.toRadians(p.getYRot());
            double fx = -Math.sin(yaw), fz = Math.cos(yaw);   // 玩家面向
            double rx = -Math.cos(yaw), rz = -Math.sin(yaw);  // 玩家右側
            target = new Vec3(p.getX() + rx * 1.8 + fx * 1.0, p.getY() + 1.2, p.getZ() + rz * 1.8 + fz * 1.0);
        }
        if (!dim.equals(lastDim)) { pos = target; lastDim = dim; }

        ServerLevel lvl = server.getLevel(dim);
        if (lvl == null) return;

        // 平滑飛行
        Vec3 d = target.subtract(pos);
        double dist = d.length();
        if (dist > 48) pos = target;
        else if (dist > 0.01) {
            double step = Math.min(0.8, Math.min(dist, Math.max(0.05, dist * 0.12)));
            pos = pos.add(d.scale(step / dist));
        }

        // 螢幕朝向玩家（水平）
        double tx = p.getX() - pos.x, tz = p.getZ() - pos.z;
        double len = Math.hypot(tx, tz);
        if (len < 0.01) { tx = 0; tz = 1; } else { tx /= len; tz /= len; }

        if (age % 2 == 0) drawBody(lvl, tx, tz);
        if (screen != null && age % SCREEN_REFRESH == 0) drawScreen(lvl, tx, tz);
    }

    private void drawBody(ServerLevel lvl, double tx, double tz) {
        double cx = pos.x, cy = pos.y + Math.sin(age * 0.15) * 0.08, cz = pos.z;
        for (int dx = -1; dx <= 1; dx++)
            for (int dz = -1; dz <= 1; dz++)
                dust(lvl, cx + dx * 0.07, cy, cz + dz * 0.07, 0x2B2B2B, 0.6f);

        rotor += 1.3;
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 4 + i * Math.PI / 2;
            double ax = Math.cos(a), az = Math.sin(a);
            for (int k = 1; k <= 4; k++)
                dust(lvl, cx + ax * 0.12 * k, cy, cz + az * 0.12 * k, 0x555555, 0.5f);
            double hx = cx + ax * 0.5, hz = cz + az * 0.5;
            for (int j = 0; j < 3; j++) {
                double r = rotor + j * (2 * Math.PI / 3);
                dust(lvl, hx + Math.cos(r) * 0.22, cy + 0.06, hz + Math.sin(r) * 0.22, 0xDDDDDD, 0.5f);
                dust(lvl, hx - Math.cos(r) * 0.22, cy + 0.06, hz - Math.sin(r) * 0.22, 0xDDDDDD, 0.5f);
            }
        }
        dust(lvl, cx + tx * 0.15, cy + 0.05, cz + tz * 0.15, 0x00FF55, 0.7f); // 前：綠燈
        dust(lvl, cx - tx * 0.15, cy + 0.05, cz - tz * 0.15, 0xFF2222, 0.7f); // 後：紅燈
    }

    private void drawScreen(ServerLevel lvl, double tx, double tz) {
        double rx = tz, rz = -tx;          // 從玩家看過去的「右邊」
        double baseY = pos.y + 0.7;
        float size = Math.min(4f, Math.max(0.3f, pixel * 7f));
        for (Bitmaps.Px p : screen.px()) {
            double u = (p.x() - screen.w() / 2.0) * pixel;
            double v = (screen.h() - p.y()) * pixel;
            dust(lvl, pos.x + rx * u, baseY + v, pos.z + rz * u, p.rgb(), size);
        }
    }

    private static void dust(ServerLevel lvl, double x, double y, double z, int rgb, float size) {
        lvl.sendParticles(new DustParticleOptions(rgb, size), x, y, z, 1, 0, 0, 0, 0);
    }
}
