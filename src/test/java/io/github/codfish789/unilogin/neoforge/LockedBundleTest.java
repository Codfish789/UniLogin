package io.github.codfish789.unilogin.neoforge;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LockedBundleTest {
    @Test
    void keepInitializationPacketsAndOnlyRebuildChangedBundles() {
        List<String> init = List.of("chunk", "position");
        assertSame(init, LockedPacketFilter.BundleContents.filter(init, init, child -> child, List::copyOf));
        assertNull(LockedPacketFilter.BundleContents.filter(init, init, child -> null, List::copyOf));
        List<String> mixed = List.of("chunk", "team", "players", "position");
        List<String> result = LockedPacketFilter.BundleContents.filter(mixed, mixed,
                child -> "team".equals(child) ? null : "players".equals(child) ? "self" : child, List::copyOf);
        assertEquals(List.of("chunk", "self", "position"), result);
        assertEquals(4, mixed.size());
    }

    @Test
    void serverSendAppliesTheSamePolicyToBundleChildren() throws Exception {
        Path root = Path.of("src/main/java/io/github/codfish789/unilogin/neoforge");
        String hook = Files.readString(root.resolve("mixin/ServerCommonPacketListenerMixin.java"));
        assertTrue(hook.contains("LockedPacketFilter.filterLockedInfo(packet, player)"));
        assertTrue(hook.contains("(filtered, callbacks)"));
        String filter = Files.readString(root.resolve("LockedPacketFilter.java"));
        assertTrue(filter.contains("depth >= MAX_BUNDLE_DEPTH"));
        assertTrue(filter.contains("filterLockedInfo(child, player, depth + 1)"));
        assertTrue(filter.contains("LOCKED_INFO_DROP.contains(packet.getClass())"));
        assertTrue(filter.contains("isOtherPlayerJoinLeaveMessage(message)"));
    }
}
