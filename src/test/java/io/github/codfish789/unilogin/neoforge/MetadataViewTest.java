package io.github.codfish789.unilogin.neoforge;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MetadataViewTest {
    @Test void clearingOnlyAppliesToDefinitionsActuallySentToThisConnection() {
        Object a = new Object();
        Object b = new Object();
        assertFalse(MetadataView.hasDefinitions(a));
        assertFalse(MetadataView.hasTeam(a, "red"));
        MetadataView.team(a, "red", true);
        assertTrue(MetadataView.hasDefinitions(a));
        MetadataView.objective(a, "red", true);
        assertFalse(MetadataView.hasTeam(b, "red"));
        assertFalse(MetadataView.hasObjective(b, "red"));
        assertTrue(MetadataView.hasTeam(a, "red"));
        assertTrue(MetadataView.hasObjective(a, "red"));
        MetadataView.team(a, "red", false);
        assertFalse(MetadataView.hasTeam(a, "red"));
        assertTrue(MetadataView.hasObjective(a, "red"));
        MetadataView.objective(a, "red", false);
        assertFalse(MetadataView.hasObjective(a, "red"));
        assertFalse(MetadataView.hasDefinitions(a));
    }
}
