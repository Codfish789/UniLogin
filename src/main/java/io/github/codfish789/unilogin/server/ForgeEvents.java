package io.github.codfish789.unilogin.server;

import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.EnumStatus;
import net.minecraftforge.common.FakePlayer;
import net.minecraftforge.event.Event;
import net.minecraftforge.event.EventPriority;
import net.minecraftforge.event.ForgeSubscribe;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.living.EnderTeleportEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingFallEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.living.LivingSetAttackTargetEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityInteractEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerDropsEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.entity.player.PlayerOpenContainerEvent;
import net.minecraftforge.event.entity.player.PlayerSleepInBedEvent;
import net.minecraftforge.event.world.BlockEvent;

/**
 * 1.6.4 Forge-bus protection handlers (old {@code @ForgeSubscribe} event bus).
 *
 * <p>1.6.4 has no Netty inbound guard, so these events are the primary server-side
 * protection layer while a player is locked (unauthenticated). They complement the
 * per-tick anchor enforcement in {@link UniLoginRuntime}. Chat is cancelled BEFORE the
 * vanilla broadcast/log step, so passwords typed without a slash never reach chat logs;
 * full command interception is done in {@link UniLoginCommandManager}.</p>
 */
public final class ForgeEvents {

    private static UniLoginRuntime rt() {
        return UniLoginRuntime.INSTANCE;
    }

    private static final ThreadLocal<Boolean> CLEARING_TARGET = new ThreadLocal<Boolean>();

    private static boolean locked(EntityPlayer p) {
        if (!(p instanceof EntityPlayerMP) || p instanceof FakePlayer) {
            return false;
        }
        UniLoginRuntime r = rt();
        return r != null && r.isLocked(p.getCommandSenderName());
    }

    private static boolean damageProtected(EntityPlayer player) {
        UniLoginRuntime runtime = UniLoginRuntime.get();
        return runtime != null && runtime.config().protection.damageImmunity && locked(player);
    }

    private static boolean targetProtected(EntityPlayer player) {
        UniLoginRuntime runtime = UniLoginRuntime.get();
        return runtime != null && runtime.config().protection.mobTargetImmunity && locked(player);
    }

    private static EntityPlayerMP mp(EntityPlayer p) {
        return p instanceof EntityPlayerMP ? (EntityPlayerMP) p : null;
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onServerChat(ServerChatEvent e) {
        if (e == null || e.player == null || e.player instanceof FakePlayer) {
            return;
        }
        UniLoginRuntime r = rt();
        if (r == null || !r.isLocked(e.player.getCommandSenderName())) {
            return;
        }
        // Cancel before vanilla broadcast/logging: the raw message (possibly a password
        // typed without a slash) must never be broadcast or written to chat logs.
        e.setCanceled(true);
        r.onLockedChat(e.player, e.message);
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent e) {
        if (!locked(e.entityPlayer)) {
            return;
        }
        e.setCanceled(true);
        try {
            e.useBlock = Event.Result.DENY;
            e.useItem = Event.Result.DENY;
        } catch (RuntimeException ignored) {
            // older/newer event variants: cancellation alone still blocks usage
        }
        if (e.action != PlayerInteractEvent.Action.RIGHT_CLICK_AIR) {
            UniLoginRuntime r = rt();
            if (r != null) {
                r.resyncBlock(mp(e.entityPlayer), e.x, e.y, e.z);
            }
        }
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onAttackEntity(AttackEntityEvent e) {
        if (locked(e.entityPlayer)) {
            e.setCanceled(true);
        }
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onEntityInteract(EntityInteractEvent e) {
        if (locked(e.entityPlayer)) {
            e.setCanceled(true);
        }
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onBlockBreak(BlockEvent.BreakEvent e) {
        if (!locked(e.getPlayer())) {
            return;
        }
        e.setCanceled(true);
        try {
            e.setExpToDrop(0);
        } catch (RuntimeException ignored) {
            // ignored
        }
        UniLoginRuntime r = rt();
        if (r != null) {
            r.resyncBlock(mp(e.getPlayer()), e.x, e.y, e.z);
        }
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onLivingAttack(LivingAttackEvent e) {
        if (e.entity instanceof EntityPlayer && damageProtected((EntityPlayer) e.entity)) {
            e.setCanceled(true);
        }
        if (e.source != null && e.source.getEntity() instanceof EntityPlayer
                && locked((EntityPlayer) e.source.getEntity())) {
            e.setCanceled(true);
        }
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onLivingHurt(LivingHurtEvent e) {
        if (e.entity instanceof EntityPlayer && damageProtected((EntityPlayer) e.entity)) {
            e.ammount = 0f;
            e.setCanceled(true);
        }
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onLivingFall(LivingFallEvent e) {
        if (e.entity instanceof EntityPlayer && damageProtected((EntityPlayer) e.entity)) {
            e.distance = 0f;
            e.setCanceled(true);
        }
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onEnderTeleport(EnderTeleportEvent e) {
        if (e.entity instanceof EntityPlayer && locked((EntityPlayer) e.entity)) {
            e.setCanceled(true);
        }
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onItemToss(ItemTossEvent e) {
        if (locked(e.player)) {
            e.setCanceled(true);
        }
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onItemPickup(EntityItemPickupEvent e) {
        if (locked(e.entityPlayer)) {
            e.setCanceled(true);
        }
    }

    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onPlayerDrops(PlayerDropsEvent e) {
        if (locked(e.entityPlayer)) {
            e.setCanceled(true);
        }
    }

    /** 1.6.4 PlayerOpenContainerEvent is NOT @Cancelable; it is handled via @HasResult DENY. */
    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onOpenContainer(PlayerOpenContainerEvent e) {
        if (locked(e.entityPlayer)) {
            e.setResult(Event.Result.DENY);
        }
    }

    /** 1.6.4 LivingSetAttackTargetEvent is NOT @Cancelable; clear mob targets safely. */
    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onSetAttackTarget(LivingSetAttackTargetEvent e) {
        if (e == null || e.entityLiving == null || !(e.target instanceof EntityPlayer)) {
            return;
        }
        if (!targetProtected((EntityPlayer) e.target) || Boolean.TRUE.equals(CLEARING_TARGET.get())) {
            return;
        }
        CLEARING_TARGET.set(Boolean.TRUE);
        try {
            EntityLivingBase mob = e.entityLiving;
            if (mob instanceof EntityLiving) {
                EntityLiving living = (EntityLiving) mob;
                if (living.getAttackTarget() == e.target) {
                    living.setAttackTarget(null);
                }
            }
            if (mob.getAITarget() == e.target) {
                mob.setRevengeTarget(null);
            }
        } catch (RuntimeException ignored) {
            // protection must never crash mob AI ticking
        } finally {
            CLEARING_TARGET.remove();
        }
    }

    /** 1.6.4 PlayerSleepInBedEvent is NOT @Cancelable; set its EnumStatus result instead. */
    @ForgeSubscribe(priority = EventPriority.HIGHEST)
    public void onSleep(PlayerSleepInBedEvent e) {
        if (locked(e.entityPlayer)) {
            e.result = EnumStatus.OTHER_PROBLEM;
        }
    }
}
