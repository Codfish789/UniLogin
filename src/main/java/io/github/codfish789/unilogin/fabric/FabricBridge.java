package io.github.codfish789.unilogin.fabric;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

import io.github.codfish789.unilogin.core.client.ReminderStyle;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.core.runtime.LockedVitals;
import io.github.codfish789.unilogin.core.runtime.RuntimeBridge;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.Packet;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.BossBarS2CPacket;
import net.minecraft.network.packet.s2c.play.ChatMessageS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListHeaderS2CPacket;
import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardDisplayS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardObjectiveUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.ScoreboardPlayerUpdateS2CPacket;
import net.minecraft.network.packet.s2c.play.TeamS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.scoreboard.ScoreboardObjective;
import net.minecraft.scoreboard.ScoreboardPlayerScore;
import net.minecraft.scoreboard.ServerScoreboard;
import net.minecraft.scoreboard.Team;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.LiteralText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.registry.Registry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameMode;
import net.minecraft.world.SaveHandler;
import net.minecraft.world.dimension.DimensionType;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Fabric 1.13.2 implementation of {@link RuntimeBridge} (Yarn 1.13.2 names). Ported from the
 * 1.13.2-Forge reconstruction; no Fabric API is used. All player work is scheduled on the server
 * thread (directly when already on it, else queued and drained from the server tick).
 */
public final class FabricBridge implements RuntimeBridge {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private static final int DISPLAY_SLOTS = 19;

    private static final ConcurrentLinkedQueue<Runnable> MAIN_QUEUE = new ConcurrentLinkedQueue<>();

    private final MinecraftServer server;
    /** task-237: per-connection flag: the client's metadata model is known-cleared (hide ran). */
    private final java.util.Set<UUID> clientMetadataCleared = java.util.Collections.newSetFromMap(
            new java.util.concurrent.ConcurrentHashMap<UUID, Boolean>());
    /** Fallback config used only when no live AuthManager runtime is installed (e.g. unit tests). */
    private volatile Config fallbackConfig;
    private static volatile boolean proxyWarned;

    public FabricBridge(MinecraftServer server) {
        this(server, Config.defaults());
    }

    public FabricBridge(MinecraftServer server, Config cfg) {
        this.server = server;
        this.fallbackConfig = cfg == null ? Config.defaults() : cfg;
    }

    /** H-05: Always read proxy.mode and proxy.trustedProxies live from the active config. */
    private Config liveConfig() {
        AuthManager rm = io.github.codfish789.unilogin.UniLoginFabric.runtime();
        if (rm != null && rm.config() != null) {
            return rm.config();
        }
        return fallbackConfig == null ? Config.defaults() : fallbackConfig;
    }

    /** Drains tasks queued by netty callbacks; called every server tick on the main thread. */
    public static void drainMainQueue() {
        Runnable r;
        int n = 0;
        while (n++ < 512 && (r = MAIN_QUEUE.poll()) != null) {
            try {
                r.run();
            } catch (Throwable t) {
                LOG.warn("UniLogin main-thread task failed: {}", t.getClass().getSimpleName());
            }
        }
    }

    @Override
    public long now() {
        return System.currentTimeMillis();
    }

    @Override
    public void runOnMain(Runnable task) {
        if (task == null) {
            return;
        }
        MinecraftServer s = server;
        if (s == null) {
            task.run();
            return;
        }
        if (s.isOnThread()) {
            try {
                task.run();
            } catch (Throwable t) {
                LOG.warn("UniLogin main-thread task failed: {}", t.getClass().getSimpleName());
            }
        } else {
            MAIN_QUEUE.add(task);
        }
    }

