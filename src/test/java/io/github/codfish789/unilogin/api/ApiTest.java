package io.github.codfish789.unilogin.api;

import io.github.codfish789.unilogin.api.event.UniLoginAuthSuccessEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEvent;
import io.github.codfish789.unilogin.api.event.UniLoginPreAuthEvent;
import io.github.codfish789.unilogin.api.spi.PremiumStatus;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.core.ApiRegistry;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Public API facade tests: signatures, queries, listeners, cancellation and SPI rules. */
public class ApiTest {

    private static final UUID ID = UUID.fromString("11111111-2222-4333-8444-555555555555");
    private static final UUID OFFLINE_ID = UUID.nameUUIDFromBytes(("OfflinePlayer:Steve").getBytes(StandardCharsets.UTF_8));

    private static final class FakeBackend implements ApiRegistry.Backend {
        boolean throwIllegalState;

        @Override
        public boolean isAuthenticated(UUID playerId) {
            return ID.equals(playerId);
        }

        @Override
        public boolean isAuthenticatedByName(String usernameLower) {
            return "steve".equals(usernameLower);
        }

        @Override
        public boolean isRegistered(String usernameLower) {
            if (throwIllegalState) {
                throw new IllegalStateException("server thread");
            }
            return "steve".equals(usernameLower);
        }

        @Override
        public CompletableFuture<Boolean> isRegisteredAsync(String usernameLower) {
            return CompletableFuture.completedFuture("steve".equals(usernameLower));
        }

        @Override
        public AuthSource getAuthSource(UUID playerId) {
            return ID.equals(playerId) ? AuthSource.OFFLINE : AuthSource.UNKNOWN;
        }

        @Override
        public AuthState getAuthState(UUID playerId) {
            return ID.equals(playerId) ? AuthState.AUTHENTICATED : AuthState.UNAUTHENTICATED;
        }

        @Override
        public UUID getPlayerUuid(String username) {
            return "Steve".equals(username) ? ID : null;
        }
    }

    private FakeBackend backend;

    @Before
    public void setUp() {
        ApiRegistry.resetForTests();
        ApiRegistry.uninstall();
        backend = new FakeBackend();
    }

    @After
    public void tearDown() {
        ApiRegistry.uninstall();
        ApiRegistry.resetForTests();
    }

    @Test
    public void apiVersionAvailableBeforeInitAndQueriesThrowBeforeInit() {
        assertEquals("1.0.0", UniLoginAPI.getApiVersion());
        try {
            UniLoginAPI.isAuthenticated(ID);
            fail("uninitialized API returned a value");
        } catch (UniLoginApiException expected) {
            // expected
        }
        CompletableFuture<Boolean> f = UniLoginAPI.isRegisteredAsync("Steve");
        assertTrue(f.isCompletedExceptionally());
        try {
            UniLoginAPI.addEventListener(null);
            fail("null listener accepted");
        } catch (NullPointerException expected) {
            // expected
        }
    }

    @Test
    public void queriesFollowContract() {
        ApiRegistry.install(backend);
        assertTrue(UniLoginAPI.isAuthenticated(ID));
        assertFalse(UniLoginAPI.isAuthenticated(OFFLINE_ID));
        assertTrue(UniLoginAPI.isAuthenticatedByName("STEVE"));
        assertTrue(UniLoginAPI.isAuthenticatedByName("steve"));
        assertFalse(UniLoginAPI.isAuthenticatedByName("alex"));
        assertEquals(AuthState.AUTHENTICATED, UniLoginAPI.getAuthState(ID));
        assertEquals(AuthState.UNAUTHENTICATED, UniLoginAPI.getAuthState(OFFLINE_ID));
        assertEquals(AuthSource.OFFLINE, UniLoginAPI.getAuthSource(ID));
        assertEquals(AuthSource.UNKNOWN, UniLoginAPI.getAuthSource(OFFLINE_ID));
        assertTrue(UniLoginAPI.isRegistered("Steve"));
        assertFalse(UniLoginAPI.isRegistered("alex"));
        assertFalse(UniLoginAPI.isRegistered(""));
        assertFalse(UniLoginAPI.isRegistered("bad\u0001name"));
        try {
            assertEquals(Boolean.TRUE, UniLoginAPI.isRegisteredAsync("Steve").get());
            assertEquals(Boolean.FALSE, UniLoginAPI.isRegisteredAsync("alex").get());
            assertEquals(Boolean.FALSE, UniLoginAPI.isRegisteredAsync("").get());
        } catch (Exception e) {
            fail("async query failed: " + e);
        }
        backend.throwIllegalState = true;
        try {
            UniLoginAPI.isRegistered("Steve");
            fail("main-thread guard missing");
        } catch (IllegalStateException expected) {
            // expected
        }
        // online UUID vs offline derivation
        assertEquals(ID, UniLoginAPI.getPlayerUuid("Steve"));
        assertEquals(UUID.nameUUIDFromBytes(("OfflinePlayer:Alex").getBytes(StandardCharsets.UTF_8)),
                UniLoginAPI.getPlayerUuid("Alex"));
        assertNull(UniLoginAPI.getPlayerUuid(""));
        assertNull(UniLoginAPI.getPlayerUuid("bad\u0000name"));
        try {
            UniLoginAPI.isAuthenticated(null);
            fail("null UUID accepted");
        } catch (NullPointerException expected) {
            // expected
        }
    }

