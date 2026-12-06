package com.palmyralabs.taskmesh.api;

/**
 * The range a channel's readings are kept in (2026-12-04): below {@code low} there is room to grow,
 * at and above {@code high} full cut pressure; steered to {@link #target()} = {@code sqrt(low x high)}.
 * {@code l0} (2026-12-06): the documents per second the partition gives one node with no other users, at or below
 * the band's midpoint, as calibrated; 0 when not calibrated. Read by the usage-mode detector only.
 */
public record PressureBand(int low, int high, double l0) {

    public PressureBand {
        if (low <= 0 || high <= low) {
            throw new IllegalArgumentException("a pressure band needs 0 < low < high, got " + low + "-" + high);
        }
        if (!(l0 > 0) || Double.isInfinite(l0)) {
            l0 = 0;
        }
    }

    public PressureBand(int low, int high) {
        this(low, high, 0);
    }

    public double target() {
        return Math.sqrt((double) low * high);
    }

    /** {@code "250-450"}. */
    public static PressureBand parse(String text) {
        String[] parts = text.trim().split("\s*-\s*");
        if (parts.length != 2) {
            throw new IllegalArgumentException("a pressure band is written low-high, e.g. 250-450, not '" + text + "'");
        }
        return new PressureBand(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
    }

    @Override
    public String toString() {
        return low + "-" + high;
    }
}
