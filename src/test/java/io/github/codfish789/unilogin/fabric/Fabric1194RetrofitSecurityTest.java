package io.github.codfish789.unilogin.fabric;

import io.github.codfish789.unilogin.core.isolation.IsolationSecurityPolicy;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.19.4-specific "real packet list / real class" verification for the task-76/81/82/91 security
 * retrofit. The 1.20.1 reference ships pure-string policy tables; this test proves that on the real
 * Yarn 1.19.4 classpath:
 *
 * <ul>
 *   <li>every policy name resolves to a real 1.19.4 packet class;</li>
 *   <li>the actual 48 play-state C2S packet classes of 1.19.4 (scanned from the Minecraft jar on
 *       the test classpath, not hard-coded) are partitioned exactly by
 *       {@link IsolationSecurityPolicy#LOCKED_C2S_ALLOW} / {@link #LOCKED_C2S_DENY}
 *       (9 allowed + 39 denied, no gaps, no overlap);</li>
 *   <li>the runtime {@code LockedPacketFilter} class literals cover the full policy sets;</li>
 *   <li>all new Mixin injection targets (spectate deny, deny-by-default C2S, login duplicate guard,
 *       client tickMovement AFTER+TAIL) exist with the expected 1.19.4 bytecode/API shape;</li>
 *   <li>the 1.19.4 meta restore/clear packet APIs (OverlayMessage, PlayerList, Team, Scoreboard,
 *       BossBar) all exist.</li>
 * </ul>
 */
public class Fabric1194RetrofitSecurityTest {
    private static final String C2S_PLAY = "net.minecraft.network.packet.c2s.play.";
    private static final String S2C_PLAY = "net.minecraft.network.packet.s2c.play.";

    private static Class<?> mc(String name) throws ClassNotFoundException {
        return Class.forName(name, false, Fabric1194RetrofitSecurityTest.class.getClassLoader());
    }

    /** Scans the real Minecraft jar on the test classpath for top-level classes in one package. */
    private static Set<String> actualClassesIn(String packagePath) throws Exception {
        Set<String> names = new TreeSet<>();
        Set<Path> roots = new LinkedHashSet<>();
        for (String cp : System.getProperty("java.class.path", "").split(File.pathSeparator)) {
            if (!cp.isEmpty()) {
                roots.add(Paths.get(cp));
            }
        }
        try {
            roots.add(Paths.get(mc("net.minecraft.client.MinecraftClient")
                    .getProtectionDomain().getCodeSource().getLocation().toURI()));
        } catch (Throwable ignored) {
            // classpath scan above is still authoritative
        }
        for (Path root : roots) {
            if (Files.isDirectory(root)) {
                Path dir = root.resolve(packagePath);
                if (Files.isDirectory(dir)) {
                    try (Stream<Path> s = Files.list(dir)) {
                        s.filter(p -> p.getFileName().toString().endsWith(".class"))
                                .forEach(p -> {
                                    String fn = p.getFileName().toString();
                                    if (!fn.contains("$")) {
                                        names.add(fn.substring(0, fn.length() - 6));
                                    }
                                });
                    }
                }
            } else if (Files.isRegularFile(root) && root.toString().endsWith(".jar")) {
                try (JarFile jf = new JarFile(root.toFile())) {
                    Enumeration<JarEntry> en = jf.entries();
                    while (en.hasMoreElements()) {
                        String n = en.nextElement().getName();
                        if (n.startsWith(packagePath + "/") && n.endsWith(".class")) {
                            String rest = n.substring(packagePath.length() + 1);
                            if (!rest.contains("/") && !rest.contains("$")) {
                                names.add(rest.substring(0, rest.length() - 6));
                            }
                        }
                    }
                }
            }
        }
        return names;
    }

    @Test
    void actual1194C2SPlayPacketListIsExactlyPartitionedByAllowAndDeny() throws Exception {
        Set<String> actual = actualClassesIn("net/minecraft/network/packet/c2s/play");
        // 1.19.4 (protocol 762): the real play-state serverbound packet class count.
        assertEquals(48, actual.size(), "1.19.4 play C2S packet class count changed; review policy tables: " + actual);
        Set<String> allow = IsolationSecurityPolicy.LOCKED_C2S_ALLOW;
        Set<String> deny = IsolationSecurityPolicy.LOCKED_C2S_DENY;
        assertEquals(Set.of(), intersection(allow, deny), "a packet must not be both allowed and denied");
        Set<String> covered = new TreeSet<>(allow);
        covered.addAll(deny);
        assertEquals(actual, covered, "the 39 deny + 9 allow entries must cover every real 1.19.4 C2S play packet");
        assertEquals(9, allow.size(), "minimal allow-list size");
        assertEquals(39, deny.size(), "deny-by-default size");
        assertTrue(allow.contains("CustomPayloadC2SPacket"), "auth channel");
        assertTrue(allow.contains("CommandExecutionC2SPacket"), "chat commands");
        assertTrue(allow.contains("ClientSettingsC2SPacket"), "locale");
        assertTrue(allow.contains("TeleportConfirmC2SPacket"), "void teleport ack");
        assertTrue(allow.contains("KeepAliveC2SPacket"));
        assertTrue(allow.contains("RequestCommandCompletionsC2SPacket"));
        assertTrue(allow.contains("ChatMessageC2SPacket"));
        assertTrue(allow.contains("MessageAcknowledgmentC2SPacket"), "keep signed chat acknowledgments in sync");
        assertTrue(allow.contains("PlayerSessionC2SPacket"), "keep the public chat session up to date");
        org.junit.jupiter.api.Assertions.assertFalse(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.contains("ChatMessageS2CPacket"),
                "filter signed chat before vanilla records the outgoing message");
        assertTrue(deny.contains("SpectatorTeleportC2SPacket"), "P0 spectate must be denied");
        assertTrue(deny.contains("PlayerMoveC2SPacket"));
        assertTrue(deny.contains("UpdatePlayerAbilitiesC2SPacket"));
    }

    @Test
    void everyPolicyNameResolvesToAReal1194PacketClassAndFilterCountsMatch() throws Exception {
        for (String name : IsolationSecurityPolicy.PRE_VOID_S2C_DROP) {
            Class<?> c = mc(S2C_PLAY + name);
            assertEquals(name, c.getSimpleName(), "PRE_VOID_S2C_DROP simple-name mismatch");
        }
        for (String name : IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP) {
            Class<?> c = mc(S2C_PLAY + name);
            assertEquals(name, c.getSimpleName(), "LOCKED_INFO_S2C_DROP simple-name mismatch");
        }
        for (String name : IsolationSecurityPolicy.LOCKED_C2S_DENY) {
            Class<?> c = mc(C2S_PLAY + name);
            assertEquals(name, c.getSimpleName(), "LOCKED_C2S_DENY simple-name mismatch");
        }
        for (String name : IsolationSecurityPolicy.LOCKED_C2S_ALLOW) {
            Class<?> c = mc(C2S_PLAY + name);
            assertEquals(name, c.getSimpleName(), "LOCKED_C2S_ALLOW simple-name mismatch");
        }
        // Runtime instanceof sets must mirror the policy tables 1:1 (no drift).
        assertEquals(IsolationSecurityPolicy.PRE_VOID_S2C_DROP.size(), LockedPacketFilter.preVoidDropClassCount(),
                "LockedPacketFilter PRE_VOID_DROP must cover every policy entry");
        assertEquals(IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.size(), LockedPacketFilter.lockedInfoDropClassCount(),
                "LockedPacketFilter LOCKED_INFO_DROP must cover every policy entry");
        assertEquals(52, IsolationSecurityPolicy.PRE_VOID_S2C_DROP.size(), "pre-void drop policy size");
        assertEquals(9, IsolationSecurityPolicy.LOCKED_INFO_S2C_DROP.size(), "locked info drop policy size");
    }

    @Test
    void newServerHandlersAndLoginDuplicateGuardTargetsExistIn1194() throws Exception {
        Class<?> handler = mc("net.minecraft.server.network.ServerPlayNetworkHandler");
        String[] newTargets = {
                "onSpectatorTeleport", "onUpdatePlayerAbilities", "onRecipeBookData",
                "onRecipeCategoryOptions", "onAdvancementTab", "onUpdateCommandBlock",
                "onUpdateCommandBlockMinecart", "onUpdateStructureBlock", "onUpdateJigsaw",
                "onJigsawGenerating", "onBookUpdate", "onQueryEntityNbt", "onQueryBlockNbt",
                "onResourcePackStatus", "onBoatPaddleState", "onPong", "onMessageAcknowledgment",
                "onHandSwing", "onCloseHandledScreen", "onUpdateDifficulty",
                "onUpdateDifficultyLock", "onPlayerSession"
        };
        for (String name : newTargets) {
            Method found = null;
            for (Method m : handler.getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == 1) {
                    found = m;
                    break;
                }
            }
            assertNotNull(found, "missing ServerPlayNetworkHandler#" + name + " for 1.19.4");
        }
        // Spectate guard must receive the real 1.19.4 SpectatorTeleportC2SPacket.
        Method spectate = handler.getMethod("onSpectatorTeleport", mc(C2S_PLAY + "SpectatorTeleportC2SPacket"));
        assertNotNull(spectate);

        // task-81: early login-phase duplicate check (before vanilla createPlayer kicks the old session).
        Class<?> loginHandler = mc("net.minecraft.server.network.ServerLoginNetworkHandler");
        assertNotNull(loginHandler.getMethod("acceptPlayer"));
        assertNotNull(loginHandler.getDeclaredField("profile"));
        assertNotNull(loginHandler.getDeclaredField("server"));
        assertNotNull(loginHandler.getDeclaredField("connection"));
        assertNotNull(UniLoginServer.class.getMethod("rejectDuplicateLogin",
                mc("net.minecraft.network.ClientConnection"), mc("com.mojang.authlib.GameProfile"),
                mc("net.minecraft.server.MinecraftServer")));
    }

    @Test
    void clientTickMovementInputTickAfterTailShapeExistsIn1194Bytecode() throws Exception {
        Class<?> cpe = mc("net.minecraft.client.network.ClientPlayerEntity");
        Class<?> input = mc("net.minecraft.client.input.Input");
        Field inputField = cpe.getDeclaredField("input");
        assertEquals(input, inputField.getType());
        assertNotNull(cpe.getMethod("tickMovement"));
        assertNotNull(input.getMethod("tick", boolean.class, float.class)); // Input.tick(ZF)V

        // The fields cleared by ClientPlayerEntityMixin must exist in 1.19.4 Input.
        for (String f : new String[]{"movementForward", "movementSideways", "pressingForward",
                "pressingBack", "pressingLeft", "pressingRight", "jumping", "sneaking"}) {
            assertNotNull(input.getDeclaredField(f), "Input field " + f);
        }
        assertNotNull(cpe.getMethod("setVelocity", double.class, double.class, double.class));
        // fallDistance is declared on Entity (inherited by ClientPlayerEntity) on 1.19.4.
        assertNotNull(mc("net.minecraft.entity.Entity").getDeclaredField("fallDistance"));
        assertNotNull(cpe.getMethod("isSneaking"));
        assertNotNull(cpe.getMethod("setSneaking", boolean.class));
        assertNotNull(cpe.getMethod("isSprinting"));
        assertNotNull(cpe.getMethod("setSprinting", boolean.class));

        // Bytecode evidence: ClientPlayerEntity constant pool references Input.tick(ZF)V, i.e. the
        // AFTER target `Lnet/minecraft/client/input/Input;tick(ZF)V` used by the Mixin really exists
        // in tickMovement on 1.19.4 (javap -c: offset 126, before movement/travel consumption).
        byte[] bytes;
        try (InputStream in = cpe.getResourceAsStream("ClientPlayerEntity.class")) {
            assertNotNull(in, "ClientPlayerEntity.class resource");
            bytes = in.readAllBytes();
        }
        String latin = new String(bytes, StandardCharsets.ISO_8859_1);
        assertTrue(latin.contains("(ZF)V"), "ClientPlayerEntity must reference Input.tick(ZF)V on 1.19.4");
        assertTrue(latin.contains("tickMovement"), "tickMovement method name");
        assertTrue(latin.contains("net/minecraft/client/input/Input"), "Input type reference in ClientPlayerEntity");

        // Mixin configs must list the new client/server mixins (client-only entries never load on a server).
        String serverMixins = resource("/unilogin.mixins.json");
        assertTrue(serverMixins.contains("ServerLoginNetworkHandlerMixin"));
        assertTrue(serverMixins.contains("ServerPlayNetworkHandlerMixin"));
        assertTrue(serverMixins.contains("PlayerManagerMixin"));
        String clientMixins = resource("/unilogin.client.mixins.json");
        assertTrue(clientMixins.contains("ClientPlayerEntityMixin"));
        assertTrue(clientMixins.contains("ClientPlayerInteractionManagerMixin"));
        assertTrue(clientMixins.contains("MinecraftClientMixin"));
    }

    @Test
    void metaRestoreAndRelockClearApisExistIn1194() throws Exception {
        Class<?> text = mc("net.minecraft.text.Text");
        Class<?> overlay = mc(S2C_PLAY + "OverlayMessageS2CPacket");
        assertNotNull(overlay.getConstructor(text));

        Class<?> playerList = mc(S2C_PLAY + "PlayerListS2CPacket");
        assertNotNull(playerList.getMethod("entryFromPlayer", java.util.Collection.class));
        assertNotNull(playerList.getConstructor(java.util.EnumSet.class, java.util.Collection.class));
        assertNotNull(playerList.getMethod("getEntries"));
        Class<?> entry = mc(S2C_PLAY + "PlayerListS2CPacket$Entry");
        assertNotNull(entry.getMethod("profileId"));
        assertNotNull(entry.getMethod("profile"));

        Class<?> playerRemove = mc(S2C_PLAY + "PlayerRemoveS2CPacket");
        assertNotNull(playerRemove.getConstructor(List.class));
        assertNotNull(playerRemove.getMethod("profileIds"));

        Class<?> team = mc(S2C_PLAY + "TeamS2CPacket");
        Class<?> teamClass = mc("net.minecraft.scoreboard.Team");
        assertNotNull(team.getMethod("updateTeam", teamClass, boolean.class));
        assertNotNull(team.getMethod("updateRemovedTeam", teamClass));

        Class<?> sb = mc("net.minecraft.scoreboard.ServerScoreboard");
        Class<?> objective = mc("net.minecraft.scoreboard.ScoreboardObjective");
        Class<?> score = mc("net.minecraft.scoreboard.ScoreboardPlayerScore");
        Class<?> updateMode = mc("net.minecraft.scoreboard.ServerScoreboard$UpdateMode");
        assertNotNull(sb.getMethod("getTeams"));
        assertNotNull(sb.getMethod("getObjectives"));
        assertNotNull(sb.getMethod("getAllPlayerScores", objective));
        assertNotNull(sb.getMethod("getObjectiveForSlot", int.class));
        assertNotNull(sb.getMethod("createChangePackets", objective));
        assertNotNull(mc("net.minecraft.scoreboard.Scoreboard").getMethod("getAllPlayerScores", objective));
        assertNotNull(score.getMethod("getPlayerName"));
        assertNotNull(objective.getMethod("getName"));

        Class<?> scoreUpdate = mc(S2C_PLAY + "ScoreboardPlayerUpdateS2CPacket");
        Constructor<?> su = scoreUpdate.getConstructor(updateMode, String.class, String.class, int.class);
        assertNotNull(su);
        assertNotNull(updateMode.getField("REMOVE"));
        Class<?> objUpdate = mc(S2C_PLAY + "ScoreboardObjectiveUpdateS2CPacket");
        assertNotNull(objUpdate.getConstructor(objective, int.class));
        assertTrue((int) objUpdate.getField("REMOVE_MODE").get(null) == 1, "REMOVE_MODE == 1");
        Class<?> display = mc(S2C_PLAY + "ScoreboardDisplayS2CPacket");
        assertNotNull(display.getConstructor(int.class, objective));
        assertNotNull(display.getMethod("getName"));

        Class<?> bossBarPacket = mc(S2C_PLAY + "BossBarS2CPacket");
        Class<?> bossBar = mc("net.minecraft.entity.boss.BossBar");
        assertNotNull(bossBarPacket.getMethod("add", bossBar));
        assertNotNull(bossBarPacket.getMethod("remove", java.util.UUID.class));
        Class<?> bbm = mc("net.minecraft.entity.boss.BossBarManager");
        assertNotNull(bbm.getMethod("getAll"));
        assertNotNull(bbm.getMethod("onPlayerConnect", mc("net.minecraft.server.network.ServerPlayerEntity")));
        assertNotNull(mc("net.minecraft.entity.boss.ServerBossBar").getMethod("getPlayers"));
        assertNotNull(bossBar.getMethod("getUuid"));
    }

    private static Set<String> intersection(Set<String> a, Set<String> b) {
        Set<String> out = new TreeSet<>(a);
        out.retainAll(b);
        return out;
    }

    private static String resource(String path) throws Exception {
        try (InputStream in = Fabric1194RetrofitSecurityTest.class.getResourceAsStream(path)) {
            assertNotNull(in, "missing resource " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
