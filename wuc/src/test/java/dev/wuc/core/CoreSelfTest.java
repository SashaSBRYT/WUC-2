package dev.wuc.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.Set;

/** Dependency-free test runner (no JUnit needed): {@code java -cp out dev.wuc.core.CoreSelfTest}. */
public final class CoreSelfTest {
    private static int failures;
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("  FAIL: " + what);
        }
    }

    private static void section(String name) {
        System.out.println("== " + name);
    }

    private static Settings base() {
        return Settings.defaults();
    }

    public static void main(String[] args) throws Exception {
        longIntMap();
        chunkStoreAndTracker();
        settingsRoundTrip();
        fastMovement();
        teleportation();
        massLoad();
        thrashGuard();
        safetyChecks();
        disabledSwitch();
        System.out.println();
        System.out.println(checks + " checks, " + failures + " failures");
        if (failures > 0) System.exit(1);
    }

    // ------------------------------------------------------------------------------------------

    private static void longIntMap() {
        section("LongIntMap fuzz vs java.util.HashMap");
        Random r = new Random(1);
        LongIntMap m = new LongIntMap(4);
        Map<Long, Integer> ref = new HashMap<>();
        boolean same = true;
        for (int i = 0; i < 400_000; i++) {
            long k = r.nextInt(5000) * 7919L - (r.nextBoolean() ? 1L << 40 : 0);
            switch (r.nextInt(3)) {
                case 0 -> { int v = r.nextInt(); m.put(k, v); ref.put(k, v); }
                case 1 -> { int a = m.remove(k, -77); Integer b = ref.remove(k); if (a != (b == null ? -77 : b)) same = false; }
                default -> { int a = m.get(k, -77); Integer b = ref.get(k); if (a != (b == null ? -77 : b)) same = false; }
            }
        }
        check(same, "get/put/remove agree with HashMap");
        check(m.size() == ref.size(), "size agrees");
        check(m.selfCheck(), "probe-chain invariants hold");
        for (int i = 0; i < 200_000; i++) m.remove(i * 7919L, 0);
        m.removeIf((k, v) -> true);
        check(m.size() == 0 && m.capacity() <= 64, "empty map shrinks (cap=" + m.capacity() + ")");
    }

    private static void chunkStoreAndTracker() {
        section("ChunkStore / tracker bookkeeping");
        ChunkStore st = new ChunkStore();
        Random r = new Random(2);
        Set<Long> ref = new java.util.HashSet<>();
        for (int i = 0; i < 300_000; i++) {
            long p = ChunkPos.pack(r.nextInt(400) - 200, r.nextInt(400) - 200);
            if (r.nextInt(3) < 2) { st.add(p, i, 0); ref.add(p); }
            else { boolean a = st.remove(p); boolean b = ref.remove(p); if (a != b) check(false, "remove result"); }
        }
        check(st.n == ref.size() && st.selfCheck(), "dense store consistent after 300k random ops");
        for (long p : new java.util.ArrayList<>(ref)) st.remove(p);
        check(st.n == 0 && st.capacity() <= 1024, "store arrays shrink (cap=" + st.capacity() + ")");
        long p = ChunkPos.pack(-5, 123456);
        check(ChunkPos.x(p) == -5 && ChunkPos.z(p) == 123456, "ChunkPos pack/unpack");
    }

    private static void settingsRoundTrip() throws Exception {
        section("Settings");
        Path f = Files.createTempFile("wuc", ".properties");
        Settings s = base().withDelayMs(250).withEnabled(false);
        s.save(f);
        Settings t = Settings.load(f);
        check(t.equals(s), "save/load round trip");
        check(t.delayTicks() == 5, "250 ms = 5 ticks");
        check(base().delayTicks() == 0, "default delay is 0 ticks");
        Properties p = new Properties();
        p.setProperty("unloadDelayMs", "-5");
        p.setProperty("scanBudgetMicros", "999999999");
        p.setProperty("maxReleasesPerTick", "garbage");
        p.setProperty("releasableTickets", "Portal, forced ,start,, ender_pearl,dragon");
        Settings c = Settings.fromProperties(p);
        check(c.unloadDelayMs() == 0, "negative delay clamped");
        check(c.scanBudgetMicros() == 5000, "huge budget clamped");
        check(c.maxReleasesPerTick() == 32, "garbage falls back to default");
        check(c.releasableTickets().equals(Set.of("portal", "ender_pearl")), "protected tickets stripped: " + c.releasableTickets());
        Files.delete(f);
    }

    private static void fastMovement() {
        section("Fast player movement (1.5 chunks/tick, portal tickets sprinkled around)");
        Settings s = base();
        FakeWorld w = new FakeWorld(8, s, new ChunkTracker());
        w.addPlayer(1, 0, 0);
        Random r = new Random(3);
        int created = 0;
        for (int t = 0; t < 4000; t++) {
            int x = (int) (t * 1.5);
            w.movePlayer(1, x, (int) (Math.sin(t / 50.0) * 30));
            if (t % 10 == 0) {
                w.addTicket(x + r.nextInt(11) - 5, w.players.get(0)[2] + r.nextInt(11) - 5, 3);
                created++;
            }
            w.step();
        }
        for (int i = 0; i < 100; i++) w.step();
        check(w.violations == 0, "no release ever touched an area a player could need (violations=" + w.violations + ")");
        check(w.releases > created * 0.9, "most tickets released after the player left (" + w.releases + "/" + created + ")");
        check(w.tickets.size() <= 3, "only near-player tickets remain (" + w.tickets.size() + ")");
        int expected = (2 * 8 + 1) * (2 * 8 + 1);
        check(w.tracker.tracked() <= expected + 3 * 49, "tracked chunks ~= loaded chunks (" + w.tracker.tracked() + ")");
        check(w.tracker.tracked() == w.loaded.size(), "tracker mirrors the world exactly (" + w.tracker.tracked() + " vs " + w.loaded.size() + ")");
        check(w.tracker.selfCheck(), "store consistent");
        Stats.Snapshot sn = w.tracker.snapshot();
        System.out.println("  " + sn.format("fast"));
    }

    private static void teleportation() {
        section("Teleportation (far jumps, quick return, dimension-style disappearance)");
        Settings s = base();
        FakeWorld w = new FakeWorld(8, s, new ChunkTracker());
        w.addPlayer(1, 0, 0);
        w.addTicket(12, 0, 3);   // "portal" east of the spawn
        w.addTicket(-30, 5, 3);  // far from the player
        for (int i = 0; i < 5; i++) w.step();
        // The ticket at -30 is not near the player -> may go, the one at 12 is within W+margin+r -> stays.
        for (int i = 0; i < 50; i++) w.step();
        check(w.tickets.containsKey(ChunkPos.pack(12, 0)), "ticket next to the player kept");
        check(!w.tickets.containsKey(ChunkPos.pack(-30, 5)), "idle far ticket released");

        // teleport 1,000,000 chunks away; area behind is protected for the grace period
        w.addTicket(2, 2, 3);
        w.noteTeleportFrom(0, 0);
        w.movePlayer(1, 1_000_000, -1_000_000);
        for (int i = 0; i < 60; i++) w.step();
        check(w.tickets.containsKey(ChunkPos.pack(12, 0)) && w.tickets.containsKey(ChunkPos.pack(2, 2)),
                "old area untouched during teleport grace period");
        // return after 60 ticks (< 100 grace): everything still there, nothing had to be reloaded
        long loadedBefore = w.tracker.snapshot().loaded();
        w.noteTeleportFrom(1_000_000, -1_000_000);
        w.movePlayer(1, 0, 0);
        for (int i = 0; i < 10; i++) w.step();
        check(w.tracker.snapshot().loaded() - loadedBefore < 400, "return trip reloads at most the player area ("
                + (w.tracker.snapshot().loaded() - loadedBefore) + " loads)");
        // leave for good: after the grace period expires the old tickets are released
        w.noteTeleportFrom(0, 0);
        w.movePlayer(1, 500_000, 500_000);
        for (int i = 0; i < 400; i++) w.step();
        check(w.tickets.isEmpty() || w.tickets.keySet().stream().allMatch(c -> Math.abs(ChunkPos.x(c)) > 400_000),
                "old tickets released once grace expired");
        check(w.violations == 0, "no safety violations (violations=" + w.violations + ")");

        // player vanishes from the level (dimension change) -> grace area, then release
        FakeWorld d = new FakeWorld(8, s, new ChunkTracker());
        d.addPlayer(7, 0, 0);
        d.addTicket(10, 0, 3);
        for (int i = 0; i < 5; i++) d.step();
        d.noteTeleportFrom(0, 0);
        d.removePlayer(7);
        for (int i = 0; i < 90; i++) d.step();
        check(d.tickets.size() == 1, "ticket kept while the departed player's grace area is active");
        for (int i = 0; i < 60; i++) d.step();
        check(d.tickets.isEmpty(), "ticket released after grace expired");
        check(d.violations == 0, "no violations after dimension-style exit");
        check(d.tracker.graceAreas() == 0, "grace areas expire (no leak)");
    }

    private static void massLoad() {
        section("Mass chunk loading (~400k chunks, player far away)");
        Settings s = base();
        FakeWorld w = new FakeWorld(8, s, new ChunkTracker());
        w.vanillaFullScan = false;
        w.addPlayer(1, 100_000, 100_000);
        for (int tx = 0; tx < 90; tx++)
            for (int tz = 0; tz < 90; tz++) w.addTicket(tx * 7, tz * 7, 3);
        int loadedAfterBurst = w.loaded.size();
        w.step();
        System.out.println("  loaded " + loadedAfterBurst + " chunks via " + w.tickets.size() + " tickets");
        long max = 0, sum = 0;
        int ticks = 0;
        long baselineStep;
        int safety = 6000;
        while (!w.tickets.isEmpty() && safety-- > 0) {
            long a = System.nanoTime();
            w.step(); // includes fake-vanilla work, so measure tracker only below
            ticks++;
        }
        check(w.tickets.isEmpty(), "all idle tickets eventually released (" + ticks + " ticks)");
        check(w.violations == 0, "no violations");
        // isolated tracker timing on a big steady-state tracker
        ChunkTracker big = new ChunkTracker();
        for (int i = 0; i < 400_000; i++) big.onLoad(ChunkPos.pack(i % 700, i / 700), 0, s);
        FakeWorld stub = new FakeWorld(8, s, big);
        stub.addPlayer(1, 50_000, 50_000);
        UnloadSink none = (p, g) -> UnloadSink.NONE;
        for (int i = 1; i <= 300; i++) {
            long a = System.nanoTime();
            big.tick(stub, none, s, i);
            long d = System.nanoTime() - a;
            if (i > 50) { max = Math.max(max, d); sum += d; }
        }
        double avgUs = sum / 250.0 / 1000.0;
        System.out.printf("  tracker with 400k tracked chunks: avg %.0f us/tick, max %.0f us/tick (budget %d us)%n",
                avgUs, max / 1000.0, s.scanBudgetMicros());
        check(avgUs < s.scanBudgetMicros() * 3, "average per-tick cost stays near the configured budget");
        check(max < 20_000_000L, "worst tick < 20 ms (no long stalls)");
        // everything unloads -> memory comes back
        for (long p : new java.util.ArrayList<>(w.loaded)) w.unload(p);
        for (int i = 0; i < 400_000; i++) big.onUnload(ChunkPos.pack(i % 700, i / 700), 400);
        check(big.tracked() == 0 && big.storeCapacity() <= 1024, "arrays shrink after mass unload (cap=" + big.storeCapacity() + ")");
        for (int i = 0; i < 400; i++) w.step();
        check(w.tracker.thrashMemory() < 1000, "thrash memory pruned (" + w.tracker.thrashMemory() + ")");
        System.out.println("  " + w.tracker.snapshot().format("mass"));
        check(w.tracker.snapshot().unloadedByWuc() > 300_000, "most unloads were triggered by WUC release ("
                + w.tracker.snapshot().unloadedByWuc() + ")");
    }

    private static void thrashGuard() {
        section("Thrash guard (release -> quick reload -> longer back-off)");
        Settings s = new Settings(true, 0, 400, 32, 1, 1, 3, 0, 2, true, 200, 5, Set.of("portal"), false);
        FakeWorld w = new FakeWorld(8, s, new ChunkTracker());
        w.addPlayer(1, 0, 0);
        int[] delays = new int[3];
        for (int cycle = 0; cycle < 3; cycle++) {
            w.movePlayer(1, 0, 0);
            w.addTicket(8, 0, 1);
            for (int i = 0; i < 10; i++) w.step();
            w.movePlayer(1, 5000, 5000); // portal user leaves
            int depart = w.tick;
            int before = w.releases;
            int guard = 0;
            while (w.releases == before && guard++ < 1000) w.step();
            delays[cycle] = w.tick - depart;
            for (int i = 0; i < 5; i++) w.step(); // vanilla unloads
            w.movePlayer(1, 0, 0);
        }
        System.out.println("  ticks from leaving to release: " + delays[0] + ", " + delays[1] + ", " + delays[2]);
        check(delays[1] >= delays[0] + 20, "second cycle waits longer after a quick reload");
        check(delays[2] >= delays[1] + 20, "third cycle backs off further");
        check(w.tracker.snapshot().thrashReloads() >= 2, "reloads were detected as thrash");
        check(w.violations == 0, "no violations");
    }

    private static void safetyChecks() {
        section("Safety checks");
        Settings s = base();
        // 1. region that merely touches the player's area must not be released
        FakeWorld a = new FakeWorld(8, s, new ChunkTracker());
        a.addPlayer(1, 0, 0);
        a.addTicket(10, 0, 3); // centre 10 away: region reaches 7 -> inside view distance 8
        for (int i = 0; i < 100; i++) a.step();
        check(a.releases == 0 && a.violations == 0, "ticket whose region overlaps the player area is kept");
        // 2. forced chunk inside the region
        FakeWorld f = new FakeWorld(8, s, new ChunkTracker());
        f.addPlayer(1, 5000, 5000);
        f.addTicket(0, 0, 3);
        f.forced.add(ChunkPos.pack(0, 0));
        for (int i = 0; i < 100; i++) f.step();
        check(f.releases == 0, "force-loaded centre is never released");
        // 3. unsettled light/work blocks release, settled allows it
        FakeWorld u = new FakeWorld(8, s, new ChunkTracker());
        u.addPlayer(1, 5000, 5000);
        u.addTicket(0, 0, 3);
        u.settled = false;
        for (int i = 0; i < 100; i++) u.step();
        check(u.releases == 0 && u.tracker.snapshot().skippedUnsettled() > 0, "unsettled chunk is skipped");
        u.settled = true;
        for (int i = 0; i < 50; i++) u.step();
        check(u.releases == 1, "released once settled");
        // 4. delay is honoured
        Settings delayed = base().withDelayMs(1000);
        FakeWorld d = new FakeWorld(8, delayed, new ChunkTracker());
        d.addPlayer(1, 5000, 5000);
        d.addTicket(0, 0, 3);
        for (int i = 0; i < 19; i++) d.step();
        check(d.releases == 0, "no release before 1000 ms (20 ticks) of idleness");
        for (int i = 0; i < 20; i++) d.step();
        check(d.releases == 1, "released after the delay");
        // 5. two players far apart: ticket between them but away from both is released, those next to either stay
        FakeWorld m = new FakeWorld(8, s, new ChunkTracker());
        m.addPlayer(1, 0, 0);
        m.addPlayer(2, 1000, 0);
        m.addTicket(12, 0, 3);
        m.addTicket(990, 0, 3);
        m.addTicket(500, 0, 3);
        for (int i = 0; i < 100; i++) m.step();
        check(m.tickets.size() == 2 && m.tickets.containsKey(ChunkPos.pack(500, 0)) == false, "only the unattended ticket released");
        check(m.violations == 0, "multi-player: no violations");
        // 6. unknown unload / unknown load events are harmless
        ChunkTracker t = new ChunkTracker();
        t.onUnload(ChunkPos.pack(1, 1), 5);
        t.onLoad(ChunkPos.pack(1, 1), 5, s);
        t.onLoad(ChunkPos.pack(1, 1), 6, s);
        check(t.tracked() == 1, "duplicate load event does not duplicate state");
    }

    private static void disabledSwitch() {
        section("Master switch");
        Settings off = base().withEnabled(false);
        FakeWorld w = new FakeWorld(8, off, new ChunkTracker());
        w.addPlayer(1, 5000, 5000);
        w.addTicket(0, 0, 3);
        for (int i = 0; i < 300; i++) w.step();
        check(w.releases == 0, "disabled: WUC never releases anything");
        check(w.tracker.snapshot().loaded() > 0, "disabled: statistics still counted");
        w.s = base();
        for (int i = 0; i < 300; i++) w.step();
        check(w.releases == 1, "re-enabled at runtime: works without restart");
    }
}
