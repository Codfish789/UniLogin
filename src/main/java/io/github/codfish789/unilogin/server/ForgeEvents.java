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
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.world.World;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Forge-bus protection/fallback handlers (server side; also active on the integrated
 * server). They complement the per-connection Netty guard: interaction/damage/target
 * events are cancelled for locked players, and chat/command events act as a fallback if
 * the guard could not be installed.
 */
public final class ForgeEvents {

    private static final Logger LOG = LogManager.getLogger("UniLogin");
    /** Opt-in diagnostic: -Dunilogin.aiDiag=true logs every target-guard decision at INFO. */
    private static final boolean AI_DIAG = Boolean.getBoolean("unilogin.aiDiag");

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

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onTarget(LivingSetAttackTargetEvent e) {
        // 1.8.9 Forge: LivingSetAttackTargetEvent is NOT @Cancelable (verified with javap
        // against forgeBin 1.8.9-11.15.1.2318; ForgeHooks.onLivingSetAttackTarget returns void
        // and EntityLiving.setAttackTarget stores the target field BEFORE posting the event).
        // Calling setCanceled(true) here throws IllegalArgumentException and crashes the
        // server tick. Instead clear the attacker's attackTarget field again (field write is
        // exactly what getAttackTarget() and all targeting/attack AI tasks read). No event is
        // re-posted, so there is no recursion and no cancelable-event misuse.
        if (e.target instanceof EntityPlayer && targetProtected((EntityPlayer) e.target)) {
            if (e.entity instanceof EntityLivingBase) {
                boolean cleared = clearAttackTargetField((EntityLivingBase) e.entity);
                if (AI_DIAG) {
                    LOG.info("UniLogin AI-DIAG onTarget: attacker={} target={} locked=true cleared={} targetAfter={}",
                            e.entity.getClass().getSimpleName(),
                            e.target instanceof EntityPlayer ? ((EntityPlayer) e.target).getName() : "?",
                            cleared, e.entity instanceof EntityLiving
                                    ? String.valueOf(readAttackTarget((EntityLiving) e.entity)) : "n/a");
                }
            }
        } else if (AI_DIAG && e.target instanceof EntityPlayer) {
            LOG.info("UniLogin AI-DIAG onTarget: attacker={} target={} locked=false (normal targeting allowed)",
                    e.entity.getClass().getSimpleName(), ((EntityPlayer) e.target).getName());
        }
    }

    // ------------------------------------------------------------------------------
    // 1.8.9 attack-target guard helpers (name/obf-agnostic reflection on EntityLiving's
    // private EntityLivingBase attackTarget field: exactly one field of that type exists;
    // getAttackTarget() returns this field directly and setAttackTarget() writes it first).
    // ------------------------------------------------------------------------------

    private static volatile Field attackTargetField;
    private static volatile boolean attackTargetFieldResolved;

    private static Field attackTargetField() {
        if (!attackTargetFieldResolved) {
            synchronized (ForgeEvents.class) {
                if (!attackTargetFieldResolved) {
                    attackTargetField = findFieldByType(EntityLiving.class, EntityLivingBase.class);
                    attackTargetFieldResolved = true;
                }
            }
        }
        return attackTargetField;
    }

