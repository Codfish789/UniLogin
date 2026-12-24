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

import net.minecraft.Util;
import net.minecraft.core.Registry;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/** Forge implementation of the platform bridge. All player access happens on the server thread. */
public final class ForgeBridge implements RuntimeBridge {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private final MinecraftServer server;
    private final String proxyMode;
    private static volatile boolean proxyWarned;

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

    private ServerPlayer player(UUID id) {
        if (server == null || id == null) {
            return null;
        }
        return server.getPlayerList().getPlayer(id);
    }

    @Override
    public void sendFrame(UUID playerId, int messageType, byte[] appFrame) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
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
            ServerPlayer p = player(playerId);
            if (p != null) {
                p.sendMessage(Components.fromLegacy(text), Util.NIL_UUID);
            }
        });
    }

    @Override
    public void disconnect(UUID playerId, String legacyText) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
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
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.getScoreboardName().toLowerCase(java.util.Locale.ROOT).equals(usernameLower)) {
                return p.getUUID();
            }
        }
        return null;
    }

    @Override
    public int opLevel(UUID playerId) {
        ServerPlayer p = player(playerId);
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
        ServerPlayer p = player(playerId);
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
        ServerPlayer p = player(playerId);
        return p == null ? null : p.getLevel().dimension().location().toString();
    }

    @Override
    public double[] position(UUID playerId) {
        ServerPlayer p = player(playerId);
        if (p == null) {
            return null;
        }
        return new double[]{p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot()};
    }

    @Override
    public byte[] captureInventoryGzip(UUID playerId) {
        ServerPlayer p = player(playerId);
        if (p == null) {
            return null;
        }
        try {
            ListTag inv = p.getInventory().save(new ListTag());
            CompoundTag root = new CompoundTag();
            root.put("Inventory", inv);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            try (DataOutputStream dos = new DataOutputStream(new GZIPOutputStream(bos))) {
                NbtIo.write(root, dos);
            }
            return bos.toByteArray();
        } catch (Throwable t) {
            LOG.warn("UniLogin inventory capture failed: {}", t.getClass().getSimpleName());
            return null;
        }
    }

    @Override
    public boolean restoreInventoryGzip(UUID playerId, byte[] gzip) {
        ServerPlayer p = player(playerId);
        if (p == null || gzip == null) {
            return false;
        }
        try {
            CompoundTag root;
            try (DataInputStream dis = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(gzip)))) {
                root = NbtIo.read(dis);
            }
            if (root == null) {
                return false;
            }
            ListTag inv = root.getList("Inventory", 10);
            p.getInventory().load(inv);
            p.getInventory().setChanged();
            if (p.containerMenu != null) {
                p.containerMenu.broadcastChanges();
            }
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin inventory restore failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public boolean teleport(UUID playerId, String dim, double x, double y, double z, float yaw, float pitch) {
        ServerPlayer p = player(playerId);
        if (p == null) {
            return false;
        }
        try {
            ServerLevel target = (ServerLevel) p.getLevel();
            if (dim != null) {
                ResourceLocation rl = ResourceLocation.tryParse(dim);
                if (rl != null) {
                    ServerLevel resolve = server.getLevel(ResourceKey.create(Registry.DIMENSION_REGISTRY, rl));
                    if (resolve != null) {
                        target = resolve;
                    }
                }
            }
            // 1.17.1 has no Set<RelativeMovement> overload; plain teleportTo is a void method.
            p.teleportTo(target, x, y, z, yaw, pitch);
            boolean moved = true;
            if (dim != null) {
                String actual = p.getLevel().dimension().location().toString();
                if (!dim.equals(actual)) {
                    // Never report success when the requested dimension change was aborted (e.g.
                    // a cancelled travel event); the caller falls back to lockdown instead.
                    LOG.warn("UniLogin teleport to {} did not complete (still in {})", dim, actual);
                    return false;
                }
            }
            return moved;
        } catch (Throwable t) {
            LOG.warn("UniLogin teleport failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    // ------------------------------------------------------------------ UX_STANDARD title reminders

    @Override
    public void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(
                        io.github.codfish789.unilogin.core.client.ReminderStyle.TITLE_FADE_IN_TICKS,
                        io.github.codfish789.unilogin.core.client.ReminderStyle.TITLE_STAY_TICKS,
                        io.github.codfish789.unilogin.core.client.ReminderStyle.TITLE_FADE_OUT_TICKS));
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(
                        gradientTitle(plainTitle == null ? "" : plainTitle)));
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder title send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    private static net.minecraft.network.chat.MutableComponent gradientTitle(String text) {
        net.minecraft.network.chat.MutableComponent out = lit("");
        out.append(lit("[")
                .withStyle(net.minecraft.network.chat.Style.EMPTY
                        .withColor(net.minecraft.network.chat.TextColor.fromRgb(
                                io.github.codfish789.unilogin.core.client.ReminderStyle.TITLE_OPEN_BRACKET_RGB))
                        .withBold(true)));
        out.append(lit(" "));
        int len = text.codePointCount(0, text.length());
        int idx = 0;
        for (int off = 0; off < text.length(); ) {
            int cp = text.codePointAt(off);
            String ch = new String(Character.toChars(cp));
            off += Character.charCount(cp);
            int rgb = io.github.codfish789.unilogin.core.client.ReminderStyle.gradientRgb(idx, len);
            out.append(lit(ch)
                    .withStyle(net.minecraft.network.chat.Style.EMPTY
                            .withColor(net.minecraft.network.chat.TextColor.fromRgb(rgb)).withBold(true)));
            idx++;
        }
        out.append(lit(" "));
        out.append(lit("]")
                .withStyle(net.minecraft.network.chat.Style.EMPTY
                        .withColor(net.minecraft.network.chat.TextColor.fromRgb(
                                io.github.codfish789.unilogin.core.client.ReminderStyle.TITLE_CLOSE_BRACKET_RGB))
                        .withBold(true)));
        return out;
    }

    private static net.minecraft.network.chat.MutableComponent lit(String text) {
        return new net.minecraft.network.chat.TextComponent(text);
    }

    @Override
    public void reminderSubtitle(UUID playerId, String subtitleLegacy) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder subtitle send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public void reminderActionbar(UUID playerId, String legacyText) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                // UX_STANDARD 2026-12-25: the smallest on-screen text is the actionbar
                // (overlay message above the hotbar), carrying countdown + attempts every second.
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket(
                        Components.fromLegacy(legacyText == null ? "" : legacyText)));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder actionbar send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public void clearReminderTitle(UUID playerId) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundClearTitlesPacket(true));
                // Also clear the actionbar/overlay (empty overlay message).
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket(lit("")));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder title clear failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    // ------------------------------------------------------------------ UX_STANDARD void isolation

    @Override
    public void restorePlayerList(UUID playerId) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null || server == null) {
                return;
            }
            try {
                java.util.List<ServerPlayer> all = new java.util.ArrayList<>(server.getPlayerList().getPlayers());
                if (!all.isEmpty()) {
                    p.connection.send(new net.minecraft.network.protocol.game.ClientboundPlayerInfoPacket(
                            net.minecraft.network.protocol.game.ClientboundPlayerInfoPacket.Action.ADD_PLAYER, all));
                }
            } catch (Throwable t) {
                LOG.debug("UniLogin player list restore failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public int gameMode(UUID playerId) {
        ServerPlayer p = player(playerId);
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
        ServerPlayer p = player(playerId);
        if (p == null) {
            return false;
        }
        try {
            net.minecraft.world.level.GameType gt = net.minecraft.world.level.GameType.byId(gameMode);
            if (gt == null) {
                gt = net.minecraft.world.level.GameType.SURVIVAL;
            }
            return p.setGameMode(gt);
        } catch (Throwable t) {
            LOG.warn("UniLogin setGameMode failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public double[] overworldSpawn(UUID playerId) {
        try {
            ServerLevel ow = server.overworld();
            net.minecraft.core.BlockPos sp = ow.getSharedSpawnPos();
            return new double[]{sp.getX() + 0.5, sp.getY(), sp.getZ() + 0.5, 0.0, 0.0};
        } catch (Throwable t) {
            return new double[]{0.5, 64.0, 0.5, 0.0, 0.0};
        }
    }
}
