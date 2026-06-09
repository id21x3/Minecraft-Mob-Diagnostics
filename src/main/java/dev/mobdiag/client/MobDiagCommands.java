package dev.mobdiag.client;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import dev.mobdiag.config.ModConfig;
import dev.mobdiag.core.geo.Aabb;
import dev.mobdiag.core.region.Region;
import dev.mobdiag.core.region.RegionCategory;
import dev.mobdiag.region.RegionManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/**
 * The {@code /mobdiag} client command tree: start/stop/status, notes, AFK reset,
 * HUD toggle, the config screen, and the full region editor (two-corner
 * selection or explicit coordinates).
 */
public final class MobDiagCommands {

    private final DiagnosticsService service;
    private final RegionManager regions;
    private final ModConfig config;
    private final Path configFile;

    private MobDiagCommands(DiagnosticsService service, RegionManager regions, ModConfig config, Path configFile) {
        this.service = service;
        this.regions = regions;
        this.config = config;
        this.configFile = configFile;
    }

    public static void register(DiagnosticsService service, RegionManager regions, ModConfig config, Path configFile) {
        MobDiagCommands cmd = new MobDiagCommands(service, regions, config, configFile);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> cmd.build(dispatcher));
    }

    private void build(CommandDispatcher<FabricClientCommandSource> d) {
        d.register(ClientCommandManager.literal("mobdiag")
                .executes(this::status)
                .then(ClientCommandManager.literal("start")
                        .executes(ctx -> start(ctx, "session"))
                        .then(ClientCommandManager.argument("name", StringArgumentType.greedyString())
                                .executes(ctx -> start(ctx, StringArgumentType.getString(ctx, "name")))))
                .then(ClientCommandManager.literal("stop").executes(this::stop))
                .then(ClientCommandManager.literal("status").executes(this::status))
                .then(ClientCommandManager.literal("afk").executes(this::afk))
                .then(ClientCommandManager.literal("hud").executes(this::toggleHud))
                .then(ClientCommandManager.literal("config").executes(this::openConfig))
                .then(ClientCommandManager.literal("note")
                        .then(ClientCommandManager.argument("text", StringArgumentType.greedyString())
                                .executes(ctx -> note(ctx, StringArgumentType.getString(ctx, "text")))))
                .then(ClientCommandManager.literal("region")
                        .then(ClientCommandManager.literal("pos1")
                                .executes(ctx -> pos(ctx, 1, null))
                                .then(coords(ctx -> pos(ctx, 1, readCoords(ctx)))))
                        .then(ClientCommandManager.literal("pos2")
                                .executes(ctx -> pos(ctx, 2, null))
                                .then(coords(ctx -> pos(ctx, 2, readCoords(ctx)))))
                        .then(ClientCommandManager.literal("add")
                                .then(ClientCommandManager.argument("category", StringArgumentType.word())
                                        .then(ClientCommandManager.argument("name", StringArgumentType.greedyString())
                                                .executes(this::regionAdd))))
                        .then(ClientCommandManager.literal("addbox")
                                .then(ClientCommandManager.argument("category", StringArgumentType.word())
                                        .then(ClientCommandManager.argument("name", StringArgumentType.word())
                                                .then(ClientCommandManager.argument("x1", IntegerArgumentType.integer())
                                                        .then(ClientCommandManager.argument("y1", IntegerArgumentType.integer())
                                                                .then(ClientCommandManager.argument("z1", IntegerArgumentType.integer())
                                                                        .then(ClientCommandManager.argument("x2", IntegerArgumentType.integer())
                                                                                .then(ClientCommandManager.argument("y2", IntegerArgumentType.integer())
                                                                                        .then(ClientCommandManager.argument("z2", IntegerArgumentType.integer())
                                                                                                .executes(this::regionAddBox))))))))))
                        .then(ClientCommandManager.literal("remove")
                                .then(ClientCommandManager.argument("name", StringArgumentType.greedyString())
                                        .executes(this::regionRemove)))
                        .then(ClientCommandManager.literal("list").executes(this::regionList))
                        .then(ClientCommandManager.literal("clear").executes(this::regionClear))));
    }

    // ---- session ------------------------------------------------------------

    private int start(CommandContext<FabricClientCommandSource> ctx, String name) {
        MinecraftClient client = ctx.getSource().getClient();
        boolean ok = service.start(client, name, config.defaultFarmMode);
        if (ok) {
            feedback(ctx, "Recording started: '" + name + "'. AFK at the farm; /mobdiag stop when done.");
        } else {
            error(ctx, service.isRunning() ? "A session is already running." : "Cannot start (not in a world?).");
        }
        return ok ? 1 : 0;
    }

    private int stop(CommandContext<FabricClientCommandSource> ctx) {
        if (!service.isRunning()) {
            error(ctx, "No session is running.");
            return 0;
        }
        DiagnosticsService.StopResult r = service.stop(ctx.getSource().getClient());
        if (r == null) {
            error(ctx, "Failed to stop the session.");
            return 0;
        }
        feedback(ctx, "Recording stopped.");
        for (String line : dev.mobdiag.report.ReportGenerator.chatSummary(r.meta(), r.summary(), r.diagnosis())) {
            feedback(ctx, "  " + line);
        }
        if (r.directory() != null) {
            feedback(ctx, "Report: " + r.directory().resolve("report.md"));
        }
        return 1;
    }

    private int status(CommandContext<FabricClientCommandSource> ctx) {
        if (!service.isRunning()) {
            feedback(ctx, "Mob Diagnostics: idle. Use /mobdiag start [name].");
            feedback(ctx, "Regions defined: " + regions.regions().size() + ", HUD: " + (config.hudEnabled ? "on" : "off"));
            return 1;
        }
        var agg = service.aggregator();
        long now = System.currentTimeMillis();
        feedback(ctx, String.format(Locale.ROOT, "Recording '%s' — %.0fs", service.meta().getName(), agg.observedSeconds()));
        feedback(ctx, String.format(Locale.ROOT, "Visible %d, hostile %d (peak %d), tracked %d",
                agg.liveTotal(), agg.liveHostile(), agg.sessionPeakHostile(), service.trackedCount()));
        feedback(ctx, String.format(Locale.ROOT, "Arrivals %.1f/min, removals %.1f/min",
                agg.arrivalsPerMinuteLive(now), agg.removalsPerMinuteLive(now)));
        return 1;
    }

    private int afk(CommandContext<FabricClientCommandSource> ctx) {
        if (!service.isRunning()) {
            error(ctx, "Start a session first.");
            return 0;
        }
        service.resetAfkPoint(ctx.getSource().getClient());
        feedback(ctx, "AFK point set to your current position.");
        return 1;
    }

    private int note(CommandContext<FabricClientCommandSource> ctx, String text) {
        if (!service.isRunning()) {
            error(ctx, "Start a session first.");
            return 0;
        }
        service.addNote(text);
        feedback(ctx, "Note added.");
        return 1;
    }

    private int toggleHud(CommandContext<FabricClientCommandSource> ctx) {
        config.hudEnabled = !config.hudEnabled;
        config.save(configFile);
        feedback(ctx, "HUD " + (config.hudEnabled ? "enabled." : "disabled."));
        return 1;
    }

    private int openConfig(CommandContext<FabricClientCommandSource> ctx) {
        MinecraftClient client = ctx.getSource().getClient();
        client.execute(() -> client.setScreen(new ConfigScreen(null, config, configFile, service, regions)));
        return 1;
    }

    // ---- regions ------------------------------------------------------------

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<FabricClientCommandSource, Integer> coords(
            com.mojang.brigadier.Command<FabricClientCommandSource> exec) {
        return ClientCommandManager.argument("x", IntegerArgumentType.integer())
                .then(ClientCommandManager.argument("y", IntegerArgumentType.integer())
                        .then(ClientCommandManager.argument("z", IntegerArgumentType.integer())
                                .executes(exec)));
    }

    private static int[] readCoords(CommandContext<FabricClientCommandSource> ctx) {
        return new int[]{
                IntegerArgumentType.getInteger(ctx, "x"),
                IntegerArgumentType.getInteger(ctx, "y"),
                IntegerArgumentType.getInteger(ctx, "z")};
    }

    private int pos(CommandContext<FabricClientCommandSource> ctx, int which, int[] explicit) {
        double x;
        double y;
        double z;
        if (explicit != null) {
            x = explicit[0];
            y = explicit[1];
            z = explicit[2];
        } else {
            BlockPos bp = lookedAtOrFeet(ctx.getSource());
            x = bp.getX();
            y = bp.getY();
            z = bp.getZ();
        }
        if (which == 1) {
            regions.setPos1(x, y, z);
        } else {
            regions.setPos2(x, y, z);
        }
        feedback(ctx, String.format(Locale.ROOT, "pos%d set to %.0f, %.0f, %.0f%s",
                which, x, y, z, regions.hasSelection() ? " (selection ready — /mobdiag region add <category> <name>)" : ""));
        return 1;
    }

    private int regionAdd(CommandContext<FabricClientCommandSource> ctx) {
        if (!regions.hasSelection()) {
            error(ctx, "Set both corners first: /mobdiag region pos1 and pos2.");
            return 0;
        }
        RegionCategory cat = RegionCategory.fromString(StringArgumentType.getString(ctx, "category"));
        String name = StringArgumentType.getString(ctx, "name").trim();
        Optional<Region> r = regions.addBoxFromSelection(name, cat);
        r.ifPresent(region -> feedback(ctx, "Added box to region '" + name + "' (" + cat.displayName() + "). Boxes: " + region.boxes().size()));
        return 1;
    }

    private int regionAddBox(CommandContext<FabricClientCommandSource> ctx) {
        RegionCategory cat = RegionCategory.fromString(StringArgumentType.getString(ctx, "category"));
        String name = StringArgumentType.getString(ctx, "name");
        Aabb box = Aabb.fromCorners(
                IntegerArgumentType.getInteger(ctx, "x1"), IntegerArgumentType.getInteger(ctx, "y1"), IntegerArgumentType.getInteger(ctx, "z1"),
                IntegerArgumentType.getInteger(ctx, "x2"), IntegerArgumentType.getInteger(ctx, "y2"), IntegerArgumentType.getInteger(ctx, "z2"));
        Region region = regions.addBox(name, cat, box);
        feedback(ctx, "Region '" + name + "' (" + cat.displayName() + ") now has " + region.boxes().size() + " box(es).");
        return 1;
    }

    private int regionRemove(CommandContext<FabricClientCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name").trim();
        feedback(ctx, regions.remove(name) ? "Removed region '" + name + "'." : "No region named '" + name + "'.");
        return 1;
    }

    private int regionList(CommandContext<FabricClientCommandSource> ctx) {
        if (regions.regions().isEmpty()) {
            feedback(ctx, "No regions defined. Categories: spawn_platform, pathing, chute, kill_chamber, storage, ignored, test.");
            return 1;
        }
        feedback(ctx, "Regions (" + regions.regions().size() + "):");
        for (Region r : regions.regions()) {
            feedback(ctx, String.format(Locale.ROOT, "  %s [%s] — %d box(es)", r.name(), r.category().displayName(), r.boxes().size()));
        }
        return 1;
    }

    private int regionClear(CommandContext<FabricClientCommandSource> ctx) {
        regions.clearAll();
        feedback(ctx, "All regions cleared.");
        return 1;
    }

    // ---- helpers ------------------------------------------------------------

    private static BlockPos lookedAtOrFeet(FabricClientCommandSource source) {
        MinecraftClient client = source.getClient();
        HitResult hit = client.crosshairTarget;
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            return bhr.getBlockPos();
        }
        var p = source.getPlayer();
        return BlockPos.ofFloored(p.getX(), p.getY(), p.getZ());
    }

    private void feedback(CommandContext<FabricClientCommandSource> ctx, String msg) {
        ctx.getSource().sendFeedback(Text.literal("[MobDiag] " + msg));
    }

    private void error(CommandContext<FabricClientCommandSource> ctx, String msg) {
        ctx.getSource().sendError(Text.literal("[MobDiag] " + msg));
    }
}
