package io.github.codfish789.unilogin.server;

import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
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
        if (!(p instanceof EntityPlayerMP)) {
            return false;
        }
        UniLoginRuntime rt = UniLoginRuntime.get();
        return rt != null && rt.isLocked(((EntityPlayerMP) p).getUniqueID());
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
        if (e.entity instanceof EntityPlayer && locked((EntityPlayer) e.entity)) {
            e.setCanceled(true);
        }
        if (e.source != null && e.source.getEntity() instanceof EntityPlayer
                && locked((EntityPlayer) e.source.getEntity())) {
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingHurt(LivingHurtEvent e) {
        if (e.entity instanceof EntityPlayer && locked((EntityPlayer) e.entity)) {
            e.ammount = 0f;
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingFall(LivingFallEvent e) {
        if (e.entity instanceof EntityPlayer && locked((EntityPlayer) e.entity)) {
            e.distance = 0f;
            e.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onTarget(LivingSetAttackTargetEvent e) {
        if (e.target instanceof EntityPlayer && locked((EntityPlayer) e.target)) {
            e.setCanceled(true);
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
