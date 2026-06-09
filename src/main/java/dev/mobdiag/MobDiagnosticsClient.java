package dev.mobdiag;

import dev.mobdiag.client.DiagnosticsHud;
import dev.mobdiag.client.DiagnosticsService;
import dev.mobdiag.client.KeyBindings;
import dev.mobdiag.client.MobDiagCommands;
import dev.mobdiag.config.ModConfig;
import dev.mobdiag.region.RegionManager;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * Client entrypoint. Wires the diagnostics service into Minecraft's entity and
 * tick events, registers the HUD, commands and keybinds, and loads config +
 * regions. Pure observation — no game state is ever modified.
 */
public final class MobDiagnosticsClient implements ClientModInitializer {

    public static final String MOD_ID = "mobdiag";
    public static final Logger LOGGER = LoggerFactory.getLogger("mobdiag");

    @Override
    public void onInitializeClient() {
        Path configFile = FabricLoader.getInstance().getConfigDir().resolve("mobdiag.json");
        ModConfig config = ModConfig.load(configFile);

        Path baseDir = FabricLoader.getInstance().getGameDir().resolve("mobdiag");
        Path regionsFile = baseDir.resolve("regions.json");
        RegionManager regions = new RegionManager();
        regions.load(regionsFile);

        DiagnosticsService service = new DiagnosticsService(config, regions, baseDir, LOGGER);

        // Entity first-seen / removed → arrivals & removals.
        ClientEntityEvents.ENTITY_LOAD.register((entity, world) ->
                service.onEntityLoad(entity, world, MinecraftClient.getInstance()));
        ClientEntityEvents.ENTITY_UNLOAD.register((entity, world) ->
                service.onEntityUnload(entity, world, MinecraftClient.getInstance()));

        // Per-tick scan + keybinds.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            service.onClientTick(client);
            KeyBindings.handle(client, service, config, regions, configFile);
        });

        // Save any in-flight session when the game closes.
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (service.isRunning()) {
                service.stop(client);
            }
        });

        KeyBindings.register();
        DiagnosticsHud.register(service, config);
        MobDiagCommands.register(service, regions, config, configFile);

        LOGGER.info("[mobdiag] Mob Diagnostics initialised (client-only observation). Data dir: {}", baseDir);
    }
}
