package dev.wuc.core;

import java.util.function.LongSupplier;

/**
 * Per-dimension chunk tracker. Main-thread only.
 *
 * <p>What it does: follows every loaded chunk, works out which ones nobody needs any more (not near a player, not
 * force-loaded, not in a teleport grace area) and, once a chunk has been idle for the configured delay and passes all
 * safety checks, asks the sink to drop the releasable vanilla tickets centred on it. The vanilla chunk system then
 * unloads it through its normal pipeline. WUC never saves, deletes or unloads chunk data itself.
 *
 * <p>Cost control: a round-robin cursor scans at most {@code scanBudgetMicros} per tick and at most
 * {@code maxReleasesPerTick} releases per tick, so the work is spread across ticks regardless of world size.
 */
public final class ChunkTracker {
    /** A chunk unloaded within this many ticks after a WUC release is attributed to WUC. */
    private static final int ATTRIBUTION_TICKS = 100;
    private static final int RECHECK_NO_TICKET = 40;
    private static final int RECHECK_UNSETTLED = 2;
    private static final int THRASH_BASE_TICKS = 20;
    private static final int MAX_THRASH_MEMORY = 1 << 16;

    private final ChunkStore store = new ChunkStore();
    private final Interest interest = new Interest();
    private final Stats stats = new Stats();
    private final LongSupplier nanoClock;

    // chunks WUC recently released -> tick of unload / thrash level (bounded, pruned)
    private final LongIntMap wucUnloadedAt = new LongIntMap(64);
    private final LongIntMap wucThrash = new LongIntMap(64);

    private int cursor;
    private int lastPrune;
    private int idleNow;

    public ChunkTracker() {
        this(System::nanoTime);
    }

