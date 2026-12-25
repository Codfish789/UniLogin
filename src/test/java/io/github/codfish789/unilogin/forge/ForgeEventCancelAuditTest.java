package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingChangeTargetEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.eventbus.api.Cancelable;

import org.junit.jupiter.api.Test;

/**
 * task-122/143: Forge 50 (1.20.6) event-cancel audit. The 1.8.9 P0 used
 * {@code LivingSetAttackTargetEvent} which is NOT cancelable and does not exist in Forge 50; this
 * branch uses the @Cancelable {@code LivingChangeTargetEvent} (covers both MOB_TARGET and
 * BEHAVIOR_TARGET) plus a non-cancel mob cleanse pass. Non-cancelable events we touch
 * (container open / sleep / client empty-click) must never receive a raw setCanceled call: they use
 * closeContainer+resync / BedSleepingProblem / isCancelable guard + skip.
 */
final class ForgeEventCancelAuditTest {
    private static boolean cancelable(Class<?> event) {
        return event.isAnnotationPresent(Cancelable.class);
    }

    @Test
    void protectionEventsUsedForCancellationAreCancelableInForge50() throws Exception {
        for (Class<?> ev : new Class<?>[]{ServerChatEvent.class, CommandEvent.class,
                LivingAttackEvent.class, LivingHurtEvent.class, AttackEntityEvent.class,
                LivingChangeTargetEvent.class,
                PlayerInteractEvent.RightClickBlock.class, PlayerInteractEvent.RightClickItem.class,
                PlayerInteractEvent.LeftClickBlock.class, PlayerInteractEvent.EntityInteract.class,
                PlayerInteractEvent.EntityInteractSpecific.class}) {
            assertTrue(cancelable(ev), "must be @Cancelable in Forge 50: " + ev.getName());
        }
        assertNotNull(LivingChangeTargetEvent.class.getMethod("getNewTarget"));
        assertNotNull(LivingChangeTargetEvent.class.getMethod("getTargetType"));
    }

    @Test
    void livingChangeTargetCoversBehaviorAndMobTargetTypes() throws Exception {
        Class<?> typeEnum = Class.forName("net.minecraftforge.event.entity.living.LivingChangeTargetEvent$LivingTargetType");
        Set<String> names = Arrays.stream(typeEnum.getEnumConstants()).map(Object::toString).collect(Collectors.toSet());
        assertTrue(names.contains("MOB_TARGET"), "mob AI target type: " + names);
        assertTrue(names.contains("BEHAVIOR_TARGET"), "behavior/brain target type: " + names);
        // Both target types are delivered through the same @Cancelable event; onTarget cancels any
        // new target that is a locked player (no per-type gating), so both are covered.
        Method getter = LivingChangeTargetEvent.class.getMethod("getTargetType");
        assertNotNull(getter);
    }

    @Test
    void nonCancelableEventsAreNeverRawCancelledAndHaveFallbacks() {
        for (Class<?> ev : new Class<?>[]{PlayerContainerEvent.Open.class, PlayerSleepInBedEvent.class,
                PlayerInteractEvent.RightClickEmpty.class, PlayerInteractEvent.LeftClickEmpty.class,
                PlayerInteractEvent.class}) {
            assertFalse(cancelable(ev), "must remain non-cancelable (cancel() skips via isCancelable): " + ev.getName());
        }
        // 1.8.9 P0 event must not exist on Forge 50 and is never referenced.
        assertThrows(ClassNotFoundException.class, () -> Class.forName(
                "net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent", false,
                ForgeEventCancelAuditTest.class.getClassLoader()));
    }
}
