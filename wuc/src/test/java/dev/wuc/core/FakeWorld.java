package dev.wuc.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Minimal model of vanilla chunk behaviour used as ground truth in tests:
 * - chunks within W of a player are loaded,
 * - a ticket (centre, radius) loads every chunk in its square,
 * - a loaded chunk that is covered by no player / ticket / forceload is unloaded by "vanilla" on the next step.
 * It independently checks every early release WUC performs against the real (unpadded) geometry.
 */
final class FakeWorld implements WorldView, UnloadSink {
    final int W;
    final ChunkTracker tracker;
    Settings s;
    int tick;
    boolean vanillaFullScan = true;
    boolean settled = true;

    final List<int[]> players = new ArrayList<>(); // {id, x, z}
    final Set<Long> loaded = new HashSet<>();
    final Map<Long, Integer> tickets = new HashMap<>();
    final Map<Long, Integer> coverage = new HashMap<>();
    final Set<Long> forced = new HashSet<>();
    final List<int[]> graceTruth = new ArrayList<>(); // {x, z, expiryTick}
    final ArrayDeque<long[]> pendingRegions = new ArrayDeque<>(); // {cx, cz, r}

    int violations;
    int releases;
    final List<Integer> releaseTicks = new ArrayList<>();
    final List<Long> releasedCenters = new ArrayList<>();

    FakeWorld(int w, Settings s, ChunkTracker t) {
        this.W = w;
        this.s = s;
        this.tracker = t;
    }

    // ---------------------------------------------------------------- vanilla model

    void load(long p) {
        if (loaded.add(p)) tracker.onLoad(p, tick, s);
    }

    void unload(long p) {
        if (loaded.remove(p)) tracker.onUnload(p, tick);
    }

    void addTicket(int x, int z, int r) {
        long c = ChunkPos.pack(x, z);
        if (tickets.put(c, r) != null) return;
        for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz++) {
                long q = ChunkPos.pack(x + dx, z + dz);
                coverage.merge(q, 1, Integer::sum);
                load(q);
            }
    }

    private void removeTicket(int x, int z, int r) {
        tickets.remove(ChunkPos.pack(x, z));
        for (int dx = -r; dx <= r; dx++)
            for (int dz = -r; dz <= r; dz++) {
                long q = ChunkPos.pack(x + dx, z + dz);
                coverage.merge(q, -1, Integer::sum);
                if (coverage.get(q) <= 0) coverage.remove(q);
            }
        pendingRegions.add(new long[] {x, z, r});
    }

    boolean playerCovers(int x, int z) {
        for (int[] p : players) if (Math.max(Math.abs(x - p[1]), Math.abs(z - p[2])) <= W) return true;
        return false;
    }

    private boolean covered(long q) {
        return coverage.containsKey(q) || forced.contains(q) || playerCovers(ChunkPos.x(q), ChunkPos.z(q));
    }

    void addPlayer(int id, int x, int z) {
        players.add(new int[] {id, x, z});
    }

    void movePlayer(int id, int x, int z) {
        for (int[] p : players) if (p[0] == id) { p[1] = x; p[2] = z; }
    }

    void removePlayer(int id) {
        players.removeIf(p -> p[0] == id);
    }

    /** Records a teleport for the ground-truth grace check. */
    void noteTeleportFrom(int x, int z) {
        graceTruth.add(new int[] {x, z, tick + s.teleportGraceTicks()});
    }

    /** One server tick: vanilla load/unload, then WUC. */
    void step() {
        for (int[] p : players)
            for (int dx = -W; dx <= W; dx++)
                for (int dz = -W; dz <= W; dz++) load(ChunkPos.pack(p[1] + dx, p[2] + dz));
        // vanilla unloads whatever lost all coverage
        while (!pendingRegions.isEmpty()) {
            long[] r = pendingRegions.poll();
            for (int dx = -(int) r[2]; dx <= r[2]; dx++)
                for (int dz = -(int) r[2]; dz <= r[2]; dz++) {
                    long q = ChunkPos.pack((int) r[0] + dx, (int) r[1] + dz);
                    if (loaded.contains(q) && !covered(q)) unload(q);
                }
        }
        if (vanillaFullScan) {
            for (Long q : new ArrayList<>(loaded)) if (!covered(q)) unload(q);
        }
        tick++;
        tracker.tick(this, this, s, tick);
    }

    // ---------------------------------------------------------------- WorldView

    @Override public int playerCount() { return players.size(); }
    @Override public int playerId(int i) { return players.get(i)[0]; }
    @Override public int playerChunkX(int i) { return players.get(i)[1]; }
    @Override public int playerChunkZ(int i) { return players.get(i)[2]; }
    @Override public int watchRadius() { return W; }
    @Override public boolean isForced(int cx, int cz) { return forced.contains(ChunkPos.pack(cx, cz)); }
    @Override public boolean isSettled(int cx, int cz) { return settled; }

    // ---------------------------------------------------------------- UnloadSink (+ independent safety audit)

    @Override
    public int releaseAt(long pos, RegionGuard guard) {
        Integer r = tickets.get(pos);
        if (r == null) return NONE;
        if (!guard.isRegionIdle(pos, r)) return BUSY;
        int x = ChunkPos.x(pos), z = ChunkPos.z(pos);
        for (int[] p : players)
            if (Math.max(Math.abs(x - p[1]), Math.abs(z - p[2])) <= W + r) violations++;
        for (long f : forced)
            if (Math.max(Math.abs(x - ChunkPos.x(f)), Math.abs(z - ChunkPos.z(f))) <= r) violations++;
        for (int[] g : graceTruth)
            if (tick < g[2] && Math.max(Math.abs(x - g[0]), Math.abs(z - g[1])) <= W + r) violations++;
        removeTicket(x, z, r);
        releases++;
        releaseTicks.add(tick);
        releasedCenters.add(pos);
        return r;
    }
}
