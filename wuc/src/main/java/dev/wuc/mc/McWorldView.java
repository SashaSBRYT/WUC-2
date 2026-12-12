package dev.wuc.mc;

import dev.wuc.core.ChunkPos;
import dev.wuc.core.WorldView;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.chunk.ChunkAccess;

/** {@link WorldView} over a live {@link ServerLevel}. Refreshed once per tick; main thread only. */
final class McWorldView implements WorldView {
    private final ServerLevel level;
    private List<ServerPlayer> players = List.of();
    private LongSet forced;
    private int watch = 10;

    McWorldView(ServerLevel level) {
        this.level = level;
    }

    void refresh() {
        players = level.players();
        PlayerList list = level.getServer().getPlayerList();
        watch = Math.max(list.getViewDistance(), list.getSimulationDistance());
        forced = level.getForceLoadedChunks(); // live set; one lookup per tick instead of one per chunk
    }

    @Override public int playerCount() { return players.size(); }
    @Override public int playerId(int i) { return players.get(i).getId(); }
    @Override public int playerChunkX(int i) { return players.get(i).getBlockX() >> 4; }
    @Override public int playerChunkZ(int i) { return players.get(i).getBlockZ() >> 4; }
    @Override public int watchRadius() { return watch; }

    @Override
    public boolean isForced(int cx, int cz) {
        return forced != null && forced.contains(ChunkPos.pack(cx, cz));
    }

    @Override
    public boolean isSettled(int cx, int cz) {
        ChunkAccess chunk = level.getChunkSource().getChunkNow(cx, cz);
        return chunk == null || chunk.isLightCorrect();
    }
}
