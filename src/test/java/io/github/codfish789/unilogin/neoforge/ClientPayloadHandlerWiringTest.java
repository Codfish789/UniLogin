package io.github.codfish789.unilogin.neoforge;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-185 (26.4.1 NeoForge) wiring audit for the client-only clientbound payload handler map.
 *
 * <p>26.4.1 {@code ClientNetworkRegistry.setup()} posts client-only
 * {@code RegisterClientPayloadHandlersEvent} and requires every CLIENTBOUND payload to have a
 * handler in {@code NetworkRegistry.CLIENTBOUND_HANDLERS}. {@code playBidirectional(...)} alone
 * does not populate that map, so a real client crashed with "Some clientbound payloads are missing
 * client-side handlers: [unilogin:auth]". The fix registers the same handler from that client-only
 * event, guarded by Dist.CLIENT so the dedicated server never loads the client event class.</p>
 */
class ClientPayloadHandlerWiringTest {
    private static Path find(String name) throws Exception {
        Path root = Path.of("src/main/java/io/github/codfish789/unilogin/neoforge");
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.getFileName().toString().equals(name)).findFirst().orElse(null);
        }
    }

    private static String read(String name) throws Exception {
        Path p = find(name);
        assertNotNull(p, "missing main source " + name);
        return Files.readString(p);
    }

    @Test
    void clientOnlyEventRegistersTheSameClientboundHandler() throws Exception {
        String net = read("NeoForgeNetwork.java");
        assertTrue(net.contains("net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent"),
                "uses the 26.4.1 client-only RegisterClientPayloadHandlersEvent");
        assertTrue(net.contains("public static void onRegisterClientPayloads("), "client payload registration method present");
        assertTrue(net.contains("event.register(UniLoginPayload.ID, NeoForgeNetwork::handle)"),
                "fills CLIENTBOUND_HANDLERS with the shared unilogin:auth handler");
        assertTrue(net.contains("registrar.playBidirectional(UniLoginPayload.ID, UniLoginPayload.CODEC, NeoForgeNetwork::handle)"),
                "serverbound/advertisement bidirectional registration is kept unchanged");
    }

    @Test
    void clientListenerIsRegisteredOnlyUnderDistClientGuard() throws Exception {
        String mod = read("UniLoginNeoForge.java");
        String call = "modEventBus.addListener(NeoForgeNetwork::onRegisterClientPayloads)";
        int idx = mod.indexOf(call);
        assertTrue(idx > 0, "client payload listener is added to the mod event bus");
        int guard = mod.lastIndexOf("if (FMLEnvironment.getDist() == Dist.CLIENT)", idx);
        assertTrue(guard > 0 && idx - guard < 800,
                "the client-only listener must be inside a Dist.CLIENT guard (dedicated server must not load the event class)");
        int serverCore = mod.indexOf("server = new UniLoginServer();");
        assertTrue(serverCore > idx, "client listener registration happens during construction before the server core");
    }
}
