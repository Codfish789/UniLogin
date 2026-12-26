package io.github.codfish789.unilogin.forge;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * task-196 (Forge MoveGuard audit, task-194 ADDENDUM14): source wiring guard. The Netty-thread
 * HEAD hook must return before any cancel/teleport/anchor mutation, leaving vanilla
 * ensureRunningOnSameThread to re-dispatch onto the server thread; resync helpers must defer
 * off-thread work via server.execute.
 */
class MoveGuardWiringTest {
    private static Path find(String name) throws Exception {
        Path root = Path.of("src/main/java/io/github/codfish789/unilogin");
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.getFileName().toString().equals(name)).findFirst().orElse(null);
        }
    }

    private static String read(String name) throws Exception {
        Path p = find(name);
        assertNotNull(p, "missing main source " + name);
        return Files.readString(p);
    }

    private static boolean newer2641() throws Exception {
        return find("UniLoginServer.java") != null;
    }

    @Test
    void moveHeadDefersOffThreadWithoutCancelThenGuardsOnServerThread() throws Exception {
        boolean newer = newer2641();
        String mixin = read(newer ? "ServerPlayNetworkHandlerMixin.java" : "ServerGamePacketListenerImplMixin.java");
        int at = mixin.indexOf(newer ? "@Inject(method = \"handleMovePlayer\"" : "handleMovePlayer\", \"m_7185_\"");
        assertTrue(at >= 0, "handleMovePlayer HEAD injection present");
        String seg = mixin.substring(at, Math.min(mixin.length(), at + 2200));
        int gate = seg.indexOf("MoveGuardPolicy.mayHandleOnCurrentThread");
        int handle = seg.indexOf(newer ? "s.onMovePacket(" : "ForgeIsolationGuard.handleLockedMove(");
        int cancel = seg.indexOf("ci.cancel()", Math.max(handle, 0));
        assertTrue(gate > 0, "HEAD must check server thread via MoveGuardPolicy");
        assertTrue(handle > gate, "thread gate must precede guard/handler invocation");
        int ret = seg.indexOf("return;", gate);
        assertTrue(ret > gate && ret < handle, "Netty path must return before guard invocation (no cancel/teleport)");
        assertTrue(cancel > handle, "cancel only after the server-thread guard result");
        if (newer) {
            assertTrue(seg.contains("MoveGuardPolicy.shouldCancel(onServerThread"), "26.4.1 cancels via policy");
        } else {
            assertTrue(seg.contains("MoveGuardPolicy.shouldCancel(onServerThread,"), "older Forge cancels via policy");
        }
    }

    @Test
    void resyncDefersOffThreadWorkToServerThread() throws Exception {
        String src = read(newer2641() ? "UniLoginServer.java" : "ForgeEvents.java");
        for (String m : new String[]{"resyncBlock", "resyncInventory"}) {
            int at = src.indexOf("void " + m + "(ServerPlayer");
            assertTrue(at >= 0, m + " present");
            String seg = src.substring(at, Math.min(src.length(), at + 1500));
            int gate = seg.indexOf("MoveGuardPolicy.shouldDeferResync");
            int exec = seg.indexOf(".execute(", Math.max(gate, 0));
            assertTrue(gate > 0 && exec > gate, m + " must defer off-thread work via server.execute (task-196 P2)");
        }
    }

    @Test
    void guardRejectsOffThreadCallersBeforeAnyStateMutationOrTeleport() throws Exception {
        if (newer2641()) {
            String src = read("UniLoginServer.java");
            int at = src.indexOf("public void onMovePacket(");
            String seg = src.substring(at, Math.min(src.length(), at + 4000));
            int gate = seg.indexOf("MoveGuardPolicy.mayHandleOnCurrentThread");
            int anchor = seg.indexOf("s.anchorYaw = yaw");
            int tele = seg.indexOf("player.connection.teleport(");
            assertTrue(gate > 0 && anchor > gate && tele > anchor, "onMovePacket gate must precede anchor/teleport");
            int atLook = src.indexOf("public void onLookPacket(");
            String look = src.substring(atLook, Math.min(src.length(), atLook + 1000));
            assertTrue(look.indexOf("MoveGuardPolicy.mayHandleOnCurrentThread") > 0,
                    "onLookPacket must reject off-thread anchor mutation");
        } else {
            String guard = read("ForgeIsolationGuard.java");
            int at = guard.indexOf("public static boolean handleLockedMove(");
            String seg = guard.substring(at, Math.min(guard.length(), at + 3500));
            int gate = seg.indexOf("MoveGuardPolicy.mayHandleOnCurrentThread");
            int look = seg.indexOf("rm.onLookPacket(");
            int snap = seg.indexOf("snap(player, a, safeYaw, safePitch)");
            assertTrue(gate > 0 && look > gate && snap > gate, "guard thread gate must precede onLookPacket/snap");
            assertTrue(seg.contains("MoveGuardPolicy.shouldSnap(onServerThread, moved)"), "snap gated by policy");
        }
    }
}
