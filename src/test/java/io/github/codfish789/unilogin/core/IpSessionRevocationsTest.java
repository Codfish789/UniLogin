package io.github.codfish789.unilogin.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IpSessionRevocationsTest {
    @Test
    void failedOrPendingLogoutBlocksOnlyTheRevokedAccountAndGeneration() {
        IpSessionRevocations gate = new IpSessionRevocations();
        gate.revoke(8, 2, 300, 100);
        assertTrue(gate.blocks(8, 2, 101));
        assertFalse(gate.blocks(7, 2, 101));
        assertFalse(gate.blocks(8, 3, 102));
        gate.revoke(8, 4, 400, 103);
        gate.committed(8, 2);
        assertTrue(gate.blocks(8, 4, 104));
        gate.committed(8, 4);
        assertFalse(gate.blocks(8, 4, 105));
    }

    @Test
    void rejectedWriteExpiresAtTheOriginalSessionDeadline() {
        IpSessionRevocations gate = new IpSessionRevocations();
        gate.revoke(8, 1, 200, 100);
        assertTrue(gate.blocks(8, 1, 199));
        assertFalse(gate.blocks(8, 1, 200));
        gate.revoke(8, 2, 250, 251);
        assertFalse(gate.blocks(8, 2, 251));
    }
}
