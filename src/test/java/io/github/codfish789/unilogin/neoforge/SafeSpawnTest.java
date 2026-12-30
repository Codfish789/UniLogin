package io.github.codfish789.unilogin.neoforge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SafeSpawnTest {
    @Test void usesSpawnFirstAndStopsAtTheFirstSafeRing() {
        List<Integer> rings = new ArrayList<>();
        String found = SpawnSearch.find(-35, 18, (x, z) -> {
            int ring = Math.max(Math.abs(x + 35), Math.abs(z - 18));
            rings.add(ring);
            return ring == 2 ? "ready" : null;
        });
        assertEquals("ready", found);
        assertEquals(List.of(0, 1, 1, 1, 1, 1, 1, 1, 1, 2), rings);
    }

    @Test void refusesUnsafeTerrainWithoutAnUnboundedSearch() {
        var visited = new HashSet<String>();
        Object result = SpawnSearch.find(-3, -18, (x, z) -> {
            assertTrue(Math.abs(x + 3) <= 4 && Math.abs(z + 18) <= 4);
            assertTrue(visited.add(x + "," + z));
            return null;
        });
        assertNull(result);
        assertEquals(81, visited.size());
    }
}
