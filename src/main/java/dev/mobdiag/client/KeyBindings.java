package dev.mobdiag.client;

import dev.mobdiag.config.ModConfig;
import dev.mobdiag.region.RegionManager;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Optional keyboard shortcuts. All default to <em>unbound</em> so the mod never
 * steals a key — users assign them in Controls if they want them. Everything is
 * also reachable through {@code /mobdiag}.
 */
public final class KeyBindings {

    private static final String CATEGORY = "key.categories.mobdiag";

    public static KeyBinding toggleRecord;
    public static KeyBinding toggleHud;
    public static KeyBinding openConfig;
    public static KeyBinding setPos1;
    public static KeyBinding setPos2;

    private KeyBindings() {
    }

    public static void register() {
        toggleRecord = reg("key.mobdiag.toggle_record");
        toggleHud = reg("key.mobdiag.toggle_hud");
        openConfig = reg("key.mobdiag.open_config");
        setPos1 = reg("key.mobdiag.pos1");
        setPos2 = reg("key.mobdiag.pos2");
    }

    private static KeyBinding reg(String translationKey) {
        return KeyBindingHelper.registerKeyBinding(
                new KeyBinding(translationKey, InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, CATEGORY));
    }

    public static void handle(MinecraftClient client, DiagnosticsService service, ModConfig config,
                              RegionManager regions, Path configFile) {
        while (toggleRecord.wasPressed()) {
            if (service.isRunning()) {
                DiagnosticsService.StopResult r = service.stop(client);
                if (r != null) {
                    msg(client, "Recording stopped — " + r.directory().resolve("report.md"));
                }
            } else if (service.start(client, "session", config.defaultFarmMode)) {
                msg(client, "Recording started.");
            }
        }
        while (toggleHud.wasPressed()) {
            config.hudEnabled = !config.hudEnabled;
            config.save(configFile);
            msg(client, "HUD " + (config.hudEnabled ? "on" : "off"));
        }
        while (openConfig.wasPressed()) {
            client.setScreen(new ConfigScreen(client.currentScreen, config, configFile, service, regions));
        }
        while (setPos1.wasPressed()) {
            BlockPos p = target(client);
            regions.setPos1(p.getX(), p.getY(), p.getZ());
            msg(client, String.format(Locale.ROOT, "pos1 = %d, %d, %d", p.getX(), p.getY(), p.getZ()));
        }
        while (setPos2.wasPressed()) {
            BlockPos p = target(client);
            regions.setPos2(p.getX(), p.getY(), p.getZ());
            msg(client, String.format(Locale.ROOT, "pos2 = %d, %d, %d", p.getX(), p.getY(), p.getZ()));
        }
    }

    private static BlockPos target(MinecraftClient client) {
        HitResult hit = client.crosshairTarget;
        if (hit instanceof BlockHitResult bhr && hit.getType() == HitResult.Type.BLOCK) {
            return bhr.getBlockPos();
        }
        var p = client.player;
        return BlockPos.ofFloored(p.getX(), p.getY(), p.getZ());
    }

    private static void msg(MinecraftClient client, String text) {
        if (client.player != null) {
            client.player.sendMessage(Text.literal("[MobDiag] " + text), false);
        }
    }
}
