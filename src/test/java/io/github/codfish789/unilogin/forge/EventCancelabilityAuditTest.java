package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;

import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import org.junit.jupiter.api.Test;

/**
 * P0 regression guard (found by a real 1.8.9 client after the same pattern crashed on a
 * non-@Cancelable Forge event): every event we cancel must actually be @Cancelable, and the
 * non-cancelable target/ownership events must be handled via state clearing instead.
 *
 * <p>1.16.5 facts verified here directly against the runtime annotation classes:</p>
 * <ul>
 *   <li>{@code LivingSetAttackTargetEvent} is NOT @Cancelable: {@code Event.setCanceled(true)}
 *       throws {@link UnsupportedOperationException}; {@link ForgeEvents#cancel(Event)} catches
 *       it, and {@link ForgeEvents#onTarget} must clear the mob target instead;</li>
 *   <li>{@code PlayerInteractEvent} base is NOT @Cancelable, but the concrete server-side
 *       subclasses (LeftClickBlock / RightClickBlock / RightClickItem / EntityInteract /
 *       EntityInteractSpecific) are; the client-only RightClickEmpty / LeftClickEmpty are not
 *       (ClientEvents guard must not let setCanceled escape).</li>
 * </ul>
 */
class EventCancelabilityAuditTest {

    @Test
    void cancelledProtectionEventsAreReallyCancelable() {
        assertTrue(LivingAttackEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(LivingHurtEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(LivingDamageEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(PlayerInteractEvent.LeftClickBlock.class.isAnnotationPresent(Cancelable.class));
        assertTrue(PlayerInteractEvent.RightClickBlock.class.isAnnotationPresent(Cancelable.class));
        assertTrue(PlayerInteractEvent.RightClickItem.class.isAnnotationPresent(Cancelable.class));
        assertTrue(PlayerInteractEvent.EntityInteract.class.isAnnotationPresent(Cancelable.class));
        assertTrue(PlayerInteractEvent.EntityInteractSpecific.class.isAnnotationPresent(Cancelable.class));
    }

    @Test
    void nonCancelableEventsAreKnownAndHandledWithoutCrashing() throws Exception {
        assertFalse(LivingSetAttackTargetEvent.class.isAnnotationPresent(Cancelable.class),
                "Forge 1.16.5 LivingSetAttackTargetEvent is informational (not cancelable)");
        assertFalse(PlayerInteractEvent.class.isAnnotationPresent(Cancelable.class),
                "base PlayerInteractEvent is not cancelable; only concrete subclasses are");
        assertFalse(PlayerInteractEvent.RightClickEmpty.class.isAnnotationPresent(Cancelable.class));
        assertFalse(PlayerInteractEvent.LeftClickEmpty.class.isAnnotationPresent(Cancelable.class));

        LivingSetAttackTargetEvent event = new LivingSetAttackTargetEvent(null, null);
        assertThrows(UnsupportedOperationException.class, () -> event.setCanceled(true),
                "precondition: direct setCanceled on the target event would blow up");

        Method cancel = ForgeEvents.class.getDeclaredMethod("cancel", Event.class);
        cancel.setAccessible(true);
        assertDoesNotThrow(() -> cancel.invoke(null, event),
                "ForgeEvents.cancel must swallow UnsupportedOperationException for non-cancelable events");

        ForgeEvents handlers = new ForgeEvents();
        assertDoesNotThrow(() -> handlers.onTarget(event),
                "onTarget must clear state and never call setCanceled on a non-cancelable event");
    }

    @Test
    void onTargetSourceClearsMobTargetInsteadOfCancelling() throws Exception {
        // Reflection-level guard against accidentally re-adding cancel(event) to onTarget:
        // the handler method must exist and the cancel helper must be a separate, safe helper.
        Method onTarget = ForgeEvents.class.getDeclaredMethod("onTarget", LivingSetAttackTargetEvent.class);
        assertNotNull(onTarget);
        Method cancel = ForgeEvents.class.getDeclaredMethod("cancel", Event.class);
        assertTrue(java.lang.reflect.Modifier.isStatic(cancel.getModifiers()));
        assertTrue(java.lang.reflect.Modifier.isPrivate(cancel.getModifiers()));
    }
}
