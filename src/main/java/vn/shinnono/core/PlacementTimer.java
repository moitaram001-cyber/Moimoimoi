package vn.shinnono.core;

/**
 * Pure placement-pacing logic (no Minecraft classes, unit-testable).
 * Handles delay, duplicate-placement prevention and retry back-off.
 * Allocation-free: safe to call every tick.
 */
public final class PlacementTimer {
    /** Maximum back-off (ticks) after repeated failures. */
    public static final int MAX_BACKOFF = 20;

    private int cooldown;
    private int duplicateTicks;
    private long lastKey;
    private boolean hasLast;
    private int failures;

    /** Advance one game tick. */
    public void tick() {
        if (cooldown > 0) cooldown--;
        if (duplicateTicks > 0) {
            duplicateTicks--;
            if (duplicateTicks == 0) hasLast = false;
        }
    }

    /** @return true if a placement at {@code key} may be attempted now. */
    public boolean canPlace(long key) {
        if (cooldown > 0) return false;
        return !(hasLast && duplicateTicks > 0 && lastKey == key);
    }

    /** Record a successful (accepted by client) placement attempt. */
    public void markPlaced(long key, int delayTicks, int duplicateWindowTicks) {
        cooldown = Math.max(0, delayTicks);
        lastKey = key;
        duplicateTicks = Math.max(0, duplicateWindowTicks);
        hasLast = duplicateTicks > 0;
        failures = 0;
    }

    /** Record a rejected attempt; applies linear back-off capped at {@link #MAX_BACKOFF}. */
    public void markFailed(long key) {
        if (hasLast && lastKey != key) failures = 0;
        lastKey = key;
        failures++;
        cooldown = Math.min(MAX_BACKOFF, failures * 2);
        hasLast = false;
    }

    public int failures() {
        return failures;
    }

    public int cooldown() {
        return cooldown;
    }

    public void reset() {
        cooldown = 0;
        duplicateTicks = 0;
        lastKey = 0;
        hasLast = false;
        failures = 0;
    }
}
