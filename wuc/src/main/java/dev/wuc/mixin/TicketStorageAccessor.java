package dev.wuc.mixin;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.List;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read access to the per-chunk ticket lists of the vanilla ticket storage (invoker-free, no behaviour change). */
@Mixin(TicketStorage.class)
public interface TicketStorageAccessor {
    @Accessor("tickets")
    Long2ObjectOpenHashMap<List<Ticket>> wuc$tickets();
}
