package dev.wuc.mc;

import dev.wuc.WucConfig;
import dev.wuc.core.ChunkTracker;
import dev.wuc.core.Stats;
import java.util.IdentityHashMap;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.server.level.ServerLevel;

/**
 * Wires the platform-independent {@link ChunkTracker} to Fabric events. All callbacks run on the server thread.
 * Uses only Fabric API events (no mixin) for tracking; the single mixin-backed operation is in {@link TicketSink}.
 */
public final class ServerBinding {
    private static final Map<ServerLevel, LevelContext> CONTEXTS = new IdentityHashMap<>();

    private ServerBinding() {}

    private static final class LevelContext {
        final ChunkTracker tracker = new ChunkTracker();
        final McWorldView view;
        final TicketSink sink;
        int tick;

        LevelContext(ServerLevel level) {
            this.view = new McWorldView(level);
            this.sink = new TicketSink(level);
        }
    }

    public static void register() {
        ServerWorldEvents.LOAD.register((server, level) -> CONTEXTS.put(level, new LevelContext(level)));

        ServerWorldEvents.UNLOAD.register((server, level) -> {
            LevelContext c = CONTEXTS.remove(level);
            if (c != null) c.tracker.clear();
        });

        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            for (LevelContext c : CONTEXTS.values()) c.tracker.clear();
            CONTEXTS.clear();
        });

        // NOTE: some Fabric API versions pass a third boolean ("newly generated"). See README "Things to verify".
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk, newlyGenerated) -> {
            LevelContext c = CONTEXTS.get(level);
            if (c != null) c.tracker.onLoad(chunk.getPos().toLong(), c.tick, WucConfig.get());
        });

        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            LevelContext c = CONTEXTS.get(level);
            if (c != null) c.tracker.onUnload(chunk.getPos().toLong(), c.tick);
        });

        ServerTickEvents.END_WORLD_TICK.register(level -> {
            LevelContext c = CONTEXTS.get(level);
            if (c == null) return;
            c.tick++;
            c.view.refresh();
            c.tracker.tick(c.view, c.sink, WucConfig.get(), c.tick);
        });
    }

    /** Aggregated statistics of all loaded dimensions. */
    public static Stats.Snapshot snapshot() {
        Stats.Snapshot total = Stats.Snapshot.empty();
        for (LevelContext c : CONTEXTS.values()) total = total.plus(c.tracker.snapshot());
        return total;
    }

    public static String perLevelReport() {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<ServerLevel, LevelContext> e : CONTEXTS.entrySet()) {
            sb.append(e.getValue().tracker.snapshot().format(e.getKey().dimension().toString())).append('\n');
        }
        return sb.toString().trim();
    }
}
