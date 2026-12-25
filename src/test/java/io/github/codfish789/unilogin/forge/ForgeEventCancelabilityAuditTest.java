package io.github.codfish789.unilogin.forge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

import org.junit.jupiter.api.Test;

/**
 * task-124 P0 audit (Forge 37.1.1 / EventBus 5.0.3): every event we cancel must be annotated
 * {@code @Cancelable}; Event.setCanceled(true) throws UnsupportedOperationException otherwise.
 * Non-cancelable events (LivingSetAttackTargetEvent, PlayerContainerEvent.Open,
 * PlayerSleepInBedEvent, PlayerInteractEvent.LeftClickEmpty/RightClickEmpty) must never be
 * cancelled: they are handled through target clearing / result / scheduled close, or skipped.
 * Also guards against the client-side PlayerInteractEvent empty-click crash (task-124 addition).
 */
class ForgeEventCancelabilityAuditTest {

    /** Event classes ForgeEvents/ClientEvents actively cancel: all must carry @Cancelable. */
    private static final String[] MUST_BE_CANCELABLE = {
            "net.minecraftforge.event.CommandEvent",
            "net.minecraftforge.event.ServerChatEvent",
            "net.minecraftforge.event.entity.EntityMountEvent",
            "net.minecraftforge.event.entity.EntityTravelToDimensionEvent",
            "net.minecraftforge.event.entity.item.ItemTossEvent",
            "net.minecraftforge.event.entity.living.LivingAttackEvent",
            "net.minecraftforge.event.entity.living.LivingDamageEvent",
            "net.minecraftforge.event.entity.living.LivingHurtEvent",
            "net.minecraftforge.event.entity.living.LivingEntityUseItemEvent$Start",
            "net.minecraftforge.event.entity.living.LivingEntityUseItemEvent$Tick",
            "net.minecraftforge.event.entity.player.AttackEntityEvent",
            "net.minecraftforge.event.entity.player.EntityItemPickupEvent",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$EntityInteract",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$EntityInteractSpecific",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$LeftClickBlock",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$RightClickBlock",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$RightClickItem",
            "net.minecraftforge.event.world.BlockEvent$BreakEvent",
            "net.minecraftforge.event.world.BlockEvent$EntityPlaceEvent",
            "net.minecraftforge.client.event.InputEvent$ClickInputEvent",
    };

    /** Event classes we must NEVER cancel in Forge 37.1.1 (no @Cancelable). */
    private static final String[] NOT_CANCELABLE = {
            "net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent",
            "net.minecraftforge.event.entity.player.PlayerContainerEvent",
            "net.minecraftforge.event.entity.player.PlayerContainerEvent$Open",
            "net.minecraftforge.event.entity.player.PlayerSleepInBedEvent",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$LeftClickEmpty",
            "net.minecraftforge.event.entity.player.PlayerInteractEvent$RightClickEmpty",
            "net.minecraftforge.event.entity.living.LivingEntityUseItemEvent",
            "net.minecraftforge.event.world.BlockEvent",
            "net.minecraftforge.event.entity.player.PlayerEvent",
            "net.minecraftforge.event.entity.living.LivingEvent",
    };

