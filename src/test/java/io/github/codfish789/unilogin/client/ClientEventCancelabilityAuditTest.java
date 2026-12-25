package io.github.codfish789.unilogin.client;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;

import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.client.event.MovementInputUpdateEvent;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

import io.github.codfish789.unilogin.core.protocol.Messages;
import io.github.codfish789.unilogin.forge.ForgeEvents;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * task-125 P0 hotfix regression: Forge 40.2.34 event cancelability audit + non-cancelable empty
 * click crash guard.
 *
 * <p>Facts checked directly against the Forge 40.2.34 mapped jar annotations ({@code javap -v}):</p>
 * <ul>
 *   <li>{@code PlayerInteractEvent} base and its client-only {@code RightClickEmpty} /
 *       {@code LeftClickEmpty} subclasses are NOT {@code @Cancelable}; calling
 *       {@code setCanceled(true)} on them throws {@link UnsupportedOperationException} (the P0
 *       client crash when a locked player clicks empty air). They have no block/entity prediction
 *       or server action, so the local lock skips them.</li>
 *   <li>The server-side concrete subclasses ({@code RightClickBlock}, {@code RightClickItem},
 *       {@code LeftClickBlock}, {@code EntityInteract}, {@code EntityInteractSpecific}) ARE
 *       {@code @Cancelable} and stay cancelled with ghost resync.</li>
 *   <li>{@code LivingChangeTargetEvent} is @Cancelable in Forge 40.2.34 (unlike 1.16.5's
 *       non-cancelable LivingSetAttackTargetEvent, which still exists here and is NOT used by
 *       this branch); existing mob targets are cleared on lock transitions.</li>
 *   <li>{@code PlayerContainerEvent.Open} and {@code PlayerSleepInBedEvent} are NOT @Cancelable:
 *       the cancel helper skips them and existing fallbacks (closeContainer / setResult) remain.</li>
 * </ul>
 */
class ClientEventCancelabilityAuditTest {
    @AfterEach
    void resetClientState() {
        try {
            ClientState.reset();
        } catch (Throwable ignored) {
            // best effort
        }
    }

    @Test
    void cancelableEventsWeCancelAreReallyAnnotatedCancelable() {
        for (Class<?> c : new Class<?>[]{
                InputEvent.ClickInputEvent.class, AttackEntityEvent.class,
                ServerChatEvent.class, CommandEvent.class,
                LivingChangeTargetEvent.class, LivingAttackEvent.class,
                LivingHurtEvent.class, LivingDamageEvent.class,
                LivingEntityUseItemEvent.Start.class, LivingEntityUseItemEvent.Tick.class,
                BlockEvent.BreakEvent.class, BlockEvent.EntityPlaceEvent.class,
                ItemTossEvent.class, EntityItemPickupEvent.class,
                EntityMountEvent.class, EntityTravelToDimensionEvent.class,
                PlayerInteractEvent.RightClickBlock.class, PlayerInteractEvent.RightClickItem.class,
                PlayerInteractEvent.LeftClickBlock.class, PlayerInteractEvent.EntityInteract.class,
                PlayerInteractEvent.EntityInteractSpecific.class}) {
            assertTrue(c.isAnnotationPresent(Cancelable.class),
                    c.getName() + " must be @Cancelable in Forge 40.2.34 before we cancel it");
        }
    }

    @Test
    void nonCancelableEventsAreKnownAndHaveFallbacks() throws Exception {
        for (Class<?> c : new Class<?>[]{
                PlayerInteractEvent.class,
                PlayerInteractEvent.RightClickEmpty.class, PlayerInteractEvent.LeftClickEmpty.class,
                PlayerContainerEvent.Open.class, PlayerSleepInBedEvent.class,
                MovementInputUpdateEvent.class, ServerStartingEvent.class,
                LivingSetAttackTargetEvent.class}) {
            assertFalse(c.isAnnotationPresent(Cancelable.class),
                    c.getName() + " is NOT @Cancelable in Forge 40.2.34; setCanceled would throw UOE");
        }
        // Precondition: direct setCanceled on a real non-cancelable event blows up exactly like
        // the old ClientEvents.onLocalInteract did for a locked empty click.
        Event nonCancelable = new Event();
        assertFalse(nonCancelable.isCancelable());
        assertThrows(UnsupportedOperationException.class, () -> nonCancelable.setCanceled(true));
        assertThrows(UnsupportedOperationException.class, () -> new ServerStartingEvent(null).setCanceled(true));
    }

