package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundChatPacket;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;
import net.minecraft.network.protocol.game.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.game.ServerboundPongPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.resources.ResourceLocation;

import io.netty.buffer.Unpooled;

import org.junit.jupiter.api.Test;

/**
 * 1.18.2-Forge retrospective security filters test (task-78/82/93/96/104): validates the real
 * 1.18.2 runtime packet class lists by reflection, the C2S allowlist/deny behavior, the pre-void
 * world-data filter, locked metadata drop sets, and the 1.18.2 single ClientboundChatPacket
 * classification (other players' chat / join-leave / death hidden, UniLogin literal SYSTEM and
 * GAME_INFO kept). No Minecraft server is started.
 */
class ForgePacketSecurityTest {
    private static Set<String> simpleNames(List<Class<?>> classes) {
        Set<String> out = new HashSet<>();
        for (Class<?> c : classes) {
            out.add(c.getSimpleName());
        }
        return out;
    }

    @Test
    void preVoidDropSetIsReal1182PacketsAndNeverDropsLoginOrReminderPackets() {
        List<Class<?>> drop = ForgeLockedPacketFilter.preVoidDropClasses();
        assertTrue(drop.size() >= 55, "pre-void world-data drop set: " + drop.size());
        Set<String> names = new HashSet<>();
        for (Class<?> c : drop) {
            assertNotNull(c);
            assertTrue(Packet.class.isAssignableFrom(c), c.getName() + " must be a real 1.18.2 Packet");
            assertTrue(c.getName().startsWith("net.minecraft.network.protocol.game.Clientbound"),
                    "not a 1.18.2 clientbound play packet: " + c.getName());
            assertTrue(names.add(c.getSimpleName()), "duplicate drop class " + c.getSimpleName());
        }
        for (String required : new String[]{
                "ClientboundLevelChunkWithLightPacket", "ClientboundLightUpdatePacket",
                "ClientboundBlockUpdatePacket", "ClientboundAddPlayerPacket",
                "ClientboundPlayerPositionPacket", "ClientboundSetTimePacket",
                "ClientboundBossEventPacket", "ClientboundSetPlayerTeamPacket",
                "ClientboundSetObjectivePacket", "ClientboundSetDisplayObjectivePacket",
                "ClientboundSetScorePacket"}) {
            assertTrue(names.contains(required), "pre-void drop set must contain " + required);
        }
        // Crucial packets that must pass so a locked player can log in, enter void and see the
        // reminders: Login/Respawn/custom payload/keep-alive/title/subtitle/actionbar/chat.
        for (String kept : new String[]{
                "ClientboundLoginPacket", "ClientboundRespawnPacket", "ClientboundCustomPayloadPacket",
                "ClientboundKeepAlivePacket", "ClientboundSetTitleTextPacket",
                "ClientboundSetSubtitleTextPacket", "ClientboundSetActionBarTextPacket",
                "ClientboundSetTitlesAnimationPacket", "ClientboundClearTitlesPacket",
                "ClientboundChatPacket"}) {
            assertFalse(names.contains(kept), "pre-void filter must NOT drop " + kept);
        }
    }

    @Test
    void lockedInfoDropSetCoversTeamsScoreboardsBossBarsTabAndDeathScreen() {
        Set<String> names = simpleNames(ForgeLockedPacketFilter.lockedInfoDropClasses());
        for (String required : new String[]{
                "ClientboundSetPlayerTeamPacket", "ClientboundSetObjectivePacket",
                "ClientboundSetDisplayObjectivePacket", "ClientboundSetScorePacket",
                "ClientboundBossEventPacket", "ClientboundTabListPacket",
                "ClientboundPlayerCombatKillPacket"}) {
            assertTrue(names.contains(required), "locked info drop set must contain " + required);
        }
        for (Class<?> c : ForgeLockedPacketFilter.lockedInfoDropClasses()) {
            assertTrue(Packet.class.isAssignableFrom(c), c.getName() + " must be a Packet");
        }
        assertFalse(names.contains("ClientboundChatPacket"), "chat is classified selectively, not dropped wholesale");
    }

