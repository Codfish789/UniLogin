package io.github.codfish789.unilogin.core.isolation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.net.JarURLConnection;
import java.net.URL;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import org.junit.jupiter.api.Test;

/**
 * task-76 / task-96 / task-104 pure security tables for the real 1.16.5 packet classes: C2S
 * deny-by-default, S2C pre-void drop set, self-only player-info and locked metadata/chat policy.
 * The table entries are real 1.16.5 simple class names (S*=net.minecraft.network.play.server,
 * C*=net.minecraft.network.play.client) and are cross-checked against the actual class list.
 */
class IsolationSecurityPolicyTest {
    private static final String C2S_PKG = "net.minecraft.network.play.client";
    private static final String S2C_PKG = "net.minecraft.network.play.server";

    @Test
    void spectatorTeleportAndAllDangerousC2SAreDeniedByDefault() {
        // P0-1: 1.16.5's vanilla spectator-teleport-to-entity packet is explicitly denied.
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("CSpectatePacket"));
        assertTrue(IsolationSecurityPolicy.LOCKED_C2S_DENY.contains("CSpectatePacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("CSpectatePacket"));
        // A sample of the destructive/read-world C2S packets are denied.
        for (String name : new String[]{"CCreativeInventoryActionPacket", "CClickWindowPacket",
                "CQueryEntityNBTPacket", "CQueryTileEntityNBTPacket", "CPlayerAbilitiesPacket",
                "CUpdateCommandBlockPacket", "CUpdateStructureBlockPacket", "CUpdateJigsawBlockPacket",
                "CUpdateRecipeBookStatusPacket", "CEditBookPacket", "CUpdateSignPacket",
                "CMoveVehiclePacket", "CEntityActionPacket", "CInputPacket",
                "CHeldItemChangePacket", "CPickItemPacket", "CSeenAdvancementsPacket",
                "CClientStatusPacket", "CAnimateHandPacket"}) {
            assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed(name), "denied: " + name);
            assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(name), "denied: " + name);
        }
        // Unknown/new serverbound packets are denied by default (deny-by-default, not a blocklist).
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied("CFuturePacket"));
        assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(null));
    }

    @Test
    void minimalC2SAllowListKeepsAuthChatCommandsAndGuardedHandlersOnly() {
        for (String name : new String[]{"CCustomPayloadPacket", "CClientSettingsPacket",
                "CKeepAlivePacket", "CConfirmTeleportPacket", "CChatMessagePacket",
                "CTabCompletePacket", "CPlayerPacket", "CPlayerPacket$PositionPacket",
                "CPlayerPacket$PositionRotationPacket", "CPlayerPacket$RotationPacket",
                "CPlayerDiggingPacket", "CPlayerTryUseItemOnBlockPacket", "CPlayerTryUseItemPacket",
                "CUseEntityPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedC2SAllowed(name), "allowed: " + name);
            assertFalse(IsolationSecurityPolicy.isLockedC2SDenied(name), "allowed: " + name);
        }
        Set<String> allowed = new HashSet<>(IsolationSecurityPolicy.LOCKED_C2S_ALLOW);
        for (String n : IsolationSecurityPolicy.LOCKED_C2S_DENY) {
            assertFalse(allowed.contains(n), "allow/deny must be disjoint: " + n);
        }
    }

    @Test
    void c2sTablesCoverEveryReal1165ServerboundPacketClassAndDenyByDefault() throws Exception {
        Set<String> actual = packetClasses(C2S_PKG);
        assertTrue(actual.size() >= 40, "expected the 1.16.5 serverbound play packet set, got " + actual.size());
        // Every real serverbound packet is either explicitly allowed or denied by default.
        for (String simple : actual) {
            boolean allow = IsolationSecurityPolicy.isLockedC2SAllowed(simple);
            if (allow) {
                assertTrue(IsolationSecurityPolicy.LOCKED_C2S_ALLOW.contains(simple)
                                || simple.startsWith("CPlayerPacket"),
                        "allow-listed real class must be documented: " + simple);
            } else {
                assertTrue(IsolationSecurityPolicy.isLockedC2SDenied(simple), "deny-by-default: " + simple);
            }
        }
        // The real spectator-teleport packet exists and is denied.
        assertTrue(actual.contains("CSpectatePacket"));
        assertFalse(IsolationSecurityPolicy.isLockedC2SAllowed("CSpectatePacket"));
        // Every documented deny name resolves to a real 1.16.5 serverbound packet class.
        for (String name : IsolationSecurityPolicy.LOCKED_C2S_DENY) {
            assertTrue(actual.contains(name), "deny entry is not a real 1.16.5 C2S packet: " + name);
        }
        // Every documented allow name resolves to a real 1.16.5 serverbound packet class.
        for (String name : IsolationSecurityPolicy.LOCKED_C2S_ALLOW) {
            assertTrue(actual.contains(name), "allow entry is not a real 1.16.5 C2S packet: " + name);
        }
    }

    @Test
    void preVoidDropCoversWorldDataButKeepsLoginAndUiPackets() throws Exception {
        // World data / entities / position / blocks / particles / sounds / border are dropped.
        for (String name : new String[]{"SChunkDataPacket", "SUpdateLightPacket",
                "SUnloadChunkPacket", "SUpdateChunkPositionPacket",
                "SChangeBlockPacket", "SUpdateTileEntityPacket", "SBlockActionPacket",
                "SMultiBlockChangePacket", "SSpawnObjectPacket", "SSpawnMobPacket",
                "SSpawnPlayerPacket", "SDestroyEntitiesPacket", "SEntityPacket",
                "SEntityTeleportPacket", "SEntityMetadataPacket", "SSpawnParticlePacket",
                "SPlaySoundPacket", "SPlaySoundEffectPacket", "SPlayerPositionLookPacket",
                "SWorldSpawnChangedPacket", "SUpdateTimePacket", "SWorldBorderPacket",
                "SCameraPacket", "SMapDataPacket", "SPlayerLookPacket"}) {
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(name), "dropped pre-void: " + name);
        }
        // Login / respawn / auth / chat / title / actionbar / inventory / recipe / command tree pass.
        for (String name : new String[]{"SJoinGamePacket", "SRespawnPacket",
                "SCustomPayloadPlayPacket", "SKeepAlivePacket", "SChatPacket",
                "STitlePacket", "SPlayerListItemPacket"}) {
            assertFalse(IsolationSecurityPolicy.isPreVoidS2CDrop(name), "kept pre-void (not world data): " + name);
        }
        // View-distance / chunk-cache-radius is world data and stays dropped pre-void.
        assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop("SUpdateViewDistancePacket"));
        assertTrue(IsolationSecurityPolicy.isPlayerInfoPacket("SPlayerListItemPacket"));
        assertFalse(IsolationSecurityPolicy.isPlayerInfoPacket("SChunkDataPacket"));
    }

    @Test
    void preVoidDropNamesAreReal1165ClientboundPacketsAndKeepCoreLoginPackets() throws Exception {
        Set<String> actual = packetClasses(S2C_PKG);
        assertTrue(actual.size() >= 70, "expected the 1.16.5 clientbound play packet set, got " + actual.size());
        for (String name : IsolationSecurityPolicy.PRE_VOID_S2C_DROP) {
            assertTrue(actual.contains(name), "pre-void drop entry is not a real 1.16.5 S2C packet: " + name);
        }
        // Nested packet subclasses are covered by their base-class table entry.
        assertNotNull(Class.forName(S2C_PKG + ".SEntityPacket$RelativeMovePacket"));
        for (String name : new String[]{"SJoinGamePacket", "SRespawnPacket", "SCustomPayloadPlayPacket",
                "SKeepAlivePacket", "SChatPacket", "STitlePacket", "SPlayerListItemPacket",
                "SChunkDataPacket", "SChangeBlockPacket", "STeamsPacket",
                "SScoreboardObjectivePacket", "SUpdateBossInfoPacket", "SPlayerListHeaderFooterPacket"}) {
            assertTrue(actual.contains(name), "real 1.16.5 clientbound packet: " + name);
        }
        // Core login/UI packets must never be in the pre-void drop table.
        for (String name : new String[]{"SJoinGamePacket", "SRespawnPacket", "SCustomPayloadPlayPacket",
                "SKeepAlivePacket", "SChatPacket", "STitlePacket", "SPlayerListItemPacket",
                "SCommandListPacket", "SUpdateRecipesPacket"}) {
            assertFalse(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.contains(name), "must stay: " + name);
        }
    }

    @Test
    void lockedInfoMetadataIsDroppedBothWhileLockedAndInThePreVoidWindow() {
        // task-96: Team / Scoreboard (sidebar) / BossBar metadata must not reach a locked player
        // (initial lock included) and must be cleared + re-synced around auth.
        for (String name : new String[]{"STeamsPacket", "SScoreboardObjectivePacket",
                "SDisplayObjectivePacket", "SUpdateScorePacket", "SUpdateBossInfoPacket"}) {
            assertTrue(IsolationSecurityPolicy.isLockedInfoS2CDrop(name), "locked info drop: " + name);
            assertTrue(IsolationSecurityPolicy.isPreVoidS2CDrop(name), "pre-void drop: " + name);
        }
        for (String name : new String[]{"SJoinGamePacket", "SRespawnPacket", "SCustomPayloadPlayPacket",
                "SKeepAlivePacket", "SChatPacket", "STitlePacket", "SPlayerListItemPacket",
                "SChunkDataPacket", "SChangeBlockPacket"}) {
            assertFalse(IsolationSecurityPolicy.isLockedInfoS2CDrop(name), "not locked-info: " + name);
        }
        assertFalse(IsolationSecurityPolicy.isLockedInfoS2CDrop(null));
    }

    @Test
    void task104LockedChatJoinLeaveDeathAndTabListPolicy() {
        // task-104: Tab header/footer + combat/death screen join the unconditional locked-info drop
        // set; chat stays a selective SChatPacket classifier (see LockedInfoFilterTest).
        assertTrue(IsolationSecurityPolicy.isLockedInfoS2CDrop("SPlayerListHeaderFooterPacket"));
        assertTrue(IsolationSecurityPolicy.isLockedInfoS2CDrop("SCombatPacket"));
        assertFalse(IsolationSecurityPolicy.isLockedInfoS2CDrop("SChatPacket"));
        assertEquals("SChatPacket", IsolationSecurityPolicy.CHAT_PACKET);
        for (String key : new String[]{"multiplayer.player.joined", "multiplayer.player.left",
                "multiplayer.player.joined.renamed"}) {
            assertTrue(IsolationSecurityPolicy.isJoinLeaveMessageKey(key), key);
        }
        assertFalse(IsolationSecurityPolicy.isJoinLeaveMessageKey("chat.type.text"));
        assertFalse(IsolationSecurityPolicy.isJoinLeaveMessageKey("death.attack.generic"));
        assertFalse(IsolationSecurityPolicy.isJoinLeaveMessageKey(null));
        for (String key : new String[]{"death.attack.generic", "death.attack.player", "death.fell.assist",
                "death.attack.outOfWorld"}) {
            assertTrue(IsolationSecurityPolicy.isDeathMessageKey(key), key);
        }
        assertFalse(IsolationSecurityPolicy.isDeathMessageKey("unilogin.error.invalid_password"));
        assertFalse(IsolationSecurityPolicy.isDeathMessageKey("multiplayer.player.joined"));
        assertFalse(IsolationSecurityPolicy.isDeathMessageKey(null));
    }

    /** Enumerates the .class files of a play-packet package on the test classpath. */
    private static Set<String> packetClasses(String pkg) throws Exception {
        Set<String> out = new HashSet<>();
        String resource = pkg.replace('.', '/');
        URL url = IsolationSecurityPolicyTest.class.getClassLoader().getResource(resource);
        assertNotNull(url, "packet package not on classpath: " + pkg);
        if ("jar".equals(url.getProtocol())) {
            JarURLConnection conn = (JarURLConnection) url.openConnection();
            try (JarFile jar = conn.getJarFile()) {
                Enumeration<JarEntry> en = jar.entries();
                while (en.hasMoreElements()) {
                    String n = en.nextElement().getName();
                    String prefix = resource + "/";
                    if (n.startsWith(prefix) && n.endsWith(".class")) {
                        String simple = n.substring(prefix.length(), n.length() - 6);
                        if (!simple.startsWith("package-info") && simple.indexOf('/') < 0) {
                            out.add(simple);
                        }
                    }
                }
            }
        } else {
            File[] files = new File(url.toURI()).listFiles();
            if (files != null) {
                for (File f : files) {
                    String n = f.getName();
                    if (n.endsWith(".class") && !n.startsWith("package-info")) {
                        out.add(n.substring(0, n.length() - 6));
                    }
                }
            }
        }
        return out;
    }
}
