package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import net.minecraft.network.play.server.SChatPacket;
import net.minecraft.network.play.server.SCombatPacket;
import net.minecraft.network.play.server.SPlayerListHeaderFooterPacket;
import net.minecraft.util.text.ChatType;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.TranslationTextComponent;

import org.junit.jupiter.api.Test;

/**
 * task-104: real 1.16.5 packet classification for the remaining locked information channels.
 * 1.16.5 has a single SChatPacket with ChatType (CHAT / SYSTEM / GAME_INFO): other players' chat
 * = CHAT with a non-zero sender; join/leave and death broadcasts = SYSTEM translatable messages;
 * UniLogin's own messages are SYSTEM literal text (sendMessage(component, Util.NIL_UUID)) and must
 * never be dropped.
 */
class LockedInfoFilterTest {
    private static final UUID ZERO = new UUID(0L, 0L);
    private static final UUID OTHER = UUID.fromString("11111111-2222-3333-4444-555555555555");

    private static SChatPacket chat(String text, ChatType type, UUID sender) {
        return new SChatPacket(new StringTextComponent(text), type, sender);
    }

    private static SChatPacket translatable(String key, ChatType type, UUID sender) {
        return new SChatPacket(new TranslationTextComponent(key, new StringTextComponent("arg")), type, sender);
    }

    @Test
    void otherPlayersChatIsDroppedButUniLoginAndServerFeedbackIsKept() {
        // 1.16.5: every player chat / /me broadcast is ChatType.CHAT -> dropped while locked
        // (the dedicated-server runtime jar omits SChatPacket's client-only getters, so
        // classification is by ChatType: CHAT = player chat, SYSTEM = server/UniLogin text).
        assertTrue(LockedPacketFilter.shouldDropLockedChat(chat("hello from B", ChatType.CHAT, OTHER)));
        assertTrue(LockedPacketFilter.shouldDropLockedChat(chat("player chat with zero sender id", ChatType.CHAT, ZERO)));
        // UniLogin's own chat: sendMessage(component, Util.NIL_UUID) -> SYSTEM literal -> keep
        assertFalse(LockedPacketFilter.shouldDropLockedChat(chat("[UniLogin] Please log in: /login <password>.", ChatType.SYSTEM, ZERO)));
        assertFalse(LockedPacketFilter.shouldDropLockedChat(chat("Incorrect password.", ChatType.SYSTEM, ZERO)));
        assertFalse(LockedPacketFilter.shouldDropLockedChat(chat("Login successful. Welcome back!", ChatType.SYSTEM, ZERO)));
        assertFalse(LockedPacketFilter.shouldDropLockedChat(chat("Logged out. [Window login]", ChatType.SYSTEM, ZERO)));
        // command feedback / other non-join-leave system messages -> keep
        assertFalse(LockedPacketFilter.shouldDropLockedChat(translatable("commands.generic.unknown", ChatType.SYSTEM, ZERO)));
        assertFalse(LockedPacketFilter.shouldDropLockedChat(translatable("chat.type.advancement.task", ChatType.SYSTEM, ZERO)));
        // GAME_INFO (actionbar-class) -> keep
        assertFalse(LockedPacketFilter.shouldDropLockedChat(chat("some game info", ChatType.GAME_INFO, ZERO)));
        // non-chat packets are not this classifier's business
        assertFalse(LockedPacketFilter.shouldDropLockedChat(new SPlayerListHeaderFooterPacket()));
    }

    @Test
    void joinLeaveAndDeathSystemMessagesAreDropped() {
        for (String key : new String[]{"multiplayer.player.joined", "multiplayer.player.left",
                "multiplayer.player.joined.renamed", "death.attack.generic", "death.attack.outOfWorld",
                "death.fell.assist", "death.attack.player"}) {
            assertTrue(LockedPacketFilter.shouldDropLockedChat(translatable(key, ChatType.SYSTEM, ZERO)), key);
        }
        // death/join messages are dropped regardless of a non-zero sender as well
        assertTrue(LockedPacketFilter.shouldDropLockedChat(translatable("death.attack.mob", ChatType.SYSTEM, OTHER)));
        for (String key : new String[] {"commands.message.display.incoming", "chat.type.team.text"}) {
            assertTrue(LockedPacketFilter.shouldDropLockedChat(translatable(key, ChatType.SYSTEM, OTHER)));
            assertTrue(LockedPacketFilter.shouldDropLockedChat(translatable(key, ChatType.SYSTEM, ZERO)));
            assertTrue(LockedPacketFilter.shouldDropLockedChat(translatable(key, ChatType.CHAT, ZERO)));
        }
    }

    @Test
    void tabListAndCombatKillAreLockedInfoPackets() {
        assertTrue(LockedPacketFilter.shouldDropLockedInfo(new SPlayerListHeaderFooterPacket()));
        assertTrue(LockedPacketFilter.shouldDropLockedInfo(new SCombatPacket()));
        // SChatPacket is filtered selectively, not by the unconditional locked-info list
        assertFalse(LockedPacketFilter.shouldDropLockedInfo(chat("hi", ChatType.SYSTEM, ZERO)));
    }
}
