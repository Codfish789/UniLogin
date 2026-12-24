package io.github.codfish789.unilogin.api;

import io.github.codfish789.unilogin.api.event.UniLoginAuthFailureEvent;
import io.github.codfish789.unilogin.api.event.UniLoginAuthSuccessEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEvent;
import io.github.codfish789.unilogin.api.event.UniLoginEventListener;
import io.github.codfish789.unilogin.api.event.UniLoginLogoutEvent;
import io.github.codfish789.unilogin.api.event.UniLoginPreAuthEvent;
import io.github.codfish789.unilogin.api.event.UniLoginRegisterEvent;
import io.github.codfish789.unilogin.api.spi.PremiumStatus;
import io.github.codfish789.unilogin.api.spi.PremiumVerifier;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Compile/reflection-level conformance of the public API surface with API.md v1.0.0: exact
 * class/method/enum names and signatures, final classes, no platform types in public signatures,
 * and no sensitive accessors (hash/salt/key/token/password).
 */
class ApiSignatureTest {

    @Test
    void uniLoginApiSurfaceMatchesContract() throws Exception {
        Class<?> api = UniLoginAPI.class;
        assertTrue(Modifier.isFinal(api.getModifiers()));
        assertTrue(Modifier.isPublic(api.getModifiers()));
        Map<String, Class<?>> expected = new LinkedHashMap<>();
        expected.put("getApiVersion", String.class);
        expected.put("isAuthenticated", boolean.class);
        expected.put("isAuthenticatedByName", boolean.class);
        expected.put("isRegistered", boolean.class);
        expected.put("isRegisteredAsync", CompletableFuture.class);
        expected.put("getAuthSource", AuthSource.class);
        expected.put("getAuthState", AuthState.class);
        expected.put("getPlayerUuid", UUID.class);
        expected.put("addEventListener", void.class);
        expected.put("removeEventListener", void.class);
        expected.put("registerPremiumVerifier", void.class);
        expected.put("unregisterPremiumVerifier", void.class);
        Map<String, Method> publicMethods = new LinkedHashMap<>();
        for (Method m : api.getDeclaredMethods()) {
            if (Modifier.isPublic(m.getModifiers()) && Modifier.isStatic(m.getModifiers())) {
                publicMethods.put(m.getName(), m);
            }
        }
        assertEquals(expected.keySet(), publicMethods.keySet(), "public static method set of UniLoginAPI must match API.md");
        for (Map.Entry<String, Class<?>> e : expected.entrySet()) {
            Method m = publicMethods.get(e.getKey());
            assertEquals(e.getValue(), m.getReturnType(), e.getKey() + " return type");
        }
        // Parameter types (exact, in order)
        assertArrayEquals(new Class<?>[0], publicMethods.get("getApiVersion").getParameterTypes());
        assertArrayEquals(new Class<?>[]{UUID.class}, publicMethods.get("isAuthenticated").getParameterTypes());
        assertArrayEquals(new Class<?>[]{String.class}, publicMethods.get("isAuthenticatedByName").getParameterTypes());
        assertArrayEquals(new Class<?>[]{String.class}, publicMethods.get("isRegistered").getParameterTypes());
        assertArrayEquals(new Class<?>[]{String.class}, publicMethods.get("isRegisteredAsync").getParameterTypes());
        assertArrayEquals(new Class<?>[]{UUID.class}, publicMethods.get("getAuthSource").getParameterTypes());
        assertArrayEquals(new Class<?>[]{UUID.class}, publicMethods.get("getAuthState").getParameterTypes());
        assertArrayEquals(new Class<?>[]{String.class}, publicMethods.get("getPlayerUuid").getParameterTypes());
        assertArrayEquals(new Class<?>[]{UniLoginEventListener.class}, publicMethods.get("addEventListener").getParameterTypes());
        assertArrayEquals(new Class<?>[]{UniLoginEventListener.class}, publicMethods.get("removeEventListener").getParameterTypes());
        assertArrayEquals(new Class<?>[]{PremiumVerifier.class}, publicMethods.get("registerPremiumVerifier").getParameterTypes());
        assertArrayEquals(new Class<?>[]{String.class}, publicMethods.get("unregisterPremiumVerifier").getParameterTypes());
        // No write/force/secret accessors in the public API
        for (Method m : api.getDeclaredMethods()) {
            String n = m.getName().toLowerCase(java.util.Locale.ROOT);
            for (String forbidden : new String[]{"password", "hash", "salt", "secret", "token", "login(", "force", "authenticate("}) {
                assertFalse(n.contains(forbidden), "unexpected sensitive/write API method: " + m.getName());
            }
        }
    }

