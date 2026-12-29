package io.github.codfish789.unilogin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraft.world.WorldSettings;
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
 * <p>1.8.9 signature adaptation: {@code BlockPos}/{@code EnumFacing} block positions,
 * {@code EntityPlayerSP}/{@code WorldClient} right-click arguments and boolean
 * {@code clickBlock}/{@code onPlayerDamageBlock}. The server remains authoritative and
 * sends an {@code S23PacketBlockChange} resync for every rejected action attempt.</p>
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
            UniLoginPlayerController ctl = new UniLoginPlayerController(mc, mc.getNetHandler(), cur);
            try {
                WorldSettings.GameType gt = cur.getCurrentGameType();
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
                        WorldSettings.GameType gt = cur.getCurrentGameType();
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
    public boolean onPlayerRightClick(EntityPlayerSP player, WorldClient worldIn, ItemStack itemStackIn,
                                      BlockPos pos, EnumFacing facing, Vec3 hitVec) {
        if (locked()) {
            return false; // no block placement prediction / C08
        }
        return super.onPlayerRightClick(player, worldIn, itemStackIn, pos, facing, hitVec);
    }

    @Override
    public boolean sendUseItem(EntityPlayer player, World worldIn, ItemStack itemStackIn) {
        if (locked()) {
            return false; // no item use / C08
        }
        return super.sendUseItem(player, worldIn, itemStackIn);
    }

    @Override
    public void attackEntity(EntityPlayer player, Entity targetEntity) {
        if (locked()) {
            return; // no C02 attack
        }
        super.attackEntity(player, targetEntity);
    }

    @Override
    public boolean interactWithEntitySendPacket(EntityPlayer player, Entity targetEntity) {
        if (locked()) {
            return false; // no C02 interact
        }
        return super.interactWithEntitySendPacket(player, targetEntity);
    }

    @Override
    public ItemStack windowClick(int windowId, int slotId, int mouseButton, int mode, EntityPlayer player) {
        if (locked()) {
            return null; // no C0E window transactions
        }
        return super.windowClick(windowId, slotId, mouseButton, mode, player);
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
