package dev.yg.antiprinter;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Runtime configuration, persisted to {@code config/antiprinter.json}.
 * <p>
 * Every threshold here is a heuristic knob. The defaults are tuned against vanilla
 * client reach / cooldown behaviour so that a normal player building by hand never
 * accumulates score, while a hologram printer that spams forged use-item packets
 * trips the cancel threshold within a few seconds.
 */
public final class AntiPrinterConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static Path configPath;
    private static AntiPrinterConfig instance = new AntiPrinterConfig();

    public enum Mode {
        /** Only record and notify staff, never touch the placement. */
        MONITOR,
        /** Cancel flagged placements once the score passes {@link #scoreCancel}. */
        CANCEL,
        /** Cancel, then kick and optionally run {@link #punishCommand}. */
        STRICT
    }

    // ---- general ----
    public Mode mode = Mode.CANCEL;
    public boolean logFlags = true;
    public boolean exemptOperators = false;
    public boolean notifyPlayer = true;
    public long warnCooldownMs = 10_000L;

    // ---- placement rate ----
    /** Only count interactions that hold a block item; keeps containers/doors out of the stats. */
    public boolean requireBlockItem = true;
    public int burstWindowMs = 1000;
    public int maxPlacementsPerWindow = 8;
    public boolean flagMultiPlacePerTick = true;

    // ---- aim / click-ray consistency ----
    public double sightMaxAngleDeg = 6.0;
    public double sightLooseAngleDeg = 11.0;
    public double sightMinDistance = 1.2;
    public int sightHistoryTicks = 24;

    // ---- mechanical cadence ----
    public int cadenceMinSamples = 16;
    public double cadenceMaxCv = 0.18;
    public long cadenceMaxMeanMs = 400L;

    // ---- static ambush building ----
    public int staticTicks = 20;
    public double staticMaxMovePerTick = 0.06;
    public int staticMinPlacementsPerSecond = 12;

    // ---- back-face placement ----
    public double backfaceDot = 0.15;

    // ---- hand swing correlation ----
    public boolean noSwingEnabled = true;
    public int noSwingWindowTicks = 2;

    // ---- scoring ----
    public double decayPerSecond = 0.85;
    public double scoreWarn = 6.0;
    public double scoreCancel = 10.0;
    public double scoreKick = 18.0;
    public double scorePunish = 25.0;
    /** Placeholders: {player}, {uuid}. Empty string disables. */
    public String punishCommand = "";
    /** Hard ceiling so a single packet storm cannot overflow the accumulator. */
    public double scoreCap = 60.0;

    public static AntiPrinterConfig get() {
        return instance;
    }

    public static Path path() {
        return configPath;
    }

    public static void load() {
        configPath = FabricLoader.getInstance().getConfigDir().resolve("antiprinter.json");
        AntiPrinterConfig loaded = null;
        if (Files.exists(configPath)) {
            try (Reader reader = Files.newBufferedReader(configPath, StandardCharsets.UTF_8)) {
                loaded = GSON.fromJson(reader, AntiPrinterConfig.class);
            } catch (Exception e) {
                AntiPrinter.LOGGER.warn("[Anti-Printer] failed to read config, using defaults", e);
            }
        }
        if (loaded != null) {
            instance = loaded;
        }
        instance.sanitize();
        instance.save();
    }

    public void save() {
        if (configPath == null) {
            return;
        }
        try {
            Files.createDirectories(configPath.getParent());
            try (Writer writer = Files.newBufferedWriter(configPath, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
        } catch (IOException e) {
            AntiPrinter.LOGGER.warn("[Anti-Printer] failed to write config", e);
        }
    }

    private void sanitize() {
        if (mode == null) {
            mode = Mode.CANCEL;
        }
        burstWindowMs = Math.max(200, burstWindowMs);
        maxPlacementsPerWindow = Math.max(2, maxPlacementsPerWindow);
        sightMaxAngleDeg = Math.max(0.5, Math.min(45.0, sightMaxAngleDeg));
        sightLooseAngleDeg = Math.max(sightMaxAngleDeg, sightLooseAngleDeg);
        sightHistoryTicks = Math.max(4, Math.min(200, sightHistoryTicks));
        cadenceMinSamples = Math.max(6, Math.min(120, cadenceMinSamples));
        decayPerSecond = Math.max(0.05, Math.min(1.0, decayPerSecond));
        scoreCap = Math.max(10.0, scoreCap);
        scoreWarn = Math.min(scoreWarn, scoreCancel);
        scoreCancel = Math.min(scoreCancel, scoreKick);
        scoreKick = Math.min(scoreKick, scorePunish);
        if (punishCommand == null) {
            punishCommand = "";
        }
    }

    public boolean cancelEnabled() {
        return mode == Mode.CANCEL || mode == Mode.STRICT;
    }

    public boolean strictEnabled() {
        return mode == Mode.STRICT;
    }
}
