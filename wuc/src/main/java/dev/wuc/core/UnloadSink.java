package dev.wuc.core;

/**
 * The only way WUC acts on the world: drop vanilla tickets that are provably unused so the vanilla
 * chunk system performs the normal unload (save, block entities, entities, light) on its own.
 */
public interface UnloadSink {
    /** No releasable ticket is centred on this chunk (cheap to ignore for a while). */
    int NONE = -1;
    /** A releasable ticket exists but its region is still needed; look again on the next tick. */
    int BUSY = -2;

    /**
     * Releases every releasable ticket centred at {@code pos} whose whole region is idle according to
     * {@code guard}. Returns the largest released ticket radius (&gt;= 0), {@link #NONE} when there is no releasable
     * ticket here, or {@link #BUSY} when there is one but it must stay for now.
     */
    int releaseAt(long pos, RegionGuard guard);

    interface RegionGuard {
        /** True when no chunk within {@code radius} of {@code center} is needed by any player or grace area. */
        boolean isRegionIdle(long center, int radius);
    }
}
