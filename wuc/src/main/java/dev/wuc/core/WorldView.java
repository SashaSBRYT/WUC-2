package dev.wuc.core;

/** Read-only view of one dimension, implemented by the Minecraft binding (and by a fake world in tests). */
public interface WorldView {
    int playerCount();

    /** Stable id of the i-th player (entity id). */
    int playerId(int i);

    int playerChunkX(int i);

    int playerChunkZ(int i);

    /** max(view distance, simulation distance) in chunks. */
    int watchRadius();

    /** True if the chunk is force-loaded (/forceload). */
    boolean isForced(int cx, int cz);

    /** True when the chunk has no pending work that makes dropping tickets around it unsafe (e.g. light not settled). */
    boolean isSettled(int cx, int cz);
}
