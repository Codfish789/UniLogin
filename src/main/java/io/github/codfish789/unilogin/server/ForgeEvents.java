package io.github.codfish789.unilogin.server;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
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
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

import java.util.UUID;

/**
 * Forge-bus protection/fallback handlers for 1.12.2 (server side; also active on the
 * integrated server). They complement the per-connection Netty guard: interaction/damage/
 * target events are cancelled for locked players, and chat/command events act as a fallback
 * if the guard could not be installed.
 */
public final class ForgeEvents {

    private static boolean locked(EntityPlayer p) {
        if (p == null || p.world == null || p.world.isRemote || p instanceof net.minecraftforge.common.util.FakePlayer) {
            return false;
        }
        UniLoginRuntime rt = UniLoginRuntime.get();
        return rt != null && p instanceof EntityPlayerMP && rt.isLocked(((EntityPlayerMP) p).getUniqueID());
    }

    private static boolean damageProtected(EntityPlayer player) {
        UniLoginRuntime runtime = UniLoginRuntime.get();
        return runtime != null && runtime.config().protection.damageImmunity && locked(player);
    }

    private static boolean targetProtected(EntityPlayer player) {
        UniLoginRuntime runtime = UniLoginRuntime.get();
        return runtime != null && runtime.config().protection.mobTargetImmunity && locked(player);
    }

    /**
     * Forge 1.12.2 events are only cancelable when annotated {@code @Cancelable};
     * calling {@code setCanceled} on any other event throws UnsupportedOperationException
     * from the event bus (which crashes the server tick). Always guard before cancelling.
     */
    private static void cancel(Event e) {
        if (e != null && e.isCancelable()) {
            try {
                e.setCanceled(true);
            } catch (UnsupportedOperationException ignored) {
                // Defence in depth: e.g. PlayerInteractEvent.RightClickEmpty/LeftClickEmpty are
                // PlayerInteractEvent subclasses but NOT @Cancelable in 1.12.2. The guard above
                // already skips them; never let an event-bus cancellation crash a tick.
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent e) {
        if (locked(e.getEntityPlayer())) {
            cancel(e);
            if (e instanceof PlayerInteractEvent.RightClickBlock) {
                try {
                    ((PlayerInteractEvent.RightClickBlock) e).setUseBlock(Event.Result.DENY);
                    ((PlayerInteractEvent.RightClickBlock) e).setUseItem(Event.Result.DENY);
                } catch (RuntimeException ignored) {
                    // cancellation alone still blocks usage
                }
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onAttackEntity(AttackEntityEvent e) {
        if (locked(e.getEntityPlayer())) {
            cancel(e);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingAttack(LivingAttackEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayer && damageProtected((EntityPlayer) e.getEntityLiving())) {
            cancel(e);
        }
        if (e.getSource() != null && e.getSource().getTrueSource() instanceof EntityPlayer
                && locked((EntityPlayer) e.getSource().getTrueSource())) {
            cancel(e);
        }
    }

    /**
     * Forge 1.12.2 {@code LivingSetAttackTargetEvent} is NOT {@code @Cancelable} (verified in
     * Forge 14.23.5.2860 source and bytecode: no {@code @Cancelable} annotation, and
     * {@code EventSubscriptionTransformer} only injects {@code isCancelable() -> true} for
     * annotated classes). Calling {@code setCanceled(true)} here would throw
     * UnsupportedOperationException and crash the server tick (the 1.8.9 P0 pattern).
     *
     * <p>The Forge patch fires this event at the END of
     * {@code EntityLiving.setAttackTarget(target)} (after the field assignment). Clearing the
     * target by calling {@code setAttackTarget(null)} is the supported way: the nested call
     * posts this event again with target null (returns immediately) and writes null, then the
     * outer call returns without any further field write. Locked players therefore never keep
     * a mob target; authenticated players are unaffected.</p>
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onSetAttackTarget(LivingSetAttackTargetEvent e) {
        EntityLivingBase target = e.getTarget();
        if (!(target instanceof EntityPlayerMP) || !targetProtected((EntityPlayer) target)) {
            return;
        }
        EntityLivingBase entity = e.getEntityLiving();
        if (entity == null || entity == target) {
            return;
        }
        if (entity instanceof EntityLiving) {
            ((EntityLiving) entity).setAttackTarget(null);
        }
        if (entity.getRevengeTarget() == target) {
            entity.setRevengeTarget(null);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingHurt(LivingHurtEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayer && damageProtected((EntityPlayer) e.getEntityLiving())) {
            e.setAmount(0f);
            cancel(e);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingFall(LivingFallEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayer && damageProtected((EntityPlayer) e.getEntityLiving())) {
            e.setDistance(0f);
            cancel(e);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onEnderTeleport(EnderTeleportEvent e) {
        if (e.getEntityLiving() instanceof EntityPlayer && locked((EntityPlayer) e.getEntityLiving())) {
            cancel(e);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onItemToss(ItemTossEvent e) {
        if (locked(e.getPlayer())) {
            cancel(e);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onItemPickup(EntityItemPickupEvent e) {
        if (locked(e.getEntityPlayer())) {
            cancel(e);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPlayerDrops(PlayerDropsEvent e) {
        if (locked(e.getEntityPlayer())) {
            cancel(e);
        }
    }

    /**
     * PlayerSleepInBedEvent is NOT cancelable in Forge 1.12.2. A non-OK SleepResult is the supported way
     * to stop a locked player from entering a bed (setCanceled would crash the tick).
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onSleep(PlayerSleepInBedEvent e) {
        if (locked(e.getEntityPlayer())) {
            e.setResult(EntityPlayer.SleepResult.NOT_POSSIBLE_NOW);
        }
    }

    /**
     * Fallback for chat if the Netty guard is unavailable. When the guard IS active,
     * locked players' chat packets never reach this event; any chat that does arrive while
     * locked is still cancelled defensively (never broadcast, never logged with content).
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onServerChat(ServerChatEvent e) {
        EntityPlayerMP p = e.getPlayer();
        if (p == null) {
            return;
        }
        UUID id = p.getUniqueID();
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt == null || !rt.isLocked(id)) {
            return;
        }
        cancel(e);
        if (!rt.isGuardInstalled(id) && e.getMessage() != null) {
            rt.onInboundChat(p, e.getMessage());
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
        if (e.getParameters() != null) {
            for (String a : e.getParameters()) {
                full.append(' ').append(a);
            }
        }
        boolean locked = rt.isLocked(id);
        if (locked || rt.isOwnRoot(commandRoot(full.toString()))) {
            cancel(e);
            rt.onFallbackCommand(p, full.toString());
        }
    }

    private static String commandRoot(String full) {
        String t = full.startsWith("/") ? full.substring(1) : full;
        int sp = t.indexOf(' ');
        return (sp < 0 ? t : t.substring(0, sp)).toLowerCase(java.util.Locale.ROOT);
    }
}
