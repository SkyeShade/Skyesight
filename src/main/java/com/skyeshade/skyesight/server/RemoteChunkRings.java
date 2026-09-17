package com.skyeshade.skyesight.server;

import net.minecraft.world.level.ChunkPos;

import java.util.Iterator;
import java.util.NoSuchElementException;

/**
 * Constant-memory center-first square rings. Resetting retires obsolete pending demand.
 */
final class RemoteChunkRings implements Iterator<ChunkPos> {
    private final int x, z, count, targetX, targetZ, radius;
    private int index, ring = 1, offset;
    private boolean center = true;

    RemoteChunkRings(int x, int z, int radius) {
        this(x, z, radius, x, z);
    }

    RemoteChunkRings(int targetX, int targetZ, int radius, int priorityX, int priorityZ) {
        // One extra ring is reserved for the simulation ticket's pathfinding support.
        if (radius < 0 || radius > 129) throw new IllegalArgumentException("Radius must be 0..129");
        this.targetX = targetX;
        this.targetZ = targetZ;
        this.radius = radius;
        x = Math.max(targetX - radius, Math.min(targetX + radius, priorityX));
        z = Math.max(targetZ - radius, Math.min(targetZ + radius, priorityZ));
        count = (2 * radius + 1) * (2 * radius + 1);
    }

    public boolean hasNext() {
        return index < count;
    }

    int remaining() {
        return count - index;
    }

    int size() { return count; }

    public ChunkPos next() {
        if (!hasNext()) throw new NoSuchElementException();
        if (center) {
            center = false;
            index++;
            return new ChunkPos(x, z);
        }
        while (true) {
            int side = offset / (2 * ring), along = offset % (2 * ring);
            var result = switch (side) {
                case 0 -> new ChunkPos(x - ring + along, z - ring);
                case 1 -> new ChunkPos(x + ring, z - ring + along);
                case 2 -> new ChunkPos(x + ring - along, z + ring);
                default -> new ChunkPos(x - ring, z + ring - along);
            };
            if (++offset == 8 * ring) {
                offset = 0;
                ring++;
            }
            if (Math.abs(result.x - targetX) <= radius && Math.abs(result.z - targetZ) <= radius) {
                index++;
                return result;
            }
        }
    }
}
