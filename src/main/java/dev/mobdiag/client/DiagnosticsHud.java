package dev.mobdiag.client;

import dev.mobdiag.config.ModConfig;
import dev.mobdiag.core.MobCategory;
import dev.mobdiag.core.aggregate.Aggregator;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The live overlay. Registered as a HUD element (1.21.6+ {@code HudElementRegistry}
 * API) drawn just before the chat layer. Intentionally compact: quick at-a-glance
 * numbers, with the deep analysis living in the report and the offline analyzer.
 */
public final class DiagnosticsHud {

    private static final Identifier ID = Identifier.of("mobdiag", "diagnostics_hud");

    private static final int COL_HEADER_REC = 0xFF55FF55;
    private static final int COL_HEADER_IDLE = 0xFFAAAAAA;
    private static final int COL_TEXT = 0xFFE0E0E0;
    private static final int COL_HOSTILE = 0xFFFF8080;
    private static final int COL_WARN = 0xFFFFD050;
    private static final int BG = 0x90000000;

    private final DiagnosticsService service;
    private final ModConfig config;

    private DiagnosticsHud(DiagnosticsService service, ModConfig config) {
        this.service = service;
        this.config = config;
    }

    public static void register(DiagnosticsService service, ModConfig config) {
        DiagnosticsHud hud = new DiagnosticsHud(service, config);
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT, ID,
                (context, tickCounter) -> hud.render(context));
    }

    private record Line(String text, int color) {
    }

    private void render(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!config.hudEnabled || client.player == null || client.options.hudHidden) {
            return;
        }

        List<Line> lines = new ArrayList<>();
        if (!service.isRunning()) {
            lines.add(new Line("Mob Diagnostics  ○ idle", COL_HEADER_IDLE));
            lines.add(new Line("/mobdiag start  to record", COL_TEXT));
        } else {
            buildRunningLines(lines);
        }

        TextRenderer tr = client.textRenderer;
        int x = config.hudX;
        int y = config.hudY;
        int maxW = 0;
        for (Line l : lines) {
            maxW = Math.max(maxW, tr.getWidth(l.text));
        }
        int pad = 3;
        int lineH = tr.fontHeight + 2;
        context.fill(x - pad, y - pad, x + maxW + pad, y + lines.size() * lineH + pad - 2, BG);
        int cy = y;
        for (Line l : lines) {
            context.drawTextWithShadow(tr, Text.literal(l.text), x, cy, l.color);
            cy += lineH;
        }
    }

    private void buildRunningLines(List<Line> lines) {
        Aggregator agg = service.aggregator();
        long now = System.currentTimeMillis();
        double secs = agg.observedSeconds();

        lines.add(new Line(String.format(Locale.ROOT, "Mob Diagnostics  ● REC  %s", fmtDuration(secs)), COL_HEADER_REC));

        int hostile = agg.liveHostile();
        lines.add(new Line(String.format(Locale.ROOT, "Visible %d   Hostile %d", agg.liveTotal(), hostile), COL_HOSTILE));

        Map<MobCategory, Integer> byCat = agg.liveByCategory();
        lines.add(new Line(String.format(Locale.ROOT, "P %d  W %d  A %d  M %d",
                byCat.getOrDefault(MobCategory.PASSIVE, 0),
                byCat.getOrDefault(MobCategory.WATER, 0),
                byCat.getOrDefault(MobCategory.AMBIENT, 0),
                byCat.getOrDefault(MobCategory.MISC, 0) + byCat.getOrDefault(MobCategory.OTHER, 0)), COL_TEXT));

        lines.add(new Line(String.format(Locale.ROOT, "Arr %.1f/m  Rem %.1f/m",
                agg.arrivalsPerMinuteLive(now), agg.removalsPerMinuteLive(now)), COL_TEXT));

        lines.add(new Line(String.format(Locale.ROOT, "Peak hostile %d   max/chunk %d",
                agg.sessionPeakHostile(), agg.liveMaxChunk()), COL_TEXT));

        // Simple live plateau hint: sitting at the session peak.
        if (agg.sessionPeakHostile() > 0 && hostile >= agg.sessionPeakHostile()) {
            lines.add(new Line("⚠ at session peak (possible ceiling)", COL_WARN));
        }

        if (config.hudShowTypes && config.hudMaxTypeRows > 0) {
            agg.liveByType().entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                    .limit(config.hudMaxTypeRows)
                    .forEach(e -> lines.add(new Line("  " + shortType(e.getKey()) + " " + e.getValue(), COL_TEXT)));
        }

        if (config.hudShowRegions && !agg.liveByRegion().isEmpty()) {
            agg.liveByRegion().entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                    .limit(6)
                    .forEach(e -> lines.add(new Line("  [" + e.getKey() + "] " + e.getValue(), COL_TEXT)));
        }
    }

    private static String shortType(String typeId) {
        int i = typeId.indexOf(':');
        return i >= 0 ? typeId.substring(i + 1) : typeId;
    }

    private static String fmtDuration(double seconds) {
        long s = (long) seconds;
        long m = s / 60;
        long sec = s % 60;
        return String.format(Locale.ROOT, "%d:%02d", m, sec);
    }
}
