package io.github.codfish789.unilogin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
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
 */
public final class UniLoginPlayerController extends PlayerControllerMP {

    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static volatile java.lang.reflect.Field gameTypeField;
    private static volatile boolean gameTypeFieldSearched;

    private final PlayerControllerMP originalController;

    public UniLoginPlayerController(Minecraft mc, NetHandlerPlayClient netHandler, PlayerControllerMP original) {
        super(mc, netHandler);
        this.originalController = original;
    }

    private static WorldSettings.GameType readGameType(PlayerControllerMP cur, Minecraft mc) {
        if (!gameTypeFieldSearched) {
            synchronized (UniLoginPlayerController.class) {
                if (!gameTypeFieldSearched) {
                    for (String name : new String[]{"currentGameType", "field_78779_k"}) {
                        try {
                            java.lang.reflect.Field f = PlayerControllerMP.class.getDeclaredField(name);
                            if (WorldSettings.GameType.class.isAssignableFrom(f.getType())) {
                                f.setAccessible(true);
                                gameTypeField = f;
                                break;
                            }
                        } catch (Throwable ignored) {
                            // try next
                        }
                    }
                    gameTypeFieldSearched = true;
                }
            }
        }
        try {
            if (cur != null && gameTypeField != null) {
                Object v = gameTypeField.get(cur);
                if (v instanceof WorldSettings.GameType) {
                    return (WorldSettings.GameType) v;
                }
            }
        } catch (Throwable ignored) {
            // fall through
        }
        try {
            if (mc != null && mc.theWorld != null && mc.theWorld.getWorldInfo() != null) {
                return mc.theWorld.getWorldInfo().getGameType();
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return null;
    }

    /** Replace the vanilla controller only while locally locked; restore it on unlock. */
    static void ensureInstalled(Minecraft mc) {
        if (mc == null) {
            return;
        }
        try {
            PlayerControllerMP cur = mc.playerController;
            if (!locked()) {
                restoreIfUnlocked(mc);
                return;
            }
            if (cur == null || cur instanceof UniLoginPlayerController) {
                return;
            }
            UniLoginPlayerController ctl = new UniLoginPlayerController(mc, mc.getNetHandler(), cur);
            WorldSettings.GameType gt = readGameType(cur, mc);
            if (gt != null) {
                ctl.setGameType(gt);
            }
            mc.playerController = ctl;
        } catch (Throwable t) {
            LOG.warn("UniLogin client: local interaction lock unavailable ({})", t.getClass().getSimpleName());
        }
    }

    /** Restore the original PlayerControllerMP once the session is unlocked/authenticated. */
    static void restoreIfUnlocked(Minecraft mc) {
        if (mc == null) {
            return;
        }
        try {
            PlayerControllerMP cur = mc.playerController;
            if (cur instanceof UniLoginPlayerController) {
                UniLoginPlayerController wrapped = (UniLoginPlayerController) cur;
                if (wrapped.originalController != null) {
                    WorldSettings.GameType gt = readGameType(wrapped, mc);
                    if (gt != null) {
                        wrapped.originalController.setGameType(gt);
                    }
                    mc.playerController = wrapped.originalController;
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
    public void clickBlock(int x, int y, int z, int side) {
        if (locked()) {
            return; // no digging prediction / C07 while unauthenticated
        }
        super.clickBlock(x, y, z, side);
    }

    @Override
    public void onPlayerDamageBlock(int x, int y, int z, int side) {
        if (locked()) {
            return;
        }
        super.onPlayerDamageBlock(x, y, z, side);
    }

    @Override
    public boolean onPlayerRightClick(EntityPlayer player, World worldIn, ItemStack itemStackIn,
                                      int x, int y, int z, int side, Vec3 hitVector) {
        if (locked()) {
            return false; // no block placement prediction / C08
        }
        return super.onPlayerRightClick(player, worldIn, itemStackIn, x, y, z, side, hitVector);
    }

    @Override
    public boolean sendUseItem(EntityPlayer player, World worldIn, ItemStack itemStackIn) {
        if (locked()) {
            return false; // no item use / C08(-1,-1,-1)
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
