package tw.particledrone;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** /drone show ... */
public final class ShowCommands {
    private ShowCommands() {}

    private static Show show(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        Show s = Show.lookup(c.getSource());
        if (s == null)
            throw new SimpleCommandExceptionType(Component.literal("還沒有表演，先用 /drone show start <數量>")).create();
        return s;
    }

    private static int ok(CommandContext<CommandSourceStack> c, String msg) {
        c.getSource().sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }

    private static int start(CommandContext<CommandSourceStack> c, int count, Vec3 pos) {
        CommandSourceStack src = c.getSource();
        ServerPlayer pl = src.getPlayer();
        java.util.UUID key = Show.keyFor(src);
        Show old = Show.SHOWS.remove(key);
        if (old != null) old.clearLights(src.getServer());
        Vec3 origin = pl != null ? pl.position() : src.getPosition();
        double yaw = pl != null ? pl.getYRot() : src.getRotation().y;
        Show.SHOWS.put(key, new Show(key, src.getLevel(), origin, yaw, count, pos));
        return ok(c, "表演準備：" + count + " 台無人機（請在平地）。再用 shape / text / image / demo 設定圖案");
    }

    /** 一個指令搞定：排隊 + 自動表演。適合單一指令方塊。 */
    private static int go(CommandContext<CommandSourceStack> c, int count, String text) throws CommandSyntaxException {
        start(c, count, null);
        show(c).startDemo(text);
        return ok(c, "開秀！" + count + " 台，自動表演中");
    }

    /** 直接指定座標與朝向開秀，不需要玩家；全域一場（用 CMD_KEY）。 */
    private static int at(CommandContext<CommandSourceStack> c, boolean demo, String text) throws CommandSyntaxException {
        CommandSourceStack src = c.getSource();
        Vec3 pad = Vec3Argument.getVec3(c, "pad");
        Vec3 center = Vec3Argument.getVec3(c, "center");
        double yaw = FloatArgumentType.getFloat(c, "yaw");
        int count = IntegerArgumentType.getInteger(c, "count");
        Show old = Show.SHOWS.remove(Show.CMD_KEY);
        if (old != null) old.clearLights(src.getServer());
        Show s = new Show(Show.CMD_KEY, src.getLevel(), pad, 0, count, center, pad, yaw);
        Show.SHOWS.put(Show.CMD_KEY, s);
        if (demo) s.startDemo(text);
        return ok(c, String.format("座標表演：%d 台，起飛點 (%.0f, %.0f, %.0f) → 中心 (%.0f, %.0f, %.0f)，正面朝向 yaw %.0f",
                count, pad.x, pad.y, pad.z, center.x, center.y, center.z, yaw));
    }

    private static int playAnim(CommandContext<CommandSourceStack> c, Show s, String src) {
        MinecraftServer server = c.getSource().getServer();
        CommandSourceStack source = c.getSource();
        ok(c, "載入動畫中…（影片需要 ffmpeg，可能要幾秒）");
        Anim.load(src, 400, s.count()).whenComplete((a, err) -> server.execute(() -> {
            if (err != null) {
                Throwable t = err.getCause() != null ? err.getCause() : err;
                source.sendFailure(Component.literal("動畫載入失敗：" + t.getMessage()));
            } else {
                s.cmdAnim(a);
                source.sendSuccess(() -> Component.literal(String.format(
                        "動畫隊形：%d×%d（%d 台），%d 格，約 %.1f fps（循環）", a.w, a.h, a.w * a.h, a.frames(), 20.0 / a.step)), false);
                if (a.litPercent() < 8)
                    source.sendSuccess(() -> Component.literal("提醒：畫面太暗，只有約 " + Math.round(a.litPercent()) + "% 的點會亮，請換亮一點、對比強的片段"), false);
            }
        }));
        return 1;
    }

    private static int demo(CommandContext<CommandSourceStack> c, String text) throws CommandSyntaxException {
        show(c).startDemo(text);
        return ok(c, "自動表演開始（每個隊形約 12 秒，循環播放）");
    }

