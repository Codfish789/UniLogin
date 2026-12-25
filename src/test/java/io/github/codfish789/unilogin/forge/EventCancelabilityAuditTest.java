package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.codfish789.unilogin.client.ClientEvents;

import net.minecraft.world.InteractionResult;
import net.minecraftforge.client.event.InputEvent;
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
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

import org.junit.jupiter.api.Test;

/**
 * task-126 P0 regression / audit guard for Forge 45.2.16 (Minecraft 1.19.4).
 *
 * <p>Sequence behind this hotfix: the client-side {@code ClientEvents.onLocalInteract} used to call
 * {@code PlayerInteractEvent#setCanceled(true)} unconditionally for a locked local player. Forge
 * fires the client-only {@code PlayerInteractEvent.RightClickEmpty} / {@code LeftClickEmpty}
 * subclasses for clicks on air; those are <b>NOT @Cancelable</b> and {@code Event.setCanceled}
 * throws {@link UnsupportedOperationException}, crashing the locked client's tick loop. The same
 * 1.16.5 audit found it first; 1.20.1-Forge fixed it in task-122.</p>
 *
 * <p>The annotation facts below are verified against the real Forge 45.2.16 classes (the Forge
 * sources in the 1.19.4 userdev confirm the same split). Instance-level checks allocate the real
 * event classes without running their constructors (which require a live {@code Player}); only
 * {@code Event.isCancelable/isCanceled/setCanceled} and the subclass result fields are exercised,
 * exactly the code path that previously threw.</p>
 */
class EventCancelabilityAuditTest {

    /** Events our protection handlers cancel must really be @Cancelable (Forge 45.2.16). */
    @Test
    void cancelledProtectionEventsAreReallyCancelable() {
        Class<?>[] cancelable = {
                PlayerInteractEvent.LeftClickBlock.class,
                PlayerInteractEvent.RightClickBlock.class,
                PlayerInteractEvent.RightClickItem.class,
                PlayerInteractEvent.EntityInteract.class,
                PlayerInteractEvent.EntityInteractSpecific.class,
                AttackEntityEvent.class,
                LivingAttackEvent.class,
                LivingHurtEvent.class,
                LivingDamageEvent.class,
                LivingEntityUseItemEvent.Start.class,
                LivingEntityUseItemEvent.Tick.class,
                LivingChangeTargetEvent.class,
                BlockEvent.BreakEvent.class,
                BlockEvent.EntityPlaceEvent.class,
                ItemTossEvent.class,
                EntityItemPickupEvent.class,
                EntityMountEvent.class,
                EntityTravelToDimensionEvent.class,
                ServerChatEvent.class,
                CommandEvent.class,
                InputEvent.InteractionKeyMappingTriggered.class,
        };
        for (Class<?> c : cancelable) {
            assertTrue(c.isAnnotationPresent(Cancelable.class),
                    "task-126 audit: " + c.getName() + " is cancelled by UniLogin and must be @Cancelable in Forge 45.2.16");
        }
    }

    /**
     * These events are NOT @Cancelable in Forge 45.2.16 and must never be passed to an unguarded
     * setCanceled; each has an explicit fallback documented in ForgeEvents / ClientEvents.
     */
    @Test
    void knownNonCancelableEventsAreNotAnnotated() {
        Class<?>[] notCancelable = {
                PlayerInteractEvent.class,
                PlayerInteractEvent.RightClickEmpty.class,
                PlayerInteractEvent.LeftClickEmpty.class,
                PlayerContainerEvent.Open.class,
                PlayerSleepInBedEvent.class,
                LivingSetAttackTargetEvent.class,
        };
        for (Class<?> c : notCancelable) {
            assertFalse(c.isAnnotationPresent(Cancelable.class),
                    "task-126 audit: expected non-cancelable in Forge 45.2.16: " + c.getName());
        }
    }

