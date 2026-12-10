package dev.yg.antiprinter;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.block.state.BlockState;

import java.util.EnumSet;
import java.util.Locale;

/**
 * Scoring, staff notification and the actual counter-measures.
 */
public final class Enforcement {

    /** Same flag cannot add score more often than this. */
    private static final long FLAG_DEDUPE_MS = 400L;

    private Enforcement() {
    }

    public static double score(ServerPlayer player, PlayerProfile profile, PlacementAnalyzer.Result result,
                               long nowMs, AntiPrinterConfig cfg) {
        EnumSet<Flag> flags = result.flags();
        if (flags.isEmpty()) {
            return profile.score;
        }

        boolean added = false;
        for (Flag flag : flags) {
            Long prev = profile.lastFlagAt.get(flag);
            if (prev != null && nowMs - prev < FLAG_DEDUPE_MS) {
                continue;
            }
            profile.lastFlagAt.put(flag, nowMs);
            profile.score = Math.min(cfg.scoreCap, profile.score + flag.weight);
            profile.totalFlags++;
            added = true;
        }

        if (added && cfg.logFlags && nowMs - profile.lastFlagLogMs > 500L) {
            profile.lastFlagLogMs = nowMs;
            AntiPrinter.LOGGER.info(
                    "[Anti-Printer] {} score={} flags={} dist={} angle={} cv={} mean={}ms",
                    profile.name,
                    String.format(Locale.ROOT, "%.1f", profile.score),
                    flags,
                    String.format(Locale.ROOT, "%.2f", result.distance()),
                    String.format(Locale.ROOT, "%.1f", result.sightAngle()),
                    String.format(Locale.ROOT, "%.3f", result.intervalCv()),
                    String.format(Locale.ROOT, "%.0f", result.meanIntervalMs()));
        }

        return profile.score;
    }

    public static void notifyStaff(MinecraftServer server, PlayerProfile profile, double score, long nowMs,
                                   AntiPrinterConfig cfg) {
        if (nowMs - profile.lastWarnMs < cfg.warnCooldownMs) {
            return;
        }
        profile.lastWarnMs = nowMs;
        Component msg = Component.literal("[Anti-Printer] ")
                .withStyle(ChatFormatting.RED)
                .append(Component.literal(profile.name).withStyle(ChatFormatting.YELLOW))
                .append(Component.literal(" printer suspected, score ")
                        .withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format(Locale.ROOT, "%.1f", score))
                        .withStyle(ChatFormatting.WHITE));
        for (ServerPlayer staff : server.getPlayerList().getPlayers()) {
            if (staff.permissions().hasPermission(Permissions.COMMANDS_MODERATOR)) {
                staff.sendSystemMessage(msg);
            }
        }
    }

    public static void notifyPlayer(ServerPlayer player, PlayerProfile profile, long nowMs, AntiPrinterConfig cfg) {
        if (!cfg.notifyPlayer) {
            return;
        }
        if (nowMs - profile.lastNotifyMs < 1500L) {
            return;
        }
        profile.lastNotifyMs = nowMs;
        player.sendOverlayMessage(
                Component.literal("Auto-printing is blocked on this server.")
                        .withStyle(ChatFormatting.RED));
    }

    /**
     * Re-sends the authoritative block state so a cancelled placement does not leave
     * the client's predicted world out of sync with the server.
     */
    public static void resync(ServerPlayer player, net.minecraft.server.level.ServerLevel level,
                              net.minecraft.core.BlockPos pos) {
        player.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(level, pos));
    }

    public static void kick(ServerPlayer player, PlayerProfile profile, double score, AntiPrinterConfig cfg) {
        profile.kicks++;
        String reason = String.format(Locale.ROOT, "Auto-printing detected (score %.1f)", score);
        AntiPrinter.LOGGER.warn("[Anti-Printer] kicking {} ({})", profile.name, reason);
        player.connection.disconnect(Component.literal("[Anti-Printer] " + reason));
    }

    public static void punish(MinecraftServer server, PlayerProfile profile, AntiPrinterConfig cfg) {
        if (cfg.punishCommand == null || cfg.punishCommand.isBlank()) {
            return;
        }
        String cmd = cfg.punishCommand
                .replace("{player}", profile.name)
                .replace("{uuid}", profile.uuid.toString());
        try {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), cmd);
            AntiPrinter.LOGGER.warn("[Anti-Printer] executed punish command for {}: {}", profile.name, cmd);
        } catch (Exception e) {
            AntiPrinter.LOGGER.warn("[Anti-Printer] punish command failed: {}", cmd, e);
        }
    }
}