    @Test
    void cancelHelperChecksCancelabilityAndCatchesUoe() throws Exception {
        Method cancel = ForgeEvents.class.getDeclaredMethod("cancel", Event.class);
        assertNotNull(cancel);
        assertTrue(Modifier.isStatic(cancel.getModifiers()));
        assertTrue(Modifier.isPrivate(cancel.getModifiers()));
        cancel.setAccessible(true);

        Event plain = new Event();
        assertEquals(Boolean.FALSE, cancel.invoke(null, plain), "non-cancelable event must not be cancelled");
        assertFalse(plain.isCanceled());

        Event probe = new Event() {
            @Override
            public boolean isCancelable() {
                return true;
            }
        };
        assertEquals(Boolean.TRUE, cancel.invoke(null, probe), "cancelable event must be cancelled");
        assertTrue(probe.isCanceled());

        Event liesAboutCancelability = new Event() {
            @Override
            public boolean isCancelable() {
                return true;
            }

            @Override
            public void setCanceled(boolean value) {
                throw new UnsupportedOperationException("simulated loader mismatch");
            }
        };
        assertEquals(Boolean.FALSE, cancel.invoke(null, liesAboutCancelability),
                "UnsupportedOperationException must be caught and reported as not-cancelled");
        assertEquals(Boolean.FALSE, cancel.invoke(null, new Object[]{null}));
    }

    @Test
    void emptyClickIsNonCancelableAndNeverCrashesClientOrServerHandler() throws Exception {
        PlayerInteractEvent.RightClickEmpty right = allocate(PlayerInteractEvent.RightClickEmpty.class);
        PlayerInteractEvent.LeftClickEmpty left = allocate(PlayerInteractEvent.LeftClickEmpty.class);
        assertFalse(right.isCancelable(), "precondition: RightClickEmpty is not cancelable");
        assertFalse(left.isCancelable(), "precondition: LeftClickEmpty is not cancelable");
        // Exactly the old crash: unconditionally calling setCanceled(true) on a locked empty click.
        assertThrows(UnsupportedOperationException.class, () -> right.setCanceled(true));
        assertThrows(UnsupportedOperationException.class, () -> left.setCanceled(true));

        // New helper: skip, return false, do not throw, do not mark the event cancelled.
        assertDoesNotThrow(() -> ClientEvents.cancelLocalInteraction(right));
        assertDoesNotThrow(() -> ClientEvents.cancelLocalInteraction(left));
        assertFalse(ClientEvents.cancelLocalInteraction(right));
        assertFalse(ClientEvents.cancelLocalInteraction(left));
        assertFalse(right.isCanceled());
        assertFalse(left.isCanceled());
        assertFalse(ClientEvents.cancelLocalInteraction(null), "null-safe helper");

        // Handlers must not throw when the non-cancelable client-only event reaches them.
        Messages.Challenge ch = allocate(Messages.Challenge.class);
        ClientState.phase = ClientState.Phase.CHALLENGE_READY;
        ClientState.challenge = ch;
        assertTrue(ClientState.interactionLocked(), "precondition: locked challenge state");
        assertDoesNotThrow(() -> ClientEvents.onLocalInteract(right));
        assertDoesNotThrow(() -> ClientEvents.onLocalInteract(left));
        assertFalse(right.isCanceled());
        assertFalse(left.isCanceled());
        // Server handler also receives such subclasses only defensively; it must skip, not cancel.
        assertDoesNotThrow(() -> ForgeEvents.onInteract(right));
        assertDoesNotThrow(() -> ForgeEvents.onInteract(left));
        assertFalse(right.isCanceled());
    }

