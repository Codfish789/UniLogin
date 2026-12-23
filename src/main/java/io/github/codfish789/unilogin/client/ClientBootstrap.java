package io.github.codfish789.unilogin.client;

import io.github.codfish789.unilogin.protocol.NetworkHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Client-side bootstrap (GUI and protocol state are added on top of this skeleton). */
public final class ClientBootstrap {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin-Client");
    private static boolean initialized;

    private ClientBootstrap() {
    }

    public static synchronized void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        NetworkHandler.setClientSink((type, appFrame, oversized) -> {
            if (oversized) {
                LOG.warn("UniLogin client: oversized S2C frame ignored (type=0x{})", Integer.toHexString(type));
            }
        });
        NetworkHandler.setClientSender(NetworkHandler::sendRawToServer);
        LOG.info("UniLogin client bootstrap initialized (protocol-only skeleton)");
    }
}
