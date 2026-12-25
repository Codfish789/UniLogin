package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;

import org.junit.jupiter.api.Test;

/**
 * P0 setCanceled audit (2026-12-25): Forge only permits Event#setCanceled on @Cancelable events.
 * This test pins the real 1.14.4-28.2.30 event metadata so the audit matrix in
 * docs/VERIFICATION.md cannot silently drift, and proves ForgeEvents.cancel() is a no-op (not a
 * throw) for a non-cancelable event.
 */
class EventCancelabilityAuditTest {
    private static boolean cancelable(String className) throws Exception {
        Class<?> c = Class.forName(className);
        Class<?> ann = Class.forName("net.minecraftforge.eventbus.api.Cancelable");
        return c.isAnnotationPresent((Class<? extends java.lang.annotation.Annotation>) ann);
    }

    @Test
    void nonCancelableEventsAreNotMarkedCancelable() throws Exception {
        String[] nonCancelable = {
            "net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$LeftClickEmpty",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$RightClickEmpty",
            "net.minecraftforge.event.entity.player.PlayerContainerEvent",
            "net.minecraftforge.event.entity.player.PlayerContainerEvent$Open",
            "net.minecraftforge.event.entity.player.PlayerContainerEvent$Close",
            "net.minecraftforge.event.entity.player.PlayerSleepInBedEvent",
            "net.minecraftforge.event.entity.living.LivingEntityUseItemEvent$Finish"
        };
        for (String n : nonCancelable) {
            assertFalse(cancelable(n), n + " must NOT be @Cancelable (never call setCanceled on it)");
        }
    }

    @Test
    void cancelableEventsUsedForProtectionAreMarkedCancelable() throws Exception {
        String[] cancelable = {
            "net.minecraftforge.event.ServerChatEvent",
            "net.minecraftforge.event.CommandEvent",
            "net.minecraftforge.event.entity.player.AttackEntityEvent",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$LeftClickBlock",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$RightClickBlock",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$RightClickItem",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$EntityInteract",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$EntityInteractSpecific",
            "net.minecraftforge.event.entity.living.LivingAttackEvent",
            "net.minecraftforge.event.entity.living.LivingHurtEvent",
            "net.minecraftforge.event.entity.living.LivingDamageEvent",
            "net.minecraftforge.event.entity.living.LivingEntityUseItemEvent$Start",
            "net.minecraftforge.event.entity.living.LivingEntityUseItemEvent$Tick",
            "net.minecraftforge.event.world.BlockEvent$BreakEvent",
            "net.minecraftforge.event.world.BlockEvent$EntityPlaceEvent",
            "net.minecraftforge.event.entity.item.ItemTossEvent",
            "net.minecraftforge.event.entity.player.EntityItemPickupEvent",
            "net.minecraftforge.event.entity.EntityMountEvent",
            "net.minecraftforge.event.entity.EntityTravelToDimensionEvent"
        };
        for (String n : cancelable) {
            assertTrue(cancelable(n), n + " is expected @Cancelable for the protection handlers");
        }
    }

    @Test
    void cancelHelperIgnoresNonCancelableEventWithoutThrowing() throws Exception {
        // PlayerContainerEvent.Open is non-cancelable and its listener constructor accepts nulls
        // for this metadata-only check; ForgeEvents.cancel must return silently (no exception,
        // event not canceled). A thrown UnsupportedOperationException was previously swallowed
        // inside cancel() and hid the fact that LivingSetAttackTargetEvent was never handled.
        Class<?> open = Class.forName("net.minecraftforge.event.entity.player.PlayerContainerEvent$Open");
        Object event = open.getConstructors()[0].newInstance(new Object[]{null, null});
        Method cancel = ForgeEvents.class.getDeclaredMethod("cancel",
                Class.forName("net.minecraftforge.eventbus.api.Event"));
        cancel.setAccessible(true);
        cancel.invoke(null, event);
        Method isCanceled = Class.forName("net.minecraftforge.eventbus.api.Event").getMethod("isCanceled");
        assertFalse((Boolean) isCanceled.invoke(event), "non-cancelable event must remain un-canceled");
    }
}
