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

import io.github.codfish789.unilogin.core.client.ReminderStyle;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.isolation.IsolationPolicy;
import io.github.codfish789.unilogin.core.runtime.LockedVitals;
import io.github.codfish789.unilogin.core.runtime.RuntimeBridge;

import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Forge implementation of the platform bridge. All player access happens on the server thread. */
public final class ForgeBridge implements RuntimeBridge {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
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
        io.github.codfish789.unilogin.core.runtime.AuthManager rm =
                io.github.codfish789.unilogin.UniLoginMod.runtime();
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
                server.sendSystemMessage(Components.fromLegacy(raw));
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
                // 2026-12-25 P2: mark our own feedback lines so the locked-info outbound filter
                // lets them through while dropping other players' chat / join-leave / broadcasts.
                ForgeIsolationGuard.beginOwnSystemChat();
                try {
                    p.sendSystemMessage(Components.fromLegacy(text));
                } finally {
                    ForgeIsolationGuard.endOwnSystemChat();
                }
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
            // UX_STANDARD §5: restore game mode + anchor before any kick/timeout/shutdown
            // disconnect so playerdata is never saved while the player is inside unilogin:void.
            try {
                io.github.codfish789.unilogin.core.runtime.AuthManager rm =
                        io.github.codfish789.unilogin.UniLoginMod.runtime();
                if (rm != null) {
                    rm.prepareDisconnect(playerId);
                }
            } catch (Throwable ignored) {
                // best-effort; reconnect rescue provides the next fallback
            }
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
        return p == null ? null : p.level().dimension().location().toString();
    }

    @Override
    public double[] position(UUID playerId) {
        ServerPlayer p = player(playerId);
        if (p == null) {
            return null;
        }
        return new double[]{p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot()};
    }

    /**
     * task-139/143: safe anchor Y for lockdown/relock/join anchors - scan the player's current
     * column down (max 24 blocks) for the highest full solid non-liquid block with two passable
     * blocks above. Flat ground feet y=65 with block at y=64 stays 65.0. A mid-air player (e.g.
     * knocked up right before /logout) anchors to the ground so /login never restores them floating
     * (vanilla "floating too long" kick). Void grid anchors are set separately and unaffected.
     */
    @Override
    public double groundedAnchorY(UUID playerId) {
        ServerPlayer p = player(playerId);
        if (p == null || p.level() == null) {
            return Double.NaN;
        }
        try {
            ServerLevel level = (ServerLevel) p.level();
            int minY = level.getMinBuildHeight();
            int maxY = level.getMaxBuildHeight();
            int bx = (int) Math.floor(p.getX());
            int bz = (int) Math.floor(p.getZ());
            return IsolationPolicy.safeAnchorY(p.getY(), minY, maxY,
                    y -> {
                        BlockPos pos = new BlockPos(bx, y, bz);
                        BlockState state = level.getBlockState(pos);
                        return !state.isAir() && state.getFluidState().isEmpty()
                                && state.isSolidRender(level, pos);
                    },
                    y -> {
                        BlockPos pos = new BlockPos(bx, y, bz);
                        BlockState state = level.getBlockState(pos);
                        return state.getFluidState().isEmpty()
                                && state.getCollisionShape(level, pos).isEmpty();
                    });
        } catch (Throwable t) {
            return p.getY();
        }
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
            ItemStack stack = ItemStack.parse(p.registryAccess(), item).orElse(ItemStack.EMPTY);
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
        double[] spot = overworldSpawn();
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
            ServerLevel target = (ServerLevel) p.level();
            if (dim != null) {
                ResourceLocation rl = ResourceLocation.tryParse(dim);
                if (rl == null) {
                    return false;
                }
                ServerLevel resolve = server.getLevel(ResourceKey.create(Registries.DIMENSION, rl));
                if (resolve == null) {
                    return false;
                }
                target = resolve;
            }
            return p.teleportTo(target, x, y, z, java.util.Collections.emptySet(), yaw, pitch)
                    && (dim == null || dim.equals(dimension(playerId)));
        } catch (Throwable t) {
            LOG.warn("UniLogin teleport failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    // ------------------------------------------------------------------ UX_STANDARD §3 titles

    /**
     * Vanilla style v2: the whole "[ Register ]" / "[ Login ]" title (brackets included) is a
     * single gold #FFAA00, bold, with the vanilla shadow. No gradient. Method name is kept for
     * the reminder call site / source pins.
     */
    private static net.minecraft.network.chat.MutableComponent gradientTitle(String word, boolean register) {
        String text = word;
        String full = "[" + " " + (text == null ? "" : text) + " " + "]";
        return net.minecraft.network.chat.Component.literal(full)
                .withStyle(net.minecraft.network.chat.Style.EMPTY
                        .withColor(net.minecraft.network.chat.TextColor.fromRgb(0xFFAA00))
                        .withBold(true));
    }

    @Override
    public void titleStart(UUID playerId, String titleWord, boolean register, String subtitleLegacy,
                           int fadeIn, int stay, int fadeOut) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
                p.connection.send(new ClientboundSetTitleTextPacket(gradientTitle(titleWord, register)));
                p.connection.send(new ClientboundSetSubtitleTextPacket(
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin title start failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public void customTitleStart(UUID playerId, String titleLegacy, String subtitleLegacy,
                                 int fadeIn, int stay, int fadeOut) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
                p.connection.send(new ClientboundSetTitleTextPacket(
                        Components.fromLegacy(titleLegacy == null ? "" : titleLegacy)));
                p.connection.send(new ClientboundSetSubtitleTextPacket(
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin custom title start failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public void titleSubtitle(UUID playerId, String subtitleLegacy) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                // Only the subtitle packet: the client keeps the title and its huge stay timer,
                // so the persistent reminder never disappears between countdown updates.
                p.connection.send(new ClientboundSetSubtitleTextPacket(
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin subtitle refresh failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    /**
     * 2026-12-25: actionbar (overlay message, the smallest title above the hotbar) carries
     * "Time left: Ns · Attempts left: N". Works for CHAT clients and vanilla/no-mod players alike
     * (the packet is a vanilla play-phase S2C packet; no ClientHello is required).
     */
    @Override
    public void titleActionbar(UUID playerId, String actionbarLegacy) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.send(new ClientboundSetActionBarTextPacket(
                        Components.fromLegacy(actionbarLegacy == null ? "" : actionbarLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin actionbar send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public void titleClear(UUID playerId) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.send(new ClientboundClearTitlesPacket(true));
                // Clearing the reminder must also clear the actionbar (empty overlay).
                p.connection.send(new ClientboundSetActionBarTextPacket(Component.empty()));
            } catch (Throwable t) {
                LOG.debug("UniLogin title clear failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public boolean voidDimensionLoaded() {
        try {
            if (server == null) {
                return false;
            }
            return server.getLevel(ResourceKey.create(Registries.DIMENSION,
                    new ResourceLocation("unilogin", "void"))) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ 2026-12-25 locked metadata

    /**
     * task-216: idempotent full post-authentication resync: first clear client-side metadata
     * already present (join-time pre-existing team/objective/bossbar), then player list (all
     * online players), teams, displayed objectives + scores + display slots, every visible command boss bar the
     * player is a viewer of (direct BossBar add packets; onPlayerConnect is a no-op for an already
     * added player), Tab header/footer and permission level.
     */
    @Override
    public void metadataRestore(UUID playerId) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null || server == null) {
                return;
            }
            try {
                // task-216: remove any client-side team/objective/score/display/bossbar objects
                // already present (join-time pre-existing metadata) before sending current state.
                clearClientMetadata(p);
                java.util.List<ServerPlayer> online = new java.util.ArrayList<>(server.getPlayerList().getPlayers());
                if (!online.isEmpty()) {
                    p.connection.send(net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket
                            .createPlayerInitializing(online));
                }
                try {
                    server.getPlayerList().sendPlayerPermissionLevel(p);
                } catch (Throwable ignored) {
                    // permission level packet is cosmetic; keep resyncing the rest
                }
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
                    for (net.minecraft.world.scores.Objective obj : displayedObjectives(sb)) {
                        try {
                            for (net.minecraft.network.protocol.Packet<?> pk : sb.getStartTrackingPackets(obj)) {
                                p.connection.send(pk);
                            }
                        } catch (Throwable ignored) {
                            // best-effort per objective
                        }
                    }
                    for (net.minecraft.world.scores.DisplaySlot slot : net.minecraft.world.scores.DisplaySlot.values()) {
                        try {
                            net.minecraft.world.scores.Objective obj = sb.getDisplayObjective(slot);
                            if (obj != null) {
                                p.connection.send(new net.minecraft.network.protocol.game
                                        .ClientboundSetDisplayObjectivePacket(slot, obj));
                            }
                        } catch (Throwable ignored) {
                            // best-effort per slot
                        }
                    }
                }
                try {
                    net.minecraft.server.bossevents.CustomBossEvents cbe = server.getCustomBossEvents();
                    if (cbe != null) {
                        for (net.minecraft.server.bossevents.CustomBossEvent bar : cbe.getEvents()) {
                            try {
                                if (bar != null && bar.isVisible() && bar.getPlayers().contains(p)) {
                                    p.connection.send(net.minecraft.network.protocol.game
                                            .ClientboundBossEventPacket.createAddPacket(bar));
                                }
                            } catch (Throwable ignored) {
                                // best-effort per bar
                            }
                        }
                    }
                } catch (Throwable ignored) {
                    // boss bars are optional
                }
                try {
                    p.connection.send(new net.minecraft.network.protocol.game.ClientboundTabListPacket(
                            p.getTabListHeader() == null ? Component.empty() : p.getTabListHeader(),
                            p.getTabListFooter() == null ? Component.empty() : p.getTabListFooter()));
                } catch (Throwable ignored) {
                    // tab header/footer is cosmetic
                }
            } catch (Throwable t) {
                LOG.debug("UniLogin metadata restore failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    /**
     * task-216: synchronous metadata-only client clear used by {@link #metadataRestore} BEFORE the
     * current server state is re-sent. Removes team/objective/score/display/bossbar objects that
     * may already exist on the client (join-time pre-existing scoreboard/team/bossbar packets,
     * or any previous restore), so the post-auth creates are idempotent and can never hit
     * "existing team" / "objective already exists". Does NOT touch player-list, Tab header/footer
     * or server-side state; must be called on the server thread inside runOnMain.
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
                for (net.minecraft.world.scores.Objective obj : displayedObjectives(sb)) {
                    if (!MetadataView.hasObjective(p.connection, obj.getName())) {
                        continue;
                    }
                    try {
                        for (net.minecraft.world.scores.PlayerScoreEntry sc : sb.listPlayerScores(obj)) {
                            p.connection.send(new net.minecraft.network.protocol.game
                                    .ClientboundResetScorePacket(sc.owner(), obj.getName()));
                        }
                    } catch (Throwable ignored) {
                        // best-effort scores
                    }
                    try {
                        p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetObjectivePacket(
                                obj, net.minecraft.network.protocol.game.ClientboundSetObjectivePacket.METHOD_REMOVE));
                    } catch (Throwable ignored) {
                        // best-effort objective removal
                    }
                }
                for (net.minecraft.world.scores.DisplaySlot slot : net.minecraft.world.scores.DisplaySlot.values()) {
                    try {
                        p.connection.send(new net.minecraft.network.protocol.game
                                .ClientboundSetDisplayObjectivePacket(slot, null));
                    } catch (Throwable ignored) {
                        // best-effort slot clear
                    }
                }
            }
            try {
                net.minecraft.server.bossevents.CustomBossEvents cbe = server.getCustomBossEvents();
                if (cbe != null) {
                    for (net.minecraft.server.bossevents.CustomBossEvent bar : cbe.getEvents()) {
                        try {
                            if (bar != null && bar.isVisible() && bar.getPlayers().contains(p)
                                    && MetadataView.hasBoss(p.connection, bar.getId())) {
                                p.connection.send(net.minecraft.network.protocol.game
                                        .ClientboundBossEventPacket.createRemovePacket(bar.getId()));
                            }
                        } catch (Throwable ignored) {
                            // best-effort per bar
                        }
                    }
                }
            } catch (Throwable ignored) {
                // boss bars are optional
            }
        } catch (Throwable t) {
            LOG.debug("UniLogin pre-restore metadata clear failed: {}", t.getClass().getSimpleName());
        }
    }

    /**
     * Active clear of metadata still on the client when an authenticated player is re-locked by
     * /logout: removes every other online player from the player list, removes all teams, removes
     * visible scores/objectives and clears display slots, removes every visible command boss bar the player is a
     * viewer of (server-side viewer state kept so {@link #metadataRestore} can re-add it), empties
     * Tab header/footer. Sent under AuthManager.metadataBypass so deliberate clear packets pass the
     * locked-info filter; subsequent new metadata packets stay filtered until authentication.
     */
    @Override
    public void metadataClear(UUID playerId) {
        runOnMain(() -> {
            ServerPlayer p = player(playerId);
            if (p == null || p.connection == null || server == null) {
                return;
            }
            io.github.codfish789.unilogin.core.runtime.AuthManager rm =
                    io.github.codfish789.unilogin.UniLoginMod.runtime();
            boolean prev = rm != null && rm.beginMetadataSync(playerId);
            try {
                java.util.List<UUID> others = new java.util.ArrayList<>();
                for (ServerPlayer o : server.getPlayerList().getPlayers()) {
                    if (o != null && !o.getUUID().equals(playerId)) {
                        others.add(o.getUUID());
                    }
                }
                if (!others.isEmpty()) {
                    p.connection.send(new net.minecraft.network.protocol.game
                            .ClientboundPlayerInfoRemovePacket(others));
                }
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
                    for (net.minecraft.world.scores.Objective obj : displayedObjectives(sb)) {
                        if (!MetadataView.hasObjective(p.connection, obj.getName())) {
                            continue;
                        }
                        try {
                            for (net.minecraft.world.scores.PlayerScoreEntry sc : sb.listPlayerScores(obj)) {
                                p.connection.send(new net.minecraft.network.protocol.game
                                        .ClientboundResetScorePacket(sc.owner(), obj.getName()));
                            }
                        } catch (Throwable ignored) {
                            // best-effort scores
                        }
                        try {
                            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetObjectivePacket(
                                    obj, net.minecraft.network.protocol.game.ClientboundSetObjectivePacket.METHOD_REMOVE));
                        } catch (Throwable ignored) {
                            // best-effort objective removal
                        }
                    }
                    for (net.minecraft.world.scores.DisplaySlot slot : net.minecraft.world.scores.DisplaySlot.values()) {
                        try {
                            p.connection.send(new net.minecraft.network.protocol.game
                                    .ClientboundSetDisplayObjectivePacket(slot, null));
                        } catch (Throwable ignored) {
                            // best-effort slot clear
                        }
                    }
                }
                try {
                    net.minecraft.server.bossevents.CustomBossEvents cbe = server.getCustomBossEvents();
                    if (cbe != null) {
                        for (net.minecraft.server.bossevents.CustomBossEvent bar : cbe.getEvents()) {
                            try {
                                if (bar != null && bar.isVisible() && bar.getPlayers().contains(p)
                                        && MetadataView.hasBoss(p.connection, bar.getId())) {
                                    p.connection.send(net.minecraft.network.protocol.game
                                            .ClientboundBossEventPacket.createRemovePacket(bar.getId()));
                                }
                            } catch (Throwable ignored) {
                                // best-effort per bar
                            }
                        }
                    }
                } catch (Throwable ignored) {
                    // boss bars are optional
                }
                try {
                    p.connection.send(new net.minecraft.network.protocol.game.ClientboundTabListPacket(
                            Component.empty(), Component.empty()));
                } catch (Throwable ignored) {
                    // tab header/footer is cosmetic
                }
            } catch (Throwable t) {
                LOG.debug("UniLogin metadata clear failed: {}", t.getClass().getSimpleName());
            } finally {
                if (rm != null) {
                    rm.endMetadataSync(playerId, prev);
                }
            }
        });
    }

    // ------------------------------------------------------------------ UX_STANDARD §5 isolation

    @Override
    public String gameMode(UUID playerId) {
        ServerPlayer p = player(playerId);
        if (p == null || p.gameMode == null) {
            return null;
        }
        try {
            GameType gt = p.gameMode.getGameModeForPlayer();
            return gt == null ? null : gt.name();
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public boolean isolationInVoid(UUID playerId) {
        ServerPlayer p = player(playerId);
        if (p == null) {
            return false;
        }
        try {
            return IsolationPolicy.isVoidDimension(p.level().dimension().location().toString());
        } catch (Throwable t) {
            return false;
        }
    }

    private ServerLevel voidLevel() {
        if (server == null) {
            return null;
        }
        try {
            return server.getLevel(ResourceKey.create(Registries.DIMENSION,
                    new ResourceLocation("unilogin", "void")));
        } catch (Throwable t) {
            return null;
        }
    }

    static GameType parseGameMode(String name) {
        if (name == null) {
            return null;
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return GameType.byName(trimmed.toLowerCase(java.util.Locale.ROOT), null);
    }

    private static boolean ensureGameMode(ServerPlayer p, GameType target) {
        if (p == null || target == null) {
            return false;
        }
        if (p.gameMode != null && p.gameMode.getGameModeForPlayer() == target) {
            return true;
        }
        boolean changed = p.setGameMode(target);
        return changed || (p.gameMode != null && p.gameMode.getGameModeForPlayer() == target);
    }

    @Override
    public boolean isolationEnterVoid(UUID playerId, double spotX, double spotY, double spotZ) {
        ServerPlayer p = player(playerId);
        ServerLevel vw = voidLevel();
        if (p == null || vw == null) {
            return false;
        }
        try {
            if (!ensureGameMode(p, GameType.SPECTATOR)) {
                return false;
            }
            boolean ok = p.teleportTo(vw, spotX, spotY, spotZ, java.util.Collections.emptySet(), 0f, 0f);
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance = 0f;
            return ok;
        } catch (Throwable t) {
            LOG.warn("UniLogin void enter failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    @Override
    public boolean isolationLeaveVoid(UUID playerId, String returnDim, double x, double y, double z,
                                      float yaw, float pitch, String returnGameMode) {
        // HARDENING: never mutate world/player state from an off-thread caller. Logout/disconnect
        // paths hop to the server thread; this is defense-in-depth for any future caller.
        if (server == null || !server.isSameThread()) {
            LOG.warn("UniLogin void return skipped: called off the server thread");
            return false;
        }
        ServerPlayer p = player(playerId);
        if (p == null) {
            return false;
        }
        try {
            String dim = IsolationPolicy.returnDimension(returnDim);
            ResourceLocation rl = ResourceLocation.tryParse(dim);
            ServerLevel target = rl == null ? null : server.getLevel(ResourceKey.create(Registries.DIMENSION, rl));
            double tx = x;
            double ty = y;
            double tz = z;
            float tyaw = yaw;
            float tpitch = pitch;
            if (target == null) {
                target = server == null ? null : server.overworld();
                double[] safe = overworldSpawn();
                if (safe == null) {
                    return false;
                }
                tx = safe[0];
                ty = safe[1];
                tz = safe[2];
                tyaw = 0f;
                tpitch = 0f;
            }
            if (target == null) {
                return false;
            }
            GameType gm = parseGameMode(returnGameMode);
            if (gm == null || gm == GameType.SPECTATOR) {
                gm = defaultNonSpectatorGameMode();
            }
            if (!ensureGameMode(p, gm)) {
                return false;
            }
            boolean ok = p.teleportTo(target, tx, ty, tz, java.util.Collections.emptySet(), tyaw, tpitch);
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance = 0f;
            return ok;
        } catch (Throwable t) {
            LOG.warn("UniLogin void return failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    private GameType defaultNonSpectatorGameMode() {
        try {
            GameType def = server == null ? null : server.getWorldData().getGameType();
            if (def == null || def == GameType.SPECTATOR) {
                return GameType.SURVIVAL;
            }
            return def;
        } catch (Throwable t) {
            return GameType.SURVIVAL;
        }
    }

    /** {x, y, z} of the overworld's safe shared spawn (block centre + surface height). */
    private double[] overworldSpawn() {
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

    @Override
    public double[] isolationRescue(UUID playerId) {
        ServerPlayer p = player(playerId);
        if (p == null || server == null) {
            return null;
        }
        try {
            ServerLevel ow = server.overworld();
            double[] spot = overworldSpawn();
            if (ow == null || spot == null) {
                return null;
            }
            GameType gm = defaultNonSpectatorGameMode();
            if (!ensureGameMode(p, gm)) {
                return null;
            }
            boolean ok = p.teleportTo(ow, spot[0], spot[1], spot[2], java.util.Collections.emptySet(), 0f, 0f);
            p.setDeltaMovement(Vec3.ZERO);
            p.fallDistance = 0f;
            return ok ? spot : null;
        } catch (Throwable t) {
            LOG.warn("UniLogin void rescue failed: {}", t.getClass().getSimpleName());
            return null;
        }
    }

    /** Vanilla tracks only objectives assigned to display slots. Never expose private scores,
     * even in removal packets. Multiple slots may refer to the same objective. */
    private static java.util.Set<net.minecraft.world.scores.Objective> displayedObjectives(net.minecraft.server.ServerScoreboard sb) {
        java.util.Set<net.minecraft.world.scores.Objective> shown = new java.util.LinkedHashSet<>();
        for (net.minecraft.world.scores.DisplaySlot slot : net.minecraft.world.scores.DisplaySlot.values()) {
            net.minecraft.world.scores.Objective objective = sb.getDisplayObjective(slot);
            if (objective != null) {
                shown.add(objective);
            }
        }
        return shown;
    }
}
