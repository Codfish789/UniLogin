package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;

import io.github.codfish789.unilogin.testutil.J8;

import net.minecraftforge.client.event.InputEvent;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

import org.junit.jupiter.api.Test;

/**
 * P0 regression guard for task-138 (Forge 31.2.57 / Minecraft 1.15.2). Verified against the real
 * runtime jars with javap: {@code Event#setCanceled(true)} throws
 * {@link UnsupportedOperationException} on non-@Cancelable events. The old {@code onTarget} and
 * client {@code onLocalInteract} swallowed/threw that exception, so locked players could be
 * targeted and damaged by zombies/skeletons and client empty-clicks crashed. This test pins the
 * annotation matrix and the state-clearing fallbacks used instead of cancelling.
 */
class EventCancelabilityAuditTest {

    @Test
    void eventsWeCancelAreReallyCancelableInForge3157() {
        // Server-side cancellations (ForgeEvents.cancel returns true only for these).
        assertTrue(LivingAttackEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(LivingHurtEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(LivingDamageEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(LivingEntityUseItemEvent.Start.class.isAnnotationPresent(Cancelable.class));
        assertTrue(LivingEntityUseItemEvent.Tick.class.isAnnotationPresent(Cancelable.class));
        assertTrue(BlockEvent.BreakEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(BlockEvent.EntityPlaceEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(ItemTossEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(EntityItemPickupEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(EntityMountEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(EntityTravelToDimensionEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(AttackEntityEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(ServerChatEvent.class.isAnnotationPresent(Cancelable.class));
        assertTrue(CommandEvent.class.isAnnotationPresent(Cancelable.class));
        // Only these PlayerInteractEvent subclasses are cancelable server-side.
        assertTrue(PlayerInteractEvent.LeftClickBlock.class.isAnnotationPresent(Cancelable.class));
        assertTrue(PlayerInteractEvent.RightClickBlock.class.isAnnotationPresent(Cancelable.class));
        assertTrue(PlayerInteractEvent.RightClickItem.class.isAnnotationPresent(Cancelable.class));
        assertTrue(PlayerInteractEvent.EntityInteract.class.isAnnotationPresent(Cancelable.class));
        assertTrue(PlayerInteractEvent.EntityInteractSpecific.class.isAnnotationPresent(Cancelable.class));
        // Client local lock events.
        assertTrue(InputEvent.ClickInputEvent.class.isAnnotationPresent(Cancelable.class));
    }

    @Test
    void nonCancelableEventsAreKnownAndNeverCancelledDirectly() throws Exception {
        assertFalse(LivingSetAttackTargetEvent.class.isAnnotationPresent(Cancelable.class),
                "Forge 31.2.57 LivingSetAttackTargetEvent is informational (NOT @Cancelable)");
        assertFalse(PlayerInteractEvent.class.isAnnotationPresent(Cancelable.class),
                "base PlayerInteractEvent is NOT @Cancelable");
        assertFalse(PlayerInteractEvent.RightClickEmpty.class.isAnnotationPresent(Cancelable.class),
                "client-only RightClickEmpty is NOT @Cancelable");
        assertFalse(PlayerInteractEvent.LeftClickEmpty.class.isAnnotationPresent(Cancelable.class),
                "client-only LeftClickEmpty is NOT @Cancelable");
        assertFalse(PlayerContainerEvent.class.isAnnotationPresent(Cancelable.class));
        assertFalse(PlayerContainerEvent.Open.class.isAnnotationPresent(Cancelable.class),
                "PlayerContainerEvent.Open is NOT @Cancelable: closeContainer+resync is the protection");
        assertFalse(PlayerContainerEvent.Close.class.isAnnotationPresent(Cancelable.class));
        assertFalse(PlayerSleepInBedEvent.class.isAnnotationPresent(Cancelable.class),
                "PlayerSleepInBedEvent is NOT @Cancelable: setResult(OTHER_PROBLEM) is the protection");

        // Precondition: direct setCanceled on the target event would blow up (the old bug).
        LivingSetAttackTargetEvent event = new LivingSetAttackTargetEvent(null, null);
        assertThrows(UnsupportedOperationException.class, () -> event.setCanceled(true),
                "direct setCanceled on LivingSetAttackTargetEvent throws UnsupportedOperationException");
        assertFalse(event.isCancelable());

        // The audited helper must never throw for non-cancelable events and must not cancel them.
        assertFalse(invokeCancel(event), "ForgeEvents.cancel(non-cancelable) returns false");
        assertFalse(event.isCanceled());

        // Forge 1.15.2 ships eventbus 2.2.1-service: Event.isCancelable() is false in the base
        // class and EventSubclassTransformer (a ModLauncher plugin) overrides it to true for
        // classes annotated @Cancelable at runtime. This plain unit JVM has no ModLauncher
        // transformer, so @Cancelable classes appear non-cancelable here. The annotation matrix
        // above pins which events are @Cancelable; simulate the transformed runtime event by
        // overriding isCancelable() and verify the helper really cancels it.
        Event cancelable = new Event() {
            @Override
            public boolean isCancelable() {
                return true;
            }
        };
        assertTrue(invokeCancel(cancelable), "ForgeEvents.cancel(cancelable) returns true");
        assertTrue(cancelable.isCanceled(), "cancel helper set the canceled flag");
        assertTrue(AttackEntityEvent.class.isAnnotationPresent(Cancelable.class),
                "AttackEntityEvent is @Cancelable (transformed to isCancelable()=true on the real server)");

        // onTarget must tolerate a null mob/target without cancelling or throwing.
        ForgeEvents handlers = new ForgeEvents();
        assertDoesNotThrow(() -> handlers.onTarget(event));
    }

    @Test
    void onTargetClearsMobStateInsteadOfCancellingAndServerTickSweepsAllMobs() throws Exception {
        String src = J8.readString(J8.path("src/main/java/io/github/codfish789/unilogin/forge/ForgeEvents.java"));
        String onTarget = methodBody(src, "public void onTarget(LivingSetAttackTargetEvent event)");
        assertFalse(onTarget.contains("cancel("), "onTarget must not call the cancel helper (event is non-cancelable)");
        assertTrue(onTarget.contains("clearMobLockedRefs("), "onTarget clears target/revenge/attackingPlayer via the safe helper");
        String clear = methodBody(src, "static boolean clearMobLockedRefs(MobEntity mob, Set<UUID> lockedIds)");
        assertTrue(clear.contains("getAttackTarget()") && clear.contains("setAttackTarget(null)"), "clears MobEntity attack target");
        assertTrue(clear.contains("getRevengeTarget()") && clear.contains("setRevengeTarget(null)"),
                "clears revengeTarget (1.15.2 lastHurtByMob analog)");
        assertTrue(clear.contains("getLastAttackedEntity()") && clear.contains("setLastAttackedEntity(null)"),
                "clears lastAttackedEntity");
        assertTrue(clear.contains("attackingPlayer"), "clears attackingPlayer (1.15.2 lastHurtByPlayer analog)");
        assertTrue(src.contains("field_70717_bb"), "production SRG name for attackingPlayer is covered");
        assertTrue(clear.contains("clearPath()"), "resets mob navigation after clearing the target");
        String sweep = methodBody(src, "private static void sweepLockedMobTargets(MinecraftServer server, Set<UUID> lockedIds)");
        assertTrue(sweep.contains("server.getWorlds()"), "sweeps every dimension");
        assertTrue(sweep.contains("getEntities()"), "iterates loaded mobs");
        assertTrue(sweep.contains("clearMobLockedRefs("), "reuses the same clearing helper");
        String tick = methodBody(src, "public void onServerTick(TickEvent.ServerTickEvent event)");
        assertTrue(tick.contains("sweepLockedMobTargets(server, lockedIds)"), "every server tick sweeps mobs while any player is locked");
        assertTrue(tick.contains("lockedIds.add(player.getUniqueID())"), "locked player ids feed the sweep");
        // The non-cancelable container/sleep events must not call cancel(event).
        String open = methodBody(src, "public void onContainerOpen(PlayerContainerEvent.Open event)");
        assertFalse(open.contains("cancel("), "PlayerContainerEvent.Open is not cancelable: no cancel call");
        assertTrue(open.contains("closeContainer()"), "container is closed");
        assertTrue(open.contains("resyncInventory(p)"), "inventory is resynced");
        String sleep = methodBody(src, "public void onSleep(PlayerSleepInBedEvent event)");
        assertFalse(sleep.contains("cancel("), "PlayerSleepInBedEvent is not cancelable: no cancel call");
        assertTrue(sleep.contains("SleepResult.OTHER_PROBLEM"), "sleep is denied via the result enum");
        // onInteract only applies the cancellation result/resync after a real cancel; non-cancelable
        // empty clicks return early.
        String interact = methodBody(src, "public void onInteract(PlayerInteractEvent event)");
        assertTrue(interact.contains("if (!cancel(event))") && interact.contains("return;"),
                "non-cancelable interact subclasses are left untouched");
        // The helper itself checks isCancelable() and guards UnsupportedOperationException.
        String helper = methodBody(src, "private static boolean cancel(Event event)");
        assertTrue(helper.contains("event.isCancelable()"), "cancel helper audits isCancelable()");
        assertTrue(helper.contains("UnsupportedOperationException"), "cancel helper still guards the call");
    }

    @Test
    void clientLocalInteractOnlyCancelsCancelableEventsAndNeverThrows() throws Exception {
        String src = J8.readString(J8.path("src/main/java/io/github/codfish789/unilogin/client/ClientEvents.java"));
        String helper = methodBody(src, "private static boolean cancelLocal(Event event)");
        assertTrue(helper.contains("event.isCancelable()"), "client helper checks isCancelable() first");
        assertTrue(helper.contains("UnsupportedOperationException"), "client helper catches UOE from setCanceled");
        String interact = methodBody(src, "public void onLocalInteract(PlayerInteractEvent event)");
        assertTrue(interact.contains("if (!cancelLocal(event))") && interact.contains("return;"),
                "onLocalInteract only cancels when cancelLocal returned true");
        assertFalse(interact.contains("event.setCanceled("), "onLocalInteract has no unguarded setCanceled");
        String key = methodBody(src, "public void onInteractionKey(InputEvent.ClickInputEvent event)");
        assertTrue(key.contains("cancelLocal(event)"), "ClickInputEvent goes through the guarded helper");
        String attack = methodBody(src, "public void onLocalAttack(AttackEntityEvent event)");
        assertTrue(attack.contains("cancelLocal(event)"), "local attack goes through the guarded helper");
        // No other unguarded setCanceled remains anywhere in the client event class.
        int idx = 0;
        while ((idx = src.indexOf("setCanceled(", idx)) >= 0) {
            int helperStart = src.indexOf("private static boolean cancelLocal");
            int helperEnd = src.indexOf("}", src.indexOf("return false;", src.indexOf("UnsupportedOperationException", helperStart))) + 1;
            assertTrue(idx >= helperStart && idx <= helperEnd,
                    "only cancelLocal may call setCanceled (found at offset " + idx + ")");
            idx += 10;
        }
        // Reconnect reset hooks: LoggedIn/LoggedOut reset the whole client state (hello/mode/gui/...).
        String loggedIn = methodBody(src, "public void onLoggedIn(ClientPlayerNetworkEvent.LoggedInEvent event)");
        assertTrue(loggedIn.contains("ClientState.reset()"), "LoggedIn resets previous connection state before the first Challenge");
        assertTrue(loggedIn.contains("ClientConfig.load()"), "client config is reloaded on reconnect");
        String loggedOut = methodBody(src, "public void onLoggedOut(ClientPlayerNetworkEvent.LoggedOutEvent event)");
        assertTrue(loggedOut.contains("ClientState.reset()"), "LoggedOut (including kick) clears hello/challenge/auth state");
    }

    private static boolean invokeCancel(Event event) throws Exception {
        Method cancel = ForgeEvents.class.getDeclaredMethod("cancel", Event.class);
        cancel.setAccessible(true);
        Object result = cancel.invoke(null, event);
        assertNotNull(result);
        return (Boolean) result;
    }

    private static String methodBody(String src, String signature) {
        int sig = src.indexOf(signature);
        assertTrue(sig >= 0, "missing method signature: " + signature);
        int start = src.indexOf('{', sig);
        assertTrue(start >= 0, "missing method body for: " + signature);
        int depth = 0;
        for (int p = start; p < src.length(); p++) {
            char c = src.charAt(p);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return src.substring(start, p + 1);
                }
            }
        }
        throw new AssertionError("unbalanced method body for " + signature);
    }
}
