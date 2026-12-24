package io.github.codfish789.unilogin.forge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.runtime.RuntimeBridge;

import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.inventory.container.Container;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.ListNBT;
import net.minecraft.network.play.server.SSetSlotPacket;
import net.minecraft.network.play.server.STitlePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RegistryKey;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Util;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.registry.Registry;
import net.minecraft.util.text.Color;
import net.minecraft.util.text.IFormattableTextComponent;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.Style;
import net.minecraft.world.GameType;
import net.minecraft.world.World;
import net.minecraft.world.server.ServerWorld;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/** Forge implementation of the platform bridge. All player access happens on the server thread. */
public final class ForgeBridge implements RuntimeBridge {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private final MinecraftServer server;
    private final String proxyMode;
    private static volatile boolean proxyWarned;

    /** Set while UniLogin itself moves a player between dimensions (isolation/return). */
    private static final ThreadLocal<Boolean> INTERNAL_TELEPORT = new ThreadLocal<>();

    static void beginInternalTeleport() {
        INTERNAL_TELEPORT.set(Boolean.TRUE);
    }

    static void endInternalTeleport() {
        INTERNAL_TELEPORT.remove();
    }

    static boolean isInternalTeleport() {
        return Boolean.TRUE.equals(INTERNAL_TELEPORT.get());
    }

    public ForgeBridge(MinecraftServer server) {
        this(server, Config.defaults());
    }

    public ForgeBridge(MinecraftServer server, Config cfg) {
        this.server = server;
        String mode = cfg == null || cfg.proxy == null || cfg.proxy.mode == null ? "NONE" : cfg.proxy.mode;
        this.proxyMode = mode.trim().toUpperCase(java.util.Locale.ROOT);
    }

    @Override
    public long now() {
        return System.currentTimeMillis();
    }

    @Override
    public void runOnMain(Runnable task) {
        MinecraftServer s = server;
        if (s == null) {
            task.run();
            return;
        }
        if (s.isSameThread()) {
            task.run();
        } else {
            s.execute(task);
        }
    }

    private ServerPlayerEntity player(UUID id) {
        if (server == null || id == null) {
            return null;
        }
        return server.getPlayerList().getPlayer(id);
    }

