package io.github.codfish789.unilogin.core.protocol;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class NonceLedgerTest {
    private static byte[] nonce(int seed) {
        byte[] n = new byte[16];
        Arrays.fill(n, (byte) seed);
        return n;
    }

    @Test
    void nonceIsSingleUseAtomicConsume() {
        NonceLedger ledger = new NonceLedger();
        byte[] n1 = nonce(1);
        byte[] n2 = nonce(2);
        ledger.register(n1, 1000, 31000);
        assertEquals(NonceLedger.State.OK, ledger.checkAndConsume(n1, 1001, 61000));
        ledger.register(n2, 1002, 31002);
        assertEquals(NonceLedger.State.REPLAYED, ledger.checkAndConsume(n1, 1003, 61000));
        assertEquals(NonceLedger.State.REPLAYED, ledger.checkAndConsume(n1, 5000, 61000));
        // replay of the consumed nonce must not disturb the new current challenge
        assertTrue(ledger.isCurrent(n2, 5000));
        assertEquals(NonceLedger.State.OK, ledger.checkAndConsume(n2, 5000, 61000));
    }

    @Test
    void unknownNonceIsInvalidAndNotConsumed() {
        NonceLedger ledger = new NonceLedger();
        byte[] current = nonce(2);
        ledger.register(current, 1000, 31000);
        assertEquals(NonceLedger.State.INVALID, ledger.checkAndConsume(nonce(9), 1001, 61000));
        // current remains usable after an unknown-nonce attempt
        assertEquals(NonceLedger.State.OK, ledger.checkAndConsume(current, 1002, 61000));
    }

    @Test
    void expiryAndRotationClassification() {
        NonceLedger ledger = new NonceLedger();
        byte[] n1 = nonce(3);
        ledger.register(n1, 1000, 31000);
        assertEquals(NonceLedger.State.EXPIRED, ledger.checkAndConsume(n1, 31000, 61000));
        // boundary: now == expiresAt is expired
        assertEquals(NonceLedger.State.EXPIRED, ledger.checkAndConsume(n1, 30999 + 1, 61000));
        // auth deadline also expires even when challenge TTL is longer
        byte[] n2 = nonce(4);
        ledger.register(n2, 1000, 100000);
        assertEquals(NonceLedger.State.EXPIRED, ledger.checkAndConsume(n2, 61000, 61000));

        // rotation expires the previous current nonce immediately
        byte[] a = nonce(5);
        byte[] b = nonce(6);
        ledger.register(a, 2000, 32000);
        ledger.register(b, 3000, 33000);
        assertEquals(NonceLedger.State.EXPIRED, ledger.checkAndConsume(a, 3001, 61000));
        assertEquals(NonceLedger.State.OK, ledger.checkAndConsume(b, 3001, 61000));
        assertEquals(NonceLedger.State.REPLAYED, ledger.checkAndConsume(b, 3002, 61000));
    }

    @Test
    void repeatedRegistrationOfSameNonceAndClear() {
        NonceLedger ledger = new NonceLedger();
        byte[] n = nonce(7);
        ledger.register(n, 1000, 31000);
        ledger.register(n, 1001, 31001);
        assertTrue(ledger.hasCurrent());
        assertEquals(NonceLedger.State.OK, ledger.checkAndConsume(n, 1002, 61000));
        ledger.clear();
        assertEquals(0, ledger.size());
        assertFalse(ledger.hasCurrent());
        assertEquals(NonceLedger.State.INVALID, ledger.checkAndConsume(n, 1003, 61000));
    }

    @Test
    void ledgerIsBounded() {
        NonceLedger ledger = new NonceLedger();
        for (int i = 0; i < 200; i++) {
            byte[] n = new byte[16];
            n[0] = (byte) i;
            n[1] = (byte) (i >> 8);
            ledger.register(n, 1000 + i, 31000 + i);
        }
        assertTrue(ledger.size() <= 64, "ledger must stay bounded, was " + ledger.size());
    }
}
