package io.github.codfish789.unilogin.fabric;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fabric entrypoint for UniLogin. Only common (server + client-safe) code is referenced from this
 * class; client-only GUI code lives behind the {@code client} entrypoint and client mixin config,
 * so a dedicated server never loads client classes.
 */
public final class UniLoginFabric implements ModInitializer {
    public static final String MOD_ID = "unilogin";
    public static final Logger LOGGER = LoggerFactory.getLogger("unilogin");

    @Override
    public void onInitialize() {
        LOGGER.info("[UniLogin] Fabric 1.20.1 bootstrap (Spec 1.0 / Protocol 1 / Schema 1 / API 1.0.0)");
    }
}