    @Override
    public void sendFrame(UUID playerId, int messageType, byte[] appFrame) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p != null) {
                Network.sendToPlayer(p, messageType, appFrame);
            }
        });
    }

    @Override
    public void chat(UUID playerId, String legacyText) {
        final String text = legacyText == null ? "" : legacyText;
        if (playerId == null) {
            if (server != null && server.isSameThread()) {
                server.sendMessage(Components.fromLegacy(text), Util.NIL_UUID);
            } else {
                LOG.info("[UniLogin] {}", I18n.stripFormatting(text));
            }
            return;
        }
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p != null) {
                p.sendMessage(Components.fromLegacy(text), Util.NIL_UUID);
            }
        });
    }

    @Override
    public void disconnect(UUID playerId, String legacyText) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p != null && p.connection != null) {
                p.connection.disconnect(Components.fromLegacy(legacyText == null ? "" : legacyText));
            }
        });
    }

    @Override
    public boolean isOnline(UUID playerId) {
        return player(playerId) != null;
    }

    @Override
    public UUID findOnlineUuid(String usernameLower) {
        if (server == null || usernameLower == null) {
            return null;
        }
        for (ServerPlayerEntity p : server.getPlayerList().getPlayers()) {
            if (p.getScoreboardName().toLowerCase(java.util.Locale.ROOT).equals(usernameLower)) {
                return p.getUUID();
            }
        }
        return null;
    }

    @Override
    public int opLevel(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        if (p == null) {
            return 0;
        }
        try {
            return server.getProfilePermissions(p.getGameProfile());
        } catch (Throwable t) {
            return 0;
        }
    }

    @Override
    public String playerIp(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        if (p == null) {
            return null;
        }
        return normalizeIp(p.getIpAddress());
    }

    public static String normalizeIp(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty() || s.equalsIgnoreCase("localhost")) {
            return s.isEmpty() ? null : "127.0.0.1";
        }
        if (s.startsWith("/")) {
            s = s.substring(1);
        }
        int pct = s.indexOf('%');
        if (pct > 0) {
            s = s.substring(0, pct);
        }
        if (s.matches("[0-9a-fA-F:.]+")) {
            try {
                InetAddress a = InetAddress.getByName(s);
                return a.getHostAddress().toLowerCase(java.util.Locale.ROOT);
            } catch (Exception ignored) {
                // fall through
            }
        }
        return s.toLowerCase(java.util.Locale.ROOT);
    }

    @Override
    public boolean isIpConfirmed(UUID playerId) {
        // RUNTIME §3.7: BUNGEE/VELOCITY forwarding is not implemented in this branch. Any non-NONE
        // proxy.mode must Fail-Closed: the socket address is NOT a confirmed real IP, so IP bans,
        // IP sessions and per-IP registration limits stay disabled (never act on the proxy address).
        if (!"NONE".equals(proxyMode)) {
            if (!proxyWarned) {
                proxyWarned = true;
                LOG.error("UniLogin proxy.mode={} is not implemented; treating every IP as unconfirmed and disabling IP features (Fail-Closed)",
                        proxyMode);
            }
            return false;
        }
        String ip = playerIp(playerId);
        if (ip == null) {
            return false;
        }
        return !(ip.startsWith("127.") || ip.equals("::1") || ip.equals("0:0:0:0:0:0:0:1"));
    }

    @Override
    public String dimension(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        return p == null ? null : p.level.dimension().location().toString();
    }

    @Override
    public double[] position(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        if (p == null) {
            return null;
        }
        return new double[]{p.getX(), p.getY(), p.getZ(), p.yRot, p.xRot};
    }

    @Override
    public byte[] captureInventoryGzip(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        if (p == null) {
            return null;
        }
        try {
            ListNBT inv = p.inventory.save(new ListNBT());
            CompoundNBT root = new CompoundNBT();
            root.put("Inventory", inv);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (DataOutputStream dos = new DataOutputStream(new GZIPOutputStream(bos))) {
                CompressedStreamTools.write(root, dos);
            }
            return bos.toByteArray();
        } catch (Throwable t) {
            LOG.warn("UniLogin inventory capture failed: {}", t.getClass().getSimpleName());
            return null;
        }
    }

    @Override
    public boolean restoreInventoryGzip(UUID playerId, byte[] gzip) {
        ServerPlayerEntity p = player(playerId);
        if (p == null || gzip == null) {
            return false;
        }
        try {
            CompoundNBT root;
            try (DataInputStream dis = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(gzip)))) {
                root = CompressedStreamTools.read(dis);
            }
            if (root == null) {
                return false;
            }
            ListNBT inv = root.getList("Inventory", 10);
            p.inventory.load(inv);
            p.inventory.setChanged();
            resyncSlots(p);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin inventory restore failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    private static void resyncSlots(ServerPlayerEntity p) {
        try {
            Container c = p.containerMenu;
            if (c == null || p.connection == null) {
                return;
            }
            for (int i = 0; i < c.slots.size(); i++) {
                ItemStack stack = c.slots.get(i).getItem();
                p.connection.send(new SSetSlotPacket(c.containerId, i, stack.copy()));
            }
        } catch (Throwable ignored) {
            // connection closing
        }
    }

    @Override
    public boolean teleport(UUID playerId, String dim, double x, double y, double z, float yaw, float pitch) {
        ServerPlayerEntity p = player(playerId);
        if (p == null) {
            return false;
        }
        beginInternalTeleport();
        try {
            ServerWorld target = p.getLevel();
            if (dim != null) {
                ResourceLocation rl = new ResourceLocation(dim);
                ServerWorld resolve = server.getLevel(RegistryKey.create(Registry.DIMENSION_REGISTRY, rl));
                if (resolve != null) {
                    target = resolve;
                }
            }
            p.teleportTo(target, x, y, z, yaw, pitch);
            if (dim != null) {
                String actual = p.level.dimension().location().toString();
                if (!dim.equals(actual)) {
                    // Never report success when the requested dimension change was aborted (e.g.
                    // a cancelled travel event); the caller falls back to lockdown instead.
                    LOG.warn("UniLogin teleport to {} did not complete (still in {})", dim, actual);
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin teleport failed: {}", t.getClass().getSimpleName());
            return false;
        } finally {
            endInternalTeleport();
        }
    }

    // ------------------------------------------------------------------ UX_STANDARD title reminders

    @Override
    public void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.send(new STitlePacket(
                        io.github.codfish789.unilogin.core.client.ReminderStyle.TITLE_FADE_IN_TICKS,
                        io.github.codfish789.unilogin.core.client.ReminderStyle.TITLE_STAY_TICKS,
                        io.github.codfish789.unilogin.core.client.ReminderStyle.TITLE_FADE_OUT_TICKS));
                p.connection.send(new STitlePacket(STitlePacket.Type.TITLE,
                        gradientTitle(plainTitle == null ? "" : plainTitle)));
                p.connection.send(new STitlePacket(STitlePacket.Type.SUBTITLE,
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder title send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    private static ITextComponent gradientTitle(String text) {
        IFormattableTextComponent out = new StringTextComponent("");
        out.append(new StringTextComponent("[")
                .withStyle(Style.EMPTY
                        .withColor(Color.fromRgb(
                                io.github.codfish789.unilogin.core.client.ReminderStyle.TITLE_OPEN_BRACKET_RGB))
                        .withBold(true)));
        out.append(new StringTextComponent(" "));
        int len = text.codePointCount(0, text.length());
        int idx = 0;
        for (int off = 0; off < text.length(); ) {
            int cp = text.codePointAt(off);
            String ch = new String(Character.toChars(cp));
            off += Character.charCount(cp);
            int rgb = io.github.codfish789.unilogin.core.client.ReminderStyle.gradientRgb(idx, len);
            out.append(new StringTextComponent(ch)
                    .withStyle(Style.EMPTY
                            .withColor(Color.fromRgb(rgb)).withBold(true)));
            idx++;
        }
        out.append(new StringTextComponent(" "));
        out.append(new StringTextComponent("]")
                .withStyle(Style.EMPTY
                        .withColor(Color.fromRgb(
                                io.github.codfish789.unilogin.core.client.ReminderStyle.TITLE_CLOSE_BRACKET_RGB))
                        .withBold(true)));
        return out;
    }

    @Override
    public void reminderSubtitle(UUID playerId, String subtitleLegacy) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.send(new STitlePacket(STitlePacket.Type.SUBTITLE,
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder subtitle send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public void clearReminderTitle(UUID playerId) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.send(new STitlePacket(STitlePacket.Type.CLEAR, null));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder title clear failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    // ------------------------------------------------------------------ UX_STANDARD void isolation

    @Override
    public int gameMode(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        if (p == null) {
            return 0;
        }
        try {
            return p.gameMode.getGameModeForPlayer().getId();
        } catch (Throwable t) {
            return 0;
        }
    }

    @Override
    public boolean setGameMode(UUID playerId, int gameMode) {
        ServerPlayerEntity p = player(playerId);
        if (p == null) {
            return false;
        }
        try {
            GameType gt = GameType.byId(gameMode);
            if (gt == null) {
                gt = GameType.SURVIVAL;
            }
            p.setGameMode(gt);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin setGameMode failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public double[] overworldSpawn(UUID playerId) {
        try {
            ServerWorld ow = server.getLevel(World.OVERWORLD);
            BlockPos sp = ow.getSharedSpawnPos();
            return new double[]{sp.getX() + 0.5, sp.getY(), sp.getZ() + 0.5, 0.0, 0.0};
        } catch (Throwable t) {
            return new double[]{0.5, 64.0, 0.5, 0.0, 0.0};
        }
    }
}
