package dev.yg.antiprinter;

import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Entry point for every block interaction packet the server accepts.
 * <p>
 * A hologram printer (Litematica's Printer module, or anything that replays
 * "Easy Place" packets) reaches the server through exactly this path: a forged
 * use-item-on packet carrying a click point the client never ray traced. We score
 * it here and, when the score is high enough, refuse the interaction.
 */
public final class PlacementListener {

    private PlacementListener() {
    }

    public static void register() {
        UseBlockCallback.EVENT.register(PlacementListener::onUseBlock);
    }

    private static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.PASS;
        }
        if (hit == null) {
            return InteractionResult.PASS;
        }

        AntiPrinterConfig cfg = AntiPrinterConfig.get();
        if (cfg.exemptOperators && serverPlayer.permissions().hasPermission(Permissions.COMMANDS_MODERATOR)) {
            return InteractionResult.PASS;
        }

        var stack = serverPlayer.getItemInHand(hand);
        // Auto-printers always place block items; skipping everything else keeps
        // container / button / door spam out of the statistics.
        if (cfg.requireBlockItem && !(stack.getItem() instanceof BlockItem)) {
            return InteractionResult.PASS;
        }

        MinecraftServer server = serverLevel.getServer();
        int tick = server.getTickCount();
        long now = System.currentTimeMillis();

        PlayerProfile profile = ProfileStore.get(serverPlayer);
        PlacementAnalyzer.Result result = PlacementAnalyzer.analyze(profile, serverPlayer, hit, tick, now, cfg);
        double score = Enforcement.score(serverPlayer, profile, result, now, cfg);

        // Record after analysis so the sample describes "this packet" and the
        // windows inside the analyzer see the history, not the current hit.
        profile.recordPlacement(new PlayerProfile.Placement(
                now, tick, hit.getBlockPos(), hit.getDirection(), result.distance(), result.sightAngle()));

        if (score >= cfg.scoreWarn) {
            Enforcement.notifyStaff(server, profile, score, now, cfg);
        }

        if (cfg.cancelEnabled() && score >= cfg.scoreCancel) {
            Enforcement.notifyPlayer(serverPlayer, profile, now, cfg);
            Enforcement.resync(serverPlayer, serverLevel, hit.getBlockPos());
            return InteractionResult.FAIL;
        }

        if (cfg.strictEnabled() && score >= cfg.scoreKick) {
            Enforcement.kick(serverPlayer, profile, score, cfg);
            return InteractionResult.FAIL;
        }

        if (cfg.strictEnabled() && score >= cfg.scorePunish && cfg.punishCommand != null
                && !cfg.punishCommand.isBlank()) {
            Enforcement.punish(server, profile, cfg);
            profile.score = 0.0;
        }

        return InteractionResult.PASS;
    }
}
