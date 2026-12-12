package dev.wuc.core;

import java.util.Arrays;

/**
 * Primitive open-addressing hash map long -> int (linear probing, backward-shift deletion).
 * No per-entry objects, so it adds no GC pressure even with hundreds of thousands of chunks.
 * Shrinks itself when mostly empty so RAM is returned after mass unloads.
 */
public final class LongIntMap {
    private static final long GOLD = 0x9E3779B97F4A7C15L;
    private static final int MIN_CAP = 16;

    private long[] keys;
    private int[] vals;
    private boolean[] used;
    private int size;
    private int shift; // 64 - log2(capacity)

    public LongIntMap(int expected) {
        int cap = MIN_CAP;
        while (cap < expected * 2L) cap <<= 1;
        alloc(cap);
    }

    private void alloc(int cap) {
        keys = new long[cap];
        vals = new int[cap];
        used = new boolean[cap];
        shift = 64 - Integer.numberOfTrailingZeros(cap);
        size = 0;
    }

    private int home(long k) {
        return (int) ((k * GOLD) >>> shift);
    }

    public int size() {
        return size;
    }

    public int capacity() {
        return keys.length;
    }

    private int find(long k) {
        int mask = keys.length - 1;
        int i = home(k);
        while (used[i]) {
            if (keys[i] == k) return i;
            i = (i + 1) & mask;
        }
        return -1;
    }

    public boolean containsKey(long k) {
        return find(k) >= 0;
    }

    public int get(long k, int def) {
        int i = find(k);
        return i < 0 ? def : vals[i];
    }

    public void put(long k, int v) {
        int mask = keys.length - 1;
        int i = home(k);
        while (used[i]) {
            if (keys[i] == k) {
                vals[i] = v;
                return;
            }
            i = (i + 1) & mask;
        }
        used[i] = true;
        keys[i] = k;
        vals[i] = v;
        if (++size * 2 > keys.length) rehash(keys.length << 1);
    }

    /** Removes the key; returns the old value or {@code def}. */
    public int remove(long k, int def) {
        int i = find(k);
        if (i < 0) return def;
        int old = vals[i];
        int mask = keys.length - 1;
        int j = i;
        while (true) {
            j = (j + 1) & mask;
            if (!used[j]) break;
            int h = home(keys[j]);
            boolean movable = (j > i) ? (h <= i || h > j) : (h <= i && h > j);
            if (movable) {
                keys[i] = keys[j];
                vals[i] = vals[j];
                i = j;
            }
        }
        used[i] = false;
        size--;
        if (keys.length > 64 && size * 8 < keys.length) rehash(keys.length >> 1);
        return old;
    }

    private void rehash(int newCap) {
        long[] ok = keys;
        int[] ov = vals;
        boolean[] ou = used;
        alloc(newCap);
        int mask = newCap - 1;
        for (int n = 0; n < ok.length; n++) {
            if (!ou[n]) continue;
            int i = home(ok[n]);
            while (used[i]) i = (i + 1) & mask;
            used[i] = true;
            keys[i] = ok[n];
            vals[i] = ov[n];
            size++;
        }
    }

    public interface LongIntPredicate {
        boolean test(long key, int value);
    }

    /** Removes all entries matching the predicate. */
    public int removeIf(LongIntPredicate p) {
        long[] doomed = new long[16];
        int cnt = 0;
        for (int i = 0; i < keys.length; i++) {
            if (used[i] && p.test(keys[i], vals[i])) {
                if (cnt == doomed.length) doomed = Arrays.copyOf(doomed, cnt * 2);
                doomed[cnt++] = keys[i];
            }
        }
        for (int d = 0; d < cnt; d++) remove(doomed[d], 0);
        return cnt;
    }

    public void clear() {
        alloc(MIN_CAP);
    }

    /** Test helper: verifies internal invariants. */
    boolean selfCheck() {
        int c = 0;
        for (int i = 0; i < keys.length; i++) {
            if (used[i]) {
                c++;
                if (find(keys[i]) != i) return false;
            }
        }
        return c == size;
    }

    @Override
    public String toString() {
        return "LongIntMap{size=" + size + ", cap=" + keys.length + "}";
    }
}
