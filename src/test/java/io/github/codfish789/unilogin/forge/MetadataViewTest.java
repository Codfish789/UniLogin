package io.github.codfish789.unilogin.forge;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetadataViewTest {
    @Test
    void clearOnlyDefinitionsKnownToThisConnection() {
        Object first = new Object();
        Object reconnect = new Object();
        String name = "shared";
        UUID bar = new UUID(1L, 2L);
        assertFalse(MetadataView.hasTeam(first, name));
        assertFalse(MetadataView.hasObjective(first, name));
        assertFalse(MetadataView.hasBoss(first, bar));
        MetadataView.team(first, name, true);
        MetadataView.objective(first, name, true);
        MetadataView.boss(first, bar, true);
        assertTrue(MetadataView.hasTeam(first, name));
        assertTrue(MetadataView.hasObjective(first, name));
        assertTrue(MetadataView.hasBoss(first, bar));
        assertFalse(MetadataView.hasTeam(reconnect, name));
        assertFalse(MetadataView.hasObjective(reconnect, name));
        assertFalse(MetadataView.hasBoss(reconnect, bar));
        MetadataView.team(first, name, false);
        assertFalse(MetadataView.hasTeam(first, name));
        assertTrue(MetadataView.hasObjective(first, name));
        MetadataView.objective(first, name, false);
        assertFalse(MetadataView.hasObjective(first, name));
        assertTrue(MetadataView.hasBoss(first, bar));
        MetadataView.boss(first, bar, false);
        assertFalse(MetadataView.hasBoss(first, bar));
    }
}
