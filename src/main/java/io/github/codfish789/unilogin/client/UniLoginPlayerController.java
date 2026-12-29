package io.github.codfish789.unilogin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.ClickType;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Client-side local interaction lock for unauthenticated players (UX_STANDARD section 4).
 *
 * <p>While {@link ClientRuntime#isLocallyLocked()} (a Challenge has been received and the
 * session is not authenticated yet) all local prediction/interaction paths are suppressed
 * before any packet is sent: block digging/placing, item use, entity attack/interact,
 * window clicks, enchant/slot/drop packets and item-stop. This prevents client-side
 * prediction ghosts (mined/placed blocks that the server rejects) and complements the
 * server-side Netty guard + block resync. Authenticated, exempt and auto-login sessions
 * (which never hold a Challenge) are unaffected.</p>
 *
 * <p>1.10.2 signature adaptation: {@code BlockPos}/{@code EnumFacing} block positions,
 * {@code Vec3d}, {@code EnumHand} and {@code EnumActionResult} right-click calls,
 * {@code ClickType} window clicks. The server remains authoritative and sends an
 * {@code SPacketBlockChange} resync for every rejected action attempt.</p>
 */
public final class UniLoginPlayerController extends PlayerControllerMP {

    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private final PlayerControllerMP originalController;

    public UniLoginPlayerController(Minecraft mc, NetHandlerPlayClient netHandler, PlayerControllerMP original) {
        super(mc, netHandler);
        this.originalController = original;
    }

    /** Replace the vanilla controller only while locally locked; safe to call every tick. */
    static void ensureInstalled(Minecraft mc) {
        if (mc == null) {
            return;
        }
        try {
            if (!locked()) {
                restoreIfUnlocked(mc);
                return;
            }
            PlayerControllerMP cur = mc.playerController;
            if (cur == null || cur instanceof UniLoginPlayerController) {
                return;
            }
            UniLoginPlayerController ctl = new UniLoginPlayerController(mc, mc.getConnection(), cur);
            try {
                GameType gt = cur.getCurrentGameType();
                if (gt != null) {
                    ctl.setGameType(gt);
                }
            } catch (Throwable ignored) {
                // keep SURVIVAL default
            }
            mc.playerController = ctl;
        } catch (Throwable t) {
            LOG.warn("UniLogin client: local interaction lock unavailable ({})", t.getClass().getSimpleName());
        }
    }

    /** Restore the original PlayerControllerMP once the player is no longer locally locked. */
    static void restoreIfUnlocked(Minecraft mc) {
        if (mc == null) {
            return;
        }
        try {
            PlayerControllerMP cur = mc.playerController;
            if (cur instanceof UniLoginPlayerController) {
                PlayerControllerMP orig = ((UniLoginPlayerController) cur).originalController;
                if (orig != null) {
                    try {
                        GameType gt = cur.getCurrentGameType();
                        if (gt != null) {
                            orig.setGameType(gt);
                        }
                    } catch (Throwable ignored) {
                        // best effort game type sync
                    }
                    mc.playerController = orig;
                }
            }
        } catch (Throwable ignored) {
            // best effort restore
        }
    }

    private static boolean locked() {
        return ClientRuntime.isLocallyLocked();
    }

    @Override
    public boolean clickBlock(BlockPos loc, EnumFacing face) {
        if (locked()) {
            return false; // no digging prediction / C07 while unauthenticated
        }
        return super.clickBlock(loc, face);
    }

    @Override
    public boolean onPlayerDamageBlock(BlockPos pos, EnumFacing face) {
        if (locked()) {
            return false;
        }
        return super.onPlayerDamageBlock(pos, face);
    }

    @Override
    public EnumActionResult processRightClickBlock(EntityPlayerSP player, WorldClient worldIn, ItemStack stack,
                                                   BlockPos pos, EnumFacing facing, Vec3d hitVec, EnumHand hand) {
        if (locked()) {
            return EnumActionResult.FAIL; // no block placement/use prediction while locked
        }
        return super.processRightClickBlock(player, worldIn, stack, pos, facing, hitVec, hand);
    }

    @Override
    public EnumActionResult processRightClick(EntityPlayer player, World worldIn, ItemStack stack, EnumHand hand) {
        if (locked()) {
            return EnumActionResult.FAIL; // no item use while locked
        }
        return super.processRightClick(player, worldIn, stack, hand);
    }

    @Override
    public void attackEntity(EntityPlayer player, Entity targetEntity) {
        if (locked()) {
            return; // no C02 attack
        }
        super.attackEntity(player, targetEntity);
    }

    @Override
    public EnumActionResult interactWithEntity(EntityPlayer player, Entity targetEntity, ItemStack stack, EnumHand hand) {
        if (locked()) {
            return EnumActionResult.FAIL; // no C02 interact
        }
        return super.interactWithEntity(player, targetEntity, stack, hand);
    }

    @Override
    public EnumActionResult interactWithEntity(EntityPlayer player, Entity targetEntity, RayTraceResult ray,
                                               ItemStack stack, EnumHand hand) {
        if (locked()) {
            return EnumActionResult.FAIL; // no C02 interact
        }
        return super.interactWithEntity(player, targetEntity, ray, stack, hand);
    }

    @Override
    public ItemStack windowClick(int windowId, int slotId, int mouseButton, ClickType type, EntityPlayer player) {
        if (locked()) {
            return null; // no C0E window transactions
        }
        return super.windowClick(windowId, slotId, mouseButton, type, player);
    }

    @Override
    public void sendEnchantPacket(int windowId, int button) {
        if (locked()) {
            return;
        }
        super.sendEnchantPacket(windowId, button);
    }

    @Override
    public void sendSlotPacket(ItemStack itemStackIn, int slotId) {
        if (locked()) {
            return;
        }
        super.sendSlotPacket(itemStackIn, slotId);
    }

    @Override
    public void sendPacketDropItem(ItemStack itemStackIn) {
        if (locked()) {
            return;
        }
        super.sendPacketDropItem(itemStackIn);
    }

    @Override
    public void onStoppedUsingItem(EntityPlayer player) {
        if (locked()) {
            return;
        }
        super.onStoppedUsingItem(player);
    }
}