    public static LiteralArgumentBuilder<CommandSourceStack> node() {
        LiteralArgumentBuilder<CommandSourceStack> shape = Commands.literal("shape");
        for (String name : Shapes.NAMES)
            shape.then(Commands.literal(name).executes(c -> {
                show(c).cmdShape(name);
                return ok(c, "隊形：" + name);
            }));

        var demoNode = Commands.literal("demo")
            .executes(c -> at(c, true, null))
            .then(Commands.argument("text", StringArgumentType.greedyString())
                .executes(c -> at(c, true, StringArgumentType.getString(c, "text"))));
        var countNode = Commands.argument("count", IntegerArgumentType.integer(4, 10000))
            .executes(c -> at(c, false, null))
            .then(demoNode);
        var atNode = Commands.literal("at")
            .then(Commands.argument("pad", Vec3Argument.vec3())
                .then(Commands.argument("center", Vec3Argument.vec3())
                    .then(Commands.argument("yaw", FloatArgumentType.floatArg(-360f, 360f))
                        .then(countNode))));
        var facingNode = Commands.literal("facing")
            .then(Commands.literal("auto").executes(c -> {
                show(c).setFacing(null);
                return ok(c, "隊形自動面向起點");
            }))
            .then(Commands.argument("yaw", FloatArgumentType.floatArg(-360f, 360f)).executes(c -> {
                show(c).setFacing((double) FloatArgumentType.getFloat(c, "yaw"));
                return ok(c, "隊形正面朝向已固定");
            }));

        return Commands.literal("show")
            .then(Commands.literal("start")
                .then(Commands.argument("count", IntegerArgumentType.integer(4, 10000))
                    .executes(c -> start(c, IntegerArgumentType.getInteger(c, "count"), null))
                    .then(Commands.argument("pos", Vec3Argument.vec3())
                        .executes(c -> start(c, IntegerArgumentType.getInteger(c, "count"), Vec3Argument.getVec3(c, "pos"))))))
            .then(Commands.literal("go")
                .then(Commands.argument("count", IntegerArgumentType.integer(4, 10000))
                    .executes(c -> go(c, IntegerArgumentType.getInteger(c, "count"), null))
                    .then(Commands.argument("text", StringArgumentType.greedyString())
                        .executes(c -> go(c, IntegerArgumentType.getInteger(c, "count"), StringArgumentType.getString(c, "text"))))))
            .then(atNode)
            .then(facingNode)
            .then(shape)
            .then(Commands.literal("text").then(Commands.argument("text", StringArgumentType.greedyString())
                .executes(c -> {
                    show(c).cmdText(StringArgumentType.getString(c, "text"));
                    return ok(c, "文字隊形（建議 150 台以上、文字 4 字以內）");
                })))
            .then(Commands.literal("image").then(Commands.argument("source", StringArgumentType.greedyString())
                .executes(c -> {
                    Show s = show(c);
                    String src = StringArgumentType.getString(c, "source").trim();
                    if (Anim.isAnimSource(src)) return playAnim(c, s, src);
                    MinecraftServer server = c.getSource().getServer();
                    CommandSourceStack source = c.getSource();
                    ok(c, "載入圖片中…");
                    Bitmaps.loadImageFit(src, s.count()).whenComplete((bmp, err) -> server.execute(() -> {
                        if (err != null) {
                            Throwable t = err.getCause() != null ? err.getCause() : err;
                            source.sendFailure(Component.literal("圖片載入失敗：" + t.getMessage()));
                        } else {
                            s.cmdBitmap(bmp);
                            source.sendSuccess(() -> Component.literal("圖片隊形"), false);
                        }
                    }));
                    return 1;
                })))
            .then(Commands.literal("demo")
                .executes(c -> demo(c, null))
                .then(Commands.argument("text", StringArgumentType.greedyString())
                    .executes(c -> demo(c, StringArgumentType.getString(c, "text")))))
            .then(Commands.literal("size").then(Commands.argument("radius", FloatArgumentType.floatArg(3f, 60f))
                .executes(c -> {
                    show(c).resize(FloatArgumentType.getFloat(c, "radius"));
                    return ok(c, "隊形大小已設定");
                })))
            .then(Commands.literal("color").then(Commands.argument("hex", StringArgumentType.word())
                .executes(c -> {
                    try {
                        show(c).textColor = Integer.parseInt(StringArgumentType.getString(c, "hex").replace("#", ""), 16) & 0xFFFFFF;
                    } catch (NumberFormatException e) {
                        c.getSource().sendFailure(Component.literal("請輸入 6 位 16 進位色碼，例如 FF8800"));
                        return 0;
                    }
                    return ok(c, "文字顏色已設定（下次 text 生效）");
                })))
            .then(Commands.literal("gap").then(Commands.argument("blocks", FloatArgumentType.floatArg(0.4f, 6f))
                .executes(c -> {
                    show(c).imageGap = FloatArgumentType.getFloat(c, "blocks");
                    return ok(c, "圖片模式的無人機間距已設定（下次 image 生效）");
                })))
            .then(Commands.literal("led").then(Commands.argument("size", FloatArgumentType.floatArg(0.5f, 4f))
                .executes(c -> {
                    show(c).ledOverride = FloatArgumentType.getFloat(c, "size");
                    return ok(c, "光點大小已設定");
                })))
            .then(Commands.literal("video").then(Commands.argument("source", StringArgumentType.greedyString())
                .executes(c -> playAnim(c, show(c), StringArgumentType.getString(c, "source").trim()))))
            .then(Commands.literal("particle")
                .then(Commands.literal("dust").executes(c -> {
                    show(c).trail = false;
                    return ok(c, "光點：dust（大小可調，壽命隨機，會有殘影）");
                }))
                .then(Commands.literal("trail").executes(c -> {
                    show(c).trail = true;
                    return ok(c, "光點：trail（固定壽命、較大、無殘影；動畫自動使用）");
                })))
            .then(Commands.literal("stop").executes(c -> {
                show(c).stop();
                return ok(c, "表演結束，無人機降落");
            }));
    }
}