    @Test
    void c2sAllowlistIsExactAndDeniesSpectateContainersQueriesAbilitiesAndCreative() throws Exception {
        Set<String> allow = simpleNames(ForgeLockedPacketFilter.lockedC2SAllowClasses());
        assertEquals(11, allow.size(), "exact C2S allowlist size: " + allow);
        for (String required : new String[]{
                "ServerboundCustomPayloadPacket", "ServerboundClientInformationPacket",
                "ServerboundKeepAlivePacket", "ServerboundAcceptTeleportationPacket",
                "ServerboundChatPacket", "ServerboundCommandSuggestionPacket",
                "ServerboundMovePlayerPacket", "ServerboundPlayerActionPacket",
                "ServerboundUseItemOnPacket", "ServerboundUseItemPacket",
                "ServerboundInteractPacket"}) {
            assertTrue(allow.contains(required), "allowlist missing " + required);
        }
        for (Class<?> c : ForgeLockedPacketFilter.lockedC2SAllowClasses()) {
            assertTrue(Packet.class.isAssignableFrom(c), c.getName() + " must be a Packet");
            assertTrue(c.getName().startsWith("net.minecraft.network.protocol.game.Serverbound"),
                    "allowlist must be 1.18.2 serverbound packets: " + c.getName());
        }
        for (String denied : new String[]{
                "ServerboundTeleportToEntityPacket", "ServerboundSetCreativeModeSlotPacket",
                "ServerboundContainerClickPacket", "ServerboundContainerButtonClickPacket",
                "ServerboundContainerClosePacket", "ServerboundPlaceRecipePacket",
                "ServerboundPlayerAbilitiesPacket", "ServerboundPlayerCommandPacket",
                "ServerboundPlayerInputPacket", "ServerboundMoveVehiclePacket",
                "ServerboundPaddleBoatPacket", "ServerboundBlockEntityTagQuery",
                "ServerboundEntityTagQuery", "ServerboundSetCommandBlockPacket",
                "ServerboundSetCommandMinecartPacket", "ServerboundSetStructureBlockPacket",
                "ServerboundSetJigsawBlockPacket", "ServerboundJigsawGeneratePacket",
                "ServerboundSignUpdatePacket", "ServerboundEditBookPacket",
                "ServerboundRecipeBookSeenRecipePacket", "ServerboundRecipeBookChangeSettingsPacket",
                "ServerboundRenameItemPacket", "ServerboundResourcePackPacket",
                "ServerboundSeenAdvancementsPacket", "ServerboundPickItemPacket",
                "ServerboundSelectTradePacket", "ServerboundSetBeaconPacket",
                "ServerboundSetCarriedItemPacket", "ServerboundSwingPacket",
                "ServerboundChangeDifficultyPacket", "ServerboundLockDifficultyPacket",
                "ServerboundClientCommandPacket"}) {
            Class<?> real = Class.forName("net.minecraft.network.protocol.game." + denied);
            assertTrue(Packet.class.isAssignableFrom(real), denied + " must be a real 1.18.2 packet");
            assertFalse(allow.contains(denied), "C2S allowlist must DENY " + denied);
        }

        // Behavior via real packet instances (not just the class-name list).
        assertFalse(ForgeLockedPacketFilter.shouldDropLockedC2S(new ServerboundKeepAlivePacket(123L)));
        assertFalse(ForgeLockedPacketFilter.shouldDropLockedC2S(new ServerboundAcceptTeleportationPacket(7)));
        assertTrue(ForgeLockedPacketFilter.shouldDropLockedC2S(new ServerboundTeleportToEntityPacket(UUID.randomUUID())),
                "P0: spectate teleport must be denied");
        assertTrue(ForgeLockedPacketFilter.shouldDropLockedC2S(new ServerboundPongPacket(0)));
        // Any packet outside the allowlist (even a foreign mod's Packet) is denied by default.
        Packet<?> unknown = (Packet<?>) Proxy.newProxyInstance(Packet.class.getClassLoader(),
                new Class<?>[]{Packet.class}, (proxy, method, args) -> null);
        assertTrue(ForgeLockedPacketFilter.shouldDropLockedC2S(unknown));
        assertTrue(ForgeLockedPacketFilter.shouldDropLockedC2S(null));
    }

