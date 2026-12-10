package dev.yg.antiprinter;

/**
 * One detection signal. Weight is the score added the first time the flag fires
 * inside its dedupe window.
 */
public enum Flag {

    /** The reported click point is not on the ray cast from any recent eye position. */
    SIGHT(3.0, "click point off the look ray"),

    /** The clicked face points away from the player, impossible for a vanilla ray trace. */
    BACKFACE(3.0, "clicked the far side of a block"),

    /** Placement rate above what the vanilla 4-tick use cooldown can produce. */
    BURST(3.5, "placement rate above vanilla limit"),

    /** More than one use-item packet in a single tick. */
    TICK_MULTI(4.0, "multiple placements in one tick"),

    /** Interval between placements is machine-regular (tiny coefficient of variation). */
    CADENCE(2.5, "machine-regular placement interval"),

    /** Dense building while the player is standing still. */
    STATIC(1.5, "dense building without moving"),

    /** Placement with no hand swing packet in the preceding ticks. */
    NOSWING(3.0, "placement without hand swing");

    public final double weight;
    public final String reason;

    Flag(double weight, String reason) {
        this.weight = weight;
        this.reason = reason;
    }
}
