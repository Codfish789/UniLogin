package io.github.codfish789.unilogin;

import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingAttackEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingHurtEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.EntityItemPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerSetSpawnEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.minecraft.world.entity.LivingEntity;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Security audit 2026-12-26 (cross-branch, task-122 follow-up): {@code Event#setCanceled(true)}
 * throws {@code IllegalArgumentException("Attempted to cancel a uncancelable event")} when the
 * event is not cancelable — in 1.8.9-Forge a real client hit that with a non-@Cancelable
 * {@code LivingSetAttackTargetEvent} and crashed the whole server.
 *
 * <p>This test pins the audit for the events {@code core/Protection.java} actually cancels on
 * this branch (NeoForge 20.2 / MC 1.20.2): every one of them is an {@link ICancellableEvent}.
 * The two events that must NOT be cancelled are also pinned: {@code PlayerContainerEvent.Open}
 * (handled by {@code closeContainer()} instead) and the target event's null-target path.</p>
 */
class EventCancelabilityTest {

    /** Exact set of event types passed to setCanceled(true) in core/Protection.java. */
    private static final List<Class<?>> CANCELLED_BY_PROTECTION = List.of(
            EntityTravelToDimensionEvent.class,
            ServerChatEvent.class,
            CommandEvent.class,
            PlayerInteractEvent.RightClickBlock.class,
            PlayerInteractEvent.RightClickItem.class,
            PlayerInteractEvent.LeftClickBlock.class,
            PlayerInteractEvent.EntityInteract.class,
            PlayerInteractEvent.EntityInteractSpecific.class,
            AttackEntityEvent.class,
            LivingAttackEvent.class,
            LivingHurtEvent.class,
            LivingDamageEvent.class,
            EntityMountEvent.class,
            BlockEvent.BreakEvent.class,
            BlockEvent.EntityPlaceEvent.class,
            ItemTossEvent.class,
            EntityItemPickupEvent.class,
            PlayerSetSpawnEvent.class
    );

    @Test
    void everyEventCancelledByProtectionIsActuallyCancellable() {
        for (Class<?> eventClass : CANCELLED_BY_PROTECTION) {
            assertTrue(ICancellableEvent.class.isAssignableFrom(eventClass),
                    eventClass.getName() + " is cancelled by Protection but is NOT ICancellableEvent on NeoForge 20.2");
        }
    }

    @Test
    void nonCancellableContainerOpenIsNeverCancelled() {
        // NeoForge 20.2: PlayerContainerEvent.Open is not ICancellableEvent and carries no
        // @Cancelable. Protection.onContainerOpen must only closeContainer(); calling
        // setCanceled(true) here would throw IllegalArgumentException at runtime.
        assertFalse(ICancellableEvent.class.isAssignableFrom(PlayerContainerEvent.Open.class),
                "PlayerContainerEvent.Open unexpectedly became cancelable; re-audit Protection.onContainerOpen");
    }

    @Test
    void targetEventPathsArePinnedForSafeHandling() throws Exception {
        // LivingChangeTargetEvent is cancelable, but the two vanilla consumers use it differently:
        //  - Mob#setTarget assigns getNewTarget() unless canceled -> setNewTarget(null) clears;
        //  - StartAttacking calls MemoryAccessor.set(getNewTarget()) -> null would NPE, so the
        //    BEHAVIOR_TARGET path must be cancelled instead.
        assertTrue(ICancellableEvent.class.isAssignableFrom(LivingChangeTargetEvent.class));
        assertNotNull(LivingChangeTargetEvent.LivingTargetType.MOB_TARGET);
        assertNotNull(LivingChangeTargetEvent.LivingTargetType.BEHAVIOR_TARGET);
        assertNotNull(LivingChangeTargetEvent.class.getMethod("setNewTarget", LivingEntity.class));
        assertNotNull(LivingChangeTargetEvent.class.getMethod("getNewTarget"));
        assertNotNull(LivingChangeTargetEvent.class.getMethod("getTargetType"));
        // The cross-branch audit also verified (javap on the published NeoForge 20.2.93 universal
        // jar) that MemoryAccessor#set uses Optional.of(...) -> null newTarget is unsafe for
        // BEHAVIOR_TARGET; documented in docs/VERIFICATION.md audit matrix.
    }
}
