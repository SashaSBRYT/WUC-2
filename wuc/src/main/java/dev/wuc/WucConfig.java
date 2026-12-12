package dev.wuc;

import dev.wuc.core.Settings;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.UnaryOperator;
import net.fabricmc.loader.api.FabricLoader;

/** Holds the live, immutable {@link Settings} snapshot (swapped atomically, safe to read from any thread). */
public final class WucConfig {
    private static volatile Settings current = Settings.defaults();

    private WucConfig() {}

    public static Settings get() {
        return current;
    }

    public static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("wuc.properties");
    }

    public static void reload() {
        current = Settings.load(file());
    }

    public static void loadOrCreate() {
        reload();
        if (!file().toFile().exists()) save();
    }

    public static void update(UnaryOperator<Settings> change) {
        current = change.apply(current);
        save();
    }

    private static void save() {
        try {
            current.save(file());
        } catch (IOException e) {
            WucMod.LOG.warn("Could not write {}: {}", file(), e.toString());
        }
    }
}
