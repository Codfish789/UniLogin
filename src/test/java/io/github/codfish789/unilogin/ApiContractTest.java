package io.github.codfish789.unilogin;

import io.github.codfish789.unilogin.api.AuthFailureReason;
import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.LogoutReason;
import io.github.codfish789.unilogin.api.RegistrationTrigger;
import io.github.codfish789.unilogin.api.UniLoginAPI;
import io.github.codfish789.unilogin.api.UniLoginApiException;
import io.github.codfish789.unilogin.api.event.UniLoginAuthFailureEvent;
import io.github.codfish789.unilogin.api.event.UniLoginAuthSuccessEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEventListener;
import io.github.codfish789.unilogin.api.event.UniLoginLogoutEvent;
import io.github.codfish789.unilogin.api.event.UniLoginPreAuthEvent;
import io.github.codfish789.unilogin.api.event.UniLoginRegisterEvent;
import io.github.codfish789.unilogin.api.spi.PremiumStatus;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import io.github.codfish789.unilogin.core.ApiBridge;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** API.md contract checks: exact surface, before-init behaviour, events, listener rules, SPI. */
class ApiContractTest {
    @AfterEach
    void cleanup() {
        ApiBridge.uninstall();
        ApiBridge.resetRegistries();
    }

    @Test
    void apiVersionIsAlwaysAvailable() {
        assertEquals("1.0.0", UniLoginAPI.getApiVersion());
        assertThrows(UniLoginApiException.class, () -> UniLoginAPI.getAuthState(UUID.randomUUID()));
        assertThrows(UniLoginApiException.class, () -> UniLoginAPI.isAuthenticated(UUID.randomUUID()));
        assertThrows(UniLoginApiException.class, () -> UniLoginAPI.addEventListener(e -> { }));
        assertThrows(UniLoginApiException.class, () -> UniLoginAPI.isRegistered("Steve"));
    }

