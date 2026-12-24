package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.Collections;
import java.util.UUID;

import io.github.codfish789.unilogin.core.config.Config;

import org.junit.jupiter.api.Test;

/**
 * RUNTIME §3.7 Fail-Closed proxy guard: BUNGEE/VELOCITY forwarding is not implemented, so a non-NONE
 * proxy.mode must never mark the socket address as a confirmed real IP (IP bans/sessions/limits off).
 */
class ForgeBridgeProxyTest {
    private static Config withProxy(String mode) {
        Config d = Config.defaults();
        Config.Proxy proxy = new Config.Proxy(mode, Collections.<String>emptyList(), "", false, false, false);
        return new Config(d.language, d.protocol, d.threads, d.logging, d.security, d.auth, d.lan, d.premium,
                d.registration, d.bans, d.session, proxy, d.protection, d.ui, d.commands, d.audit, d.storage);
    }

    @Test
    void unimplementedProxyModesNeverConfirmAnIp() {
        UUID id = UUID.randomUUID();
        assertFalse(new ForgeBridge(null, withProxy("VELOCITY")).isIpConfirmed(id));
        assertFalse(new ForgeBridge(null, withProxy("BUNGEE")).isIpConfirmed(id));
        // proxy.mode=NONE with no player/server: no crash, unconfirmed.
        assertFalse(new ForgeBridge(null, Config.defaults()).isIpConfirmed(id));
        // legacy constructor stays safe as well.
        assertFalse(new ForgeBridge(null).isIpConfirmed(null));
    }
}
