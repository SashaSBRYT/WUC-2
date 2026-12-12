package dev.wuc.mc;

import dev.wuc.WucConfig;
import dev.wuc.WucMod;
import dev.wuc.core.Settings;
import dev.wuc.core.UnloadSink;
import dev.wuc.mixin.ServerChunkCacheAccessor;
import dev.wuc.mixin.TicketStorageAccessor;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ChunkLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketStorage;

/**
 * The only place where WUC changes anything: removes vanilla chunk tickets (by default only {@code portal}) whose
 * whole area is idle. Vanilla then unloads the chunks itself via the normal pipeline (save, block entities,
 * entities, light). Chunk data is never touched directly.
 */
final class TicketSink implements UnloadSink {
    private final ServerLevel level;
    private TicketStorage storage;

    TicketSink(ServerLevel level) {
        this.level = level;
    }

    private TicketStorage storage() {
        if (storage == null) storage = ((ServerChunkCacheAccessor) level.getChunkSource()).wuc$ticketStorage();
        return storage;
    }

    @Override
    public int releaseAt(long pos, RegionGuard guard) {
        Settings cfg = WucConfig.get();
        TicketStorage st = storage();
        if (st == null) return NONE;
        Long2ObjectOpenHashMap<List<Ticket>> all = ((TicketStorageAccessor) st).wuc$tickets();
        List<Ticket> here = all.get(pos);
        if (here == null || here.isEmpty()) return NONE;

        boolean releasableSeen = false;
        int best = NONE;
        List<Ticket> doomed = null;
        for (Ticket t : here) {
            var id = BuiltInRegistries.TICKET_TYPE.getKey(t.getType());
            if (id == null || !cfg.releasableTickets().contains(id.getPath())) continue;
            releasableSeen = true;
            // conservative radius: everything the ticket could still keep above the "unloaded" level
            int radius = Math.max(0, ChunkLevel.MAX_LEVEL - t.getTicketLevel());
            if (guard.isRegionIdle(pos, radius)) {
                if (doomed == null) doomed = new ArrayList<>(2);
                doomed.add(t);
                best = Math.max(best, radius);
            }
        }
        if (!releasableSeen) return NONE;
        if (doomed == null) return BUSY;
        for (Ticket t : doomed) st.removeTicket(pos, t); // copy first: never mutate the list we iterate
        if (cfg.logReleases()) WucMod.LOG.info("Released {} ticket(s) at chunk {}", doomed.size(), pos);
        return best;
    }
}
