package tw.particledrone;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class ParticleDroneMod implements ModInitializer {
    public static final Map<UUID, Drone> DRONES = new HashMap<>();
    public static Path IMAGE_DIR;
    public static Path VIDEO_DIR;

    static { System.setProperty("java.awt.headless", "true"); }

    @Override
    public void onInitialize() {
        IMAGE_DIR = FabricLoader.getInstance().getConfigDir().resolve("particledrone/images");
        VIDEO_DIR = IMAGE_DIR.getParent().resolve("videos");
        try { Files.createDirectories(IMAGE_DIR); Files.createDirectories(VIDEO_DIR); } catch (Exception ignored) {}

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            DRONES.values().forEach(d -> d.tick(server));
            Iterator<Show> it = Show.SHOWS.values().iterator();
            while (it.hasNext()) if (!it.next().tick(server)) it.remove();
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            Drone d = DRONES.remove(handler.getPlayer().getUUID());
            if (d != null) d.clearLights(server);
            Show sh = Show.SHOWS.remove(handler.getPlayer().getUUID());
            if (sh != null) sh.clearLights(server);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            DRONES.values().forEach(d -> d.clearLights(server));
            DRONES.clear();
            Show.SHOWS.values().forEach(sh -> sh.clearLights(server));
            Show.SHOWS.clear();
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            dispatcher.register(Commands.literal("drone")
                .then(ShowCommands.node())
                .then(atNode())
                .then(Commands.literal("launch")
                    .executes(c -> {
                        ServerPlayer p = requirePlayer(c);
                        double yaw = Math.toRadians(p.getYRot());
                        return launch(c, new Vec3(p.getX() - Math.sin(yaw) * 30, p.getY() + 45, p.getZ() + Math.cos(yaw) * 30));
                    })
                    .then(Commands.argument("pos", Vec3Argument.vec3())
                        .executes(c -> launch(c, Vec3Argument.getVec3(c, "pos")))))
                .then(Commands.literal("light").then(Commands.argument("on", BoolArgumentType.bool())
                    .executes(c -> {
                        Drone d = drone(c);
                        d.useLight = BoolArgumentType.getBool(c, "on");
                        if (!d.useLight) d.clearLights(c.getSource().getServer());
                        return ok(c, d.useLight ? "夜間補光：開" : "夜間補光：關");
                    })))
                .then(Commands.literal("strobe").then(Commands.argument("on", BoolArgumentType.bool())
                    .executes(c -> {
                        Drone d = drone(c);
                        d.strobe = BoolArgumentType.getBool(c, "on");
                        return ok(c, d.strobe ? "閃光燈：開（每 10~20 秒雙閃）" : "閃光燈：關");
                    })))
                .then(Commands.literal("yaw")
                    .then(Commands.literal("auto").executes(c -> {
                        drone(c).fixedYaw = null;
                        return ok(c, "螢幕自動面向你");
                    }))
                    .then(Commands.argument("deg", FloatArgumentType.floatArg(-360f, 360f)).executes(c -> {
                        drone(c).fixedYaw = (double) FloatArgumentType.getFloat(c, "deg");
                        return ok(c, "螢幕朝向已固定（0=南 90=西 180=北 -90=東）");
                    })))
                .then(Commands.literal("spawn").executes(c -> {
                    ServerPlayer p = requirePlayer(c);
                    DRONES.put(p.getUUID(), new Drone(p));
                    return ok(c, "無人機起飛！");
                }))
                .then(Commands.literal("remove").executes(c -> {
                    ServerPlayer pl = c.getSource().getPlayer();
                    Drone old = pl != null ? DRONES.remove(pl.getUUID()) : null;
                    if (old == null) old = DRONES.remove(Show.CMD_KEY);   // 沒有自己的 → 收回全域無人機
                    if (old != null) old.clearLights(c.getSource().getServer());
                    return ok(c, "無人機已收回");
                }))
                .then(Commands.literal("follow").executes(c -> {
                    Drone d = drone(c);
                    if (d.owner.equals(Show.CMD_KEY))
                        throw new SimpleCommandExceptionType(Component.literal("座標無人機沒有主人，不能跟隨。請用 goto <x y z> 或 stay")).create();
                    d.mode = Drone.Mode.FOLLOW;
                    return ok(c, "跟隨模式");
                }))
                .then(Commands.literal("stay").executes(c -> {
                    Drone d = drone(c);
                    d.mode = Drone.Mode.STAY;
                    d.target = d.pos;
                    return ok(c, "原地懸停");
                }))
                .then(Commands.literal("goto").then(Commands.argument("pos", Vec3Argument.vec3())
                    .executes(c -> {
                        Drone d = drone(c);
                        d.goTo(c.getSource().getLevel(), Vec3Argument.getVec3(c, "pos"));
                        return ok(c, "出發！");
                    })))
                .then(Commands.literal("write").then(Commands.argument("text", StringArgumentType.greedyString())
                    .executes(c -> {
                        Drone d = drone(c);
                        d.anim = null;
                        d.screen = Bitmaps.fromText(StringArgumentType.getString(c, "text"), d.textColor, Math.max(12, Math.min(40, d.resolution / 4)));
                        return ok(c, "已寫字（" + d.screen.px().size() + " 顆粒子）。用 | 可換行");
                    })))
                .then(Commands.literal("color").then(Commands.argument("hex", StringArgumentType.word())
                    .executes(c -> {
                        Drone d = drone(c);
                        try {
                            d.textColor = Integer.parseInt(StringArgumentType.getString(c, "hex").replace("#", ""), 16) & 0xFFFFFF;
                        } catch (NumberFormatException e) {
                            c.getSource().sendFailure(Component.literal("請輸入 6 位 16 進位色碼，例如 FF8800"));
                            return 0;
                        }
                        return ok(c, "文字顏色已設定（下次 write 生效）");
                    })))
                .then(Commands.literal("image").then(Commands.argument("source", StringArgumentType.greedyString())
                    .executes(c -> {
                        Drone d = drone(c);
                        String src = StringArgumentType.getString(c, "source").trim();
                        if (Anim.isAnimSource(src)) return playAnim(c, d, src);
                        MinecraftServer server = c.getSource().getServer();
                        CommandSourceStack source = c.getSource();
                        ok(c, "載入圖片中…");
                        Bitmaps.loadImage(src, d.resolution).whenComplete((bmp, err) -> server.execute(() -> {
                            if (err != null) {
                                Throwable t = err.getCause() != null ? err.getCause() : err;
                                source.sendFailure(Component.literal("圖片載入失敗：" + t.getMessage()));
                            } else {
                                d.anim = null;
                                d.screen = bmp;
                                source.sendSuccess(() -> Component.literal("顯示圖片（" + bmp.px().size() + " 顆粒子）"), false);
                            }
                        }));
                        return 1;
                    })))
                .then(Commands.literal("video").then(Commands.argument("source", StringArgumentType.greedyString())
                    .executes(c -> playAnim(c, drone(c), StringArgumentType.getString(c, "source").trim()))))
                .then(Commands.literal("resolution").then(Commands.argument("px", IntegerArgumentType.integer(24, 128))
                    .executes(c -> {
                        drone(c).resolution = IntegerArgumentType.getInteger(c, "px");
                        return ok(c, "解析度已設定，重新執行 write / image 後生效（畫面會變大，可用 scale 調小間距）");
                    })))
                .then(Commands.literal("animsize").then(Commands.argument("px", IntegerArgumentType.integer(16, 300))
                    .executes(c -> {
                        Drone d = drone(c);
                        d.animDim = IntegerArgumentType.getInteger(c, "px");
                        d.animPixels = 0;
                        if (d.animSrc != null) return playAnim(c, d, d.animSrc);
                        return ok(c, "動畫粒子數已設定（最長邊 " + d.animDim + " 顆），下次載入 GIF / 影片時生效");
                    })))
                .then(Commands.literal("animpixels").then(Commands.argument("n", IntegerArgumentType.integer(100, 40000))
                    .executes(c -> {
                        Drone d = drone(c);
                        d.animPixels = IntegerArgumentType.getInteger(c, "n");
                        if (d.animSrc != null) return playAnim(c, d, d.animSrc);
                        return ok(c, "動畫總像素數已設定為 " + d.animPixels + "，下次載入 GIF / 影片時生效");
                    })))
                .then(Commands.literal("density").then(Commands.argument("n", IntegerArgumentType.integer(1, 8))
                    .executes(c -> {
                        drone(c).animDensity = IntegerArgumentType.getInteger(c, "n");
                        return ok(c, "動畫粒子密度：每個像素 " + drone(c).animDensity + " 顆（立刻生效；越大越吃效能）");
                    })))
                .then(Commands.literal("ffmpeg").executes(c -> ok(c, "ffmpeg：" + Anim.ffmpegInfo())))
                .then(Commands.literal("scale").then(Commands.argument("size", FloatArgumentType.floatArg(0.02f, 1.0f))
                    .executes(c -> {
                        drone(c).pixel = FloatArgumentType.getFloat(c, "size");
                        return ok(c, "像素間距已設定");
                    })))
                .then(Commands.literal("clear").executes(c -> {
                    Drone d = drone(c);
                    d.screen = null;
                    d.anim = null;
                    return ok(c, "螢幕已清除");
                }))
            ));
    }


    /** GIF / 影片（mp4 等需要 ffmpeg）→ 單台無人機螢幕上循環播放。 */
    private static int playAnim(CommandContext<CommandSourceStack> c, Drone d, String src) {
        MinecraftServer server = c.getSource().getServer();
        CommandSourceStack source = c.getSource();
        ok(c, "載入動畫中…（影片需要 ffmpeg，可能要幾秒）");
        d.animSrc = src;
        (d.animPixels > 0 ? Anim.load(src, 320, d.animPixels) : Anim.load(src, d.animDim, 0)).whenComplete((a, err) -> server.execute(() -> {
            if (err != null) {
                Throwable t = err.getCause() != null ? err.getCause() : err;
                source.sendFailure(Component.literal("動畫載入失敗：" + t.getMessage()));
            } else {
                d.anim = a;
                d.animIdx = 0;
                d.screen = null;
                source.sendSuccess(() -> Component.literal(String.format(
                        "播放動畫：%d×%d，%d 格，約 %.1f fps（循環）", a.w, a.h, a.frames(), 20.0 / a.step)), false);
                long total = (long) a.w * a.h * d.animDensity;
                if (total > 12000)
                    source.sendSuccess(() -> Component.literal("提醒：同時約 " + total + " 顆粒子，超過遊戲用戶端能同時顯示的上限（約 1.6 萬），畫面可能缺點或閃爍"), false);
                if (a.litPercent() < 8)
                    source.sendSuccess(() -> Component.literal("提醒：畫面太暗，只有約 " + Math.round(a.litPercent()) + "% 的點會亮，請換亮一點、對比強的片段"), false);
            }
        }));
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> atNode() {
        return Commands.literal("at")
            .then(Commands.argument("pad", Vec3Argument.vec3())
                .then(Commands.argument("target", Vec3Argument.vec3())
                    .then(Commands.argument("yaw", FloatArgumentType.floatArg(-360f, 360f))
                        .executes(c -> launchAt(c)))));
    }

    /** 直接用座標起飛，不需要玩家；全域一台。螢幕正面朝向 yaw（0=南 90=西 180=北 -90=東）。 */
    private static int launchAt(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        Vec3 pad = Vec3Argument.getVec3(c, "pad");
        Vec3 target = Vec3Argument.getVec3(c, "target");
        double yaw = FloatArgumentType.getFloat(c, "yaw");
        Drone old = DRONES.remove(Show.CMD_KEY);
        Drone d = Drone.launchAt(Show.CMD_KEY, src.getLevel(), pad, target, yaw);
        if (old != null) { old.clearLights(src.getServer()); d.copySettingsFrom(old); d.fixedYaw = yaw; }
        DRONES.put(Show.CMD_KEY, d);
        return ok(c, String.format("座標無人機：(%.0f, %.0f, %.0f) 起飛 → (%.0f, %.0f, %.0f)，螢幕朝向 yaw %.0f",
                pad.x, pad.y, pad.z, target.x, target.y, target.z, yaw));
    }

    private static ServerPlayer requirePlayer(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayer();
        if (p == null)
            throw new SimpleCommandExceptionType(Component.literal("這個指令需要玩家。指令方塊 / 主控台請用 /drone at <起飛點> <目標點> <yaw>")).create();
        return p;
    }

    private static int launch(CommandContext<CommandSourceStack> c, Vec3 target) throws CommandSyntaxException {
        ServerPlayer p = requirePlayer(c);
        Drone old = DRONES.remove(p.getUUID());
        Drone d = Drone.launch(p, target);
        if (old != null) { old.clearLights(c.getSource().getServer()); d.copySettingsFrom(old); }
        DRONES.put(p.getUUID(), d);
        return ok(c, String.format("準備起飛 → (%.0f, %.0f, %.0f)", target.x, target.y, target.z));
    }

    private static Drone drone(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayer();
        Drone d = p != null ? DRONES.get(p.getUUID()) : null;
        if (d == null) d = DRONES.get(Show.CMD_KEY);      // 沒有自己的就控制「座標無人機」
        if (d == null) throw new SimpleCommandExceptionType(Component.literal("還沒有無人機，先用 /drone spawn 或 /drone at <起飛點> <目標點> <yaw>")).create();
        return d;
    }

    private static int ok(CommandContext<CommandSourceStack> c, String msg) {
        c.getSource().sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }
}
