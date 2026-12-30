package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.network.protocol.game.ClientboundChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;

import org.junit.jupiter.api.Test;

/**
 * task-104: real 1.17.1 packet classification for the remaining locked information channels.
 * 1.17.1 has a single ClientboundChatPacket with ChatType (CHAT / SYSTEM / GAME_INFO):
 * other players' chat = CHAT with a non-zero sender; join/leave and death broadcasts = SYSTEM
 * translatable messages; UniLogin's own messages are SYSTEM literal text (ServerPlayer.sendMessage
 * with Util.NIL_UUID) and must never be dropped.
 */
class LockedInfoFilterTest {
    private static final UUID ZERO = new UUID(0L, 0L);
    private static final UUID OTHER = UUID.fromString("11111111-2222-3333-4444-555555555555");

    private static ClientboundChatPacket chat(String text, ChatType type, UUID sender) {
        return new ClientboundChatPacket(new TextComponent(text), type, sender);
    }

    private static ClientboundChatPacket translatable(String key, ChatType type, UUID sender) {
        return new ClientboundChatPacket(new TranslatableComponent(key, new TextComponent("arg")), type, sender);
    }

    @Test
    void otherPlayersChatIsDroppedButUniLoginAndServerFeedbackIsKept() {
        // another player's chat: CHAT + non-zero sender -> drop
        assertTrue(LockedPacketFilter.shouldDropLockedChat(chat("hello from B", ChatType.CHAT, OTHER)));
        // zero-sender CHAT is server/UniLogin-style feedback -> keep
        assertFalse(LockedPacketFilter.shouldDropLockedChat(chat("server feedback", ChatType.CHAT, ZERO)));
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
        assertFalse(LockedPacketFilter.shouldDropLockedChat(new ClientboundTabListPacket(new TextComponent("h"), new TextComponent("f"))));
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
        assertTrue(LockedPacketFilter.shouldDropLockedInfo(new ClientboundTabListPacket(
                new TextComponent("Header"), new TextComponent("Footer"))));
        assertTrue(LockedPacketFilter.shouldDropLockedInfo(new ClientboundPlayerCombatKillPacket(1, 2, new TextComponent("died"))));
        // ClientboundChatPacket is filtered selectively, not by the unconditional locked-info list
        assertFalse(LockedPacketFilter.shouldDropLockedInfo(chat("hi", ChatType.SYSTEM, ZERO)));
    }
}
