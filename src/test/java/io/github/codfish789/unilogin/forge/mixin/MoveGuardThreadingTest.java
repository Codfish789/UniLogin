package io.github.codfish789.unilogin.forge.mixin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Source-level wiring audit for task-199 (1.20.1-Forge P0 move-guard race + P2 off-thread resync).
 *
 * <p>The unit-testable policy lives in {@code MoveGuardPolicyTest}; this test pins that the Mixin
 * and guard actually use it and that every inbound HEAD injection defers off the Netty thread
 * before cancelling/mutating state. The move snap ({@code connection.teleport}) and the blocked
 * inventory/action resyncs used to run directly in {@code @Inject(HEAD)} on the Netty thread,
 * racing the server thread's relock teleport on {@code ++awaitingTeleport} (duplicate position
 * ids -&gt; "Invalid move player packet received" kick).</p>
 */
class MoveGuardThreadingTest {
    private static final Path MIXIN = Path.of(
            "src/main/java/io/github/codfish789/unilogin/forge/mixin/ServerGamePacketListenerImplMixin.java");
    private static final Path GUARD = Path.of(
            "src/main/java/io/github/codfish789/unilogin/forge/ForgeIsolationGuard.java");

    private static String read(Path p) throws Exception {
        return Files.readString(p);
    }

