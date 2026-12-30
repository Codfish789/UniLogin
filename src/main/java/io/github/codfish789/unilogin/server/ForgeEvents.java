package io.github.codfish789.unilogin.server;

import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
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

import java.util.UUID;

/**
 * 1.11.2 Forge-bus protection/fallback handlers (server side; also active on the integrated
 * server). They complement the per-connection Netty guard: interaction/damage events are
 * cancelled for locked players, and chat/command events act as a fallback if the guard could
 * not be installed.
 *
 * <p>1.11.2 changed Forge event fields to private getters (getEntityPlayer/getEntityLiving/
 * getSource/getTarget/...); {@code LivingSetAttackTargetEvent} is NOT {@code @Cancelable} in
 * this Forge version (calling setCanceled would throw), so target selection is not
 * cancelled here - LivingAttackEvent/LivingHurtEvent cancellation protects the locked
 * player instead.</p>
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
        if (locked(e.getEntityPlayer())) {
            // Audit 2026-12-26: PlayerInteractEvent.RightClickEmpty / LeftClickEmpty are NOT
            // @Cancelable (client-only; a real client with our mod also registers this common
            // handler on its shared event bus). locked() already requires EntityPlayerMP (so
            // client EntityPlayerSP events return above), and this isCancelable() guard keeps
            // setCanceled() strictly on cancelable instances: block/item/left-click-block.
            if (e.isCancelable()) {
                e.setCanceled(true);
            }
            try {
                if (e instanceof PlayerInteractEvent.RightClickBlock) {
                    PlayerInteractEvent.RightClickBlock rc = (PlayerInteractEvent.RightClickBlock) e;
                    rc.setUseBlock(Event.Result.DENY);
                    rc.setUseItem(Event.Result.DENY);
                } else if (e instanceof PlayerInteractEvent.LeftClickBlock) {
                    PlayerInteractEvent.LeftClickBlock lc = (PlayerInteractEvent.LeftClickBlock) e;
                    lc.setUseBlock(Event.Result.DENY);
                    lc.setUseItem(Event.Result.DENY);
                }
            } catch (RuntimeException ignored) {
                // cancellation alone still blocks usage
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onAttackEntity(AttackEntityEvent e) {
        if (locked(e.getEntityPlayer())) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingAttack(LivingAttackEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayer && damageProtected((EntityPlayer) e.getEntityLiving())) {
            e.setCanceled(true);
        }
        if (e.getSource() != null && e.getSource().getTrueSource() instanceof EntityPlayer
                && locked((EntityPlayer) e.getSource().getTrueSource())) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingHurt(LivingHurtEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayer && damageProtected((EntityPlayer) e.getEntityLiving())) {
            e.setAmount(0f);
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingFall(LivingFallEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayer && damageProtected((EntityPlayer) e.getEntityLiving())) {
            e.setDistance(0f);
            e.setCanceled(true);
        }
    }

    /**
     * 1.11.2 {@code LivingSetAttackTargetEvent} is NOT {@code @Cancelable}: calling
     * {@code setCanceled(true)} throws IllegalArgumentException ("Attempted to cancel a
     * uncancelable event") and crashes the server. Instead clear the would-be attacker's
     * target; {@code setAttackTarget(null)} re-fires the event with target=null which is
     * ignored here (recursion terminates immediately). Hostile mobs therefore never chase or
     * attack a locked player; after authentication the AI can target normally again.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onSetAttackTarget(LivingSetAttackTargetEvent e) {
        EntityLivingBase target = e.getTarget();
        if (target instanceof EntityPlayer && targetProtected((EntityPlayer) target)) {
            EntityLivingBase mob = e.getEntityLiving();
            if (mob instanceof net.minecraft.entity.EntityLiving) {
                try {
                    ((net.minecraft.entity.EntityLiving) mob).setAttackTarget(null);
                    UniLoginRuntime rt = UniLoginRuntime.get();
                    if (rt != null) {
                        rt.noteTargetCleared(mob.getName());
                    }
                } catch (RuntimeException ignored) {
                    // never throw from an event handler
                }
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onEnderTeleport(EnderTeleportEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayer && locked((EntityPlayer) e.getEntityLiving())) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onItemToss(ItemTossEvent e) {
        if (locked(e.getPlayer())) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onItemPickup(EntityItemPickupEvent e) {
        if (locked(e.getEntityPlayer())) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPlayerDrops(PlayerDropsEvent e) {
        if (locked(e.getEntityPlayer())) {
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
        EntityPlayerMP player = e.getPlayer();
        if (player == null) {
            return;
        }
        UUID id = player.getUniqueID();
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt == null || !rt.isLocked(id)) {
            return;
        }
        e.setCanceled(true);
        String message = e.getMessage();
        if (!rt.isGuardInstalled(id) && message != null) {
            rt.onInboundChat(player, message);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onCommand(CommandEvent e) {
        if (!(e.getSender() instanceof EntityPlayerMP)) {
            return;
        }
        EntityPlayerMP p = (EntityPlayerMP) e.getSender();
        UUID id = p.getUniqueID();
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt == null || rt.isGuardInstalled(id)) {
            return;
        }
        StringBuilder full = new StringBuilder("/").append(e.getCommand().getName());
        String[] parameters = e.getParameters();
        if (parameters != null) {
            for (String a : parameters) {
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