    @Test
    void outboundWorldDataAndMetadataFiltersBehaveOnReal1182Packets() {
        // Null BlockState is fine: the filter only checks the packet class (instanceof), never reads
        // the state; this avoids bootstrapping the block/item registries in a plain JUnit JVM.
        Packet<?> blockUpdate = new ClientboundBlockUpdatePacket(new BlockPos(0, 64, 0), null);
        assertTrue(ForgeLockedPacketFilter.shouldDrop(blockUpdate), "pre-void blocks must be dropped");
        assertFalse(ForgeLockedPacketFilter.shouldDropLockedInfo(blockUpdate));

        // Metadata classes are dropped both pre-void and for the whole locked void episode.
        Packet<?> display = new ClientboundSetDisplayObjectivePacket(1, null);
        assertTrue(ForgeLockedPacketFilter.shouldDrop(display));
        assertTrue(ForgeLockedPacketFilter.shouldDropLockedInfo(display));
        Packet<?> tab = new ClientboundTabListPacket(new TextComponent(""), new TextComponent(""));
        assertFalse(ForgeLockedPacketFilter.shouldDrop(tab), "TabList is locked-info, not world-data");
        assertTrue(ForgeLockedPacketFilter.shouldDropLockedInfo(tab));

        // Login/respawn-adjacent and reminder packets must always pass the pre-void filter.
        Packet<?> actionbar = new ClientboundSetActionBarTextPacket(new TextComponent("x"));
        Packet<?> title = new ClientboundSetTitleTextPacket(new TextComponent("Register"));
        Packet<?> subtitle = new ClientboundSetSubtitleTextPacket(new TextComponent("/register <password> <confirm>"));
        Packet<?> payload = new ClientboundCustomPayloadPacket(
                new ResourceLocation("unilogin", "auth"), new FriendlyByteBuf(Unpooled.buffer()));
        Packet<?> keepAlive = new ClientboundKeepAlivePacket(42L);
        Packet<?> chat = new ClientboundChatPacket(new TextComponent("hi"), ChatType.SYSTEM, Util.NIL_UUID);
        for (Packet<?> p : new Packet<?>[]{actionbar, title, subtitle, payload, keepAlive, chat}) {
            assertFalse(ForgeLockedPacketFilter.shouldDrop(p), "must not pre-void drop " + p.getClass().getSimpleName());
            assertFalse(ForgeLockedPacketFilter.shouldDropLockedInfo(p),
                    "must not locked-info drop " + p.getClass().getSimpleName());
        }
    }

