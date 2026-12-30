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
import io.github.codfish789.unilogin.core.runtime.LockedVitals;
import io.github.codfish789.unilogin.core.runtime.RuntimeBridge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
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
    private final Config fallbackConfig;
    private static volatile String lastWarnedProxyMode;

    public ForgeBridge(MinecraftServer server) {
        this(server, Config.defaults());
    }

    public ForgeBridge(MinecraftServer server, Config cfg) {
        this.server = server;
        this.fallbackConfig = cfg == null ? Config.defaults() : cfg;
    }

    private Config activeConfig() {
        io.github.codfish789.unilogin.core.runtime.AuthManager rm = io.github.codfish789.unilogin.UniLoginMod.runtime();
        return rm != null && rm.config() != null ? rm.config() : fallbackConfig;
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

    @Override
    public boolean isServerThread() {
        MinecraftServer s = server;
        return s == null || s.isSameThread();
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
        final String raw = legacyText == null ? "" : legacyText;
        if (playerId == null) {
            // Console/log path: do NOT add the in-game prefix here (LOG already tags UniLogin).
            if (server != null && server.isSameThread()) {
                server.sendMessage(Components.fromLegacy(raw), Util.NIL_UUID);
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
            ServerPlayer p = player(playerId);
            if (p != null) {
                p.sendMessage(Components.fromLegacy(text), Util.NIL_UUID);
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
        return isIpConfirmedForPeer(playerIp(playerId), activeConfig());
    }

    static boolean isIpConfirmedForPeer(String rawIp, Config cfg) {
        String mode = cfg == null || cfg.proxy == null || cfg.proxy.mode == null
                ? "NONE" : cfg.proxy.mode.trim().toUpperCase(java.util.Locale.ROOT);
        if (!"NONE".equals(mode)) {
            if (!mode.equals(lastWarnedProxyMode)) {
                lastWarnedProxyMode = mode;
                LOG.error("UniLogin proxy.mode={} is not implemented; treating every IP as unconfirmed and disabling IP features (Fail-Closed)",
                        mode);
            }
            return false;
        }
        InetAddress addr = parseNumericIpLiteral(rawIp);
        if (addr == null || addr.isLoopbackAddress() || addr.isAnyLocalAddress()) {
            return false;
        }
        if (cfg != null && cfg.proxy != null && cfg.proxy.trustedProxies != null) {
            for (String entry : cfg.proxy.trustedProxies) {
                if (matchesIpOrCidr(addr, entry)) {
                    return false;
                }
            }
        }
        return true;
    }

    static InetAddress parseNumericIpLiteral(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty() || s.length() > 64) {
            return null;
        }
        if (s.startsWith("/")) {
            s = s.substring(1);
        }
        if (s.startsWith("[") && s.endsWith("]") && s.length() > 2) {
            s = s.substring(1, s.length() - 1);
        }
        int pct = s.indexOf('%');
        if (pct > 0) {
            s = s.substring(0, pct);
        }
        if (s.indexOf(':') >= 0) {
            if (!s.matches("[0-9a-fA-F:.]+")) {
                return null;
            }
        } else {
            String[] octets = s.split("\\.", -1);
            if (octets.length != 4) {
                return null;
            }
            for (String part : octets) {
                if (part.isEmpty() || part.length() > 3) {
                    return null;
                }
                for (int i = 0; i < part.length(); i++) {
                    char ch = part.charAt(i);
                    if (ch < '0' || ch > '9') {
                        return null;
                    }
                }
                int val = Integer.parseInt(part);
                if (val < 0 || val > 255) {
                    return null;
                }
            }
        }
        try {
            return InetAddress.getByName(s);
        } catch (Exception e) {
            return null;
        }
    }

    static boolean matchesIpOrCidr(InetAddress target, String entry) {
        if (target == null || entry == null) {
            return false;
        }
        String s = entry.trim();
        if (s.isEmpty()) {
            return false;
        }
        int slash = s.indexOf('/');
        if (slash < 0) {
            InetAddress other = parseNumericIpLiteral(s);
            return other != null && java.util.Arrays.equals(target.getAddress(), other.getAddress());
        }
        String host = s.substring(0, slash).trim();
        String prefixStr = s.substring(slash + 1).trim();
        InetAddress base = parseNumericIpLiteral(host);
        if (base == null) {
            return false;
        }
        byte[] a = target.getAddress();
        byte[] b = base.getAddress();
        if (a.length != b.length) {
            return false;
        }
        int bits;
        try {
            bits = Integer.parseInt(prefixStr);
        } catch (NumberFormatException e) {
            return false;
        }
        if (bits < 0 || bits > a.length * 8) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            int rem = bits - i * 8;
            if (rem >= 8) {
                if (a[i] != b[i]) {
                    return false;
                }
            } else if (rem > 0) {
                int mask = 0xff << (8 - rem);
                if ((a[i] & mask) != (b[i] & mask)) {
                    return false;
                }
            } else {
                break;
            }
        }
        return true;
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
    public LockedVitals createLockedVitals(UUID playerId) {
        ServerPlayer p = player(playerId);
        return p == null ? null : new PlayerVitals(p);
    }

    @Override
    public byte[] captureInventoryGzip(UUID playerId) {
        ServerPlayer p = player(playerId);
        if (p == null || !server.isSameThread() || !p.containerMenu.getCarried().isEmpty()) {
            return null;
        }
        try {
            ListTag inv = p.getInventory().save(new ListTag());
            return encodeInventoryNbtGzip(inv);
        } catch (Throwable t) {
            LOG.warn("UniLogin inventory capture failed: {}", t.getClass().getSimpleName());
            return null;
        }
    }

    static byte[] encodeInventoryNbtGzip(ListTag inv) throws IOException {
        CompoundTag root = new CompoundTag();
        root.put("Inventory", inv == null ? new ListTag() : inv);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream dos = new DataOutputStream(new GZIPOutputStream(bos))) {
            NbtIo.write(root, dos);
        }
        return bos.toByteArray();
    }

    static ListTag decodeInventoryNbtGzip(byte[] gzip) throws IOException {
        if (gzip == null || gzip.length == 0) {
            return null;
        }
        CompoundTag root;
        try (DataInputStream dis = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(gzip)))) {
            root = NbtIo.read(dis);
        }
        if (root == null || !(root.get("Inventory") instanceof ListTag)) {
            return null;
        }
        return (ListTag) root.get("Inventory");
    }

    @Override
    public boolean restoreInventoryGzip(UUID playerId, byte[] gzip) {
        ServerPlayer p = player(playerId);
        if (p == null || gzip == null || !server.isSameThread()) {
            return false;
        }
        try {
            ListTag inv = decodeInventoryNbtGzip(gzip);
            if (!validInventory(p, inv) || !p.containerMenu.getCarried().isEmpty()) {
                return false;
            }
            p.getInventory().load(inv);
            syncInventory(p);
            return inv.equals(p.getInventory().save(new ListTag()));
        } catch (Throwable t) {
            LOG.warn("UniLogin inventory restore failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public boolean validateInventoryGzip(UUID playerId, byte[] gzip) {
        ServerPlayer p = player(playerId);
        if (p == null || !server.isSameThread()) {
            return false;
        }
        try {
            ListTag inv = decodeInventoryNbtGzip(gzip);
            return validInventory(p, inv);
        } catch (IOException | RuntimeException invalid) {
            return false;
        }
    }

    private static boolean validInventory(ServerPlayer p, ListTag inv) {
        if (inv == null || inv.size() > 41) {
            return false;
        }
        boolean[] occupied = new boolean[151];
        for (int i = 0; i < inv.size(); i++) {
            CompoundTag item = inv.getCompound(i);
            if (!item.contains("Slot", 1)) {
                return false;
            }
            int slot = item.getByte("Slot") & 255;
            // Vanilla uses 0..35 for the main inventory, 100..103 for armor and 150 for offhand.
            if (!(slot < 36 || (slot >= 100 && slot <= 103) || slot == 150) || occupied[slot]) {
                return false;
            }
            occupied[slot] = true;
            ItemStack stack = ItemStack.of(item);
            if (stack.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean clearInventory(UUID playerId) {
        ServerPlayer p = player(playerId);
        if (p == null || !server.isSameThread() || !p.containerMenu.getCarried().isEmpty()) {
            return false;
        }
        p.getInventory().clearContent();
        syncInventory(p);
        return p.getInventory().isEmpty();
    }

    private static void syncInventory(ServerPlayer p) {
        p.getInventory().setChanged();
        p.inventoryMenu.sendAllDataToRemote();
        p.inventoryMenu.broadcastChanges();
    }

    @Override
    public boolean savePlayerData(UUID playerId) {
        ServerPlayer p = player(playerId);
        if (p == null) {
            return false;
        }
        try {
            PlayerSaveVerifier.save(server, p);
            return true;
        } catch (IOException | RuntimeException failure) {
            LOG.warn("UniLogin player save could not be verified: {}", failure.getMessage());
            return false;
        }
    }

    @Override
    public boolean teleportToSafeSpawn(UUID playerId) {
        ServerPlayer p = player(playerId);
        if (p == null || !server.isSameThread()) {
            return false;
        }
        double[] spot = overworldSpawn(playerId);
        if (spot == null || !teleport(playerId, "minecraft:overworld", spot[0], spot[1], spot[2], 0, 0)) {
            return false;
        }
        p.setDeltaMovement(0.0, 0.0, 0.0);
        p.fallDistance = 0.0f;
        return true;
    }

    @Override
    public boolean teleport(UUID playerId, String dim, double x, double y, double z, float yaw, float pitch) {
        ServerPlayer p = player(playerId);
        if (p == null || !server.isSameThread()) {
            return false;
        }
        try {
            ServerLevel target = (ServerLevel) p.getLevel();
            if (dim != null) {
                ResourceLocation rl = ResourceLocation.tryParse(dim);
                if (rl == null) {
                    return false;
                }
                ServerLevel resolve = server.getLevel(ResourceKey.create(Registry.DIMENSION_REGISTRY, rl));
                if (resolve == null) {
                    return false;
                }
                target = resolve;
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

    /**
     * Vanilla style v2: the whole "[ Register ]" / "[ Login ]" title (brackets included) is a
     * single gold #FFAA00, bold, with the vanilla shadow. No gradient. Method name is kept for
     * the reminder call site / source pins.
     */
    @Override
    public void reminderTitleCustom(UUID playerId, String titleLegacy, String subtitleLegacy) {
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
                        customTitle(titleLegacy == null ? "" : titleLegacy)));
                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin custom reminder title send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    /** Custom title keeps its own & colour codes and has no automatic brackets; default = gold bold. */
    private static net.minecraft.network.chat.MutableComponent customTitle(String legacy) {
        net.minecraft.network.chat.MutableComponent root = new net.minecraft.network.chat.TextComponent("");
        root.append(Components.fromLegacy(legacy));
        return root.withStyle(net.minecraft.network.chat.Style.EMPTY
                .withColor(net.minecraft.network.chat.TextColor.fromRgb(0xFFAA00))
                .withBold(true));
    }

    private static net.minecraft.network.chat.MutableComponent gradientTitle(String text) {
        String full = "[" + " " + (text == null ? "" : text) + " " + "]";
        return lit(full)
                .withStyle(net.minecraft.network.chat.Style.EMPTY
                        .withColor(net.minecraft.network.chat.TextColor.fromRgb(0xFFAA00))
                        .withBold(true));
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

    /**
     * task-96: on /logout (re)lock, actively clear metadata already present on the
     * client from the authenticated phase: hide other players from Tab, remove all Teams, remove
     * each displayed objective and its scores, clear all 19 display slots, and remove every visible command BossBar this
     * player is a viewer of. Server-side state/viewers are untouched so auth re-syncs them.
     * The deliberate packets pass the locked outbound filter via the META_BYPASS window.
     */
    @Override
    public void lockHideMetadata(UUID playerId) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null || server == null) {
                return;
            }
            io.github.codfish789.unilogin.core.runtime.AuthManager rm =
                    io.github.codfish789.unilogin.UniLoginMod.runtime();
            if (rm == null || !rm.shouldFilterLockedInfo(playerId)) {
                return;
            }
            boolean alreadyBypass = ForgeLoginGuard.isMetaBypass(playerId);
            ForgeLoginGuard.beginMetaBypass(playerId);
            try {
                // 1) Tab: remove every other online player, keep the locked player's own entry.
                java.util.List<ServerPlayer> others = new java.util.ArrayList<>();
                for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                    if (!other.getUUID().equals(playerId)) {
                        others.add(other);
                    }
                }
                if (!others.isEmpty()) {
                    p.connection.send(new net.minecraft.network.protocol.game.ClientboundPlayerInfoPacket(
                            net.minecraft.network.protocol.game.ClientboundPlayerInfoPacket.Action.REMOVE_PLAYER,
                            others));
                }
                // task-104: clear Tab header/footer already on the client from the authenticated
                // phase. 1.17.1 vanilla keeps no server-side header/footer state (mods/plugins send
                // ClientboundTabListPacket directly), so there is nothing to restore on auth: new
                // header/footer packets pass the filter again as soon as the player authenticates.
                try {
                    p.connection.send(new net.minecraft.network.protocol.game.ClientboundTabListPacket(
                            new net.minecraft.network.chat.TextComponent(""), new net.minecraft.network.chat.TextComponent("")));
                } catch (Throwable ignored) {
                    // best-effort Tab header/footer clear
                }
                // 2) Teams, scoreboard objectives/scores and display slots.
                net.minecraft.server.ServerScoreboard sb = server.getScoreboard();
                if (sb != null) {
                    for (net.minecraft.world.scores.PlayerTeam team : sb.getPlayerTeams()) {
                        if (!MetadataView.hasTeam(p.connection, team.getName())) {
                            continue;
                        }
                        try {
                            p.connection.send(net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket
                                    .createRemovePacket(team));
                        } catch (Throwable ignored) {
                            // best-effort per team
                        }
                    }
                    for (net.minecraft.world.scores.Objective objective : displayedObjectives(sb)) {
                        if (!MetadataView.hasObjective(p.connection, objective.getName())) {
                            continue;
                        }
                        try {
                            for (net.minecraft.world.scores.Score score : sb.getPlayerScores(objective)) {
                                // 1.17.1 quirk: the constructor parameter order is (method, objectiveName,
                                // owner, score) even though the fields are named owner/objectiveName.
                                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetScorePacket(
                                        net.minecraft.server.ServerScoreboard.Method.REMOVE, objective.getName(),
                                        score.getOwner(), 0));
                            }
                        } catch (Throwable ignored) {
                            // best-effort score clear
                        }
                        try {
                            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetObjectivePacket(
                                    objective, net.minecraft.network.protocol.game.ClientboundSetObjectivePacket.METHOD_REMOVE));
                        } catch (Throwable ignored) {
                            // best-effort objective remove
                        }
                    }
                    for (int slot = 0; slot < net.minecraft.world.scores.Scoreboard.DISPLAY_SLOTS; slot++) {
                        try {
                            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket(
                                    slot, null));
                        } catch (Throwable ignored) {
                            // best-effort display-slot clear
                        }
                    }
                }
                // 3) Command boss bars the player is a viewer of: remove on the client only.
                net.minecraft.server.bossevents.CustomBossEvents bars = server.getCustomBossEvents();
                if (bars != null) {
                    for (net.minecraft.server.bossevents.CustomBossEvent bar : bars.getEvents()) {
                        try {
                            if (bar != null && bar.isVisible() && bar.getPlayers().contains(p)
                                    && MetadataView.hasBoss(p.connection, bar.getId())) {
                                p.connection.send(net.minecraft.network.protocol.game.ClientboundBossEventPacket
                                        .createRemovePacket(bar.getId()));
                            }
                        } catch (Throwable ignored) {
                            // best-effort per bar
                        }
                    }
                }
            } catch (Throwable t) {
                LOG.warn("UniLogin locked metadata clear failed: {}", t.getClass().getSimpleName());
            } finally {
                if (!alreadyBypass) {
                    ForgeLoginGuard.endMetaBypass(playerId);
                }
            }
        });
    }

    /**
     * task-230 (task-222 RISK-B): metadata-only synchronous pre-clear used by
     * restoreScoreboardAndBossBars BEFORE the current server state is re-sent. Removes
     * team/objective/score/display/bossbar objects that may already exist on the client
     * (join-time pre-existing metadata, or a previous restore), so the post-auth creates are
     * idempotent and cannot trigger "Requested creation of existing team" / "objective already
     * exists" -> Network Protocol Error. Does NOT touch the player list, Tab header/footer or any
     * server-side state, and does NOT open a metadata-bypass window. Best-effort per packet.
     * Must be called on the server thread inside runOnMain.
     */
    private void clearClientMetadata(ServerPlayer p) {
        if (p == null || p.connection == null || server == null) {
            return;
        }
        try {
            net.minecraft.server.ServerScoreboard sb = server.getScoreboard();
            if (sb != null) {
                for (net.minecraft.world.scores.PlayerTeam team : sb.getPlayerTeams()) {
                    if (!MetadataView.hasTeam(p.connection, team.getName())) {
                        continue;
                    }
                    try {
                        p.connection.send(net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket
                                .createRemovePacket(team));
                    } catch (Throwable ignored) {
                        // best-effort per team
                    }
                }
                for (net.minecraft.world.scores.Objective objective : displayedObjectives(sb)) {
                    if (!MetadataView.hasObjective(p.connection, objective.getName())) {
                        continue;
                    }
                    try {
                        for (net.minecraft.world.scores.Score score : sb.getPlayerScores(objective)) {
                            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetScorePacket(
                                    net.minecraft.server.ServerScoreboard.Method.REMOVE, objective.getName(),
                                    score.getOwner(), 0));
                        }
                    } catch (Throwable ignored) {
                        // best-effort score clear
                    }
                    try {
                        p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetObjectivePacket(
                                objective, net.minecraft.network.protocol.game.ClientboundSetObjectivePacket.METHOD_REMOVE));
                    } catch (Throwable ignored) {
                        // best-effort objective remove
                    }
                }
                for (int slot = 0; slot < net.minecraft.world.scores.Scoreboard.DISPLAY_SLOTS; slot++) {
                    try {
                        p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket(
                                slot, null));
                    } catch (Throwable ignored) {
                        // best-effort display-slot clear
                    }
                }
            }
            net.minecraft.server.bossevents.CustomBossEvents bars = server.getCustomBossEvents();
            if (bars != null) {
                for (net.minecraft.server.bossevents.CustomBossEvent bar : bars.getEvents()) {
                    try {
                        if (bar != null && bar.isVisible() && bar.getPlayers().contains(p)
                                && MetadataView.hasBoss(p.connection, bar.getId())) {
                            p.connection.send(net.minecraft.network.protocol.game.ClientboundBossEventPacket
                                    .createRemovePacket(bar.getId()));
                        }
                    } catch (Throwable ignored) {
                        // best-effort per bar
                    }
                }
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin pre-restore metadata clear failed: {}", t.getClass().getSimpleName());
        }
    }
    /**
     * task-96: after a successful authentication, re-send the metadata that the
     * locked-phase filter dropped / the relock clear removed: all Teams, every displayed objective
     * with its scores and display slot, and add packets for command boss bars the player views.
     * Server-side state was never changed, so this is a pure re-sync.
     */
    @Override
    public void restoreScoreboardAndBossBars(UUID playerId) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null || server == null) {
                return;
            }
            try {
                // task-230 (task-222 RISK-B): metadata-only sync pre-clear BEFORE re-sending the
                // current server state: removes join-time pre-existing team/objective/score/display/
                // bossbar objects so the creates below are idempotent and cannot hit
                // "existing team"/"objective already exists" -> Network Protocol Error.
                clearClientMetadata(p);
                net.minecraft.server.ServerScoreboard sb = server.getScoreboard();
                if (sb != null) {
                    for (net.minecraft.world.scores.PlayerTeam team : sb.getPlayerTeams()) {
                        try {
                            p.connection.send(net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket
                                    .createAddOrModifyPacket(team, true));
                        } catch (Throwable ignored) {
                            // best-effort per team
                        }
                    }
                    java.util.Set<net.minecraft.world.scores.Objective> seen = new java.util.HashSet<>();
                    for (int slot = 0; slot < net.minecraft.world.scores.Scoreboard.DISPLAY_SLOTS; slot++) {
                        net.minecraft.world.scores.Objective objective = sb.getDisplayObjective(slot);
                        if (objective == null) {
                            continue;
                        }
                        try {
                            if (seen.add(objective)) {
                                p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetObjectivePacket(
                                        objective, net.minecraft.network.protocol.game.ClientboundSetObjectivePacket.METHOD_ADD));
                                for (net.minecraft.world.scores.Score score : sb.getPlayerScores(objective)) {
                                    p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetScorePacket(
                                            net.minecraft.server.ServerScoreboard.Method.CHANGE, objective.getName(),
                                            score.getOwner(), score.getScore()));
                                }
                            }
                            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetDisplayObjectivePacket(
                                    slot, objective));
                        } catch (Throwable ignored) {
                            // best-effort per objective/slot
                        }
                    }
                }
                net.minecraft.server.bossevents.CustomBossEvents bars = server.getCustomBossEvents();
                if (bars != null) {
                    for (net.minecraft.server.bossevents.CustomBossEvent bar : bars.getEvents()) {
                        try {
                            if (bar != null && bar.isVisible() && bar.getPlayers().contains(p)) {
                                p.connection.send(net.minecraft.network.protocol.game.ClientboundBossEventPacket
                                        .createAddPacket(bar));
                            }
                        } catch (Throwable ignored) {
                            // best-effort per bar
                        }
                    }
                }
            } catch (Throwable t) {
                LOG.warn("UniLogin scoreboard/bossbar resync failed: {}", t.getClass().getSimpleName());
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
            if (p.gameMode.getGameModeForPlayer() == gt) {
                return true;
            }
            return p.setGameMode(gt) || p.gameMode.getGameModeForPlayer() == gt;
        } catch (Throwable t) {
            LOG.warn("UniLogin setGameMode failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public double[] overworldSpawn(UUID playerId) {
        if (server == null || !server.isSameThread()) {
            return null;
        }
        ServerLevel world = server.overworld();
        if (world == null) {
            return null;
        }
        BlockPos spawn = world.getSharedSpawnPos();
        for (int ring = 0; ring <= 4; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue;
                    }
                    int x = spawn.getX() + dx;
                    int z = spawn.getZ() + dz;
                    if (x < world.getWorldBorder().getMinX() || x + 1.0 > world.getWorldBorder().getMaxX()
                            || z < world.getWorldBorder().getMinZ() || z + 1.0 > world.getWorldBorder().getMaxZ()) {
                        continue;
                    }
                    // A stale void player may be the only player online. Load the spawn chunk
                    // explicitly because a world height lookup can return minY for unloaded chunks.
                    int y = world.getChunk(x >> 4, z >> 4).getHeight(
                            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1;
                    if (y <= world.getMinBuildHeight() || y + 1 >= world.getMaxBuildHeight()) {
                        continue;
                    }
                    BlockPos feet = new BlockPos(x, y, z);
                    BlockPos below = feet.below();
                    BlockState floor = world.getBlockState(below);
                    if (!world.isEmptyBlock(feet) || !world.isEmptyBlock(feet.above())
                            || !world.getFluidState(feet).isEmpty() || !world.getFluidState(feet.above()).isEmpty()
                            || !floor.isFaceSturdy(world, below, Direction.UP)
                            || !floor.getFluidState().isEmpty() || floor.getBlock() == Blocks.MAGMA_BLOCK
                            || floor.getBlock() == Blocks.CACTUS || floor.getBlock() == Blocks.WITHER_ROSE
                            || floor.getBlock() == Blocks.SWEET_BERRY_BUSH || floor.getBlock() == Blocks.POWDER_SNOW
                            || floor.getBlock() == Blocks.CAMPFIRE || floor.getBlock() == Blocks.SOUL_CAMPFIRE) {
                        continue;
                    }
                    return new double[]{x + 0.5, y, z + 0.5, 0.0, 0.0};
                }
            }
        }
        return null;
    }

    /** Vanilla tracks only objectives assigned to display slots. Never expose private scores,
     * even in removal packets. Multiple slots may refer to the same objective. */
    private static java.util.Set<net.minecraft.world.scores.Objective> displayedObjectives(net.minecraft.server.ServerScoreboard sb) {
        java.util.Set<net.minecraft.world.scores.Objective> shown = new java.util.LinkedHashSet<>();
        for (int slot = 0; slot < net.minecraft.world.scores.Scoreboard.DISPLAY_SLOTS; slot++) {
            net.minecraft.world.scores.Objective objective = sb.getDisplayObjective(slot);
            if (objective != null) {
                shown.add(objective);
            }
        }
        return shown;
    }
}