    public ChunkTracker(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    // ------------------------------------------------------------------ events

    public void onLoad(long pos, int tick, Settings s) {
        stats.loaded++;
        int thrashLevel = 0;
        int when = wucUnloadedAt.get(pos, Integer.MIN_VALUE);
        if (when != Integer.MIN_VALUE) {
            if (s.thrashGuard() && tick - when <= s.thrashWindowTicks()) {
                stats.thrashReloads++;
                thrashLevel = Math.min(s.maxThrashLevel(), wucThrash.get(pos, 0) + 1);
                wucThrash.put(pos, thrashLevel);
            } else {
                wucUnloadedAt.remove(pos, 0);
                wucThrash.remove(pos, 0);
            }
        }
        int existing = store.slotOf(pos);
        if (existing >= 0 && store.inactiveSince[existing] >= 0) idleNow--; // duplicate load event: slot is reset
        store.add(pos, tick, thrashLevel);
        if (store.n > stats.peakTracked) stats.peakTracked = store.n;
    }

    public void onUnload(long pos, int tick) {
        int s = store.slotOf(pos);
        if (s < 0) return;
        stats.unloaded++;
        if (store.inactiveSince[s] >= 0) {
            int idle = Math.max(0, tick - store.inactiveSince[s]);
            stats.idleSamples++;
            stats.idleTicksTotal += idle;
            if (idle > stats.idleTicksMax) stats.idleTicksMax = idle;
            idleNow--;
        } else {
            stats.unloadedBeforeIdleDetected++;
        }
        int rel = store.releasedAt[s];
        if (rel >= 0 && tick - rel <= ATTRIBUTION_TICKS) {
            stats.unloadedByWuc++;
            wucUnloadedAt.put(pos, tick);
            if (store.thrash[s] > 0) wucThrash.put(pos, store.thrash[s]);
        }
        store.remove(pos);
    }

    // ------------------------------------------------------------------ tick

    public void tick(WorldView view, UnloadSink sink, Settings s, int tick) {
        stats.ticks++;
        if (!s.enabled()) {
            interest.reset();
            return;
        }
        long t0 = nanoClock.getAsLong();
        interest.update(view, s, tick);
        pruneMemory(s, tick);
        if (store.n > 0) scan(view, sink, s, tick, t0);
        stats.scanNanos += nanoClock.getAsLong() - t0;
    }

    private void scan(WorldView view, UnloadSink sink, Settings s, int tick, long t0) {
        final long budget = s.scanBudgetMicros() * 1000L;
        final int delay = s.delayTicks();
        final UnloadSink.RegionGuard guard = (center, radius) ->
                !interest.near(ChunkPos.x(center), ChunkPos.z(center), radius + s.dependencyRadius());
        int releases = 0;
        int scanned = 0;
        int i = cursor;
        while (scanned < store.n) {
            if ((scanned & 15) == 15 && nanoClock.getAsLong() - t0 > budget) break;
            if (i >= store.n) i = 0;
            scanned++;
            stats.scannedChunks++;
            final int slot = i++;
            if (tick < store.nextCheck[slot]) continue;
            final long p = store.pos[slot];
            final int cx = ChunkPos.x(p);
            final int cz = ChunkPos.z(p);

            boolean needed = interest.near(cx, cz, 0) || view.isForced(cx, cz);
            if (needed) {
                if (store.inactiveSince[slot] >= 0) {
                    store.inactiveSince[slot] = -1;
                    idleNow--;
                }
                continue;
            }
            if (store.inactiveSince[slot] < 0) {
                store.inactiveSince[slot] = tick;
                idleNow++;
            }
            if (tick - store.loadedAt[slot] < s.minLifetimeTicks()) continue;
            int wait = delay;
            int th = store.thrash[slot];
            if (th > 0) wait += THRASH_BASE_TICKS << (th - 1);
            if (tick - store.inactiveSince[slot] < wait) continue;
            if (!view.isSettled(cx, cz)) {
                stats.skippedUnsettled++;
                store.nextCheck[slot] = tick + RECHECK_UNSETTLED;
                continue;
            }
            int radius = sink.releaseAt(p, guard);
            if (radius == UnloadSink.NONE) {
                store.nextCheck[slot] = tick + RECHECK_NO_TICKET;
            } else if (radius < 0) { // BUSY: a ticket is here but its region is still in use -> retry next tick
                continue;
            } else {
                stats.releaseRequests++;
                markReleased(cx, cz, radius, tick);
                if (++releases >= s.maxReleasesPerTick()) break;
            }
        }
        cursor = i;
    }

    private void markReleased(int cx, int cz, int radius, int tick) {
        int r = Math.min(radius, 16);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int s = store.slotOf(ChunkPos.pack(cx + dx, cz + dz));
                if (s >= 0) store.releasedAt[s] = tick;
            }
        }
    }

    /** Keeps the thrash memory bounded: forget entries older than the window (and cap the size). */
    private void pruneMemory(Settings s, int tick) {
        if (tick - lastPrune < 100 && wucUnloadedAt.size() < MAX_THRASH_MEMORY) return;
        lastPrune = tick;
        final int window = s.thrashWindowTicks();
        wucUnloadedAt.removeIf((k, v) -> tick - v > window);
        wucThrash.removeIf((k, v) -> !wucUnloadedAt.containsKey(k));
        if (wucUnloadedAt.size() >= MAX_THRASH_MEMORY) { // pathological: hard reset instead of growing forever
            wucUnloadedAt.clear();
            wucThrash.clear();
        }
    }

    // ------------------------------------------------------------------ misc

    public Stats.Snapshot snapshot() {
        return stats.snapshot(store.n, Math.max(0, idleNow));
    }

    public int tracked() {
        return store.n;
    }

    /** Releases all memory held by the tracker (called when a world unloads or the server stops). */
    public void clear() {
        store.clear();
        interest.reset();
        wucUnloadedAt.clear();
        wucThrash.clear();
        cursor = 0;
        idleNow = 0;
    }

    // test hooks
    boolean selfCheck() {
        return store.selfCheck();
    }

    int storeCapacity() {
        return store.capacity();
    }

    int thrashMemory() {
        return wucUnloadedAt.size();
    }

    int graceAreas() {
        return interest.graceAreas();
    }
}
