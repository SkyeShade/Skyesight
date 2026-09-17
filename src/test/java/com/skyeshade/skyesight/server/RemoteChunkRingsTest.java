package com.skyeshade.skyesight.server;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class RemoteChunkRingsTest {
    @Test
    void centerThenRingsReachEntireConfiguredRangeWithoutDuplicates() {
        for (int radius : new int[]{0, 1, 8, 32, 128}) {
            var order = new RemoteChunkRings(-100, 250, radius);
            var seen = new HashSet<ChunkPos>();
            int lastRing = 0;
            assertEquals(new ChunkPos(-100, 250), order.next());
            seen.add(new ChunkPos(-100, 250));
            while (order.hasNext()) {
                var p = order.next();
                int ring = Math.max(Math.abs(p.x + 100), Math.abs(p.z - 250));
                assertTrue(ring >= lastRing);
                assertTrue(ring <= radius);
                assertTrue(seen.add(p));
                lastRing = ring;
            }
            assertEquals((2 * radius + 1) * (2 * radius + 1), seen.size());
            assertEquals(0, order.remaining());
        }
    }

    @Test
    void pathologicalRadiusFailsExplicitly() {
        assertThrows(IllegalArgumentException.class, () -> new RemoteChunkRings(0, 0, Integer.MAX_VALUE));
    }

    @Test
    void movedPriorityStartsAtCameraButStillCoversWarmWindow() {
        var cursor = new RemoteChunkRings(0, 0, 32, 16, -8);
        assertEquals(new ChunkPos(16, -8), cursor.next());
        var seen = new HashSet<ChunkPos>();
        seen.add(new ChunkPos(16, -8));
        while (cursor.hasNext()) {
            var p = cursor.next();
            assertTrue(Math.abs(p.x) <= 32 && Math.abs(p.z) <= 32);
            assertTrue(seen.add(p));
        }
        assertEquals(65 * 65, seen.size());
    }
}