    /**
     * P0 reproduction: on a real RightClickEmpty / LeftClickEmpty instance, raw setCanceled throws
     * UnsupportedOperationException (the old crash), while the new local guard must return false
     * without throwing and leave the event untouched.
     */
    @Test
    void nonCancelableEmptyClicksNeverCrashTheLocalGuard() throws Exception {
        for (Class<? extends PlayerInteractEvent> type : new Class[]{
                PlayerInteractEvent.RightClickEmpty.class, PlayerInteractEvent.LeftClickEmpty.class}) {
            PlayerInteractEvent event = allocate(type);
            assertFalse(event.isCancelable(), type.getSimpleName() + " must be non-cancelable");
            assertThrows(UnsupportedOperationException.class, () -> event.setCanceled(true),
                    "precondition: direct setCanceled on " + type.getSimpleName() + " would crash the client");
            boolean canceled = assertDoesNotThrow(() -> cancelLocalInteract(event),
                    "task-126: cancelLocalInteract must not throw for " + type.getSimpleName());
            assertFalse(canceled, type.getSimpleName() + " cannot be canceled (no prediction to suppress)");
            assertFalse(event.isCanceled(), type.getSimpleName() + " must stay un-canceled");
        }
    }

    /** Cancelable click/use subclasses must still be canceled and marked FAIL (lock preserved). */
    @Test
    void cancelableInteractEventsAreCanceledAndMarkedFail() throws Exception {
        for (Class<? extends PlayerInteractEvent> type : new Class[]{
                PlayerInteractEvent.RightClickBlock.class,
                PlayerInteractEvent.LeftClickBlock.class,
                PlayerInteractEvent.RightClickItem.class,
                PlayerInteractEvent.EntityInteract.class,
                PlayerInteractEvent.EntityInteractSpecific.class}) {
            PlayerInteractEvent event = allocate(type);
            assertTrue(event.isCancelable(), type.getSimpleName() + " must be cancelable");
            boolean canceled = assertDoesNotThrow(() -> cancelLocalInteract(event));
            assertTrue(canceled, "locked local interaction must still be canceled: " + type.getSimpleName());
            assertTrue(event.isCanceled(), "event must be canceled: " + type.getSimpleName());
            assertEquals(InteractionResult.FAIL, event.getCancellationResult(),
                    "canceled interaction must carry InteractionResult.FAIL: " + type.getSimpleName());
        }
    }

    /**
     * ForgeEvents.cancel(Event): never throws on non-cancelable events (returns false) and still
     * cancels real cancelable events (returns true). Also exercises the defensive catch for a
     * cancelable-annotated event whose setCanceled still refuses.
     */
    @Test
    void forgeEventsCancelHelperIsSafeForNonCancelableAndStillCancels() throws Exception {
        Method cancel = ForgeEvents.class.getDeclaredMethod("cancel", Event.class);
        cancel.setAccessible(true);
        assertTrue(java.lang.reflect.Modifier.isStatic(cancel.getModifiers()));

        Event emptyClick = allocate(PlayerInteractEvent.RightClickEmpty.class);
        assertEquals(Boolean.FALSE, cancel.invoke(null, emptyClick),
                "non-cancelable RightClickEmpty must be refused without throwing");
        assertThrows(UnsupportedOperationException.class, () -> emptyClick.setCanceled(true));

        Event hurt = allocate(LivingHurtEvent.class);
        assertEquals(Boolean.TRUE, cancel.invoke(null, hurt),
                "LivingHurtEvent is @Cancelable in 45.2.16 (fully-qualified annotation in the Forge source)");
        assertTrue(hurt.isCanceled(), "captured LivingHurtEvent must be canceled");

        assertEquals(Boolean.FALSE, cancel.invoke(null, new PlainEvent()), "plain Event is not cancelable");
        assertEquals(Boolean.FALSE, cancel.invoke(null, new Object[]{null}), "null is safe");

        Event block = allocate(PlayerInteractEvent.RightClickBlock.class);
        assertEquals(Boolean.TRUE, cancel.invoke(null, block));
        assertTrue(block.isCanceled(), "real @Cancelable RightClickBlock must be canceled");

        ExplodingCancelableEvent exploding = new ExplodingCancelableEvent();
        assertEquals(Boolean.FALSE, assertDoesNotThrow(() -> cancel.invoke(null, exploding)),
                "defensive catch must swallow UnsupportedOperationException from a cancelable-annotated event");
    }