    @Test
    void lockedChatClassificationUses1182SingleChatPacketAndChatType() {
        // UniLogin's own feedback: literal SYSTEM with nil UUID -> kept.
        Packet<?> own = new ClientboundChatPacket(new TextComponent("[UniLogin] Please log in"),
                ChatType.SYSTEM, Util.NIL_UUID);
        assertFalse(ForgeIsolationGuard.shouldDropLockedChat(own));
        assertFalse(ForgeIsolationGuard.isJoinLeaveSystemMessage(own));

        // Another player's CHAT (non-nil sender) -> dropped; nil-sender CHAT is server chat -> kept.
        UUID other = UUID.randomUUID();
        assertTrue(ForgeIsolationGuard.shouldDropLockedChat(
                new ClientboundChatPacket(new TextComponent("other player"), ChatType.CHAT, other)));
        assertFalse(ForgeIsolationGuard.shouldDropLockedChat(
                new ClientboundChatPacket(new TextComponent("server"), ChatType.CHAT, new UUID(0L, 0L))));

        // Join/leave and death messages are translatable SYSTEM -> dropped; other SYSTEM kept.
        for (String key : new String[]{"multiplayer.player.joined", "multiplayer.player.left",
                "multiplayer.player.joined.renamed"}) {
            Packet<?> join = new ClientboundChatPacket(new TranslatableComponent(key, "GrdA"), ChatType.SYSTEM, Util.NIL_UUID);
            assertTrue(ForgeIsolationGuard.isJoinLeaveSystemMessage(join), key);
            assertTrue(ForgeIsolationGuard.shouldDropLockedChat(join), key);
        }
        Packet<?> death = new ClientboundChatPacket(new TranslatableComponent("death.attack.generic", "GrdA"),
                ChatType.SYSTEM, Util.NIL_UUID);
        assertTrue(ForgeIsolationGuard.shouldDropLockedChat(death), "death message hidden");
        assertFalse(ForgeIsolationGuard.isJoinLeaveSystemMessage(death));
        for (String key : new String[] {"commands.message.display.incoming", "chat.type.team.text"}) {
            assertTrue(ForgeIsolationGuard.shouldDropLockedChat(new ClientboundChatPacket(
                    new TranslatableComponent(key, "GrdA", "private"), ChatType.SYSTEM, Util.NIL_UUID)));
            assertTrue(ForgeIsolationGuard.shouldDropLockedChat(new ClientboundChatPacket(
                    new TranslatableComponent(key, "GrdA", "private"), ChatType.CHAT, Util.NIL_UUID)));
        }
        Packet<?> otherSystem = new ClientboundChatPacket(new TranslatableComponent("commands.time.query"), ChatType.SYSTEM, Util.NIL_UUID);
        assertFalse(ForgeIsolationGuard.shouldDropLockedChat(otherSystem));
        // GAME_INFO (actionbar-class chat) -> kept.
        assertFalse(ForgeIsolationGuard.shouldDropLockedChat(
                new ClientboundChatPacket(new TextComponent("bar"), ChatType.GAME_INFO, Util.NIL_UUID)));
        // Non-chat packets are never classified as chat.
        assertFalse(ForgeIsolationGuard.shouldDropLockedChat(new ClientboundSetActionBarTextPacket(new TextComponent("x"))));
        assertFalse(ForgeIsolationGuard.shouldDropLockedChat(null));
    }

    @Test
    void forgeSourcesUseOnly1182ApisNo1201OnlyImports() throws Exception {
        for (String forbidden : new String[]{
                "ClientboundSystemChatPacket", "ClientboundPlayerInfoUpdatePacket",
                "ClientboundPlayerInfoRemovePacket", "ClientboundHurtAnimationPacket",
                "ClientboundDamageEventPacket", "ClientboundChunksBiomesPacket",
                "ClientboundBundlePacket", "ClientboundDisguisedChatPacket",
                "ClientboundPlayerChatPacket", "ClientboundCustomChatCompletionsPacket",
                "net.minecraft.core.registries.Registries", "net.minecraftforge.event.level.BlockEvent"}) {
            try (Stream<Path> files = Files.walk(Path.of("src/main/java/io/github/codfish789/unilogin/forge"))) {
                for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
                    for (String line : Files.readAllLines(p)) {
                        String t = line.trim();
                        if (t.startsWith("import ") && t.contains(forbidden)) {
                            throw new AssertionError("1.20.1-only API import in " + p + ": " + t);
                        }
                    }
                }
            }
        }
        String src = Files.readString(Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeBridge.java"));
        assertTrue(src.contains("ClientboundPlayerInfoPacket.Action.ADD_PLAYER"), "1.18.2 legacy Tab resync");
        assertTrue(src.contains("ServerScoreboard.Method.REMOVE"), "1.18.2 score clear");
        assertTrue(src.contains("Scoreboard.DISPLAY_SLOTS"), "19 display slots cleared/restored");
        assertTrue(src.contains("createRemovePacket(bar.getId())"), "viewer BossBar remove packet");
        assertTrue(src.contains("ClientboundTabListPacket"), "Tab header/footer cleared on relock");
        String events = Files.readString(Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeEvents.java"));
        assertTrue(events.contains("prepareEarlyJoin"), "early join session preparation");
        assertTrue(events.contains("VOID_MOVE_EPSILON"), "void freeze 1e-4 epsilon");
        assertTrue(events.contains("setOnGround(true)"), "void freeze onGround reset");
    }
}
