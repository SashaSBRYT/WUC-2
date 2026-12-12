package dev.wuc.core;

/** Mutable per-level counters (main thread only). */
public final class Stats {
    public long loaded;
    public long unloaded;
    public long unloadedByWuc;
    public long unloadedBeforeIdleDetected;
    public long releaseRequests;
    public long thrashReloads;
    public long skippedUnsettled;
    public long idleSamples;
    public long idleTicksTotal;
    public int idleTicksMax;
    public int peakTracked;
    public long ticks;
    public long scanNanos;
    public long scannedChunks;

    public Snapshot snapshot(int currentlyTracked, int currentlyIdle) {
        return new Snapshot(loaded, unloaded, unloadedByWuc, unloadedBeforeIdleDetected, releaseRequests,
                thrashReloads, skippedUnsettled, idleSamples, idleTicksTotal, idleTicksMax, peakTracked,
                currentlyTracked, currentlyIdle, ticks, scanNanos, scannedChunks);
    }

    public record Snapshot(long loaded, long unloaded, long unloadedByWuc, long unloadedBeforeIdleDetected,
                           long releaseRequests, long thrashReloads, long skippedUnsettled, long idleSamples,
                           long idleTicksTotal, int idleTicksMax, int peakTracked, int tracked, int idleNow,
                           long ticks, long scanNanos, long scannedChunks) {

        public Snapshot plus(Snapshot o) {
            return new Snapshot(loaded + o.loaded, unloaded + o.unloaded, unloadedByWuc + o.unloadedByWuc,
                    unloadedBeforeIdleDetected + o.unloadedBeforeIdleDetected, releaseRequests + o.releaseRequests,
                    thrashReloads + o.thrashReloads, skippedUnsettled + o.skippedUnsettled,
                    idleSamples + o.idleSamples, idleTicksTotal + o.idleTicksTotal,
                    Math.max(idleTicksMax, o.idleTicksMax), peakTracked + o.peakTracked, tracked + o.tracked,
                    idleNow + o.idleNow, Math.max(ticks, o.ticks), scanNanos + o.scanNanos,
                    scannedChunks + o.scannedChunks);
        }

        public static Snapshot empty() {
            return new Snapshot(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        }

        public double avgIdleMs() {
            return idleSamples == 0 ? 0 : idleTicksTotal * 50.0 / idleSamples;
        }

        public double avgScanMicrosPerTick() {
            return ticks == 0 ? 0 : scanNanos / 1000.0 / ticks;
        }

        public String format(String title) {
            return String.format(java.util.Locale.ROOT,
                    "%s: tracked=%d (idle now=%d, peak=%d) | loaded=%d unloaded=%d | released by WUC=%d (requests=%d) "
                            + "| idle residency avg=%.0f ms max=%d ms (n=%d) | thrash reloads=%d | skipped(unsettled)=%d "
                            + "| scan avg=%.1f us/tick",
                    title, tracked, idleNow, peakTracked, loaded, unloaded, unloadedByWuc, releaseRequests,
                    avgIdleMs(), idleTicksMax * 50L, idleSamples, thrashReloads, skippedUnsettled,
                    avgScanMicrosPerTick());
        }
    }
}