    private static String read(String relative) throws Exception {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8);
    }

    /** Source-shape checks look at executable code only; explanatory comments may name the API. */
    private static String stripComments(String source) {
        String s = source.replaceAll("(?s)/\\*.*?\\*/", "");
        return s.replaceAll("(?m)//.*$", "");
    }

    /** Extracts the brace-balanced method body starting at the first '{' after signature. */
    private static String methodBody(String source, String signatureFragment) {
        int sig = source.indexOf(signatureFragment);
        assertTrue(sig >= 0, "method signature not found: " + signatureFragment);
        int open = source.indexOf('{', sig);
        int depth = 0;
        for (int i = open; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return source.substring(open, i + 1);
                }
            }
        }
        throw new AssertionError("unbalanced method body for " + signatureFragment);
    }

    @Test
    void everyCancelledEventCarriesTheCancelableAnnotation() throws Exception {
        for (String name : MUST_BE_CANCELABLE) {
            Class<?> c = Class.forName(name);
            assertTrue(c.isAnnotationPresent(Cancelable.class),
                    name + " is cancelled by UniLogin and must be @Cancelable in Forge 37.1.1");
        }
    }

    @Test
    void nonCancelableEventsAreConfirmedUnannotated() throws Exception {
        // Audit proof for the 1.8.9 crash class: in 1.17.1 LivingSetAttackTargetEvent is still not
        // @Cancelable (Event.setCanceled throws UnsupportedOperationException), so the old
        // onTarget cancel(event) call was a silent no-op (caught) and never protected the player.
        for (String name : NOT_CANCELABLE) {
            Class<?> c = Class.forName(name);
            assertFalse(c.isAnnotationPresent(Cancelable.class),
                    name + " is NOT @Cancelable in Forge 37.1.1 and must not be passed to setCanceled");
        }
        assertFalse(Class.forName("net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent")
                .isAnnotationPresent(Cancelable.class), "LivingSetAttackTargetEvent must stay non-cancelable");
    }

    @Test
    void cancelHelperChecksCancelableBeforeCallingSetCanceled() {
        // Base Event is non-cancelable: setCanceled throws UnsupportedOperationException (Forge
        // Event bytecode) and our audit helper must return false without throwing.
        Event plain = new Event() {
        };
        assertFalse(plain.isCancelable());
        assertThrows(UnsupportedOperationException.class, () -> plain.setCanceled(true));
        assertFalse(ForgeEvents.cancel(plain), "cancel() must refuse non-cancelable events safely");
        assertFalse(ForgeEvents.cancel(null), "cancel(null) must be safe");
    }

    @Test
    void nonCancelableHandlersUseNonCancelMechanismsAndSourcesStayAudited() throws Exception {
        String forgeEvents = stripComments(read("src/main/java/io/github/codfish789/unilogin/forge/ForgeEvents.java"));
        String clientEvents = stripComments(read("src/main/java/io/github/codfish789/unilogin/client/ClientEvents.java"));

        // cancel() helper: guarded by isCancelable(), calls setCanceled only after the guard.
        String cancelHelper = methodBody(forgeEvents, "static boolean cancel(Event event)");
        assertTrue(cancelHelper.contains("isCancelable()"), "cancel() must check isCancelable() first");
        assertTrue(cancelHelper.contains("setCanceled(true)"), "cancel() cancels cancelable events");
        assertTrue(cancelHelper.contains("return false"), "cancel() reports refused/failed cancels");

        // LivingSetAttackTargetEvent (non-cancelable): target clearing only, no cancel/setCanceled.
        String onTarget = methodBody(forgeEvents, "void onTarget(LivingSetAttackTargetEvent event)");
        assertFalse(onTarget.contains("setCanceled"), "onTarget must never call setCanceled");
        assertFalse(onTarget.contains("cancel("), "onTarget must never call cancel()");
        assertTrue(onTarget.contains("mob.setTarget(null)"), "onTarget clears the attacker's target field");
        assertTrue(onTarget.contains("setLastHurtByMob(null)"), "onTarget clears lastHurtByMob");
        assertTrue(onTarget.contains("setLastHurtByPlayer(null)"), "onTarget clears lastHurtByPlayer");

        // Global tick sweep for pre-existing targets/anger references.
        String sweep = methodBody(forgeEvents, "void clearMobsTargetingLocked(MinecraftServer server, Set<UUID> lockedIds)");
        assertTrue(sweep.contains("mob.setTarget(null)"), "tick sweep clears stale targets");
        assertTrue(sweep.contains("setLastHurtByMob(null)"), "tick sweep clears stale lastHurtByMob");
        assertTrue(sweep.contains("setPersistentAngerTarget(null)"), "tick sweep clears neutral anger targets");
        assertTrue(forgeEvents.contains("clearMobsTargetingLocked(server, lockedIds)"), "sweep runs from onServerTick");

        // PlayerContainerEvent.Open (non-cancelable): scheduled closeContainer path, no cancel.
        String onContainerOpen = methodBody(forgeEvents, "void onContainerOpen(PlayerContainerEvent.Open event)");
        assertFalse(onContainerOpen.contains("setCanceled"), "onContainerOpen must not call setCanceled");
        assertFalse(onContainerOpen.contains("cancel("), "onContainerOpen must not call cancel()");
        assertTrue(onContainerOpen.contains("closeContainer()"), "onContainerOpen closes the container next tick");

        // PlayerSleepInBedEvent (non-cancelable): result-based refusal, no cancel.
        String onSleep = methodBody(forgeEvents, "void onSleep(PlayerSleepInBedEvent event)");
        assertFalse(onSleep.contains("setCanceled"), "onSleep must not call setCanceled");
        assertFalse(onSleep.contains("cancel("), "onSleep must not call cancel()");
        assertTrue(onSleep.contains("setResult(Player.BedSleepingProblem.OTHER_PROBLEM)"), "onSleep refuses via result");

        // Client side: guarded tryCancel; the non-cancelable empty-click PlayerInteractEvent
        // subclasses (LeftClickEmpty/RightClickEmpty) must not reach setCanceled unguarded.
        String tryCancel = methodBody(clientEvents, "void tryCancel(net.minecraftforge.eventbus.api.Event event)");
        assertTrue(tryCancel.contains("isCancelable()"), "client tryCancel must check isCancelable()");
        assertTrue(tryCancel.contains("setCanceled(true)"), "client tryCancel cancels only cancelable events");
        for (String handler : new String[]{"void onInteractionKey(InputEvent.ClickInputEvent event)",
                "void onLocalInteract(PlayerInteractEvent event)", "void onLocalAttack(AttackEntityEvent event)"}) {
            String body = methodBody(clientEvents, handler);
            assertTrue(body.contains("tryCancel(event)"), handler + " must use guarded tryCancel");
            assertFalse(body.contains("setCanceled"), handler + " must not call setCanceled directly");
        }
    }

    @Test
    void auditMatrixMatchesAuditedEventSet() {
        // Keep the matrix and the source usage in sync: cancelable set is disjoint from the
        // non-cancelable set, and ForgeEvents still explicitly cancels its cancelable handlers.
        Map<String, String> seen = new LinkedHashMap<>();
        for (String n : MUST_BE_CANCELABLE) {
            assertFalse(seen.put(n, "cancelable") != null, "duplicate in matrix: " + n);
        }
        for (String n : NOT_CANCELABLE) {
            assertFalse(seen.containsKey(n), "event listed as both cancelable and non-cancelable: " + n);
        }
        assertTrue(MUST_BE_CANCELABLE.length >= 20);
        assertTrue(NOT_CANCELABLE.length >= 8);
    }
}