    @Test
    void enumsMatchContract() {
        assertEquals(io.github.codfish789.unilogin.core.util.J8.list("OFFLINE", "PREMIUM_VERIFIED", "UNKNOWN"), names(AuthSource.values()));
        assertEquals(io.github.codfish789.unilogin.core.util.J8.list("UNAUTHENTICATED", "AUTHENTICATING", "AUTHENTICATED", "EXEMPT"), names(AuthState.values()));
        assertEquals(io.github.codfish789.unilogin.core.util.J8.list("PASSWORD", "PREMIUM_AUTO", "IP_SESSION", "FORCE_LOGIN"), names(AuthMethod.values()));
        assertEquals(io.github.codfish789.unilogin.core.util.J8.list("COMMAND_LOGOUT", "SELF_UNREGISTER", "ADMIN_RESET", "ADMIN_PASSWORD_CHANGE"), names(LogoutReason.values()));
        assertEquals(io.github.codfish789.unilogin.core.util.J8.list("SELF_REGISTER", "ADMIN_REGISTER", "PREMIUM_AUTO_PROVISION"), names(RegistrationTrigger.values()));
        assertEquals(1, AuthMethod.PASSWORD.getProtocolValue());
        assertEquals(2, AuthMethod.PREMIUM_AUTO.getProtocolValue());
        assertEquals(3, AuthMethod.IP_SESSION.getProtocolValue());
        assertEquals(4, AuthMethod.FORCE_LOGIN.getProtocolValue());
        assertEquals(AuthMethod.PASSWORD, AuthMethod.fromProtocolValue(1));
        assertNull(AuthMethod.fromProtocolValue(0));
        for (String c : new String[]{"INVALID_PASSWORD", "NOT_REGISTERED", "ALREADY_REGISTERED", "PASSWORD_POLICY",
                "PASSWORD_MISMATCH", "USERNAME_MISMATCH", "RATE_LIMITED", "IN_FLIGHT", "SERVER_BUSY", "ALREADY_AUTHENTICATED",
                "REGISTER_DISABLED", "REGISTER_IP_LIMIT", "ACCOUNT_TEMP_BANNED", "IP_TEMP_BANNED", "TOO_MANY_ATTEMPTS",
                "TIMEOUT", "IDENTITY_CONFLICT", "PREMIUM_BOUND_OFFLINE", "STORAGE_UNAVAILABLE", "SHUTTING_DOWN",
                "PREAUTH_DENIED", "RESTORE_FAILED", "INTERNAL_ERROR", "OTHER"}) {
            AuthFailureReason.valueOf(c);
        }
        assertEquals(AuthFailureReason.INVALID_PASSWORD, AuthFailureReason.fromProtocolCode(1));
        assertEquals(AuthFailureReason.PASSWORD_POLICY, AuthFailureReason.fromProtocolCode(6));
        assertEquals(AuthFailureReason.PREAUTH_DENIED, AuthFailureReason.fromProtocolCode(36));
        assertEquals(AuthFailureReason.RESTORE_FAILED, AuthFailureReason.fromProtocolCode(37));
        assertEquals(AuthFailureReason.OTHER, AuthFailureReason.fromProtocolCode(17));
    }