    @Test
    void nullArgumentsThrowNpeEvenBeforeInit() {
        assertThrows(NullPointerException.class, () -> UniLoginAPI.isAuthenticated(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.isAuthenticatedByName(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.isRegistered(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.isRegisteredAsync(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.getAuthSource(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.getAuthState(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.getPlayerUuid(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.addEventListener(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.removeEventListener(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.registerPremiumVerifier(null));
        assertThrows(NullPointerException.class, () -> UniLoginAPI.unregisterPremiumVerifier(null));
    }

    @Test
    void publicSurfaceMatchesContractAndHasNoPlatformTypes() {
        Set<String> expected = new HashSet<>(Arrays.asList("getApiVersion", "isAuthenticated", "isAuthenticatedByName",
                "isRegistered", "isRegisteredAsync", "getAuthSource", "getAuthState", "getPlayerUuid",
                "addEventListener", "removeEventListener", "registerPremiumVerifier", "unregisterPremiumVerifier"));
        Set<String> actual = new HashSet<>();
        for (Method m : UniLoginAPI.class.getDeclaredMethods()) {
            if (m.isSynthetic() || !Modifier.isPublic(m.getModifiers())) {
                continue;
            }
            assertTrue(Modifier.isStatic(m.getModifiers()) && Modifier.isPublic(m.getModifiers()), m.getName());
            actual.add(m.getName());
            assertPlatformFree(m.getGenericReturnType());
            for (Type t : m.getGenericParameterTypes()) {
                assertPlatformFree(t);
            }
        }
        assertEquals(expected, actual);
        assertTrue(Modifier.isFinal(UniLoginAPI.class.getModifiers()));
        assertEquals(12, Arrays.stream(UniLoginAPI.class.getDeclaredMethods()).filter(m -> Modifier.isPublic(m.getModifiers()) && !m.isSynthetic()).count());
        // enums
        assertEquals(List.of("OFFLINE", "PREMIUM_VERIFIED", "UNKNOWN"), names(AuthSource.values()));
        assertEquals(List.of("UNAUTHENTICATED", "AUTHENTICATING", "AUTHENTICATED", "EXEMPT"), names(AuthState.values()));
        assertEquals(List.of("PASSWORD", "PREMIUM_AUTO", "IP_SESSION", "FORCE_LOGIN"), names(AuthMethod.values()));
        assertEquals(List.of("COMMAND_LOGOUT", "SELF_UNREGISTER", "ADMIN_RESET", "ADMIN_PASSWORD_CHANGE"), names(LogoutReason.values()));
        assertEquals(List.of("SELF_REGISTER", "ADMIN_REGISTER", "PREMIUM_AUTO_PROVISION"), names(RegistrationTrigger.values()));
        assertEquals(List.of("PREMIUM_VERIFIED", "ONLINE_MODE", "OFFLINE_FALLBACK", "UNKNOWN"), names(PremiumStatus.values()));
        for (AuthMethod m : AuthMethod.values()) {
            assertEquals(new HashSet<>(Arrays.asList(1, 2, 3, 4)), Set.of(AuthMethod.PASSWORD.getProtocolValue(), AuthMethod.PREMIUM_AUTO.getProtocolValue(), AuthMethod.IP_SESSION.getProtocolValue(), AuthMethod.FORCE_LOGIN.getProtocolValue()));
        }
        assertTrue(PremiumStatus.PREMIUM_VERIFIED.isPremium());
        assertTrue(PremiumStatus.ONLINE_MODE.isPremium());
        assertFalse(PremiumStatus.OFFLINE_FALLBACK.isPremium());
        assertFalse(PremiumStatus.UNKNOWN.isPremium());
        assertTrue(PremiumStatus.OFFLINE_FALLBACK.isOffline());
        assertFalse(PremiumStatus.UNKNOWN.isOffline());
        // failure reasons include the mapped categories
        Set<String> reasons = new HashSet<>(names(AuthFailureReason.values()));
        assertTrue(reasons.containsAll(List.of("INVALID_PASSWORD", "NOT_REGISTERED", "PASSWORD_POLICY", "RATE_LIMITED",
                "IN_FLIGHT", "SERVER_BUSY", "ACCOUNT_TEMP_BANNED", "IP_TEMP_BANNED", "IDENTITY_CONFLICT",
                "PREMIUM_BOUND_OFFLINE", "STORAGE_UNAVAILABLE", "PREAUTH_DENIED", "RESTORE_FAILED", "TIMEOUT", "OTHER")));
        // event class final + getters
        for (Class<?> c : new Class<?>[]{UniLoginPreAuthEvent.class, UniLoginAuthSuccessEvent.class, UniLoginAuthFailureEvent.class,
                UniLoginRegisterEvent.class, UniLoginLogoutEvent.class}) {
            assertTrue(Modifier.isFinal(c.getModifiers()), c.getSimpleName());
            assertTrue(UniLoginEvent.class.isAssignableFrom(c));
        }
        assertTrue(Modifier.isAbstract(UniLoginEvent.class.getModifiers()));
        assertTrue(Arrays.stream(UniLoginEventListener.class.getDeclaredMethods()).anyMatch(m -> m.getName().equals("onUniLoginEvent")));
        assertTrue(UniLoginEventListener.class.isAnnotationPresent(FunctionalInterface.class));
    }

    private static void assertPlatformFree(Type t) {
        if (t instanceof ParameterizedType pt) {
            for (Type a : pt.getActualTypeArguments()) {
                assertPlatformFree(a);
            }
            assertPlatformFreeName(pt.getRawType().getTypeName());
        } else {
            assertPlatformFreeName(t.getTypeName());
        }
    }

    private static void assertPlatformFreeName(String name) {
        assertFalse(name.startsWith("net.minecraft"), name);
        assertFalse(name.startsWith("net.minecraftforge"), name);
        assertFalse(name.startsWith("net.neoforged"), name);
        assertFalse(name.startsWith("com.mojang"), name);
        assertFalse(name.startsWith("io.github.codfish789.unilogin.core"), name);
    }

    private static List<String> names(Enum<?>[] values) {
        List<String> out = new ArrayList<>();
        for (Enum<?> e : values) {
            out.add(e.name());
        }
        return out;
    }

    /** Minimal fake backend to exercise the API bridge, listener registry and SPI validation. */
    static final class FakeBackend implements ApiBridge.Backend {
        boolean serverThread;
        final Set<UUID> authed = new HashSet<>();
        final Set<String> authedNames = new HashSet<>();
        final Set<String> registered = new HashSet<>();
        final AtomicInteger asyncCalls = new AtomicInteger();
        final AtomicInteger registerVerifierCalls = new AtomicInteger();
        final AtomicInteger unregisterVerifierCalls = new AtomicInteger();

        @Override
        public boolean isAuthenticated(UUID playerId) {
            return authed.contains(playerId);
        }

        @Override
        public boolean isAuthenticatedByName(String usernameLower) {
            return authedNames.contains(usernameLower);
        }

        @Override
        public boolean isRegistered(String usernameLower) {
            return registered.contains(usernameLower);
        }

        @Override
        public CompletableFuture<Boolean> isRegisteredAsync(String usernameLower) {
            asyncCalls.incrementAndGet();
            return CompletableFuture.completedFuture(registered.contains(usernameLower));
        }

        @Override
        public AuthSource getAuthSource(UUID playerId) {
            return AuthSource.PREMIUM_VERIFIED;
        }

        @Override
        public AuthState getAuthState(UUID playerId) {
            return authed.contains(playerId) ? AuthState.AUTHENTICATED : AuthState.UNAUTHENTICATED;
        }

        @Override
        public UUID getPlayerUuid(String username) {
            return UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        @Override
        public boolean isServerThread() {
            return serverThread;
        }

        @Override
        public void registerPremiumVerifier(PremiumVerifier verifier) {
            registerVerifierCalls.incrementAndGet();
        }

        @Override
        public void unregisterPremiumVerifier(String providerId) {
            unregisterVerifierCalls.incrementAndGet();
        }
    }

    @Test
    void apiDelegatesToBackendWithValidationAndThreadCheck() {
        FakeBackend fake = new FakeBackend();
        ApiBridge.install(fake);
        UUID id = UUID.randomUUID();
        fake.authed.add(id);
        fake.authedNames.add("steve");
        fake.registered.add("steve");
        assertTrue(UniLoginAPI.isAuthenticated(id));
        assertFalse(UniLoginAPI.isAuthenticated(UUID.randomUUID()));
        assertTrue(UniLoginAPI.isAuthenticatedByName("Steve"));
        assertTrue(UniLoginAPI.isAuthenticatedByName("STEVE"));
        assertFalse(UniLoginAPI.isAuthenticatedByName("other"));
        assertFalse(UniLoginAPI.isAuthenticatedByName("")); // invalid => false without backend
        assertFalse(UniLoginAPI.isAuthenticatedByName("a".repeat(33)));
        assertEquals(AuthState.AUTHENTICATED, UniLoginAPI.getAuthState(id));
        assertEquals(AuthState.UNAUTHENTICATED, UniLoginAPI.getAuthState(UUID.randomUUID()));
        assertEquals(AuthSource.PREMIUM_VERIFIED, UniLoginAPI.getAuthSource(id));
        assertTrue(UniLoginAPI.isRegistered("steve"));
        assertFalse(UniLoginAPI.isRegistered("nobody"));
        assertFalse(UniLoginAPI.isRegistered("bad name with control\u0001")); // invalid => false, no exception
        fake.serverThread = true;
        assertThrows(IllegalStateException.class, () -> UniLoginAPI.isRegistered("steve"));
        fake.serverThread = false;
        assertTrue(UniLoginAPI.isRegisteredAsync("steve").join());
        assertEquals(1, fake.asyncCalls.get());
        assertFalse(UniLoginAPI.isRegisteredAsync("nobody").join());
        assertEquals(2, fake.asyncCalls.get());
        // invalid username completes false without hitting the backend
        assertFalse(UniLoginAPI.isRegisteredAsync("").join());
        assertEquals(2, fake.asyncCalls.get());
        assertEquals(fake.getPlayerUuid("Steve"), UniLoginAPI.getPlayerUuid("Steve"));
        assertNull(UniLoginAPI.getPlayerUuid(""));
        assertNull(UniLoginAPI.getPlayerUuid("a".repeat(33)));
    }

    @Test
    void listenersAreIdempotentOrderedAndIsolated() {
        FakeBackend fake = new FakeBackend();
        ApiBridge.install(fake);
        List<String> calls = new ArrayList<>();
        UniLoginEventListener first = e -> calls.add("first");
        UniLoginEventListener boom = e -> {
            calls.add("boom");
            throw new IllegalStateException("listener bug");
        };
        UniLoginEventListener last = e -> calls.add("last");
        UniLoginAPI.addEventListener(first);
        UniLoginAPI.addEventListener(boom);
        UniLoginAPI.addEventListener(last);
        UniLoginAPI.addEventListener(first); // duplicate: idempotent
        UniLoginPreAuthEvent ev = new UniLoginPreAuthEvent(1L, UUID.randomUUID(), "Steve", AuthSource.OFFLINE, AuthMethod.PASSWORD, false);
        ApiBridge.dispatch(ev);
        assertEquals(List.of("first", "boom", "last"), calls, "registration order, exception isolated, duplicate not repeated");
        assertEquals(1L, ev.getTimestamp());
        assertFalse(ev.isCancelled());
        UniLoginAPI.removeEventListener(first);
        calls.clear();
        ApiBridge.dispatch(ev);
        assertEquals(List.of("boom", "last"), calls);
        UniLoginAPI.removeEventListener(first); // not present: no-op
        // cancel flag can only go true -> stays true
        ev.setCancelled(true);
        ev.setCancelled(false);
        assertTrue(ev.isCancelled());
        // listener modifying the registry during dispatch is safe (snapshot semantics)
        calls.clear();
        AtomicInteger added = new AtomicInteger();
        UniLoginEventListener adder = e -> {
            calls.add("adder");
            if (added.getAndIncrement() == 0) {
                UniLoginAPI.addEventListener(e2 -> calls.add("late"));
            }
        };
        ApiBridge.resetRegistries();
        UniLoginAPI.addEventListener(adder);
        UniLoginAPI.addEventListener(last);
        ApiBridge.dispatch(ev);
        assertEquals(List.of("adder", "last"), calls, "late listener only affects later events");
        calls.clear();
        ApiBridge.dispatch(ev);
        assertEquals(List.of("adder", "last", "late"), calls);
    }

    @Test
    void eventConstructorsExposeOnlySafeFields() {
        UUID id = UUID.randomUUID();
        UniLoginAuthSuccessEvent s = new UniLoginAuthSuccessEvent(10L, id, "Steve", AuthSource.PREMIUM_VERIFIED, AuthMethod.PREMIUM_AUTO);
        assertEquals(id, s.getPlayerId());
        assertEquals("Steve", s.getUsername());
        assertEquals(AuthSource.PREMIUM_VERIFIED, s.getAuthSource());
        assertEquals(AuthMethod.PREMIUM_AUTO, s.getAuthMethod());
        UniLoginAuthFailureEvent f = new UniLoginAuthFailureEvent(11L, id, "Steve", AuthMethod.PASSWORD, AuthFailureReason.INVALID_PASSWORD, 2, 0);
        assertEquals(AuthFailureReason.INVALID_PASSWORD, f.getReason());
        assertEquals(2, f.getFailedAttempts());
        assertEquals(0, f.getBanRemainingMs());
        UniLoginRegisterEvent r = new UniLoginRegisterEvent(12L, id, "Steve", AuthSource.UNKNOWN, RegistrationTrigger.SELF_REGISTER);
        assertEquals(RegistrationTrigger.SELF_REGISTER, r.getTrigger());
        UniLoginLogoutEvent l = new UniLoginLogoutEvent(13L, id, "Steve", LogoutReason.COMMAND_LOGOUT);
        assertEquals(LogoutReason.COMMAND_LOGOUT, l.getReason());
        UniLoginPreAuthEvent p = new UniLoginPreAuthEvent(14L, id, "Steve", AuthSource.OFFLINE, AuthMethod.PASSWORD, true);
        assertTrue(p.isRegistrationAttempt());
        assertEquals(AuthMethod.PASSWORD, p.getAuthMethod());
        for (UniLoginEvent e : new UniLoginEvent[]{s, f, r, l, p}) {
            String text = e.toString();
            for (String forbidden : new String[]{"password", "hash", "salt", "nonce", "secret"}) {
                assertFalse(text.toLowerCase().contains(forbidden), "event toString must not contain " + forbidden);
            }
        }
    }

    @Test
    void premiumVerifierRegistrationValidatesIdAndIsIdempotent() {
        FakeBackend fake = new FakeBackend();
        ApiBridge.install(fake);
        PremiumVerifier good = new PremiumVerifier() {
            @Override
            public String id() {
                return "my-provider_1";
            }

            @Override
            public PremiumStatus getStatus(UUID playerId, String username) {
                return PremiumStatus.PREMIUM_VERIFIED;
            }
        };
        UniLoginAPI.registerPremiumVerifier(good);
        assertEquals(1, ApiBridge.premiumVerifiers().size());
        PremiumVerifier bad = new PremiumVerifier() {
            @Override
            public String id() {
                return "";
            }

            @Override
            public PremiumStatus getStatus(UUID playerId, String username) {
                return PremiumStatus.UNKNOWN;
            }
        };
        assertThrows(IllegalArgumentException.class, () -> UniLoginAPI.registerPremiumVerifier(bad));
        PremiumVerifier control = new PremiumVerifier() {
            @Override
            public String id() {
                return "bad\nid";
            }

            @Override
            public PremiumStatus getStatus(UUID playerId, String username) {
                return PremiumStatus.UNKNOWN;
            }
        };
        assertThrows(IllegalArgumentException.class, () -> UniLoginAPI.registerPremiumVerifier(control));
        // id collision replaces the previous verifier
        PremiumVerifier replacement = new PremiumVerifier() {
            @Override
            public String id() {
                return "my-provider_1";
            }

            @Override
            public PremiumStatus getStatus(UUID playerId, String username) {
                return PremiumStatus.UNKNOWN;
            }
        };
        UniLoginAPI.registerPremiumVerifier(replacement);
        assertEquals(1, ApiBridge.premiumVerifiers().size());
        assertSame(replacement, ApiBridge.premiumVerifiers().iterator().next());
        UniLoginAPI.unregisterPremiumVerifier("my-provider_1");
        assertTrue(ApiBridge.premiumVerifiers().isEmpty());
        UniLoginAPI.unregisterPremiumVerifier("does-not-exist"); // no-op
    }
}
