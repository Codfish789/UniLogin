package io.github.codfish789.unilogin.forge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetAddress;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import io.github.codfish789.unilogin.core.client.ReminderStyle;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.runtime.RuntimeBridge;

import net.minecraft.block.BlockState;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.inventory.container.Container;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompoundNBT;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.ListNBT;
import net.minecraft.network.play.server.SSetSlotPacket;
import net.minecraft.network.play.server.STitlePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.OpEntry;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.GameType;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.server.ServerWorld;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/**
 * Forge 1.14.4 implementation of the platform bridge. All player access happens on the server
 * thread. 1.14.4 API differences: {@code DimensionType} instead of {@code RegistryKey},
 * {@code ServerWorld#getSpawnPoint}, {@code ServerPlayerEntity#teleport}/{@code #getServerWorld},
 * {@code interactionManager.getGameType()}, {@code getPlayerIP()}, {@code PlayerInventory
 * write/read}, and legacy {@link TextFormatting} instead of RGB {@code Color} for the gradient
 * title palette.
 */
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
        if (s.isOnExecutionThread()) {
            task.run();
        } else {
            s.execute(task);
        }
    }

    private ServerPlayerEntity player(UUID id) {
        if (server == null || id == null) {
            return null;
        }
        return server.getPlayerList().getPlayerByUUID(id);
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
        final String raw = legacyText == null ? "" : legacyText;
        if (playerId == null) {
            // Console/log path: do NOT add the in-game prefix here (LOG already tags UniLogin).
            if (server != null && server.isOnExecutionThread()) {
                server.sendMessage(Components.fromLegacy(raw));
            } else {
                LOG.info("[UniLogin] {}", I18n.stripFormatting(raw));
            }
            return;
        }
        // Vanilla UI style v2: every in-game chat/system feedback line starts with the existing
        // vanilla legacy prefix. Messages whose template lacks {prefix} (e.g. invalid_password)
        // get it here; existing-prefixed lines are not duplicated. Clickable markers are untouched.
        final String text = withChatPrefix(raw);
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p != null) {
                p.sendMessage(Components.fromLegacy(text));
            }
        });
    }

    /**
     * Adds {@code &8[&bUniLogin&8]&r } to non-empty text whose plain form does not already start
     * with {@code [UniLogin]}. Package-private for tests; no console/log effect.
     */
    static String withChatPrefix(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (I18n.stripFormatting(text).startsWith("[UniLogin]")) {
            return text;
        }
        return "&8[&bUniLogin&8]&r " + text;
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
                return p.getUniqueID();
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
            OpEntry entry = server.getPlayerList().getOppedPlayers().getEntry(p.getGameProfile());
            return entry == null ? 0 : entry.getPermissionLevel();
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
        return normalizeIp(p.getPlayerIP());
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

    /** Current dimension key of a player, e.g. {@code minecraft:overworld} / {@code unilogin:void}. */
    static String dimensionOf(ServerPlayerEntity p) {
        try {
            return DimensionType.getKey(p.world.dimension.getType()).toString();
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public String dimension(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        return p == null ? null : dimensionOf(p);
    }

    @Override
    public double[] position(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        if (p == null) {
            return null;
        }
            return new double[]{p.posX, p.posY, p.posZ, p.rotationYaw, p.rotationPitch};
    }

    @Override
    public byte[] captureInventoryGzip(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        if (p == null) {
            return null;
        }
        try {
            ListNBT inv = p.inventory.write(new ListNBT());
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
            p.inventory.read(inv);
            p.inventory.markDirty();
            resyncSlots(p);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin inventory restore failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    private static void resyncSlots(ServerPlayerEntity p) {
        try {
            // 1.14.4: the player's own inventory container is `container`; openContainer is the
            // currently opened chest/etc. (may be null).
            Container c = p.openContainer != null ? p.openContainer : p.container;
            if (c == null || p.connection == null) {
                return;
            }
            for (int i = 0; i < c.inventorySlots.size(); i++) {
                ItemStack stack = c.inventorySlots.get(i).getStack();
                p.connection.sendPacket(new SSetSlotPacket(c.windowId, i, stack.copy()));
            }
        } catch (Throwable ignored) {
            // connection closing
        }
    }

    @Override
    public double safeAnchorY(UUID playerId, double x, double y, double z) {
        try {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.world == null) {
                return y;
            }
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            // Scan from just above the player's feet down to the world floor for the highest
            // solid block with two passable blocks above it (feet + head room). A grounded player
            // keeps the same Y; a knockback-midair player is anchored on the ground below so
            // lockdown never freezes them floating (vanilla "floating too long" kick).
            int top = Math.min(255, (int) Math.floor(y + 0.5D) + 1);
            for (int by = top; by >= 0; by--) {
                BlockPos ground = new BlockPos(bx, by, bz);
                BlockState state = p.world.getBlockState(ground);
                if (state == null || !state.getMaterial().isSolid()) {
                    continue;
                }
                BlockState up1 = p.world.getBlockState(new BlockPos(bx, by + 1, bz));
                BlockState up2 = p.world.getBlockState(new BlockPos(bx, by + 2, bz));
                if (up1 != null && up2 != null && !up1.getMaterial().isSolid() && !up2.getMaterial().isSolid()) {
                    double feet = by + 1;
                    if (Math.abs(feet - y) > 1.0E-4D) {
                        LOG.info("UniLogin relock anchor grounded: y {} -> {} at ({}, {}, {})",
                                y, feet, bx, (int) feet, bz);
                    }
                    return feet;
                }
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin safeAnchorY scan failed: {}", t.getClass().getSimpleName());
        }
        return y; // no safe ground found: keep caller anchor (fail-safe, no forced teleport)
    }

    @Override
    public boolean teleport(UUID playerId, String dim, double x, double y, double z, float yaw, float pitch) {
        ServerPlayerEntity p = player(playerId);
        if (p == null) {
            return false;
        }
        beginInternalTeleport();
        try {
            ServerWorld target = p.getServerWorld();
            if (dim != null) {
                DimensionType type = DimensionType.byName(new ResourceLocation(dim));
                ServerWorld resolve = type == null ? null : server.getWorld(type);
                if (resolve == null) {
                    // 1.14.4 has no data-driven custom dimensions: an unknown target (e.g.
                    // unilogin:void when its ModDimension is unavailable) must fail without moving
                    // the player. The caller (AuthManager.enterVoidIsolation) falls back to lockdown.
                    LOG.warn("UniLogin teleport target dimension {} is not available; not moving player", dim);
                    return false;
                }
                target = resolve;
            }
            p.teleport(target, x, y, z, yaw, pitch);
            if (dim != null) {
                String actual = dimensionOf(p);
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
                p.connection.sendPacket(new STitlePacket(
                        ReminderStyle.TITLE_FADE_IN_TICKS,
                        ReminderStyle.TITLE_STAY_TICKS,
                        ReminderStyle.TITLE_FADE_OUT_TICKS));
                p.connection.sendPacket(new STitlePacket(STitlePacket.Type.TITLE,
                        gradientTitle(plainTitle == null ? "" : plainTitle)));
                p.connection.sendPacket(new STitlePacket(STitlePacket.Type.SUBTITLE,
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder title send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    /**
     * 1.14.4 has no RGB text colors (only {@link TextFormatting}), so the title gradient is a
     * multi-stop palette mapped deterministically from {@link ReminderStyle#gradientRgb}: teal
     * (DARK_AQUA) -> cyan (AQUA) -> indigo (BLUE) -> violet (LIGHT_PURPLE), all bold; the brackets
     * use sky/violet accents. Never plain white.
     */
    static TextFormatting gradientFormatting(int rgb) {
        final int[] palette = {0x00AAAA, 0x55FFFF, 0x5555FF, 0xFF55FF};
        final TextFormatting[] colors = {TextFormatting.DARK_AQUA, TextFormatting.AQUA,
                TextFormatting.BLUE, TextFormatting.LIGHT_PURPLE};
        int best = 0;
        long bestDist = Long.MAX_VALUE;
        for (int i = 0; i < palette.length; i++) {
            int dr = ((rgb >> 16) & 0xFF) - ((palette[i] >> 16) & 0xFF);
            int dg = ((rgb >> 8) & 0xFF) - ((palette[i] >> 8) & 0xFF);
            int db = (rgb & 0xFF) - (palette[i] & 0xFF);
            long dist = (long) dr * dr + (long) dg * dg + (long) db * db;
            if (dist < bestDist) {
                bestDist = dist;
                best = i;
            }
        }
        return colors[best];
    }

    @Override
    public void reminderTitleCustom(UUID playerId, String titleLegacy, String subtitleLegacy) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.sendPacket(new STitlePacket(
                        ReminderStyle.TITLE_FADE_IN_TICKS,
                        ReminderStyle.TITLE_STAY_TICKS,
                        ReminderStyle.TITLE_FADE_OUT_TICKS));
                p.connection.sendPacket(new STitlePacket(STitlePacket.Type.TITLE,
                        customTitle(titleLegacy == null ? "" : titleLegacy)));
                p.connection.sendPacket(new STitlePacket(STitlePacket.Type.SUBTITLE,
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin custom reminder title send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    /** Custom title keeps its own & colour codes and has no automatic brackets; default = gold bold. */
    private static ITextComponent customTitle(String legacy) {
        StringTextComponent root = new StringTextComponent("");
        root.appendSibling(Components.fromLegacy(legacy));
        return root.setStyle(new Style().setColor(TextFormatting.GOLD).setBold(true));
    }

    /**
     * Vanilla style v2: the whole "[ Register ]" / "[ Login ]" title (brackets included) is a
     * single gold #FFAA00 ({@link TextFormatting#GOLD}), bold, with the vanilla title shadow.
     * No aurora gradient. Method name kept for the reminder call site / source pins.
     */
    private static ITextComponent gradientTitle(String text) {
        String full = "[" + " " + (text == null ? "" : text) + " " + "]";
        return new StringTextComponent(full)
                .setStyle(new Style().setColor(TextFormatting.GOLD).setBold(true));
    }

    /**
     * Sends the actionbar (overlay message, the "smallest title" above the hotbar) with the
     * per-second countdown and remaining attempts. 1.14.4 has a native ACTIONBAR title packet, so
     * it is delivered through the vanilla title channel for both client and vanilla players.
     */
    @Override
    public void reminderActionbar(UUID playerId, String actionbarLegacy) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.sendPacket(new STitlePacket(STitlePacket.Type.ACTIONBAR,
                        Components.fromLegacy(actionbarLegacy == null ? "" : actionbarLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder actionbar send failed: {}", t.getClass().getSimpleName());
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
                // Clear the persistent title/subtitle AND the actionbar (empty overlay).
                p.connection.sendPacket(new STitlePacket(STitlePacket.Type.CLEAR, new StringTextComponent("")));
                p.connection.sendPacket(new STitlePacket(STitlePacket.Type.ACTIONBAR, new StringTextComponent("")));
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
            return p.interactionManager.getGameType().getID();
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
            GameType gt = GameType.getByID(gameMode);
            if (gt == null) {
                gt = GameType.SURVIVAL;
            }
            p.setGameType(gt);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin setGameMode failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public double[] overworldSpawn(UUID playerId) {
        try {
            ServerWorld ow = server.getWorld(DimensionType.OVERWORLD);
            BlockPos sp = ow.getSpawnPoint();
            return new double[]{sp.getX() + 0.5, sp.getY(), sp.getZ() + 0.5, 0.0, 0.0};
        } catch (Throwable t) {
            return new double[]{0.5, 64.0, 0.5, 0.0, 0.0};
        }
    }

    /**
     * 1.14.4 has no data-pack custom dimensions, and this branch intentionally does NOT register a
     * Java {@code ModDimension}/dimension (user directive 2026-12-25: void must be pure data-pack
     * JSON only). Therefore void is unavailable on 1.14.4 and configured {@code isolationMode=void}
     * falls back to lockdown with a single WARN; see docs/VERIFICATION.md.
     */
    @Override
    public boolean supportsVoidIsolation() {
        return false;
    }
}