    /**
     * Source-level guard: the P0 pattern (unconditional setCanceled on a client PlayerInteractEvent)
     * must not come back, and every client setCanceled call must sit behind isCancelable checks.
     */
    @Test
    void clientAndForgeEventGuardsKeepIsCancelableChecksInSource() throws Exception {
        Path client = Path.of("src/main/java/io/github/codfish789/unilogin/client/ClientEvents.java");
        Path forge = Path.of("src/main/java/io/github/codfish789/unilogin/forge/ForgeEvents.java");
        assertTrue(Files.exists(client), "ClientEvents.java present (tests run from project root)");
        assertTrue(Files.exists(forge), "ForgeEvents.java present");
        String cs = Files.readString(client, StandardCharsets.UTF_8);
        String fs = Files.readString(forge, StandardCharsets.UTF_8);

        // ClientEvents: onInteractionKey + cancelLocalInteract + onLocalAttack all guard with isCancelable.
        assertTrue(count(cs, "event.isCancelable()") >= 3,
                "ClientEvents must check isCancelable in key/interact/attack handlers");
        assertTrue(count(cs, "catch (UnsupportedOperationException") >= 3,
                "ClientEvents must swallow UnsupportedOperationException in all three handlers");
        assertEquals(3, count(cs, "event.setCanceled(true)"),
                "ClientEvents only calls setCanceled inside the three isCancelable-guarded try blocks");
        assertTrue(cs.contains("if (ClientState.interactionLocked() && isLocalPlayer(event.getEntity())) {\n            cancelLocalInteract(event);"),
                "onLocalInteract must delegate to the guarded helper, not call setCanceled directly");
        assertTrue(cs.contains("static boolean cancelLocalInteract(PlayerInteractEvent event)"),
                "guarded helper present");

        // ForgeEvents: the single setCanceled(true) lives in cancel(Event), which checks isCancelable
        // and returns a boolean; the server onInteract handler must bail out when cancel returns false.
        assertEquals(1, count(fs, "event.setCanceled(true)"),
                "ForgeEvents centralizes setCanceled in cancel(Event) only");
        assertTrue(fs.contains("if (event == null || !event.isCancelable())"),
                "ForgeEvents.cancel must check Event.isCancelable before setCanceled");
        assertTrue(fs.contains("if (!cancel(event)) {\n                return;\n            }"),
                "server onInteract must skip resync/handling when the event could not be canceled");
        assertTrue(fs.contains("private static boolean cancel(Event event)"),
                "ForgeEvents.cancel returns whether the event was really canceled");
    }

    // ------------------------------------------------------------------ helpers

    private static int count(String haystack, String needle) {
        int n = 0;
        for (int i = haystack.indexOf(needle); i >= 0; i = haystack.indexOf(needle, i + needle.length())) {
            n++;
        }
        return n;
    }

    private static boolean cancelLocalInteract(PlayerInteractEvent event) throws Exception {
        Method m = ClientEvents.class.getDeclaredMethod("cancelLocalInteract", PlayerInteractEvent.class);
        m.setAccessible(true);
        try {
            return (Boolean) m.invoke(null, event);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw e;
        }
    }

    /**
     * Allocate a real event instance without invoking its constructor (constructors require a live
     * Player/Level); only the Event cancel state and result fields used by the guards are touched.
     */
    @SuppressWarnings("unchecked")
    private static <T extends Event> T allocate(Class<T> type) throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field f = unsafeClass.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        Object unsafe = f.get(null);
        Method allocateInstance = unsafeClass.getMethod("allocateInstance", Class.class);
        return (T) allocateInstance.invoke(unsafe, type);
    }

    static final class PlainEvent extends Event {
    }

    @Cancelable
    static final class ExplodingCancelableEvent extends Event {
        @Override
        public void setCanceled(boolean cancel) {
            throw new UnsupportedOperationException("simulated non-cancelable body");
        }
    }
}
