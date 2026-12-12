package dev.wuc.core;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * "Areas that somebody may still need": current player areas plus short-lived grace areas left behind by
 * teleports / dimension changes (so that a quick return does not hit freshly dropped chunks).
 * Grace areas only ever make WUC more conservative; they never keep a chunk loaded in vanilla.
 */
final class Interest {
    private static final int MAX_GRACE = 128;

    private int[] px = new int[8];
    private int[] pz = new int[8];
    private int players;
    private int radius; // watchRadius + safetyMargin, valid for the current tick

    // grace areas (ring buffer-ish arrays)
    private final int[] gx = new int[MAX_GRACE];
    private final int[] gz = new int[MAX_GRACE];
    private final int[] gExpiry = new int[MAX_GRACE];
    private int graceCount;

    private final Map<Integer, int[]> last = new HashMap<>(); // player id -> {cx, cz, seenTick}

    void update(WorldView v, Settings s, int tick) {
        radius = v.watchRadius() + s.safetyMarginChunks();
        players = v.playerCount();
        if (px.length < players) {
            px = new int[players * 2];
            pz = new int[players * 2];
        }
        for (int i = 0; i < players; i++) {
            int id = v.playerId(i);
            int cx = v.playerChunkX(i);
            int cz = v.playerChunkZ(i);
            px[i] = cx;
            pz[i] = cz;
            int[] prev = last.get(id);
            if (prev == null) {
                last.put(id, new int[] {cx, cz, tick});
            } else {
                long jump = Math.max(Math.abs((long) cx - prev[0]), Math.abs((long) cz - prev[1]));
                if (jump > s.teleportJumpChunks()) addGrace(prev[0], prev[1], tick + s.teleportGraceTicks(), tick);
                prev[0] = cx;
                prev[1] = cz;
                prev[2] = tick;
            }
        }
        // players that vanished from this level (dimension change / disconnect) leave a grace area behind
        for (Iterator<Map.Entry<Integer, int[]>> it = last.entrySet().iterator(); it.hasNext(); ) {
            int[] e = it.next().getValue();
            if (e[2] != tick) {
                addGrace(e[0], e[1], tick + s.teleportGraceTicks(), tick);
                it.remove();
            }
        }
        // expire
        for (int i = 0; i < graceCount; ) {
            if (gExpiry[i] <= tick) removeGrace(i);
            else i++;
        }
    }

    private void addGrace(int cx, int cz, int expiry, int now) {
        if (expiry <= now) return;
        if (graceCount == MAX_GRACE) { // bounded: drop the area expiring first
            int oldest = 0;
            for (int i = 1; i < graceCount; i++) if (gExpiry[i] < gExpiry[oldest]) oldest = i;
            removeGrace(oldest);
        }
        gx[graceCount] = cx;
        gz[graceCount] = cz;
        gExpiry[graceCount] = expiry;
        graceCount++;
    }

    private void removeGrace(int i) {
        int last = --graceCount;
        gx[i] = gx[last];
        gz[i] = gz[last];
        gExpiry[i] = gExpiry[last];
    }

    /** True if (cx,cz) is within {@code extra} chunks of any player area or grace area. */
    boolean near(int cx, int cz, int extra) {
        long rad = (long) radius + extra;
        for (int i = 0; i < players; i++) {
            if (Math.max(Math.abs((long) cx - px[i]), Math.abs((long) cz - pz[i])) <= rad) return true;
        }
        for (int i = 0; i < graceCount; i++) {
            if (Math.max(Math.abs((long) cx - gx[i]), Math.abs((long) cz - gz[i])) <= rad) return true;
        }
        return false;
    }

    int graceAreas() {
        return graceCount;
    }

    int trackedPlayers() {
        return last.size();
    }

    void reset() {
        players = 0;
        graceCount = 0;
        last.clear();
    }
}
