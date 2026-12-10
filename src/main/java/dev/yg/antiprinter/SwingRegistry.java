package dev.yg.antiprinter;

/**
 * Global sanity latch for the swing-correlation check.
 * <p>
 * The swing signal comes from a mixin on the inbound animate packet. If that hook
 * never fires (mixin failed to apply, or a proxy/middle layer strips animate
 * packets) the check would otherwise flag every honest player, so it stays
 * disabled until at least one swing packet has been observed in this process.
 */
public final class SwingRegistry {

    private static volatile boolean sawAnySwing = false;
    private static volatile long lastSwingAtMs = 0L;
    private static volatile int swings = 0;

    private SwingRegistry() {
    }

    public static void markSwing() {
        sawAnySwing = true;
        lastSwingAtMs = System.currentTimeMillis();
        swings++;
    }

    public static boolean enabled() {
        return AntiPrinterConfig.get().noSwingEnabled && sawAnySwing;
    }

    public static int swings() {
        return swings;
    }

    public static long lastSwingAgoMs() {
        return lastSwingAtMs == 0L ? -1L : System.currentTimeMillis() - lastSwingAtMs;
    }
}