    private ServerPlayerEntity player(UUID id) {
        if (server == null || id == null) {
            return null;
        }
        try {
            return server.getPlayerManager().getPlayer(id);
        } catch (Throwable ignored) {
            return null;
        }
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
            // Console/log path: do NOT add the in-game prefix here (LOG already tags UniLogin).
            if (server != null && server.isOnThread()) {
                LOG.info("[UniLogin] {}", io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(text));
            }
            return;
        }
        // Vanilla UI style v2: every in-game chat/system feedback line starts with the existing
        // vanilla legacy prefix &8[&bUniLogin&8]&r. Messages whose template lacks {prefix} get it
        // here; already-prefixed lines are not duplicated; clickable markers are untouched.
        final String prefixed = withChatPrefix(text);
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p != null && p.networkHandler != null) {
                ChatMessageS2CPacket packet = new ChatMessageS2CPacket(Components.fromLegacy(prefixed));
                UniLoginChannelGuard.markOwnChat(packet);
                p.networkHandler.sendPacket(packet);
            }
        });
    }

    @Override
    public void disconnect(UUID playerId, String legacyText) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p != null && p.networkHandler != null && p.networkHandler.connection != null) {
                p.networkHandler.connection.disconnect(Components.fromLegacy(legacyText));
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
        for (ServerPlayerEntity p : server.getPlayerManager().getPlayers()) {
            if (usernameLower.equalsIgnoreCase(p.getGameProfile().getName())) {
                return p.getUuid();
            }
        }
        return null;
    }

    @Override
    public int opLevel(UUID playerId) {
        try {
            ServerPlayerEntity p = player(playerId);
            if (p == null || server == null) {
                return 0;
            }
            if (server.getPlayerManager().isOperator(p.getGameProfile())) {
                int lvl = server.getOpPermissionLevel();
                return lvl > 0 ? lvl : 4;
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return 0;
    }

    @Override
    public String playerIp(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        if (p == null) {
            return null;
        }
        try {
            if (p.networkHandler != null && p.networkHandler.connection != null) {
                SocketAddress addr = p.networkHandler.connection.getAddress();
                if (addr instanceof InetSocketAddress) {
                    InetAddress ia = ((InetSocketAddress) addr).getAddress();
                    if (ia != null) {
                        return normalizeIp(ia.getHostAddress());
                    }
                }
            }
        } catch (Throwable ignored) {
            // fall through to getIp()
        }
        try {
            return normalizeIp(p.getIp());
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * H-05: Strict IP literal normalization (IPv4/IPv6 only; no DNS lookup). Non-IP strings such
     * as "local" or "&lt;unknown&gt;" return {@code null} so callers fail closed.
     */
    public static String normalizeIp(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty() || "local".equalsIgnoreCase(s) || "<unknown>".equalsIgnoreCase(s)) {
            return null;
        }
        if (s.startsWith("/")) {
            s = s.substring(1);
        }
        if (s.startsWith("[")) {
            int close = s.indexOf(']');
            if (close < 0) {
                return null;
            }
            s = s.substring(1, close);
        } else {
            int firstColon = s.indexOf(':');
            int lastColon = s.lastIndexOf(':');
            if (firstColon > 0 && firstColon == lastColon) {
                // IPv4:port
                s = s.substring(0, firstColon);
            }
        }
        int zone = s.indexOf('%');
        if (zone >= 0) {
            s = s.substring(0, zone);
        }
        if (s.isEmpty() || s.length() > 45 || !s.matches("[0-9a-fA-F:.]+")) {
            return null;
        }
        boolean looksV4 = s.indexOf(':') < 0;
        if (looksV4) {
            String[] parts = s.split("\\.", -1);
            if (parts.length != 4) {
                return null;
            }
            for (String part : parts) {
                if (part.isEmpty() || part.length() > 3) {
                    return null;
                }
                for (int i = 0; i < part.length(); i++) {
                    if (part.charAt(i) < '0' || part.charAt(i) > '9') {
                        return null;
                    }
                }
                int v = Integer.parseInt(part);
                if (v < 0 || v > 255) {
                    return null;
                }
            }
        }
        try {
            InetAddress addr = InetAddress.getByName(s);
            return addr.getHostAddress();
        } catch (Throwable ignored) {
            return null;
        }
    }

    static boolean isLoopbackIp(String ip) {
        if (ip == null) {
            return true;
        }
        try {
            return InetAddress.getByName(ip).isLoopbackAddress();
        } catch (Throwable ignored) {
            return ip.startsWith("127.") || ip.equals("::1") || ip.equals("0:0:0:0:0:0:0:1");
        }
    }

    /** H-05: Checks whether {@code ip} matches any exact IP or CIDR in {@code trustedProxies}. */
    public static boolean isTrustedProxy(String ip, List<String> trustedProxies) {
        String norm = normalizeIp(ip);
        if (norm == null || trustedProxies == null || trustedProxies.isEmpty()) {
            return false;
        }
        byte[] target;
        try {
            target = InetAddress.getByName(norm).getAddress();
        } catch (Throwable ignored) {
            return false;
        }
        for (String entry : trustedProxies) {
            if (entry == null) {
                continue;
            }
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            int slash = trimmed.indexOf('/');
            if (slash < 0) {
                String entryNorm = normalizeIp(trimmed);
                if (entryNorm != null && entryNorm.equalsIgnoreCase(norm)) {
                    return true;
                }
                continue;
            }
            String baseStr = normalizeIp(trimmed.substring(0, slash));
            if (baseStr == null) {
                continue;
            }
            int bits;
            try {
                bits = Integer.parseInt(trimmed.substring(slash + 1).trim());
            } catch (NumberFormatException ignored) {
                continue;
            }
            try {
                byte[] base = InetAddress.getByName(baseStr).getAddress();
                if (base.length != target.length || bits < 0 || bits > base.length * 8) {
                    continue;
                }
                boolean match = true;
                for (int i = 0; i < target.length; i++) {
                    int rem = bits - i * 8;
                    if (rem >= 8) {
                        if (target[i] != base[i]) {
                            match = false;
                            break;
                        }
                    } else if (rem > 0) {
                        int mask = (0xFF << (8 - rem)) & 0xFF;
                        if ((target[i] & mask) != (base[i] & mask)) {
                            match = false;
                            break;
                        }
                    } else {
                        break;
                    }
                }
                if (match) {
                    return true;
                }
            } catch (Throwable ignored) {
                // ignore malformed CIDR
            }
        }
        return false;
    }

    public static boolean isIpConfirmedForRaw(String rawIp, Config cfg) {
        String mode = cfg == null || cfg.proxy == null || cfg.proxy.mode == null
                ? "NONE" : cfg.proxy.mode.trim().toUpperCase(Locale.ROOT);
        String ip = normalizeIp(rawIp);
        if (ip == null) {
            return false;
        }
        if (!"NONE".equals(mode)) {
            List<String> trusted = cfg != null && cfg.proxy != null ? cfg.proxy.trustedProxies : null;
            if (!isTrustedProxy(ip, trusted)) {
                return false;
            }
            if (!proxyWarned) {
                proxyWarned = true;
                LOG.error("UniLogin proxy.mode={} is not implemented on 1.13.2-Fabric; treating every IP as unconfirmed and disabling IP features (Fail-Closed)",
                        mode);
            }
            return false;
        }
        return !isLoopbackIp(ip);
    }

    @Override
    public boolean isIpConfirmed(UUID playerId) {
        Config cfg = liveConfig();
        String mode = cfg == null || cfg.proxy == null || cfg.proxy.mode == null
                ? "NONE" : cfg.proxy.mode.trim().toUpperCase(Locale.ROOT);
        if (!"NONE".equals(mode)) {
            String peerIp = playerIp(playerId);
            if (!isTrustedProxy(peerIp, cfg.proxy.trustedProxies)) {
                return false;
            }
            if (!proxyWarned) {
                proxyWarned = true;
                LOG.error("UniLogin proxy.mode={} is not implemented on 1.13.2-Fabric; treating every IP as unconfirmed and disabling IP features (Fail-Closed)",
                        mode);
            }
            return false;
        }
        String ip = playerIp(playerId);
        if (ip == null) {
            return false;
        }
        return !isLoopbackIp(ip);
    }

    static String dimensionOf(ServerPlayerEntity p) {
        try {
            return Registry.DIMENSION_TYPE.getId(p.world.dimension.method_11789()).toString();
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
        return new double[]{p.x, p.y, p.z, p.yaw, p.pitch};
    }

    @Override
    public LockedVitals createLockedVitals(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        return p == null ? null : new PlayerVitals(p);
    }

    @Override
    public byte[] captureInventoryGzip(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        if (p == null || p.inventory == null) {
            return null;
        }
        try {
            NbtCompound root = new NbtCompound();
            root.put("Inventory", p.inventory.serialize(new NbtList()));
            ItemStack cursor = p.inventory.getCursorStack();
            if (!cursor.isEmpty()) {
                root.put("Cursor", cursor.toNbt(new NbtCompound()));
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            NbtIo.writeCompressed(root, out);
            return out.toByteArray();
        } catch (Exception ex) {
            LOG.warn("UniLogin inventory capture failed: {}", ex.getClass().getSimpleName());
            return null;
        }
    }

    /** Reject invalid slots, duplicates and unknown items before clearing the player's only live copy. */
    private static NbtCompound decodeInventory(byte[] gzip) throws IOException {
        NbtCompound root = NbtIo.readCompressed(new ByteArrayInputStream(gzip));
        if (root == null || !root.contains("Inventory", 9)) {
            throw new IOException("Missing inventory list");
        }
        NbtList slots = (NbtList) root.get("Inventory");
        if ((!slots.isEmpty() && slots.getElementType() != 10) || slots.size() > 41) {
            throw new IOException("Invalid inventory list");
        }
        boolean[] seen = new boolean[151];
        for (int i = 0; i < slots.size(); i++) {
            NbtCompound stack = slots.getCompound(i);
            int index = stack.getByte("Slot") & 255;
            if (!stack.contains("Slot", 1) || !(index < 36 || (index >= 100 && index < 104) || index == 150)
                    || seen[index] || ItemStack.from(stack).isEmpty()) {
                throw new IOException("Invalid stored item");
            }
            seen[index] = true;
        }
        if (root.contains("Cursor") && (!root.contains("Cursor", 10)
                || ItemStack.from(root.getCompound("Cursor")).isEmpty())) {
            throw new IOException("Invalid stored cursor");
        }
        return root;
    }

    @Override
    public boolean validateInventoryGzip(UUID playerId, byte[] gzip) {
        try {
            decodeInventory(gzip);
            return true;
        } catch (Exception ex) {
            LOG.warn("UniLogin inventory validation failed: {}", ex.getClass().getSimpleName());
            return false;
        }
    }

    private static void syncInventory(ServerPlayerEntity player) {
        player.inventory.markDirty();
        if (player.playerScreenHandler != null) {
            player.playerScreenHandler.sendContentUpdates();
        }
    }

    @Override
    public boolean clearInventory(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        if (p == null || p.inventory == null || !server.isOnThread()) {
            return false;
        }
        p.inventory.clear();
        p.inventory.setCursorStack(ItemStack.EMPTY);
        syncInventory(p);
        return p.inventory.serialize(new NbtList()).isEmpty() && p.inventory.getCursorStack().isEmpty();
    }

    @Override
    public boolean restoreInventoryGzip(UUID playerId, byte[] gzip) {
        ServerPlayerEntity p = player(playerId);
        if (p == null || p.inventory == null || !server.isOnThread()) {
            return false;
        }
        try {
            NbtCompound root = decodeInventory(gzip);
            NbtList list = root.getList("Inventory", 10);
            ItemStack cursor = root.contains("Cursor", 10) ? ItemStack.from(root.getCompound("Cursor")) : ItemStack.EMPTY;
            p.inventory.clear();
            p.inventory.deserialize(list);
            p.inventory.setCursorStack(cursor);
            syncInventory(p);
            return p.inventory.serialize(new NbtList()).size() == list.size();
        } catch (Exception ex) {
            LOG.warn("UniLogin inventory restore failed: {}", ex.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public boolean savePlayerData(UUID playerId) {
        ServerPlayerEntity p = player(playerId);
        if (p == null || server == null || !server.isOnThread()) {
            return false;
        }
        try {
            // The 1.13.2 world save handler catches IO exceptions and ignores failed renames.
            // The restore row may be consumed only after the replacement was verified on disk.
            SaveHandler save = server.method_20312(DimensionType.OVERWORLD).method_3587();
            PlayerSaveVerifier verifier = new PlayerSaveVerifier(
                    save.getWorldFolder().toPath().resolve("playerdata").resolve(playerId + ".dat"),
                    p.toNbt(new NbtCompound()));
            save.getInstance().savePlayerData(p);
            verifier.verify();
            return true;
        } catch (Exception ex) {
            LOG.warn("UniLogin player save verification failed: {}", ex.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public boolean teleportToSafeSpawn(UUID playerId) {
        ServerWorld world = server.method_20312(DimensionType.OVERWORLD);
        if (world == null) {
            return false;
        }
        BlockPos spawn = world.method_3585();
        for (int y = 253; y >= 0; y--) {
            BlockPos ground = new BlockPos(spawn.getX(), y, spawn.getZ());
            BlockState state = world.getBlockState(ground);
            if (state.getMaterial().isSolid() && state.getBlock() != Blocks.MAGMA_BLOCK
                    && state.getBlock() != Blocks.CACTUS && world.getBlockState(ground.up()).isAir()
                    && world.getBlockState(ground.up().up()).isAir()) {
                return teleport(playerId, "minecraft:overworld", ground.getX() + 0.5, y + 1.0,
                        ground.getZ() + 0.5, 0.0F, 0.0F);
            }
        }
        return false;
    }

    static DimensionType teleportDimension(String requested) {
        // In 1.13.2 the dimension registry has no default. SimpleRegistry.get always throws
        // UnsupportedOperationException there, even for the overworld.
        return Registry.DIMENSION_TYPE.getByIdentifier(new Identifier(requested));
    }

    @Override
    public boolean teleport(UUID playerId, String dim, double x, double y, double z, float yaw, float pitch) {
        ServerPlayerEntity p = player(playerId);
        if (p == null || server == null) {
            return false;
        }
        try {
            DimensionType target = null;
            if (dim != null) {
                target = teleportDimension(dim);
                if (target == null) {
                    LOG.warn("UniLogin teleport target dimension {} is not available; not moving player", dim);
                    return false;
                }
            }
            if (target != null && target != DimensionType.OVERWORLD && target != DimensionType.THE_NETHER
                    && target != DimensionType.THE_END) {
                LOG.warn("UniLogin teleport target dimension {} is not available on 1.13.2; not moving player", dim);
                return false;
            }
            if (target != null && target != p.world.dimension.method_11789()) {
                p.method_15562(target);
            }
            if (p.networkHandler != null) {
                p.networkHandler.requestTeleport(x, y, z, yaw, pitch);
            }
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin teleport failed: {}", t.getClass().getSimpleName());
            return false;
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
            int top = Math.min(255, (int) Math.floor(y + 0.5D) + 1);
            for (int by = top; by >= 0; by--) {
                BlockState ground = p.world.getBlockState(new BlockPos(bx, by, bz));
                if (ground == null || !ground.getMaterial().isSolid()) {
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
        return y;
    }

    // ------------------------------------------------------------------ reminder title / actionbar

    /**
     * Vanilla UI style v2: adds {@code &8[&bUniLogin&8]&r } to non-empty text whose plain form does
     * not already start with {@code [UniLogin]}. Package-private for tests; no console/log effect.
     */
    static String withChatPrefix(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (io.github.codfish789.unilogin.core.i18n.I18n.stripFormatting(text).startsWith("[UniLogin]")) {
            return text;
        }
        return "&8[&bUniLogin&8]&r " + text;
    }

    @Override
    public void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.networkHandler == null) {
                return;
            }
            try {
                p.networkHandler.sendPacket(new TitleS2CPacket(
                        ReminderStyle.TITLE_FADE_IN_TICKS, ReminderStyle.TITLE_STAY_TICKS,
                        ReminderStyle.TITLE_FADE_OUT_TICKS));
                p.networkHandler.sendPacket(new TitleS2CPacket(TitleS2CPacket.Action.TITLE,
                        Components.gradientTitle(plainTitle == null ? "" : plainTitle)));
                p.networkHandler.sendPacket(new TitleS2CPacket(TitleS2CPacket.Action.SUBTITLE,
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder title send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public void reminderCustomTitle(UUID playerId, String legacyTitle, String subtitleLegacy) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.networkHandler == null) {
                return;
            }
            try {
                p.networkHandler.sendPacket(new TitleS2CPacket(
                        ReminderStyle.TITLE_FADE_IN_TICKS, ReminderStyle.TITLE_STAY_TICKS,
                        ReminderStyle.TITLE_FADE_OUT_TICKS));
                p.networkHandler.sendPacket(new TitleS2CPacket(TitleS2CPacket.Action.TITLE,
                        Components.fromLegacy(legacyTitle == null ? "" : legacyTitle)));
                p.networkHandler.sendPacket(new TitleS2CPacket(TitleS2CPacket.Action.SUBTITLE,
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin custom reminder title send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public void reminderActionbar(UUID playerId, String actionbarLegacy) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.networkHandler == null) {
                return;
            }
            try {
                p.networkHandler.sendPacket(new TitleS2CPacket(TitleS2CPacket.Action.ACTIONBAR,
                        Components.fromLegacy(actionbarLegacy == null ? "" : actionbarLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin actionbar send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public void clearReminderTitle(UUID playerId) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.networkHandler == null) {
                return;
            }
            try {
                p.networkHandler.sendPacket(new TitleS2CPacket(TitleS2CPacket.Action.CLEAR, new LiteralText("")));
                p.networkHandler.sendPacket(new TitleS2CPacket(TitleS2CPacket.Action.ACTIONBAR, new LiteralText("")));
            } catch (Throwable t) {
                LOG.debug("UniLogin clear title send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    // ------------------------------------------------------------------ metadata privacy

    private static void sendMeta(ServerPlayerEntity p, Packet<?> packet) {
        if (p == null || p.networkHandler == null || packet == null) {
            return;
        }
        UniLoginChannelGuard.markMetaBypass(packet);
        p.networkHandler.sendPacket(packet);
    }

    private static PlayerListHeaderS2CPacket headerFooterPacket(Text header, Text footer) {
        PlayerListHeaderS2CPacket pkt = new PlayerListHeaderS2CPacket();
        try {
            // 1.13.2 yarn has only a no-arg ctor + getters; the two instance Text fields are
            // header then footer in declaration order (remap keeps declaration order).
            List<Field> parts = new ArrayList<>(2);
            for (Field f : PlayerListHeaderS2CPacket.class.getDeclaredFields()) {
                if (Text.class.isAssignableFrom(f.getType()) && !Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    parts.add(f);
                }
            }
            Text h = header == null ? new LiteralText("") : header;
            Text ft = footer == null ? new LiteralText("") : footer;
            if (parts.size() >= 1) {
                parts.get(0).set(pkt, h);
            }
            if (parts.size() >= 2) {
                parts.get(1).set(pkt, ft);
            }
        } catch (Throwable ignored) {
            // keep default text (empty) if the field layout is unexpected
        }
        return pkt;
    }

    /** Tries to read the server's configured Tab header/footer (fields may not exist in 1.13.2). */
    private Text[] serverTabHeaderFooter() {
        Text header = new LiteralText("");
        Text footer = new LiteralText("");
        try {
            List<Field> txt = new ArrayList<>();
            for (Field f : server.getPlayerManager().getClass().getDeclaredFields()) {
                if (Text.class.isAssignableFrom(f.getType()) && !Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    txt.add(f);
                }
            }
            if (txt.size() >= 1) {
                Object v = txt.get(0).get(server.getPlayerManager());
                if (v instanceof Text) {
                    header = (Text) v;
                }
            }
            if (txt.size() >= 2) {
                Object v = txt.get(1).get(server.getPlayerManager());
                if (v instanceof Text) {
                    footer = (Text) v;
                }
            }
        } catch (Throwable ignored) {
            // empty fallback
        }
        return new Text[]{header, footer};
    }

    /**
     * task-237 (sec-auditor task-222 RISK-B): metadata-only pre-clear used by onAuthInfoResync
     * BEFORE the authoritative snapshot is re-sent. Vanilla 1.13.2 PlayerManager.method_12827
     * calls sendScoreboard(...) before our join TAIL hook installs the guards / runs the
     * join-time hide; auto-auth-at-join paths (beginPremiumProvision) call onAuthInfoResync
     * inside onPlayerJoin, i.e. before onRelockInfoHide -> the client can already hold the
     * vanilla-sent team/objective/score/display/bossbar objects. Re-sending plain "create"
     * packets (TeamS2CPacket mode 0 / ScoreboardObjectiveUpdateS2CPacket mode 0 / bossbar ADD)
     * on top of existing objects triggers "Requested creation of existing team" /
     * "objective already exists". This pre-clear removes teams, objective scores, objectives,
     * display slots and viewer bossbars first so the restore below is idempotent.
     * Metadata-only: does NOT touch the player list / Tab header-footer / server state and does
     * NOT open/close the metadata-bypass window. Best-effort per packet.
     */
    private void clearClientMetadata(ServerPlayerEntity p, UUID playerId) {
        try {
            ServerScoreboard sb = server.method_20333();
            if (sb != null) {
                for (Team team : sb.getTeams()) {
                    try {
                        sendMeta(p, new TeamS2CPacket(team, 1));
                    } catch (Throwable ignored) {
                        // best-effort per team
                    }
                }
                for (ScoreboardObjective obj : sb.getObjectives()) {
                    try {
                        Collection<ScoreboardPlayerScore> scores = sb.getAllPlayerScores(obj);
                        if (scores != null) {
                            for (ScoreboardPlayerScore sc : scores) {
                                try {
                                    sendMeta(p, new ScoreboardPlayerUpdateS2CPacket(
                                            ServerScoreboard.class_4401.REMOVE, obj.getName(),
                                            sc.getPlayerName(), sc.getScore()));
                                } catch (Throwable ignored) {
                                    // best-effort per score
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                        // best-effort score clear
                    }
                    try {
                        sendMeta(p, new ScoreboardObjectiveUpdateS2CPacket(obj, 1));
                    } catch (Throwable ignored) {
                        // best-effort objective remove
                    }
                }
                for (int i = 0; i < DISPLAY_SLOTS; i++) {
                    try {
                        sendMeta(p, new ScoreboardDisplayS2CPacket(i, null));
                    } catch (Throwable ignored) {
                        // best-effort display-slot clear
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin auth metadata pre-clear (scoreboard) failed: {}", t.getClass().getSimpleName());
        }
        try {
            net.minecraft.class_4403 bars = server.method_20336();
            if (bars != null) {
                for (net.minecraft.class_4402 bar : bars.method_20483()) {
                    try {
                        sendMeta(p, new BossBarS2CPacket(BossBarS2CPacket.Action.REMOVE, bar));
                    } catch (Throwable ignored) {
                        // best-effort per bar
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin auth metadata pre-clear (bossbar manager) failed: {}", t.getClass().getSimpleName());
        }
        try {
            for (BossBarS2CPacket bp : UniLoginChannelGuard.barsOf(playerId)) {
                BossBarS2CPacket removePkt = UniLoginChannelGuard.bossBarRemovePacket(bp);
                if (removePkt != null) {
                    sendMeta(p, removePkt);
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin auth metadata pre-clear (captured bossbar) failed: {}", t.getClass().getSimpleName());
        }
    }

    @Override
    public void onAuthInfoResync(UUID playerId) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.networkHandler == null || server == null) {
                return;
            }
            AuthManager rm = io.github.codfish789.unilogin.UniLoginFabric.runtime();
            if (rm == null) {
                return;
            }
            boolean prev = rm.isListSyncBypass(playerId);
            rm.setListSyncBypass(playerId, true);
            try {
                // task-237 (RISK-B): metadata-only pre-clear BEFORE the snapshot re-send, so the
                // creates below are idempotent even if the client still holds join-time/pre-set
                // teams/objectives/scores/display slots/bossbars. Only when the client is not
                // known-cleared: after the normal locked-phase hide the client model is empty and
                // blindly removing absent teams hits a vanilla 1.13.2 client NPE in
                // Scoreboard.removeTeam (onTeam mode 1 calls removeTeam(getTeam(name)) if absent).
                if (!clientMetadataCleared.contains(playerId)) {
                    clearClientMetadata(p, playerId);
                }
                List<ServerPlayerEntity> all = new ArrayList<>(server.getPlayerManager().getPlayers());
                if (!all.isEmpty()) {
                    sendMeta(p, new PlayerListS2CPacket(PlayerListS2CPacket.Action.ADD_PLAYER, all));
                }
                Text[] hf = serverTabHeaderFooter();
                sendMeta(p, headerFooterPacket(hf[0], hf[1]));
                ServerScoreboard sb = server.method_20333();
                if (sb != null) {
                    for (Team team : sb.getTeams()) {
                        sendMeta(p, new TeamS2CPacket(team, 0));
                    }
                    for (ScoreboardObjective obj : sb.getObjectives()) {
                        sendMeta(p, new ScoreboardObjectiveUpdateS2CPacket(obj, 0));
                        Collection<ScoreboardPlayerScore> scores = sb.getAllPlayerScores(obj);
                        if (scores != null) {
                            for (ScoreboardPlayerScore sc : scores) {
                                sendMeta(p, new ScoreboardPlayerUpdateS2CPacket(
                                        ServerScoreboard.class_4401.CHANGE, obj.getName(),
                                        sc.getPlayerName(), sc.getScore()));
                            }
                        }
                    }
                    for (int i = 0; i < DISPLAY_SLOTS; i++) {
                        sendMeta(p, new ScoreboardDisplayS2CPacket(i, sb.getObjectiveForSlot(i)));
                    }
                }
                // Boss bars: re-send every vanilla custom boss bar from the authoritative server
                // manager (class_4403) — same semantics as the 1.13.2-Forge resync. If the manager
                // is unavailable, fall back to the packets captured by the outbound guard.
                boolean sentBars = false;
                try {
                    net.minecraft.class_4403 bars = server.method_20336();
                    if (bars != null) {
                        for (net.minecraft.class_4402 bar : bars.method_20483()) {
                            sendMeta(p, new BossBarS2CPacket(BossBarS2CPacket.Action.ADD, bar));
                            sentBars = true;
                        }
                    }
                } catch (Throwable t) {
                    LOG.debug("UniLogin bossbar manager resync unavailable: {}", t.getClass().getSimpleName());
                }
                if (!sentBars) {
                    for (BossBarS2CPacket bp : UniLoginChannelGuard.barsOf(playerId)) {
                        sendMeta(p, bp);
                    }
                }
                // The client holds the authoritative snapshot again; a later re-resync (without
                // an intervening hide) will pre-clear first.
                clientMetadataCleared.remove(playerId);
            } catch (Throwable t) {
                LOG.warn("UniLogin auth metadata resync failed: {}", t.getClass().getSimpleName());
            } finally {
                rm.setListSyncBypass(playerId, prev);
            }
        });
    }

    @Override
    public void onRelockInfoHide(UUID playerId) {
        runOnMain(() -> {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.networkHandler == null || server == null) {
                return;
            }
            AuthManager rm = io.github.codfish789.unilogin.UniLoginFabric.runtime();
            if (rm == null) {
                return;
            }
            boolean prev = rm.isListSyncBypass(playerId);
            rm.setListSyncBypass(playerId, true);
            try {
                List<ServerPlayerEntity> others = new ArrayList<>();
                for (ServerPlayerEntity o : server.getPlayerManager().getPlayers()) {
                    if (o != null && !playerId.equals(o.getUuid())) {
                        others.add(o);
                    }
                }
                if (!others.isEmpty()) {
                    sendMeta(p, new PlayerListS2CPacket(PlayerListS2CPacket.Action.REMOVE_PLAYER, others));
                }
                sendMeta(p, headerFooterPacket(new LiteralText(""), new LiteralText("")));
                ServerScoreboard sb = server.method_20333();
                if (sb != null) {
                    for (int i = 0; i < DISPLAY_SLOTS; i++) {
                        sendMeta(p, new ScoreboardDisplayS2CPacket(i, null));
                    }
                    for (ScoreboardObjective obj : sb.getObjectives()) {
                        Collection<ScoreboardPlayerScore> scores = sb.getAllPlayerScores(obj);
                        if (scores != null) {
                            for (ScoreboardPlayerScore sc : scores) {
                                sendMeta(p, new ScoreboardPlayerUpdateS2CPacket(
                                        ServerScoreboard.class_4401.REMOVE, obj.getName(),
                                        sc.getPlayerName(), sc.getScore()));
                            }
                        }
                        sendMeta(p, new ScoreboardObjectiveUpdateS2CPacket(obj, 1));
                    }
                    for (Team team : sb.getTeams()) {
                        sendMeta(p, new TeamS2CPacket(team, 1));
                    }
                }
                // Actively clear the client-side boss bars that were shown after authentication.
                try {
                    net.minecraft.class_4403 bars = server.method_20336();
                    if (bars != null) {
                        for (net.minecraft.class_4402 bar : bars.method_20483()) {
                            sendMeta(p, new BossBarS2CPacket(BossBarS2CPacket.Action.REMOVE, bar));
                        }
                    }
                } catch (Throwable t) {
                    LOG.debug("UniLogin bossbar clear unavailable: {}", t.getClass().getSimpleName());
                }
                for (BossBarS2CPacket bp : UniLoginChannelGuard.barsOf(playerId)) {
                    BossBarS2CPacket removePkt = UniLoginChannelGuard.bossBarRemovePacket(bp);
                    if (removePkt != null) {
                        sendMeta(p, removePkt);
                    }
                }
            } catch (Throwable t) {
                LOG.warn("UniLogin relock metadata hide failed: {}", t.getClass().getSimpleName());
            } finally {
                rm.setListSyncBypass(playerId, prev);
                // client model is now empty (hide removes teams/objectives/scores/display/bossbars)
                clientMetadataCleared.add(playerId);
            }
        });
    }

    @Override
    public void onInfoDisconnect(UUID playerId) {
        clientMetadataCleared.remove(playerId);
        UniLoginChannelGuard.forget(playerId);
    }

    // ------------------------------------------------------------------ game mode / void support

    @Override
    public int gameMode(UUID playerId) {
        try {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.interactionManager == null) {
                return 0;
            }
            GameMode gm = p.interactionManager.getGameMode();
            if (gm == GameMode.CREATIVE) {
                return 1;
            }
            if (gm == GameMode.ADVENTURE) {
                return 2;
            }
            if (gm == GameMode.SPECTATOR) {
                return 3;
            }
            return 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    @Override
    public boolean setGameMode(UUID playerId, int gameMode) {
        try {
            ServerPlayerEntity p = player(playerId);
            if (p == null || p.interactionManager == null) {
                return false;
            }
            GameMode gm;
            switch (gameMode) {
                case 1: gm = GameMode.CREATIVE; break;
                case 2: gm = GameMode.ADVENTURE; break;
                case 3: gm = GameMode.SPECTATOR; break;
                default: gm = GameMode.SURVIVAL; break;
            }
            p.interactionManager.setGameMode(gm);
            return true;
        } catch (Throwable t) {
            LOG.warn("UniLogin setGameMode failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public double[] overworldSpawn(UUID playerId) {
        try {
            ServerWorld ow = server.method_20312(DimensionType.OVERWORLD);
            if (ow != null) {
                BlockPos sp = new BlockPos(ow.method_3588().getSpawnX(), ow.method_3588().getSpawnY(), ow.method_3588().getSpawnZ());
                if (sp != null) {
                    return new double[]{sp.getX() + 0.5, sp.getY(), sp.getZ() + 0.5, 0.0, 0.0};
                }
            }
        } catch (Throwable ignored) {
            // fall through
        }
        return new double[]{0.5, 64.0, 0.5, 0.0, 0.0};
    }

    /**
     * 1.13.2 has no data-pack custom dimensions (they only exist from 1.16.2). Per the user
     * directive void must be pure datapack JSON only, so Java-registered dimensions and vanilla
     * dimension substitutes are not used: void is NOT implemented and configured void falls back
     * to lockdown with a single WARN.
     */
    @Override
    public boolean supportsVoidIsolation() {
        return false;
    }
}
