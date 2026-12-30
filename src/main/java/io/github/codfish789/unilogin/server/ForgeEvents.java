package io.github.codfish789.unilogin.server;

import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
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
        if (locked(e.getEntityPlayer())) {
            // 1.9.4's PlayerInteractEvent base class is not @Cancelable (only the concrete
            // RightClickBlock/RightClickItem/LeftClickBlock/EntityInteract* subclasses are).
            // Defensive catch: a non-cancelable instance must never crash the event bus.
            try {
                e.setCanceled(true);
            } catch (UnsupportedOperationException ignored) {
                // not cancelable; the Netty inbound allow-list still drops the interaction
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
        if (e.getSource() != null && e.getSource().getEntity() instanceof EntityPlayer
                && locked((EntityPlayer) e.getSource().getEntity())) {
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

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onTarget(LivingSetAttackTargetEvent e) {
        if (!(e.getTarget() instanceof EntityPlayer) || !targetProtected((EntityPlayer) e.getTarget())) {
            return;
        }
        // Forge 1.9.4 LivingSetAttackTargetEvent is NOT @Cancelable (verified in the Forge
        // bytecode: Event.setCanceled throws UnsupportedOperationException). It is fired from
        // EntityLiving.setAttackTarget / EntityLivingBase.setRevengeTarget AFTER the target
        // field was assigned. Clear the freshly assigned target back to null (the re-entrant
        // event with a null target is ignored by this handler) and drop the revenge target.
        // Vanilla AI then sees no target on its next goal check; no cancellation is needed.
        EntityLivingBase mob = e.getEntityLiving();
        if (mob == null) {
            return;
        }
        try {
            if (mob instanceof EntityLiving) {
                EntityLiving living = (EntityLiving) mob;
                if (living.getAttackTarget() != null) {
                    living.setAttackTarget(null);
                }
            }
        } catch (Throwable ignored) {
            // best effort; never break the mob tick event loop
        }
        try {
            if (mob.getAITarget() != null) {
                mob.setRevengeTarget(null);
            }
        } catch (Throwable ignored) {
            // best effort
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
        if (!(e.getPlayer() instanceof EntityPlayerMP)) {
            return;
        }
        UUID id = e.getPlayer().getUniqueID();
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt == null || !rt.isLocked(id)) {
            return;
        }
        e.setCanceled(true);
        if (!rt.isGuardInstalled(id) && e.getMessage() != null) {
            rt.onInboundChat(e.getPlayer(), e.getMessage());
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
        StringBuilder full = new StringBuilder("/").append(e.getCommand().getCommandName());
        if (e.getParameters() != null) {
            for (String a : e.getParameters()) {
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
