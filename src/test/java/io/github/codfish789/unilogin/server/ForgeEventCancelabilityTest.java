package io.github.codfish789.unilogin.server;

import cpw.mods.fml.common.eventhandler.Cancelable;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.EnderTeleportEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerDropsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * task-123 P0 audit: every Forge 1.7.10 event on which our code calls {@code setCanceled(true)}
 * must actually be {@code @Cancelable}. {@code Event.setCanceled(true)} throws
 * {@code IllegalArgumentException: Attempted to cancel a uncancelable event} otherwise —
 * which is exactly what happened with {@link LivingSetAttackTargetEvent} (non-cancelable in
 * 1.7.10, same as 1.8.9) when a zombie selected a locked player: the ticking entity threw
 * and crashed the server thread.
 *
 * <p>This test pins the audit result against the real 1.7.10 Forge classes at test runtime.
 * {@link LivingSetAttackTargetEvent} must stay non-cancelable and must be handled by clearing
 * the mob's target fields instead (see {@link ForgeEvents#onTarget}).</p>
 */
public class ForgeEventCancelabilityTest {

    @Test
    public void everyForgeEventWeCancelIsCancelableIn1710() {
        // Mirrors the setCanceled(true) sites in ForgeEvents (server) and ClientEvents (client).
        Class<?>[] cancelled = {
                PlayerInteractEvent.class,
                AttackEntityEvent.class,
                LivingAttackEvent.class,
                LivingHurtEvent.class,
                LivingFallEvent.class,
                EnderTeleportEvent.class,
                ItemTossEvent.class,
                EntityItemPickupEvent.class,
                PlayerDropsEvent.class,
                ServerChatEvent.class,
                CommandEvent.class,
                GuiOpenEvent.class
        };
        for (Class<?> c : cancelled) {
            assertTrue(c.getSimpleName() + " must be @Cancelable in Forge 1.7.10 (otherwise never call setCanceled)",
                    c.isAnnotationPresent(Cancelable.class));
        }
        assertEquals(12, cancelled.length);
    }

    @Test
    public void livingSetAttackTargetIsNotCancelableAndIsClearedNotCancelled() {
        // 1.7.10 Forge source/javadoc: "This event is not Cancelable" and no @Cancelable annotation.
        assertFalse("LivingSetAttackTargetEvent must NOT be treated as cancelable",
                LivingSetAttackTargetEvent.class.isAnnotationPresent(Cancelable.class));

        // FML's EventTransformer only adds the isCancelable() override for @Cancelable classes.
        LivingSetAttackTargetEvent event = new LivingSetAttackTargetEvent(null, null);
        assertFalse("runtime isCancelable() must be false", event.isCancelable());
        try {
            event.setCanceled(true);
            fail("setCanceled(true) on LivingSetAttackTargetEvent must throw IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // exactly the 1.8.9/1.7.10 P0 crash; ForgeEvents.onTarget must never do this
        }

        // The replacement policy: clear a locked target once, never re-entrantly, and never
        // touch a non-locked target.
        assertTrue(ForgeEvents.shouldClearTarget(true, false));
        assertFalse("re-entrant clear must be ignored", ForgeEvents.shouldClearTarget(true, true));
        assertFalse(ForgeEvents.shouldClearTarget(false, false));
        assertFalse(ForgeEvents.shouldClearTarget(false, true));
    }

    private static void assertEquals(int expected, int actual) {
        org.junit.Assert.assertEquals(expected, actual);
    }
}