    /** Extract a Java method body starting at the given signature occurrence (brace matched). */
    private static String methodBody(String src, String signature) {
        int start = src.indexOf(signature);
        assertTrue(start >= 0, "missing method signature: " + signature);
        int open = src.indexOf('{', start);
        assertTrue(open >= 0, "no body for " + signature);
        int depth = 0;
        for (int i = open; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return src.substring(open + 1, i);
                }
            }
        }
        throw new AssertionError("unbalanced braces for " + signature);
    }

    @Test
    void allInboundHeadGuardsDeferOffTheNettyThread() throws Exception {
        String src = read(MIXIN);
        assertTrue(src.contains("private boolean unilogin$onServerThread()"),
                "Mixin must define the server-thread predicate");
        assertTrue(src.contains("p.getServer() != null && p.getServer().isSameThread()"),
                "server-thread predicate must use ServerPlayer.getServer().isSameThread()");

        // P0: movement snap must be gated first (before handleLockedMove can teleport/cancel).
        String move = methodBody(src, "private void unilogin$handleLockedMove(");
        int defer = move.indexOf("if (!unilogin$onServerThread())");
        assertTrue(defer >= 0, "handleMovePlayer HEAD must defer off-thread before the guard");
        assertTrue(defer < move.indexOf("handleLockedMove("),
                "thread check must run BEFORE ForgeIsolationGuard.handleLockedMove (teleport/cancel)");

        // P2: every blocked inventory/action/use/interact handler that resyncs must defer first.
        String[] resyncHandlers = {
            "unilogin$denyContainerClick", "unilogin$denyCreativeSlot", "unilogin$denyPlayerAction",
            "unilogin$denyUseItemOn", "unilogin$denyUseItem", "unilogin$denyInteract"
        };
        for (String handler : resyncHandlers) {
            String body = methodBody(src, "private void " + handler + "(");
            int early = body.indexOf("if (!unilogin$onServerThread())");
            assertTrue(early >= 0, handler + " must return on Netty thread (no off-thread resync)");
            assertTrue(early < body.indexOf("ci.cancel()"), handler + " must defer before cancelling");
            assertTrue(early < body.indexOf("ForgeIsolationGuard."), handler + " must defer before resync");
            assertTrue(body.contains("return;"), handler + " early return required");
        }

        // Every inbound @Inject(...HEAD...) whose vanilla handler calls
        // PacketUtils.ensureRunningOnSameThread must defer off-thread, so vanilla re-dispatches
        // onto the server thread. Audit of 1.20.1 vanilla: handleEditBook/
        // handlePong/handleSignUpdate do NOT ensure server thread; those three are cancel-only
        // guards (no teleport/resync/state mutation) and must keep cancelling directly on Netty.
        // Outbound send() filtering must also not be deferred (it runs on whatever thread sends).
        Set<String> vanillaNoEnsure = new HashSet<>(Arrays.asList(
                "handleEditBook", "handlePong", "handleSignUpdate"));
        String[] blocks = src.split("\\n    @Inject\\(");
        List<String> offenders = new ArrayList<>();
        List<String> noEnsureSeen = new ArrayList<>();
        int headInbound = 0;
        for (int i = 1; i < blocks.length; i++) {
            String b = blocks[i];
            boolean isHead = b.contains("at = @At(\"HEAD\")");
            boolean isOutbound = b.contains("unilogin$filterPreVoidOutbound")
                    || b.contains("unilogin$suppressLockedPlayerChat");
            boolean noEnsure = false;
            for (String target : vanillaNoEnsure) {
                if (b.contains("\"" + target + "\"")) {
                    noEnsure = true;
                    break;
                }
            }
            if (isOutbound) {
                continue;
            }
            if (isHead && noEnsure) {
                headInbound++;
                noEnsureSeen.add(b.substring(0, Math.min(80, b.length())).replace('\n', ' '));
                if (!b.contains("if (unilogin$locked()) ci.cancel();")) {
                    offenders.add("no-ensure handler must cancel directly on Netty: "
                            + b.substring(0, Math.min(120, b.length())).replace('\n', ' '));
                }
                if (b.contains("unilogin$onServerThread")) {
                    offenders.add("no-ensure handler is never re-dispatched; deferring would expose it: "
                            + b.substring(0, Math.min(120, b.length())).replace('\n', ' '));
                }
            } else if (isHead) {
                headInbound++;
                if (!b.contains("unilogin$onServerThread")) {
                    offenders.add(b.substring(0, Math.min(120, b.length())).replace('\n', ' '));
                }
            }
        }
        assertEquals(vanillaNoEnsure.size(), noEnsureSeen.size(),
                "the three vanilla handlers without ensureRunningOnSameThread must keep direct cancel: " + noEnsureSeen);
        assertTrue(headInbound >= 40, "expected >=40 inbound HEAD guards, got " + headInbound);
        assertTrue(offenders.isEmpty(), "inbound HEAD guards missing server-thread deferral: " + offenders);

        // Direct cancel is allowed ONLY for the three no-ensure cancel-only handlers.
        int directCancel = src.split("if \\(unilogin\\$locked\\(\\)\\) ci\\.cancel\\(\\);", -1).length - 1;
        assertEquals(vanillaNoEnsure.size(), directCancel, "direct Netty cancel allowed only for the 3 no-ensure cancel-only handlers");
    }

    @Test
    void moveGuardUsesPolicyAndThreadSafeResync() throws Exception {
        String guard = read(GUARD);

        String move = methodBody(guard, "public static boolean handleLockedMove(");
        int threadDecision = move.indexOf("MoveGuardPolicy.decide(true, onServerThread)");
        int rmAccess = move.indexOf("AuthManager rm = rm();");
        int teleport = move.indexOf(".connection.teleport(");
        assertTrue(threadDecision >= 0, "handleLockedMove must use MoveGuardPolicy.decide for threading");
        assertTrue(rmAccess >= 0 && threadDecision < rmAccess,
                "thread deferral must precede any AuthManager state read");
        assertTrue(teleport < 0, "handleLockedMove must not call connection.teleport directly; only snap() after thread check");
        assertTrue(move.contains("MoveGuardPolicy.shouldSnap(packet.hasPosition(), moved)"),
                "snap only when movedBeyond the anchor epsilon");
        assertTrue(move.contains("MoveGuardPolicy.shouldCancelPosition(packet.hasPosition())"),
                "Forge hard-freeze cancel policy must be explicit");
        assertTrue(move.contains("return onServerThread && ForgeLoginGuard.isLocked(player);"),
                "guard-fault fallback must never cancel off-thread");

        // P2: resync helpers must funnel through runOnServerThread (direct run on server thread,
        // MinecraftServer.execute(...) hop if ever called from another thread).
        assertTrue(guard.contains("private static void runOnServerThread(ServerPlayer player, Runnable action)"));
        assertTrue(guard.contains("server.execute(action)"), "off-thread resync must hop via server.execute");
        for (String helper : new String[]{"onBlockedPlayerAction", "onBlockedUseItemOn", "onBlockedInventory"}) {
            String body = methodBody(guard, "public static void " + helper + "(");
            assertTrue(body.contains("runOnServerThread(player,"), helper + " must use the server-thread hop");
        }
        assertTrue(methodBody(guard, "public static void onBlockedInteract(").contains("onBlockedInventory(player)"));
    }
}