    @Test
    void eventClassesAreFinalImmutableAndSecretFree() throws Exception {
        for (Class<?> c : new Class<?>[]{UniLoginEvent.class, UniLoginPreAuthEvent.class, UniLoginAuthSuccessEvent.class,
                UniLoginAuthFailureEvent.class, UniLoginRegisterEvent.class, UniLoginLogoutEvent.class}) {
            assertTrue(Modifier.isPublic(c.getModifiers()));
        }
        for (Class<?> c : new Class<?>[]{UniLoginPreAuthEvent.class, UniLoginAuthSuccessEvent.class,
                UniLoginAuthFailureEvent.class, UniLoginRegisterEvent.class, UniLoginLogoutEvent.class}) {
            assertTrue(Modifier.isFinal(c.getModifiers()), c + " must be final");
            assertTrue(UniLoginEvent.class.isAssignableFrom(c));
            assertNotNull(c.getMethod("getTimestamp"));
            assertEquals(long.class, c.getMethod("getTimestamp").getReturnType());
            for (Method m : c.getDeclaredMethods()) {
                String n = m.getName().toLowerCase(java.util.Locale.ROOT);
                assertFalse(n.contains("password") || n.contains("hash") || n.contains("salt") || n.contains("nonce")
                        || n.contains("secret") || n.contains("token"), "event leaks sensitive accessor: " + c.getSimpleName() + "." + m.getName());
                assertEquals(0, n.contains("set") && !n.equals("setcancelled") ? 1 : 0, "unexpected setter: " + m.getName());
            }
        }
        // exact getters
        assertNotNull(UniLoginPreAuthEvent.class.getMethod("getPlayerId"));
        assertNotNull(UniLoginPreAuthEvent.class.getMethod("getUsername"));
        assertNotNull(UniLoginPreAuthEvent.class.getMethod("getAuthSource"));
        assertNotNull(UniLoginPreAuthEvent.class.getMethod("getAuthMethod"));
        assertNotNull(UniLoginPreAuthEvent.class.getMethod("isRegistrationAttempt"));
        assertNotNull(UniLoginPreAuthEvent.class.getMethod("isCancelled"));
        assertNotNull(UniLoginPreAuthEvent.class.getMethod("setCancelled", boolean.class));
        assertNotNull(UniLoginAuthSuccessEvent.class.getMethod("getPlayerId"));
        assertNotNull(UniLoginAuthSuccessEvent.class.getMethod("getUsername"));
        assertNotNull(UniLoginAuthSuccessEvent.class.getMethod("getAuthSource"));
        assertNotNull(UniLoginAuthSuccessEvent.class.getMethod("getAuthMethod"));
        assertNotNull(UniLoginAuthFailureEvent.class.getMethod("getPlayerId"));
        assertNotNull(UniLoginAuthFailureEvent.class.getMethod("getUsername"));
        assertNotNull(UniLoginAuthFailureEvent.class.getMethod("getAuthMethod"));
        assertNotNull(UniLoginAuthFailureEvent.class.getMethod("getReason"));
        assertEquals(int.class, UniLoginAuthFailureEvent.class.getMethod("getFailedAttempts").getReturnType());
        assertEquals(long.class, UniLoginAuthFailureEvent.class.getMethod("getBanRemainingMs").getReturnType());
        assertNotNull(UniLoginRegisterEvent.class.getMethod("getTrigger"));
        assertNotNull(UniLoginRegisterEvent.class.getMethod("getAuthSource"));
        assertNotNull(UniLoginLogoutEvent.class.getMethod("getReason"));
        // listener: single abstract method
        assertTrue(UniLoginEventListener.class.isInterface());
        assertEquals(1, Arrays.stream(UniLoginEventListener.class.getMethods()).filter(m -> Modifier.isAbstract(m.getModifiers())).count());
        assertEquals(void.class, UniLoginEventListener.class.getMethod("onUniLoginEvent", UniLoginEvent.class).getReturnType());
        // cancellation is irrevocable
        UniLoginPreAuthEvent e = new UniLoginPreAuthEvent(1L, UUID.randomUUID(), "Steve", AuthSource.OFFLINE, AuthMethod.PASSWORD, false);
        assertFalse(e.isCancelled());
        e.setCancelled(false);
        assertFalse(e.isCancelled());
        e.setCancelled(true);
        e.setCancelled(false);
        assertTrue(e.isCancelled());
        // no secret in toString
        UniLoginAuthSuccessEvent ok = new UniLoginAuthSuccessEvent(1L, UUID.randomUUID(), "Steve", AuthSource.OFFLINE, AuthMethod.PASSWORD);
        String ts = ok.toString().toLowerCase(java.util.Locale.ROOT);
        assertFalse(ts.contains("secret") || ts.contains("hash") || ts.contains("salt") || ts.contains("token"));
        UniLoginAuthFailureEvent fail = new UniLoginAuthFailureEvent(1L, UUID.randomUUID(), "Steve", AuthMethod.PASSWORD,
                AuthFailureReason.INVALID_PASSWORD, 2, 0);
        assertFalse(fail.toString().toLowerCase(java.util.Locale.ROOT).contains("secret"));
    }

