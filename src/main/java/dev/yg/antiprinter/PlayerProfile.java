package dev.yg.antiprinter;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per-player rolling state. Everything the analyzer needs lives here so the hot
 * path never allocates a map lookup beyond the one done by {@link ProfileStore}.
 * <p>
 * All access happens on the server thread.
 */
public final class PlayerProfile {

    /** Maximum placements kept for cadence / distribution analysis. */
    private static final int MAX_PLACEMENTS = 48;

    public static final class EyeFrame {
        public final Vec3 eye;
        public final Vec3 look;
        public final int tick;

        EyeFrame(Vec3 eye, Vec3 look, int tick) {
            this.eye = eye;
            this.look = look;
            this.tick = tick;
        }
    }

    public static final class Placement {
        public final long timeMs;
        public final int tick;
        public final BlockPos pos;
        public final Direction face;
        public final double distance;
        public final double sightAngle;

        Placement(long timeMs, int tick, BlockPos pos, Direction face, double distance, double sightAngle) {
            this.timeMs = timeMs;
            this.tick = tick;
            this.pos = pos;
            this.face = face;
            this.distance = distance;
            this.sightAngle = sightAngle;
        }
    }

    public final UUID uuid;
    public String name;

    private final Deque<EyeFrame> eyes = new ArrayDeque<>();
    private final Deque<Placement> placements = new ArrayDeque<>();

    public Vec3 lastEye;
    public int staticTicks;
    public double lastMoveDelta;

    public int lastSwingTick = Integer.MIN_VALUE / 2;
    public boolean sawSwing;

    public double score;
    public long lastDecayMs;
    public long lastWarnMs;
    public long lastNotifyMs;
    public long lastFlagLogMs;

    public final Map<Flag, Long> lastFlagAt = new EnumMap<>(Flag.class);

    public int kicks;
    public int totalFlags;
    public int totalPlacements;

    public PlayerProfile(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
    }

    // ---------------- eye history ----------------

    public void pushEye(EyeFrame frame, int keep) {
        eyes.addLast(frame);
        while (eyes.size() > keep) {
            eyes.removeFirst();
        }
    }

    public Deque<EyeFrame> eyes() {
        return eyes;
    }

    // ---------------- placements ----------------

    public void recordPlacement(Placement p) {
        placements.addLast(p);
        totalPlacements++;
        while (placements.size() > MAX_PLACEMENTS) {
            placements.removeFirst();
        }
    }

    public Deque<Placement> placements() {
        return placements;
    }

    public int countPlacementsSince(long cutoffMs) {
        int n = 0;
        Iterator<Placement> it = placements.descendingIterator();
        while (it.hasNext()) {
            if (it.next().timeMs >= cutoffMs) {
                n++;
            } else {
                break;
            }
        }
        return n;
    }

    public int placementsAtTick(int tick) {
        int n = 0;
        Iterator<Placement> it = placements.descendingIterator();
        while (it.hasNext()) {
            Placement p = it.next();
            if (p.tick == tick) {
                n++;
            } else if (p.tick < tick) {
                break;
            }
        }
        return n;
    }

    /**
     * Coefficient of variation of the inter-placement intervals over the most recent
     * {@code samples} placements. Lower is more machine-like. Returns {@link Double#NaN}
     * when there are not enough samples.
     */
    public double intervalCv(int samples) {
        if (placements.size() < samples + 1) {
            return Double.NaN;
        }
        List<Placement> list = new ArrayList<>(placements);
        int from = Math.max(0, list.size() - (samples + 1));
        long[] intervals = new long[list.size() - from - 1];
        int idx = 0;
        for (int i = from + 1; i < list.size(); i++) {
            intervals[idx++] = Math.max(0L, list.get(i).timeMs - list.get(i - 1).timeMs);
        }
        if (intervals.length == 0) {
            return Double.NaN;
        }
        double sum = 0;
        for (long v : intervals) {
            sum += v;
        }
        double mean = sum / intervals.length;
        if (mean <= 0.0001) {
            return 0.0;
        }
        double sq = 0;
        for (long v : intervals) {
            double d = v - mean;
            sq += d * d;
        }
        double sd = Math.sqrt(sq / intervals.length);
        return sd / mean;
    }

    public double meanIntervalMs(int samples) {
        if (placements.size() < samples + 1) {
            return Double.NaN;
        }
        List<Placement> list = new ArrayList<>(placements);
        int from = Math.max(0, list.size() - (samples + 1));
        double sum = 0;
        int n = 0;
        for (int i = from + 1; i < list.size(); i++) {
            sum += Math.max(0L, list.get(i).timeMs - list.get(i - 1).timeMs);
            n++;
        }
        return n == 0 ? Double.NaN : sum / n;
    }

    /** Distinct block positions among the recent placements. */
    public int distinctRecentPositions(int samples) {
        List<Placement> list = new ArrayList<>(placements);
        int from = Math.max(0, list.size() - samples);
        java.util.HashSet<BlockPos> set = new java.util.HashSet<>();
        for (int i = from; i < list.size(); i++) {
            set.add(list.get(i).pos);
        }
        return set.size();
    }

    // ---------------- swing ----------------

    public void onSwing(int tick) {
        lastSwingTick = tick;
        sawSwing = true;
    }

    public int ticksSinceSwing(int tick) {
        return tick - lastSwingTick;
    }

    public void reset() {
        eyes.clear();
        placements.clear();
        lastEye = null;
        staticTicks = 0;
        lastMoveDelta = 0;
        score = 0;
        lastFlagAt.clear();
        totalFlags = 0;
        totalPlacements = 0;
        lastWarnMs = 0;
        lastNotifyMs = 0;
        lastFlagLogMs = 0;
    }
}