    /** First declared field of {@code wanted} type in the class hierarchy (name/obf-agnostic). */
    static Field findFieldByType(Class<?> start, Class<?> wanted) {
        for (Class<?> c = start; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() == wanted) {
                    try {
                        f.setAccessible(true);
                        return f;
                    } catch (Throwable ignored) {
                        // keep looking at other candidates / superclasses
                    }
                }
            }
        }
        return null;
    }

    private static EntityLivingBase readAttackTarget(EntityLiving mob) {
        Field f = attackTargetField();
        if (f != null) {
            try {
                Object v = f.get(mob);
                return v instanceof EntityLivingBase ? (EntityLivingBase) v : null;
            } catch (Throwable ignored) {
                // fall through to the vanilla accessor
            }
        }
        try {
            return mob.getAttackTarget();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Clears a mob's current attack target by writing EntityLiving.attackTarget = null.
     * Never posts a second LivingSetAttackTargetEvent, never cancels a non-cancelable event
     * and never recurses. Used from onTarget() and from the lock-transition sweep.
     *
     * @return true if a non-null target was cleared
     */
    static boolean clearAttackTargetField(EntityLivingBase attacker) {
        if (!(attacker instanceof EntityLiving)) {
            return false;
        }
        Field f = attackTargetField();
        if (f != null) {
            try {
                if (f.get(attacker) == null) {
                    return false;
                }
                f.set(attacker, null);
                return true;
            } catch (Throwable ignored) {
                // fall through to the setter
            }
        }
        try {
            ((EntityLiving) attacker).setAttackTarget(null);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin: could not clear mob attack target ({}: {})",
                    t.getClass().getSimpleName(), String.valueOf(t.getMessage()));
            return false;
        }
    }

    /**
     * Sweeps all loaded mobs and clears any attackTarget that points at a currently locked
     * player. Called on lock transitions (initial join lock and /logout relock) so a mob that
     * already had the player as its target BEFORE the lock does not keep chasing/attacking
     * (damage is still cancelled by LivingAttackEvent, but the target must be cleared too).
     *
     * @return number of mob targets cleared
     */
    public static int clearLoadedLockedAttackTargets(EntityPlayer player) {
        if (player == null) {
            return 0;
        }
        World world = player.worldObj;
        if (world == null) {
            return 0;
        }
        int cleared = 0;
        int living = 0, lockedMatched = 0;
        java.util.List<java.util.List<?>> lists = entityLists(world);
        java.util.IdentityHashMap<Object, Boolean> seen = new java.util.IdentityHashMap<Object, Boolean>();
        try {
            for (java.util.List<?> list : lists) {
                Object[] snap;
                try {
                    snap = list.toArray();
                } catch (Throwable ignored) {
                    continue;
                }
                for (Object o : snap) {
                    if (!(o instanceof EntityLiving) || seen.put(o, Boolean.TRUE) != null) {
                        continue;
                    }
                    living++;
                    EntityLiving mob = (EntityLiving) o;
                    EntityLivingBase target = readAttackTarget(mob);
                    if (target instanceof EntityPlayer && targetProtected((EntityPlayer) target)) {
                        lockedMatched++;
                        if (clearAttackTargetField(mob)) {
                            cleared++;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin: attack-target sweep failed ({}: {})",
                    t.getClass().getSimpleName(), String.valueOf(t.getMessage()));
        }
        if (cleared > 0) {
            LOG.info("UniLogin: cleared {} mob attack target(s) of locked player(s) on lock transition", cleared);
        }
        if (AI_DIAG) {
            LOG.info("UniLogin AI-DIAG sweep: lists={} living={} lockedMatched={} cleared={}",
                    lists.size(), living, lockedMatched, cleared);
        }
        return cleared;
    }

    /**
     * All List-typed fields of the World (loadedEntityList, unloadedEntityList, playerEntities,
     * weatherEffects, ...) collected reflectively. We deliberately do NOT call
     * World.getLoadedEntityList(): its 1.8.9 reobf mapping in this runtime resolved to a
     * different List (diag: 10 tile entities, 0 EntityLiving) and the sweep silently saw no
     * mobs. Field iteration by type needs no method name and finds the real loaded entities.
     */
    private static java.util.List<java.util.List<?>> entityLists(World world) {
        java.util.List<java.util.List<?>> out = new ArrayList<java.util.List<?>>();
        for (Class<?> c = world.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!List.class.isAssignableFrom(f.getType())) {
                    continue;
                }
                try {
                    f.setAccessible(true);
                    Object v = f.get(world);
                    if (v instanceof List) {
                        out.add((List<?>) v);
                    }
                } catch (Throwable ignored) {
                    // try next field
                }
            }
        }
        return out;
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
