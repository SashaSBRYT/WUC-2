package dev.wuc.mixin;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.TicketStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ServerChunkCache.class)
public interface ServerChunkCacheAccessor {
    @Accessor("ticketStorage")
    TicketStorage wuc$ticketStorage();
}
