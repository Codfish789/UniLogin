package io.github.codfish789.unilogin.server;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.item.EntityItem;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.EnderTeleportEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerDropsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import java.util.UUID;

/**
 * Forge-bus protection/fallback handlers (server side; also active on the integrated
 * server). They complement the per-connection Netty guard: interaction/damage/target
 * events are cancelled for locked players, and chat/command events act as a fallback if
 * the guard could not be installed.
 */
public final class ForgeEvents {

    private static boolean locked(EntityPlayer p) {
        if (!(p instanceof EntityPlayerMP) || p instanceof net.minecraftforge.common.util.FakePlayer) {
            return false;
        }
        UniLoginRuntime rt = UniLoginRuntime.get();
        return rt != null && rt.isLocked(((EntityPlayerMP) p).getUniqueID());
    }

    private static boolean damageProtected(EntityPlayer player) {
        UniLoginRuntime runtime = UniLoginRuntime.get();
        return runtime != null && runtime.config().protection.damageImmunity && locked(player);
    }

    private static boolean targetProtected(EntityPlayer player) {
        UniLoginRuntime runtime = UniLoginRuntime.get();
        return runtime != null && runtime.config().protection.mobTargetImmunity && locked(player);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent e) {
        if (locked(e.entityPlayer)) {
            e.setCanceled(true);
            try {
                e.useBlock = Event.Result.DENY;
                e.useItem = Event.Result.DENY;
            } catch (RuntimeException ignored) {
                // older/newer event variants: cancellation alone still blocks usage
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onAttackEntity(AttackEntityEvent e) {
        if (locked(e.entityPlayer)) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingAttack(LivingAttackEvent e) {
        if (e.entity instanceof EntityPlayer && damageProtected((EntityPlayer) e.entity)) {
            e.setCanceled(true);
        }
        if (e.source != null && e.source.getEntity() instanceof EntityPlayer
                && locked((EntityPlayer) e.source.getEntity())) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingHurt(LivingHurtEvent e) {
        if (e.entity instanceof EntityPlayer && damageProtected((EntityPlayer) e.entity)) {
            e.ammount = 0f;
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingFall(LivingFallEvent e) {
        if (e.entity instanceof EntityPlayer && damageProtected((EntityPlayer) e.entity)) {
            e.distance = 0f;
            e.setCanceled(true);
        }
    }

    /**
     * Re-entrancy guard for target clearing: setAttackTarget(null)/setRevengeTarget(null)
     * re-fire LivingSetAttackTargetEvent with target == null (which is ignored), but a
     * ThreadLocal guard also protects against any mob setter that re-enters with a target.
     */
    private static final ThreadLocal<Boolean> CLEARING_TARGET = new ThreadLocal<Boolean>();

    /** Pure policy helper (unit-testable): clear only a locked player target and never recursively. */
    static boolean shouldClearTarget(boolean targetIsLockedPlayer, boolean alreadyClearing) {
        return targetIsLockedPlayer && !alreadyClearing;
    }

    private static boolean isLockedPlayer(EntityLivingBase e) {
        return e instanceof EntityPlayer && targetProtected((EntityPlayer) e);
    }

    /**
     * task-123 P0: in 1.7.10 Forge {@link LivingSetAttackTargetEvent} is <b>NOT
     * {@code @Cancelable}</b> (no annotation; javadoc: "This event is not Cancelable").
     * Calling {@code e.setCanceled(true)} throws
     * {@code IllegalArgumentException: Attempted to cancel a uncancelable event} from the
     * mob's ticking AI (e.g. a zombie selecting a locked player at default difficulty),
     * crashing the whole server thread. This is the same defect found on 1.8.9.
     *
     * <p>Instead of cancelling the event we clear the just-assigned target on the mob
     * itself (attackTarget and, when it is the locked player, revengeTarget). The nested
     * setters re-fire the event with a null target, which is ignored; the ThreadLocal
     * guard prevents re-entrant loops. The mob continues ticking normally (no frozen
     * entities). On authentication {@link #locked(EntityPlayer)} becomes false, so mobs
     * can target and damage the player again through the normal AI.</p>
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onTarget(LivingSetAttackTargetEvent e) {
        if (e == null || e.entityLiving == null || !isLockedPlayer(e.target)) {
            return;
        }
        clearLockedTarget(e.entityLiving, e.target);
    }

    /**
     * task-123 P0 belt-and-braces: a mob that already selected a now-locked player before
     * the lock happened (e.g. /logout, rejoin/precheck, admin relock) never fires a new
     * setAttackTarget event. Clear such existing targets on the mob's next update.
     * LivingUpdateEvent is @Cancelable but we never cancel it: only the target fields are
     * cleared, so normal AI/movement continues and no entity freezes.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingUpdate(LivingEvent.LivingUpdateEvent e) {
        if (e == null || e.entityLiving == null) {
            return;
        }
        EntityLivingBase mob = e.entityLiving;
        try {
            if (mob.worldObj != null && mob.worldObj.isRemote) {
                return;
            }
            EntityLivingBase current = mob instanceof EntityLiving
                    ? ((EntityLiving) mob).getAttackTarget() : null;
            if (isLockedPlayer(current)) {
                clearLockedTarget(mob, current);
            }
            EntityLivingBase revenge = mob.getAITarget();
            if (isLockedPlayer(revenge)) {
                clearLockedTarget(mob, revenge);
            }
        } catch (RuntimeException ignored) {
            // Protection must never crash a ticking entity.
        }
    }

    private static void clearLockedTarget(EntityLivingBase mob, EntityLivingBase target) {
        if (mob == null || target == null) {
            return;
        }
        if (!shouldClearTarget(isLockedPlayer(target), Boolean.TRUE.equals(CLEARING_TARGET.get()))) {
            return;
        }
        CLEARING_TARGET.set(Boolean.TRUE);
        try {
            if (mob instanceof EntityLiving) {
                EntityLiving living = (EntityLiving) mob;
                EntityLivingBase current = living.getAttackTarget();
                if (current == target || isLockedPlayer(current)) {
                    living.setAttackTarget(null);
                }
            }
            EntityLivingBase revenge = mob.getAITarget();
            if (revenge == target || isLockedPlayer(revenge)) {
                mob.setRevengeTarget(null);
            }
        } catch (RuntimeException ignored) {
            // A mob setter throwing must not take down the server tick because of protection.
        } finally {
            CLEARING_TARGET.remove();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onEnderTeleport(EnderTeleportEvent e) {
        if (e.entity instanceof EntityPlayer && locked((EntityPlayer) e.entity)) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onItemToss(ItemTossEvent e) {
        if (locked(e.player)) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onItemPickup(EntityItemPickupEvent e) {
        if (locked(e.entityPlayer)) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPlayerDrops(PlayerDropsEvent e) {
        if (locked(e.entityPlayer)) {
            e.setCanceled(true);
        }
    }

    /**
     * Fallback for chat if the Netty guard is unavailable. When the guard IS active, locked
     * players' chat packets never reach this event; any chat that does arrive while locked
     * is still cancelled defensively (never broadcast, never logged with content).
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onServerChat(ServerChatEvent e) {
        if (!(e.player instanceof EntityPlayerMP)) {
            return;
        }
        UUID id = e.player.getUniqueID();
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt == null || !rt.isLocked(id)) {
            return;
        }
        e.setCanceled(true);
        if (!rt.isGuardInstalled(id) && e.message != null) {
            rt.onInboundChat(e.player, e.message);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onCommand(CommandEvent e) {
        if (!(e.sender instanceof EntityPlayerMP)) {
            return;
        }
        EntityPlayerMP p = (EntityPlayerMP) e.sender;
        UUID id = p.getUniqueID();
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt == null || rt.isGuardInstalled(id)) {
            return;
        }
        StringBuilder full = new StringBuilder("/").append(e.command.getCommandName());
        if (e.parameters != null) {
            for (String a : e.parameters) {
                full.append(' ').append(a);
            }
        }
        boolean locked = rt.isLocked(id);
        if (locked || rt.isOwnRoot(commandRoot(full.toString()))) {
            e.setCanceled(true);
            rt.onFallbackCommand(p, full.toString());
        }
    }

    private static String commandRoot(String full) {
        String t = full.startsWith("/") ? full.substring(1) : full;
        int sp = t.indexOf(' ');
        return (sp < 0 ? t : t.substring(0, sp)).toLowerCase(java.util.Locale.ROOT);
    }
}