    @Test
    void spiAndExceptionSurface() throws Exception {
        assertTrue(Modifier.isFinal(PremiumStatus.class.getModifiers()));
        assertTrue(PremiumStatus.PREMIUM_VERIFIED.isPremium());
        assertTrue(PremiumStatus.ONLINE_MODE.isPremium());
        assertFalse(PremiumStatus.OFFLINE_FALLBACK.isPremium());
        assertFalse(PremiumStatus.UNKNOWN.isPremium());
        assertTrue(PremiumStatus.OFFLINE_FALLBACK.isOffline());
        assertFalse(PremiumStatus.PREMIUM_VERIFIED.isOffline());
        assertTrue(PremiumVerifier.class.isInterface());
        assertNotNull(PremiumVerifier.class.getMethod("id"));
        assertNotNull(PremiumVerifier.class.getMethod("getStatus", UUID.class, String.class));
        assertEquals(String.class, PremiumVerifier.class.getMethod("id").getReturnType());
        assertEquals(PremiumStatus.class, PremiumVerifier.class.getMethod("getStatus", UUID.class, String.class).getReturnType());
        assertTrue(RuntimeException.class.isAssignableFrom(UniLoginApiException.class));
        assertEquals("1.0.0", UniLoginAPI.getApiVersion());
        assertTrue(Modifier.isFinal(UniLoginApiException.class.getModifiers()));
        // public API signatures must not expose platform/internal types
        for (Class<?> c : new Class<?>[]{UniLoginAPI.class, AuthSource.class, AuthState.class, AuthMethod.class,
                AuthFailureReason.class, LogoutReason.class, RegistrationTrigger.class, UniLoginApiException.class,
                UniLoginEvent.class, UniLoginPreAuthEvent.class, UniLoginAuthSuccessEvent.class, UniLoginAuthFailureEvent.class,
                UniLoginRegisterEvent.class, UniLoginLogoutEvent.class, UniLoginEventListener.class,
                PremiumStatus.class, PremiumVerifier.class}) {
            String pkg = c.getPackage() == null ? "" : c.getPackage().getName();
            assertTrue(pkg.startsWith("io.github.codfish789.unilogin.api"), "API type in wrong package: " + c.getName());
            for (Method m : c.getDeclaredMethods()) {
                if (!Modifier.isPublic(m.getModifiers())) {
                    continue;
                }
                for (Class<?> t : m.getParameterTypes()) {
                    assertSafeType(t, c.getSimpleName() + "." + m.getName());
                }
                assertSafeType(m.getReturnType(), c.getSimpleName() + "." + m.getName());
            }
        }
    }

    private static void assertSafeType(Class<?> t, String where) {
        if (t.isPrimitive()) {
            return;
        }
        String n = t.getName();
        assertFalse(n.startsWith("net.minecraft.") || n.startsWith("net.fabricmc.") || n.startsWith("net.minecraftforge.")
                        || n.startsWith("io.github.codfish789.unilogin.core.") || n.startsWith("io.github.codfish789.unilogin.fabric."),
                "public API signature exposes platform/internal type in " + where + ": " + n);
    }

    private static java.util.List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).collect(java.util.stream.Collectors.toList());
    }
}
