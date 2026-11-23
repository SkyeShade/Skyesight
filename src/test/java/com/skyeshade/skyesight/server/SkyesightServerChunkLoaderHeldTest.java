package com.skyeshade.skyesight.server;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SkyesightServerChunkLoaderHeldTest {
    @Test void everythingNotRequestedOrInFlightIsHeld() {
        var requested = List.of(new ChunkPos(10, 10));
        var pending = Set.of(new ChunkPos(11, 10));
        var held = SkyesightServerChunkLoader.held(10, 10, 1, requested, pending);
        assertEquals(7, held.size());
        assertFalse(held.contains(new ChunkPos(10, 10)));
        assertFalse(held.contains(new ChunkPos(11, 10)));
        assertTrue(held.contains(new ChunkPos(9, 9)));
        assertTrue(held.stream().allMatch(p -> Math.abs(p.x - 10) <= 1 && Math.abs(p.z - 10) <= 1));
    }

    @Test void aClientThatKeptItsTerrainHoldsTheWholeSquare() {
        assertEquals(289, SkyesightServerChunkLoader.held(-3, 7, 8, List.of(), Set.of()).size());
    }
}
