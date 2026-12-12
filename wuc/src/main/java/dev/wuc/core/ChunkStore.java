package dev.wuc.core;

import java.util.Arrays;

/**
 * Dense structure-of-arrays storage of tracked chunks: O(1) add, O(1) swap-remove, cheap round-robin scanning,
 * zero per-chunk objects. Arrays shrink when the number of tracked chunks drops.
 */
final class ChunkStore {
    private static final int MIN_CAP = 256;

    long[] pos = new long[MIN_CAP];
    int[] loadedAt = new int[MIN_CAP];
    int[] inactiveSince = new int[MIN_CAP]; // -1 = currently needed
    int[] nextCheck = new int[MIN_CAP];
    int[] releasedAt = new int[MIN_CAP]; // -1 = never released by WUC
    byte[] thrash = new byte[MIN_CAP];
    int n;

    private final LongIntMap index = new LongIntMap(MIN_CAP);

    int slotOf(long p) {
        return index.get(p, -1);
    }

    int add(long p, int tick, int thrashLevel) {
        int s = index.get(p, -1);
        if (s < 0) {
            if (n == pos.length) grow(n * 2);
            s = n++;
            index.put(p, s);
            pos[s] = p;
        }
        loadedAt[s] = tick;
        inactiveSince[s] = -1;
        nextCheck[s] = 0;
        releasedAt[s] = -1;
        thrash[s] = (byte) thrashLevel;
        return s;
    }

    /** Removes the slot of {@code p}; returns false if it was not tracked. */
    boolean remove(long p) {
        int s = index.remove(p, -1);
        if (s < 0) return false;
        removeSlot(s);
        return true;
    }

    private void removeSlot(int s) {
        int last = --n;
        if (s != last) {
            pos[s] = pos[last];
            loadedAt[s] = loadedAt[last];
            inactiveSince[s] = inactiveSince[last];
            nextCheck[s] = nextCheck[last];
            releasedAt[s] = releasedAt[last];
            thrash[s] = thrash[last];
            index.put(pos[s], s);
        }
        if (pos.length > MIN_CAP * 4 && n < pos.length / 4) grow(pos.length / 2);
    }

    private void grow(int cap) {
        cap = Math.max(MIN_CAP, cap);
        pos = Arrays.copyOf(pos, cap);
        loadedAt = Arrays.copyOf(loadedAt, cap);
        inactiveSince = Arrays.copyOf(inactiveSince, cap);
        nextCheck = Arrays.copyOf(nextCheck, cap);
        releasedAt = Arrays.copyOf(releasedAt, cap);
        thrash = Arrays.copyOf(thrash, cap);
    }

    int capacity() {
        return pos.length;
    }

    void clear() {
        n = 0;
        index.clear();
        grow(MIN_CAP);
    }

    boolean selfCheck() {
        for (int i = 0; i < n; i++) if (index.get(pos[i], -1) != i) return false;
        return index.size() == n;
    }
}
