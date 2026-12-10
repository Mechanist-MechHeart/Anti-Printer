package dev.yg.antiprinter;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Anti-Printer - server-side counter-measure for schematic hologram auto-printers.
 * <p>
 * The mod is server-only. It never looks at the client's mod list and never needs
 * one: a printer cheats by sending use-item packets that a human could not have
 * produced, so the detection lives entirely in the packet stream the server sees.
 */
public class AntiPrinter implements ModInitializer {

    public static final String MOD_ID = "antiprinter";
    public static final Logger LOGGER = LoggerFactory.getLogger("Anti-Printer");

    @Override
    public void onInitialize() {
        AntiPrinterConfig.load();
        PlacementListener.register();

        ServerTickEvents.END_SERVER_TICK.register(ProfileStore::onServerTick);

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.getPlayer() != null) {
                ProfileStore.remove(handler.getPlayer().getUUID());
            }
        });

        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ProfileStore.clearAll());

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                AntiPrinterCommand.register(dispatcher));

        AntiPrinterConfig cfg = AntiPrinterConfig.get();
        LOGGER.info("[Anti-Printer] armed: mode={} cancelAt={} kickAt={} maxPerSecond={}",
                cfg.mode,
                String.format(java.util.Locale.ROOT, "%.1f", cfg.scoreCancel),
                String.format(java.util.Locale.ROOT, "%.1f", cfg.scoreKick),
                cfg.maxPlacementsPerWindow);
    }
}