    @Test
    void lockPolicyStillLocksChallengeStatesAndUnlocksAfterAuth() throws Exception {
        Messages.Challenge ch = allocate(Messages.Challenge.class);
        ClientState.reset();
        assertFalse(ClientState.interactionLocked(), "disconnected/no-challenge must not lock");
        ClientState.phase = ClientState.Phase.CHALLENGE_READY;
        ClientState.challenge = ch;
        assertTrue(ClientState.interactionLocked(), "accepted challenge + unauthenticated keeps local lock");
        ClientState.phase = ClientState.Phase.AUTHENTICATED;
        assertFalse(ClientState.interactionLocked(), "authenticated must unlock local interaction");
        ClientState.phase = ClientState.Phase.CHAT_MODE;
        assertTrue(ClientState.interactionLocked(), "chat-mode locked episode keeps local lock");
        ClientState.phase = ClientState.Phase.INCOMPATIBLE;
        assertFalse(ClientState.interactionLocked(), "incompatible/no-mod session is not locally locked");
        ClientState.reset();
        assertFalse(ClientState.interactionLocked());
    }

    @Test
    void sourceGuardsPrecedeEveryCancelAndMobTargetClearIsWired() throws Exception {
        String client = Files.readString(Path.of(
                "src/main/java/io/github/codfish789/unilogin/client/ClientEvents.java"));
        String forge = Files.readString(Path.of(
                "src/main/java/io/github/codfish789/unilogin/forge/ForgeEvents.java"));
        assertTrue(client.contains("!event.isCancelable()"), "local interact must check isCancelable before cancel");
        assertTrue(client.contains("catch (UnsupportedOperationException"), "local interact must guard UOE");
        assertTrue(client.contains("cancelLocalInteraction(event)"), "onLocalInteract must route through the guard");
        assertTrue(client.contains("onLocalAttack") && client.contains("event.isCancelable()"),
                "onLocalAttack must be guarded");
        assertTrue(client.contains("InputEvent.ClickInputEvent") && client.contains("event.isCancelable()"),
                "onInteractionKey must be guarded");
        assertTrue(forge.contains("event == null || !event.isCancelable()"),
                "ForgeEvents.cancel must check isCancelable before setCanceled");
        assertTrue(forge.contains("if (!cancel(event))"), "onInteract/onAttack must only resync after a real cancel");
        assertTrue(forge.contains("clearMobTargetsForLocked"), "lock transition must clear existing mob targets");
        assertTrue(forge.contains("mob.setTarget(null)") && forge.contains("mob.getLastHurtByMob() == player"),
                "mob target + retaliation memory cleared");
        // Only the two bytecode-verified @Cancelable events (ServerChatEvent / CommandEvent) use
        // direct setCanceled; the third occurrence is inside the isCancelable-guarded cancel(Event)
        // helper. Every other handler routes through cancel(Event).
        int direct = count(forge, "event.setCanceled(true)");
        assertEquals(3, direct,
                "direct setCanceled allowed only for @Cancelable ServerChatEvent/CommandEvent + guarded cancel(Event), got " + direct);
        assertTrue(forge.contains("public static void onServerChat") && forge.contains("public static void onCommand"),
                "the two direct call sites are the audited @Cancelable chat/command events");
    }

    private static int count(String text, String needle) {
        int n = 0;
        int i = 0;
        while ((i = text.indexOf(needle, i)) >= 0) {
            n++;
            i += needle.length();
        }
        return n;
    }

    /** Allocate a real Forge event without running its constructor (needs a live Player/Level). */
    @SuppressWarnings("unchecked")
    private static <T> T allocate(Class<T> type) throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        sun.misc.Unsafe unsafe = (sun.misc.Unsafe) f.get(null);
        return (T) unsafe.allocateInstance(type);
    }
}
