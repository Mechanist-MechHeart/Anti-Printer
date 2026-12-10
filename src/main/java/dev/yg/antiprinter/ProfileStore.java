package dev.yg.antiprinter;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Owns every {@link PlayerProfile} and runs the once-per-tick sampling pass
 * (eye ray history, movement delta, score decay).
 */
public final class ProfileStore {

    private static final Map<UUID, PlayerProfile> PROFILES = new ConcurrentHashMap<>();

    private ProfileStore() {
    }

    public static PlayerProfile get(ServerPlayer player) {
        return PROFILES.computeIfAbsent(player.getUUID(), id -> new PlayerProfile(id, player.getName().getString()));
    }

    public static PlayerProfile getIfPresent(UUID id) {
        return PROFILES.get(id);
    }

    public static void remove(UUID id) {
        PROFILES.remove(id);
    }

    public static Collection<PlayerProfile> all() {
        return PROFILES.values();
    }

    public static void clearAll() {
        PROFILES.clear();
    }

    /**
     * Called at the end of every server tick. Sampling here (instead of on packet
     * arrival) gives the sight check a short history of eye positions, which absorbs
     * the one-tick latency between a client's move packet and its use-item packet.
     */
    public static void onServerTick(MinecraftServer server) {
        AntiPrinterConfig cfg = AntiPrinterConfig.get();
        int tick = server.getTickCount();
        long now = System.currentTimeMillis();

        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        for (ServerPlayer player : players) {
            PlayerProfile profile = PROFILES.get(player.getUUID());
            if (profile == null) {
                continue;
            }
            Vec3 eye = player.getEyePosition();
            Vec3 look = player.getViewVector(1.0F);
            profile.pushEye(new PlayerProfile.EyeFrame(eye, look, tick), cfg.sightHistoryTicks);

            double delta = profile.lastEye == null ? 0.0 : eye.distanceTo(profile.lastEye);
            profile.lastEye = eye;
            profile.lastMoveDelta = delta;
            if (delta <= cfg.staticMaxMovePerTick) {
                profile.staticTicks++;
            } else {
                profile.staticTicks = 0;
            }
        }

        // Decay once per second so a burst of flags fades out instead of accumulating forever.
        long elapsed = now - lastDecayAtMs;
        if (elapsed >= 1000L) {
            double factor = Math.pow(cfg.decayPerSecond, elapsed / 1000.0);
            lastDecayAtMs = now;
            for (PlayerProfile profile : PROFILES.values()) {
                profile.score = Math.max(0.0, profile.score * factor - 0.02);
            }
        }
    }

    private static long lastDecayAtMs = System.currentTimeMillis();
}
