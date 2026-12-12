package dev.wuc.core;

/** Same packing as net.minecraft.world.level.ChunkPos#asLong (x in the low 32 bits, z in the high 32 bits). */
public final class ChunkPos {
    private ChunkPos() {}

    public static long pack(int x, int z) {
        return ((long) x & 0xFFFFFFFFL) | (((long) z & 0xFFFFFFFFL) << 32);
    }

    public static int x(long p) {
        return (int) p;
    }

    public static int z(long p) {
        return (int) (p >>> 32);
    }
}