    @Test
    public void listenersAreOrderedIdempotentIsolatedAndPreAuthCancellable() {
        ApiRegistry.install(backend);
        final java.util.List<String> order = new java.util.ArrayList<String>();
        io.github.codfish789.unilogin.api.event.UniLoginEventListener a = new io.github.codfish789.unilogin.api.event.UniLoginEventListener() {
            @Override
            public void onUniLoginEvent(UniLoginEvent event) {
                order.add("a");
            }
        };
        io.github.codfish789.unilogin.api.event.UniLoginEventListener bad = new io.github.codfish789.unilogin.api.event.UniLoginEventListener() {
            @Override
            public void onUniLoginEvent(UniLoginEvent event) {
                order.add("bad");
                throw new RuntimeException("listener failure");
            }
        };
        io.github.codfish789.unilogin.api.event.UniLoginEventListener b = new io.github.codfish789.unilogin.api.event.UniLoginEventListener() {
            @Override
            public void onUniLoginEvent(UniLoginEvent event) {
                order.add("b");
            }
        };
        UniLoginAPI.addEventListener(a);
        UniLoginAPI.addEventListener(a); // idempotent
        assertEquals(1, ApiRegistry.listenerCount());
        UniLoginAPI.addEventListener(bad);
        UniLoginAPI.addEventListener(b);
        assertEquals(3, ApiRegistry.dispatch(new UniLoginAuthSuccessEvent(System.currentTimeMillis(), ID,
                "Steve", AuthSource.OFFLINE, AuthMethod.PASSWORD)));
        assertEquals("a,bad,b", join(order));
        assertEquals(3, ApiRegistry.dispatch(new UniLoginAuthSuccessEvent(System.currentTimeMillis(), ID,
                "Steve", AuthSource.OFFLINE, AuthMethod.PASSWORD)));
        assertEquals("a,bad,b,a,bad,b", join(order));
        UniLoginAPI.removeEventListener(bad);
        assertEquals(2, ApiRegistry.listenerCount());
        UniLoginAPI.removeEventListener(bad); // no-op
        assertEquals(2, ApiRegistry.listenerCount());
    }

    private static String join(java.util.List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(s);
        }
        return sb.toString();
    }

    @Test
    public void preAuthCancellationAndSpiRegistration() {
        ApiRegistry.install(backend);
        final AtomicInteger afterCancel = new AtomicInteger();
        io.github.codfish789.unilogin.api.event.UniLoginEventListener first = new io.github.codfish789.unilogin.api.event.UniLoginEventListener() {
            @Override
            public void onUniLoginEvent(UniLoginEvent event) {
                if (event instanceof UniLoginPreAuthEvent) {
                    ((UniLoginPreAuthEvent) event).setCancelled(true);
                    ((UniLoginPreAuthEvent) event).setCancelled(false); // cannot be undone
                }
            }
        };
        io.github.codfish789.unilogin.api.event.UniLoginEventListener second = new io.github.codfish789.unilogin.api.event.UniLoginEventListener() {
            @Override
            public void onUniLoginEvent(UniLoginEvent event) {
                if (event instanceof UniLoginPreAuthEvent) {
                    afterCancel.incrementAndGet();
                }
            }
        };
        UniLoginAPI.addEventListener(first);
        UniLoginAPI.addEventListener(second);
        UniLoginPreAuthEvent ev = new UniLoginPreAuthEvent(System.currentTimeMillis(), ID, "Steve",
                AuthSource.OFFLINE, AuthMethod.PASSWORD, false);
        assertTrue(ApiRegistry.dispatchPreAuth(ev));
        assertTrue(ev.isCancelled());
        assertEquals(0, afterCancel.get());
        // success events are delivered to all listeners; exceptions are isolated
        UniLoginAPI.addEventListener(new io.github.codfish789.unilogin.api.event.UniLoginEventListener() {
            @Override
            public void onUniLoginEvent(UniLoginEvent event) {
                throw new RuntimeException("boom");
            }
        });
        assertEquals(3, ApiRegistry.dispatch(new UniLoginAuthSuccessEvent(System.currentTimeMillis(), ID,
                "Steve", AuthSource.OFFLINE, AuthMethod.PASSWORD)));
        // SPI validation
        try {
            UniLoginAPI.registerPremiumVerifier(new PremiumVerifier() {
                @Override
                public String id() {
                    return "Bad ID!";
                }

                @Override
                public PremiumStatus getStatus(UUID playerId, String username) {
                    return PremiumStatus.UNKNOWN;
                }
            });
            fail("invalid verifier id accepted");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        PremiumVerifier ok = new PremiumVerifier() {
            @Override
            public String id() {
                return "test-provider";
            }

            @Override
            public PremiumStatus getStatus(UUID playerId, String username) {
                return PremiumStatus.PREMIUM_VERIFIED;
            }
        };
        UniLoginAPI.registerPremiumVerifier(ok);
        assertEquals(1, ApiRegistry.verifierSnapshot().size());
        assertTrue(ApiRegistry.verifierSnapshot().get(0).getStatus(ID, "Steve").isPremium());
        UniLoginAPI.unregisterPremiumVerifier("test-provider");
        assertEquals(0, ApiRegistry.verifierSnapshot().size());
        assertTrue(PremiumStatus.OFFLINE_FALLBACK.isOffline());
        assertFalse(PremiumStatus.UNKNOWN.isPremium());
    }
}
