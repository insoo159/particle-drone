package tw.particledrone;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class ParticleDroneMod implements ModInitializer {
    public static final Map<UUID, Drone> DRONES = new HashMap<>();
    public static Path IMAGE_DIR;

    static { System.setProperty("java.awt.headless", "true"); }

    @Override
    public void onInitialize() {
        IMAGE_DIR = FabricLoader.getInstance().getConfigDir().resolve("particledrone/images");
        try { Files.createDirectories(IMAGE_DIR); } catch (Exception ignored) {}

        ServerTickEvents.END_SERVER_TICK.register(server -> DRONES.values().forEach(d -> d.tick(server)));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> DRONES.remove(handler.getPlayer().getUUID()));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
            dispatcher.register(Commands.literal("drone")
                .then(Commands.literal("spawn").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    DRONES.put(p.getUUID(), new Drone(p));
                    return ok(c, "無人機起飛！");
                }))
                .then(Commands.literal("remove").executes(c -> {
                    DRONES.remove(c.getSource().getPlayerOrException().getUUID());
                    return ok(c, "無人機已收回");
                }))
                .then(Commands.literal("follow").executes(c -> {
                    drone(c).mode = Drone.Mode.FOLLOW;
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
                        d.goTo(c.getSource().getPlayerOrException(), Vec3Argument.getVec3(c, "pos"));
                        return ok(c, "出發！");
                    })))
                .then(Commands.literal("write").then(Commands.argument("text", StringArgumentType.greedyString())
                    .executes(c -> {
                        Drone d = drone(c);
                        d.screen = Bitmaps.fromText(StringArgumentType.getString(c, "text"), d.textColor);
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
                        MinecraftServer server = c.getSource().getServer();
                        CommandSourceStack source = c.getSource();
                        ok(c, "載入圖片中…");
                        Bitmaps.loadImage(src).whenComplete((bmp, err) -> server.execute(() -> {
                            if (err != null) {
                                Throwable t = err.getCause() != null ? err.getCause() : err;
                                source.sendFailure(Component.literal("圖片載入失敗：" + t.getMessage()));
                            } else {
                                d.screen = bmp;
                                source.sendSuccess(() -> Component.literal("顯示圖片（" + bmp.px().size() + " 顆粒子）"), false);
                            }
                        }));
                        return 1;
                    })))
                .then(Commands.literal("scale").then(Commands.argument("size", FloatArgumentType.floatArg(0.02f, 0.3f))
                    .executes(c -> {
                        drone(c).pixel = FloatArgumentType.getFloat(c, "size");
                        return ok(c, "像素間距已設定");
                    })))
                .then(Commands.literal("clear").executes(c -> {
                    drone(c).screen = null;
                    return ok(c, "螢幕已清除");
                }))
            ));
    }

    private static Drone drone(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Drone d = DRONES.get(p.getUUID());
        if (d == null) throw new SimpleCommandExceptionType(Component.literal("你還沒有無人機，先用 /drone spawn")).create();
        return d;
    }

    private static int ok(CommandContext<CommandSourceStack> c, String msg) {
        c.getSource().sendSuccess(() -> Component.literal(msg), false);
        return 1;
    }
}
