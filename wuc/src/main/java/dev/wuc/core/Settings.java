package dev.wuc.core;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/** Immutable, validated configuration. Pure Java (no Minecraft types). */
public record Settings(
        boolean enabled,
        int unloadDelayMs,
        int scanBudgetMicros,
        int maxReleasesPerTick,
        int safetyMarginChunks,
        int dependencyRadius,
        int teleportJumpChunks,
        int teleportGraceTicks,
        int minLifetimeTicks,
        boolean thrashGuard,
        int thrashWindowTicks,
        int maxThrashLevel,
        Set<String> releasableTickets,
        boolean logReleases) {

    /** Ticket types that must never be released early, whatever the config says. */
    public static final Set<String> NEVER_RELEASE =
            Set.of("forced", "start", "player_loading", "player_simulation", "dragon", "unknown", "post_teleport");

    public static Settings defaults() {
        return new Settings(true, 0, 400, 32, 1, 1, 3, 100, 2, true, 200, 5, Set.of("portal"), false);
    }

    public Settings {
        unloadDelayMs = clamp(unloadDelayMs, 0, 60_000);
        scanBudgetMicros = clamp(scanBudgetMicros, 50, 5_000);
        maxReleasesPerTick = clamp(maxReleasesPerTick, 1, 4096);
        safetyMarginChunks = clamp(safetyMarginChunks, 0, 8);
        dependencyRadius = clamp(dependencyRadius, 0, 8);
        teleportJumpChunks = clamp(teleportJumpChunks, 1, 64);
        teleportGraceTicks = clamp(teleportGraceTicks, 0, 6000);
        minLifetimeTicks = clamp(minLifetimeTicks, 0, 1200);
        thrashWindowTicks = clamp(thrashWindowTicks, 20, 24_000);
        maxThrashLevel = clamp(maxThrashLevel, 1, 10);
        LinkedHashSet<String> clean = new LinkedHashSet<>();
        for (String s : releasableTickets) {
            String n = s.trim().toLowerCase(Locale.ROOT);
            if (!n.isEmpty() && !NEVER_RELEASE.contains(n)) clean.add(n);
        }
        releasableTickets = Collections.unmodifiableSet(clean);
    }

    /** Delay converted to server ticks (0 ms => 0 ticks => release as soon as the chunk is proven idle). */
    public int delayTicks() {
        return (unloadDelayMs + 49) / 50;
    }

    public Settings withEnabled(boolean v) {
        return new Settings(v, unloadDelayMs, scanBudgetMicros, maxReleasesPerTick, safetyMarginChunks,
                dependencyRadius, teleportJumpChunks, teleportGraceTicks, minLifetimeTicks, thrashGuard,
                thrashWindowTicks, maxThrashLevel, releasableTickets, logReleases);
    }

    public Settings withDelayMs(int ms) {
        return new Settings(enabled, ms, scanBudgetMicros, maxReleasesPerTick, safetyMarginChunks,
                dependencyRadius, teleportJumpChunks, teleportGraceTicks, minLifetimeTicks, thrashGuard,
                thrashWindowTicks, maxThrashLevel, releasableTickets, logReleases);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // ---------------------------------------------------------------- IO

    public static Settings load(Path file) {
        Properties p = new Properties();
        if (Files.isRegularFile(file)) {
            try (Reader r = Files.newBufferedReader(file)) {
                p.load(r);
            } catch (IOException | IllegalArgumentException e) {
                return defaults();
            }
        }
        return fromProperties(p);
    }

    public static Settings fromProperties(Properties p) {
        Settings d = defaults();
        return new Settings(
                bool(p, "enabled", d.enabled),
                num(p, "unloadDelayMs", d.unloadDelayMs),
                num(p, "scanBudgetMicros", d.scanBudgetMicros),
                num(p, "maxReleasesPerTick", d.maxReleasesPerTick),
                num(p, "safetyMarginChunks", d.safetyMarginChunks),
                num(p, "dependencyRadius", d.dependencyRadius),
                num(p, "teleportJumpChunks", d.teleportJumpChunks),
                num(p, "teleportGraceTicks", d.teleportGraceTicks),
                num(p, "minLifetimeTicks", d.minLifetimeTicks),
                bool(p, "thrashGuard", d.thrashGuard),
                num(p, "thrashWindowTicks", d.thrashWindowTicks),
                num(p, "maxThrashLevel", d.maxThrashLevel),
                set(p, "releasableTickets", d.releasableTickets),
                bool(p, "logReleases", d.logReleases));
    }

    public void save(Path file) throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        try (Writer w = Files.newBufferedWriter(file)) {
            w.write("# Without Unnecessary Chunks (WUC) configuration\n");
            w.write("# enabled: master switch\n");
            w.write("enabled=" + enabled + "\n");
            w.write("# unloadDelayMs: extra wait (ms) after a chunk is proven idle before WUC lets go of it. 0 = immediately.\n");
            w.write("unloadDelayMs=" + unloadDelayMs + "\n");
            w.write("# scanBudgetMicros: max CPU time per level per tick spent scanning (microseconds)\n");
            w.write("scanBudgetMicros=" + scanBudgetMicros + "\n");
            w.write("# maxReleasesPerTick: cap on early releases per level per tick (smooths unload bursts)\n");
            w.write("maxReleasesPerTick=" + maxReleasesPerTick + "\n");
            w.write("# safetyMarginChunks: extra ring around player view/simulation distance that is never touched\n");
            w.write("safetyMarginChunks=" + safetyMarginChunks + "\n");
            w.write("# dependencyRadius: neighbours (chunks) that must also be idle before releasing\n");
            w.write("dependencyRadius=" + dependencyRadius + "\n");
            w.write("# teleportJumpChunks / teleportGraceTicks: a jump larger than this protects the old area for N ticks\n");
            w.write("teleportJumpChunks=" + teleportJumpChunks + "\n");
            w.write("teleportGraceTicks=" + teleportGraceTicks + "\n");
            w.write("# minLifetimeTicks: a chunk must live at least this long before WUC may act on it\n");
            w.write("minLifetimeTicks=" + minLifetimeTicks + "\n");
            w.write("# thrashGuard: if a chunk released by WUC is reloaded within thrashWindowTicks, back off exponentially\n");
            w.write("thrashGuard=" + thrashGuard + "\n");
            w.write("thrashWindowTicks=" + thrashWindowTicks + "\n");
            w.write("maxThrashLevel=" + maxThrashLevel + "\n");
            w.write("# releasableTickets: comma separated vanilla ticket types WUC may drop early (never: "
                    + String.join(",", new java.util.TreeSet<>(NEVER_RELEASE)) + ")\n");
            w.write("releasableTickets=" + String.join(",", releasableTickets) + "\n");
            w.write("logReleases=" + logReleases + "\n");
        }
    }

    private static boolean bool(Properties p, String k, boolean d) {
        String v = p.getProperty(k);
        return v == null ? d : Boolean.parseBoolean(v.trim());
    }

    private static int num(Properties p, String k, int d) {
        String v = p.getProperty(k);
        if (v == null) return d;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return d;
        }
    }

    private static Set<String> set(Properties p, String k, Set<String> d) {
        String v = p.getProperty(k);
        if (v == null) return d;
        return new LinkedHashSet<>(Arrays.asList(v.split(",")));
    }
}
