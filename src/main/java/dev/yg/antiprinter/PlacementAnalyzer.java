package dev.yg.antiprinter;

import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * Stateless detection math. Every signal is derived from data the server already
 * owns: the reported click point, the retained eye-ray history, packet timing and
 * the hand-swing timeline. No client cooperation is needed, which is the whole
 * point - a hologram printer forges use-item packets and cannot hide the fact
 * that the packets do not look like a human aiming at blocks.
 */
public final class PlacementAnalyzer {

    private PlacementAnalyzer() {
    }

    public record Result(
            EnumSet<Flag> flags,
            double sightAngle,
            double distance,
            double intervalCv,
            double meanIntervalMs
    ) {
    }

    public static Result analyze(PlayerProfile profile, ServerPlayer player, BlockHitResult hit,
                                 int tick, long nowMs, AntiPrinterConfig cfg) {
        EnumSet<Flag> flags = EnumSet.noneOf(Flag.class);

        Vec3 hitLoc = hit.getLocation();
        Vec3 eyeNow = player.getEyePosition();
        double distance = hitLoc.distanceTo(eyeNow);

        // ---------- 1. click point must lie on a recent eye ray ----------
        double bestAngle = bestSightAngle(profile, eyeNow, player.getViewVector(1.0F), hitLoc, cfg);
        boolean moving = profile.lastMoveDelta > cfg.staticMaxMovePerTick * 2.5;
        double angleLimit = moving ? cfg.sightLooseAngleDeg : cfg.sightMaxAngleDeg;
        if (distance > cfg.sightMinDistance && !Double.isNaN(bestAngle) && bestAngle > angleLimit) {
            flags.add(Flag.SIGHT);
        }

        // ---------- 2. the clicked face must face the player ----------
        Direction face = hit.getDirection();
        Vec3 normal = new Vec3(face.getStepX(), face.getStepY(), face.getStepZ());
        Vec3 lookNow = player.getViewVector(1.0F);
        if (distance > 0.8 && lookNow.dot(normal) > cfg.backfaceDot) {
            flags.add(Flag.BACKFACE);
        }

        // ---------- 3. packet rate ----------
        int inWindow = profile.countPlacementsSince(nowMs - cfg.burstWindowMs) + 1;
        if (inWindow > cfg.maxPlacementsPerWindow) {
            flags.add(Flag.BURST);
        }
        if (cfg.flagMultiPlacePerTick && profile.placementsAtTick(tick) >= 1) {
            flags.add(Flag.TICK_MULTI);
        }

        // ---------- 4. machine-regular cadence ----------
        double cv = profile.intervalCv(cfg.cadenceMinSamples);
        double mean = profile.meanIntervalMs(cfg.cadenceMinSamples);
        if (!Double.isNaN(cv) && !Double.isNaN(mean)
                && cv < cfg.cadenceMaxCv
                && mean > 0.0 && mean <= cfg.cadenceMaxMeanMs) {
            flags.add(Flag.CADENCE);
        }

        // ---------- 5. dense building from a standstill ----------
        int lastSecond = profile.countPlacementsSince(nowMs - 1000L) + 1;
        if (profile.staticTicks >= cfg.staticTicks && lastSecond >= cfg.staticMinPlacementsPerSecond) {
            flags.add(Flag.STATIC);
        }

        // ---------- 6. no hand swing ----------
        if (SwingRegistry.enabled() && profile.ticksSinceSwing(tick) > cfg.noSwingWindowTicks) {
            flags.add(Flag.NOSWING);
        }

        return new Result(flags, bestAngle, distance, cv, mean);
    }

    /**
     * Smallest angle between the reported click point and any eye ray seen in the
     * last {@code sightHistoryTicks} ticks. Vanilla clients ray trace the click
     * point, so the angle is numerically ~0 for legitimate packets; any of a few
     * degrees means the packet was built by hand.
     */
    private static double bestSightAngle(PlayerProfile profile, Vec3 eyeNow, Vec3 lookNow, Vec3 hitLoc, AntiPrinterConfig cfg) {
        double best = Double.MAX_VALUE;

        Vec3 vNow = hitLoc.subtract(eyeNow);
        double lenNow = vNow.length();
        if (lenNow > 1.0E-4) {
            double cos = vNow.scale(1.0 / lenNow).dot(lookNow);
            best = Math.toDegrees(Math.acos(clamp(cos)));
        }

        for (PlayerProfile.EyeFrame frame : profile.eyes()) {
            Vec3 v = hitLoc.subtract(frame.eye);
            double len = v.length();
            if (len < 1.0E-4) {
                continue;
            }
            double cos = v.scale(1.0 / len).dot(frame.look);
            double angle = Math.toDegrees(Math.acos(clamp(cos)));
            if (angle < best) {
                best = angle;
            }
        }

        return best == Double.MAX_VALUE ? Double.NaN : best;
    }

    private static double clamp(double v) {
        return v < -1.0 ? -1.0 : (v > 1.0 ? 1.0 : v);
    }
}
