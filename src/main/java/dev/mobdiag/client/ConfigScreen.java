package dev.mobdiag.client;

import dev.mobdiag.config.ModConfig;
import dev.mobdiag.core.region.Region;
import dev.mobdiag.region.RegionManager;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

import java.nio.file.Path;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * A compact options + control screen: start/stop recording, toggle the HUD and
 * what it shows, toggle what gets tracked/written, and review the regions you've
 * defined. Heavier region editing is done through {@code /mobdiag region}.
 */
public final class ConfigScreen extends Screen {

    private interface BoolSetter {
        void set(boolean value);
    }

    private final Screen parent;
    private final ModConfig config;
    private final Path configFile;
    private final DiagnosticsService service;
    private final RegionManager regions;

    private ButtonWidget recordButton;

    public ConfigScreen(Screen parent, ModConfig config, Path configFile, DiagnosticsService service, RegionManager regions) {
        super(Text.literal("Mob Diagnostics"));
        this.parent = parent;
        this.config = config;
        this.configFile = configFile;
        this.service = service;
        this.regions = regions;
    }

    @Override
    protected void init() {
        super.init();
        int left = this.width / 2 - 154;
        int right = this.width / 2 + 4;
        int w = 150;
        int h = 20;
        int y = 36;

        recordButton = ButtonWidget.builder(recordLabel(), b -> {
            MinecraftClient mc = MinecraftClient.getInstance();
            if (service.isRunning()) {
                service.stop(mc);
            } else {
                service.start(mc, "session", config.defaultFarmMode);
            }
            b.setMessage(recordLabel());
        }).dimensions(left, y, w, h).build();
        addDrawableChild(recordButton);

        addDrawableChild(ButtonWidget.builder(Text.literal("Reset AFK point"), b -> service.resetAfkPoint(MinecraftClient.getInstance()))
                .dimensions(right, y, w, h).build());
        y += 28;

        addToggle(left, y, w, h, "HUD", () -> config.hudEnabled, v -> config.hudEnabled = v);
        addToggle(right, y, w, h, "HUD: types", () -> config.hudShowTypes, v -> config.hudShowTypes = v);
        y += 24;
        addToggle(left, y, w, h, "HUD: regions", () -> config.hudShowRegions, v -> config.hudShowRegions = v);
        addToggle(right, y, w, h, "HUD: radius", () -> config.hudShowRadius, v -> config.hudShowRadius = v);
        y += 24;
        addToggle(left, y, w, h, "Track passive mobs", () -> config.includePassive, v -> config.includePassive = v);
        addToggle(right, y, w, h, "Track paths", () -> config.trackPaths, v -> config.trackPaths = v);
        y += 24;
        addToggle(left, y, w, h, "Write JSONL", () -> config.writeJsonl, v -> config.writeJsonl = v);
        addToggle(right, y, w, h, "Write CSV", () -> config.writeCsv, v -> config.writeCsv = v);
        y += 24;
        addToggle(left, y, w, h, "Write region events", () -> config.writeRegionEvents, v -> config.writeRegionEvents = v);
        addToggle(right, y, w, h, "Anonymize reports", () -> config.anonymizeReports, v -> config.anonymizeReports = v);
        y += 28;

        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), b -> close())
                .dimensions(this.width / 2 - 75, Math.min(y, this.height - 28), 150, h).build());
    }

    private void addToggle(int x, int y, int w, int h, String label, BooleanSupplier get, BoolSetter set) {
        ButtonWidget button = ButtonWidget.builder(toggleLabel(label, get.getAsBoolean()), b -> {
            boolean nv = !get.getAsBoolean();
            set.set(nv);
            b.setMessage(toggleLabel(label, nv));
        }).dimensions(x, y, w, h).build();
        addDrawableChild(button);
    }

    private static Text toggleLabel(String label, boolean on) {
        return Text.literal(label + ": " + (on ? "ON" : "OFF"));
    }

    private Text recordLabel() {
        return Text.literal(service.isRunning() ? "■ Stop recording" : "● Start recording");
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 14, 0xFFFFFFFF);

        // Live status / region summary at the bottom.
        int y = Math.min(this.height - 64, 220);
        String status;
        if (service.isRunning()) {
            var agg = service.aggregator();
            status = String.format(Locale.ROOT, "Recording '%s' — %.0fs · visible %d · hostile %d (peak %d)",
                    service.meta().getName(), agg.observedSeconds(), agg.liveTotal(), agg.liveHostile(), agg.sessionPeakHostile());
        } else {
            status = "Idle. Regions: " + regions.regions().size() + "  (edit with /mobdiag region)";
        }
        context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(status), this.width / 2, y, 0xFFB0B0B0);

        if (!regions.regions().isEmpty()) {
            StringBuilder sb = new StringBuilder("Regions: ");
            int n = 0;
            for (Region r : regions.regions()) {
                if (n++ > 0) sb.append(", ");
                sb.append(r.name()).append('[').append(r.category().displayName()).append(']');
                if (n >= 6) {
                    sb.append(" …");
                    break;
                }
            }
            context.drawCenteredTextWithShadow(this.textRenderer, Text.literal(sb.toString()), this.width / 2, y + 14, 0xFF808080);
        }
    }

    @Override
    public void close() {
        config.save(configFile);
        MinecraftClient.getInstance().setScreen(parent);
    }
}
