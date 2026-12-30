package io.github.codfish789.unilogin.forge;

import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetAddress;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.client.ReminderStyle;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.runtime.AuthManager;
import io.github.codfish789.unilogin.core.runtime.LockedVitals;
import io.github.codfish789.unilogin.core.runtime.RuntimeBridge;

import net.minecraft.init.Blocks;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.world.border.WorldBorder;
import net.minecraft.world.gen.Heightmap;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.Packet;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.play.server.SPacketChat;
import net.minecraft.network.play.server.SPacketPlayerListItem;
import net.minecraft.network.play.server.SPacketPlayerListHeaderFooter;
import net.minecraft.network.play.server.SPacketSetSlot;
import net.minecraft.network.play.server.SPacketTeams;
import net.minecraft.network.play.server.SPacketTitle;
import net.minecraft.network.play.server.SPacketDisplayObjective;
import net.minecraft.network.play.server.SPacketScoreboardObjective;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.ServerScoreboard;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.UserListOpsEntry;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.GameType;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.WorldServer;

import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.LogManager;

/**
 * Forge 1.13.2 implementation of the platform bridge. All player access happens on the server
 * thread. 1.14.4 API differences: {@code DimensionType} instead of {@code RegistryKey},
 * {@code WorldServer#getSpawnPoint}, {@code EntityPlayerMP#teleport}/{@code #getWorldServer},
 * {@code interactionManager.getGameType()}, {@code getPlayerIP()}, {@code PlayerInventory
 * write/read}, and legacy {@link TextFormatting} instead of RGB {@code Color} for the gradient
 * title palette.
 */
public final class ForgeBridge implements RuntimeBridge {
    private static final Logger LOG = LogManager.getLogger("UniLogin");
    private final MinecraftServer server;
    private final Config fallbackConfig;
    private static volatile String lastWarnedProxyMode;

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
        this.fallbackConfig = cfg == null ? Config.defaults() : cfg;
    }

    private Config activeConfig() {
        AuthManager rm = UniLoginMod.runtime();
        if (rm != null && rm.config() != null) {
            return rm.config();
        }
        return fallbackConfig;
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
        if (s.isCallingFromMinecraftThread()) {
            task.run();
        } else {
            s.addScheduledTask(task);
        }
    }

    private EntityPlayerMP player(UUID id) {
        if (server == null || id == null) {
            return null;
        }
        return server.getPlayerList().getPlayerByUUID(id);
    }

    @Override
    public void sendFrame(UUID playerId, int messageType, byte[] appFrame) {
        runOnMain(() -> {
            EntityPlayerMP p = player(playerId);
            if (p != null) {
                Network.sendToPlayer(p, messageType, appFrame);
            }
        });
    }

    @Override
    public void chat(UUID playerId, String legacyText) {
        String raw = legacyText == null ? "" : legacyText;
        // Vanilla UI style v2: every chat/system feedback line starts with the existing vanilla
        // [UniLogin] legacy prefix (message keys that do not carry {prefix} get it here).
        if (!raw.isEmpty() && !I18n.stripFormatting(raw).startsWith("[UniLogin]")) {
            raw = "&8[&bUniLogin&8]&r " + raw;
        }
        final String text = raw;
        if (playerId == null) {
            if (server != null && server.isCallingFromMinecraftThread()) {
                server.sendMessage(Components.fromLegacy(text));
            } else {
                LOG.info("[UniLogin] {}", I18n.stripFormatting(text));
            }
            return;
        }
        runOnMain(() -> {
            EntityPlayerMP p = player(playerId);
            if (p != null) {
                // Build the exact chat packet and identity-mark it: 1.13.2 NetworkManager writes
                // on the Netty loop thread, so the outbound locked filter must recognise this
                // packet instance as UniLogin-owned (otherwise locked-phase guidance/errors are
                // dropped along with other players' chat). ALWAYS mark before sending: the state
                // can flip to locked between this call and the deferred Netty write (e.g. the
                // /logout success line is sent as the session relocks) — marking only while
                // locked would race and occasionally drop that line.
                SPacketChat packet = new SPacketChat(Components.fromLegacy(text));
                UniLoginChannelGuard.markOwnChat(packet);
                p.connection.sendPacket(packet);
            }
        });
    }

    @Override
    public void disconnect(UUID playerId, String legacyText) {
        runOnMain(() -> {
            EntityPlayerMP p = player(playerId);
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
        for (EntityPlayerMP p : server.getPlayerList().getPlayers()) {
            if (p.getScoreboardName().toLowerCase(java.util.Locale.ROOT).equals(usernameLower)) {
                return p.getUniqueID();
            }
        }
        return null;
    }

    @Override
    public int opLevel(UUID playerId) {
        EntityPlayerMP p = player(playerId);
        if (p == null) {
            return 0;
        }
        try {
            UserListOpsEntry entry = server.getPlayerList().getOppedPlayers().getEntry(p.getGameProfile());
            return entry == null ? 0 : entry.getPermissionLevel();
        } catch (Throwable t) {
            return 0;
        }
    }

    @Override
    public String playerIp(UUID playerId) {
        EntityPlayerMP p = player(playerId);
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
        return isIpConfirmedForPeer(playerIp(playerId), activeConfig());
    }

    /**
     * Live fail-closed IP confirmation:
     * <ul>
     *   <li>Any non-NONE {@code proxy.mode} fails closed (live config, reflects /unilogin reload).</li>
     *   <li>Any non-numeric peer string ({@code null}, {@code "local"}, {@code "<unknown>"}, hostnames)
     *       fails closed without DNS lookups.</li>
     *   <li>Loopback, unspecified/wildcard, and peers matching {@code proxy.trustedProxies} CIDRs
     *       are treated as unconfirmed in direct mode.</li>
     * </ul>
     */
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
            // Strict IPv6 literal characters only (never triggers DNS resolution).
            if (!s.matches("[0-9a-fA-F:.]+")) {
                return null;
            }
        } else {
            // Strict dotted-quad IPv4 literal (4 decimal octets 0..255).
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

    /** Current dimension key of a player, e.g. {@code minecraft:overworld} / {@code unilogin:void}. */
    static String dimensionOf(EntityPlayerMP p) {
        try {
            return DimensionType.getKey(p.world.dimension.getType()).toString();
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public String dimension(UUID playerId) {
        EntityPlayerMP p = player(playerId);
        return p == null ? null : dimensionOf(p);
    }

    @Override
    public double[] position(UUID playerId) {
        EntityPlayerMP p = player(playerId);
        if (p == null) {
            return null;
        }
            return new double[]{p.posX, p.posY, p.posZ, p.rotationYaw, p.rotationPitch};
    }

    @Override
    public LockedVitals createLockedVitals(UUID playerId) {
        EntityPlayerMP p = player(playerId);
        return p == null ? null : new PlayerVitals(p);
    }

    @Override
    public byte[] captureInventoryGzip(UUID playerId) {
        EntityPlayerMP p = player(playerId);
        if (p == null) {
            return null;
        }
        try {
            NBTTagList inv = p.inventory.write(new NBTTagList());
            return encodeInventoryNbtGzip(inv);
        } catch (Throwable t) {
            LOG.warn("UniLogin inventory capture failed: {}", t.getClass().getSimpleName());
            return null;
        }
    }

    static byte[] encodeInventoryNbtGzip(NBTTagList inv) throws java.io.IOException {
        NBTTagCompound root = new NBTTagCompound();
        root.put("Inventory", inv == null ? new NBTTagList() : inv);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (DataOutputStream dos = new DataOutputStream(new GZIPOutputStream(bos))) {
            CompressedStreamTools.write(root, dos);
        }
        return bos.toByteArray();
    }

    static NBTTagList decodeInventoryNbtGzip(byte[] gzip) throws java.io.IOException {
        if (gzip == null || gzip.length == 0) {
            return null;
        }
        NBTTagCompound root;
        try (DataInputStream dis = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(gzip)))) {
            root = CompressedStreamTools.read(dis);
        }
        if (root == null || !root.contains("Inventory", 9)) {
            return null;
        }
        NBTTagList list = (NBTTagList) root.get("Inventory");
        return list.isEmpty() || list.getTagType() == 10 ? list : null;
    }

    @Override
    public boolean validateInventoryGzip(UUID playerId, byte[] gzip) {
        EntityPlayerMP p = player(playerId);
        if (p == null) {
            return false;
        }
        try {
            NBTTagList inv = decodeInventoryNbtGzip(gzip);
            if (inv == null) {
                return false;
            }
            // The native reader silently ignores unknown items, out-of-range slots and duplicates.
            // Do a lossless round trip on a detached inventory before touching the live one.
            InventoryPlayer probe = new InventoryPlayer(p);
            probe.read(inv);
            return inv.equals(probe.write(new NBTTagList()));
        } catch (RuntimeException | java.io.IOException invalid) {
            return false;
        }
    }

    @Override
    public boolean clearInventory(UUID playerId) {
        EntityPlayerMP p = player(playerId);
        if (p == null || !p.inventory.getItemStack().isEmpty()) {
            return false;
        }
        p.inventory.clear();
        p.inventory.markDirty();
        resyncSlots(p);
        return p.inventory.write(new NBTTagList()).isEmpty();
    }

    @Override
    public boolean savePlayerData(UUID playerId) {
        EntityPlayerMP p = player(playerId);
        if (p == null || !server.isCallingFromMinecraftThread()) {
            return false;
        }
        try {
            WorldServer overworld = server.getWorld(DimensionType.OVERWORLD);
            Path file = overworld.getSaveHandler().getWorldDirectory().toPath()
                    .resolve("playerdata").resolve(playerId + ".dat");
            NBTTagList inventory = p.inventory.write(new NBTTagList());
            int dimension = p.world.dimension.getType().getId();
            double[] location = position(playerId);
            // SaveHandler logs and swallows I/O errors. A normal return does not establish
            // that the new player file exists or contains the inventory we just restored.
            overworld.getSaveHandler().getPlayerNBTManager().writePlayerData(p);
            try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ,
                    StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
                channel.force(true);
                NBTTagCompound saved = CompressedStreamTools.readCompressed(Channels.newInputStream(channel));
                return matchesPlayerSave(saved, playerId, dimension, location, inventory);
            }
        } catch (java.io.IOException | RuntimeException failure) {
            LOG.error("UniLogin failed to save or verify restored player data ({})", failure.getClass().getSimpleName());
            return false;
        }
    }

    static boolean matchesPlayerSave(NBTTagCompound saved, UUID playerId, int dimension,
                                     double[] location, NBTTagList expected) {
        if (saved == null || location == null || location.length < 5 || expected == null
                || !saved.hasUniqueId("UUID") || !playerId.equals(saved.getUniqueId("UUID"))
                || !saved.contains("Dimension", 3) || saved.getInt("Dimension") != dimension
                || !expected.equals(saved.get("Inventory"))) {
            return false;
        }
        NBTTagList pos = saved.getList("Pos", 6);
        NBTTagList rotation = saved.getList("Rotation", 5);
        return pos.size() == 3 && rotation.size() == 2
                && pos.getDouble(0) == location[0] && pos.getDouble(1) == location[1]
                && pos.getDouble(2) == location[2] && rotation.getFloat(0) == (float) location[3]
                && rotation.getFloat(1) == (float) location[4];
    }

    static boolean safeSpawnColumn(WorldBorder border, int x, int z) {
        // WorldBorder.contains(BlockPos) admits partially overlapping edge blocks.
        return x >= border.minX() && x + 1.0 <= border.maxX()
                && z >= border.minZ() && z + 1.0 <= border.maxZ();
    }

    @Override
    public boolean teleportToSafeSpawn(UUID playerId) {
        WorldServer world = server.getWorld(DimensionType.OVERWORLD);
        if (world == null) {
            return false;
        }
        BlockPos spawn = world.getSpawnPoint();
        for (int radius = 0; radius <= 4; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    int x = spawn.getX() + dx;
                    int z = spawn.getZ() + dz;
                    if (!safeSpawnColumn(world.getWorldBorder(), x, z)) {
                        continue;
                    }
                    int y = world.getHeight(Heightmap.Type.WORLD_SURFACE, x, z);
                    if (y <= 0 || y + 1 >= world.getActualHeight()) {
                        continue;
                    }
                    BlockPos feet = new BlockPos(x, y, z);
                    BlockPos below = feet.down();
                    if (world.isAirBlock(feet) && world.isAirBlock(feet.up())
                            && world.getFluidState(feet).isEmpty() && world.getFluidState(feet.up()).isEmpty()
                            && world.getFluidState(below).isEmpty()
                            && world.getBlockState(below).isNormalCube()
                            && world.getBlockState(below).getBlock() != Blocks.MAGMA_BLOCK) {
                        return teleport(playerId, "minecraft:overworld", x + 0.5, y, z + 0.5, 0f, 0f);
                    }
                }
            }
        }
        return false;
    }

    @Override
    public boolean restoreInventoryGzip(UUID playerId, byte[] gzip) {
        EntityPlayerMP p = player(playerId);
        if (p == null || gzip == null) {
            return false;
        }
        try {
            NBTTagList inv = decodeInventoryNbtGzip(gzip);
            if (inv == null || !p.inventory.getItemStack().isEmpty()) {
                return false;
            }
            p.inventory.read(inv);
            p.inventory.markDirty();
            resyncSlots(p);
            return inv.equals(p.inventory.write(new NBTTagList()));
        } catch (Throwable t) {
            LOG.warn("UniLogin inventory restore failed: {}", t.getClass().getSimpleName());
            return false;
        }
    }

    private static void resyncSlots(EntityPlayerMP p) {
        try {
            // 1.13.2: the player's own inventory container is `inventoryContainer`; openContainer
            // is the currently opened chest/etc. (may be null).
            Container c = p.openContainer != null ? p.openContainer : p.inventoryContainer;
            if (c == null || p.connection == null) {
                return;
            }
            for (int i = 0; i < c.inventorySlots.size(); i++) {
                ItemStack stack = c.inventorySlots.get(i).getStack();
                p.connection.sendPacket(new SPacketSetSlot(c.windowId, i, stack.copy()));
            }
        } catch (Throwable ignored) {
            // connection closing
        }
    }

    @Override
    public boolean teleport(UUID playerId, String dim, double x, double y, double z, float yaw, float pitch) {
        EntityPlayerMP p = player(playerId);
        if (p == null) {
            return false;
        }
        beginInternalTeleport();
        try {
            WorldServer target = (WorldServer) p.world;
            if (dim != null) {
                DimensionType type = DimensionType.byName(new ResourceLocation(dim));
                WorldServer resolve = type == null ? null : server.getWorld(type);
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
    public double safeAnchorY(UUID playerId, double x, double y, double z) {
        try {
            EntityPlayerMP p = player(playerId);
            if (p == null || p.world == null) {
                return y;
            }
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            // Scan from just above the player's feet down to the world floor for the highest
            // solid block with two passable blocks above it (feet + head room). A player on the
            // ground yields the same Y; a knockback-midair player is anchored on the ground
            // below so lockdown never freezes them floating (vanilla "floating too long" kick).
            int top = Math.min(255, (int) Math.floor(y + 0.5D) + 1);
            for (int by = top; by >= 0; by--) {
                BlockPos ground = new BlockPos(bx, by, bz);
                net.minecraft.block.state.IBlockState state = p.world.getBlockState(ground);
                if (state == null || !state.getMaterial().isSolid()) {
                    continue;
                }
                net.minecraft.block.state.IBlockState up1 = p.world.getBlockState(new BlockPos(bx, by + 1, bz));
                net.minecraft.block.state.IBlockState up2 = p.world.getBlockState(new BlockPos(bx, by + 2, bz));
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
        return y; // no ground found: keep caller anchor (fail-safe, no forced teleport into unknown)
    }

    @Override
    public void onAuthInfoResync(UUID playerId) {
        runOnMain(() -> {
            EntityPlayerMP p = player(playerId);
            if (p == null || p.connection == null || server == null) {
                return;
            }
            // Auth ends enforceLock: a stale vanilla NetHandlerPlayServer.floating flag from the
            // last locked movement packet would keep counting to 80 and kick the freshly
            // authenticated player ("floating too long"). Clear it + the counter now.
            ForgeEvents.resetVanillaFloating(p);
            AuthManager rm = UniLoginMod.runtime();
            if (rm == null) {
                return;
            }
            boolean prev = rm.isListSyncBypass(playerId);
            rm.setListSyncBypass(playerId, true);
            try {
                // 1. full PlayerList for this client: all currently online players (incl. self).
                java.util.List<EntityPlayerMP> all = new java.util.ArrayList<>(server.getPlayerList().getPlayers());
                if (!all.isEmpty()) {
                    sendMeta(p, new SPacketPlayerListItem(SPacketPlayerListItem.Action.ADD_PLAYER, all));
                }
                // 2. Tab header/footer from the real server state (empty if the server has none).
                sendMeta(p, headerFooterPacket(serverTabHeader(), serverTabFooter()));
                ServerScoreboard sb = server.getScoreboard();
                if (sb != null) {
                    for (ScorePlayerTeam team : sb.getTeams()) {
                        sendMeta(p, new SPacketTeams(team, 0));
                    }
                    for (ScoreObjective obj : VisibleObjectives.from(sb)) {
                        for (Packet<?> update : sb.getCreatePackets(obj)) {
                            sendMeta(p, update);
                        }
                    }
                }
                for (Packet<?> update : UniLoginChannelGuard.bossPackets(playerId, false)) {
                    sendMeta(p, update);
                }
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
            EntityPlayerMP p = player(playerId);
            if (p == null || p.connection == null || server == null) {
                return;
            }
            ForgeEvents.resetVanillaFloating(p);
            AuthManager rm = UniLoginMod.runtime();
            if (rm == null) {
                return;
            }
            boolean prev = rm.isListSyncBypass(playerId);
            rm.setListSyncBypass(playerId, true);
            try {
                // 1. remove every OTHER player from this client's Tab list (self entry stays).
                java.util.List<EntityPlayerMP> others = new java.util.ArrayList<>();
                for (EntityPlayerMP q : server.getPlayerList().getPlayers()) {
                    if (q != null && !playerId.equals(q.getUniqueID())) {
                        others.add(q);
                    }
                }
                if (!others.isEmpty()) {
                    sendMeta(p, new SPacketPlayerListItem(
                            SPacketPlayerListItem.Action.REMOVE_PLAYER, others));
                }
                // 2. Tab header/footer -> empty.
                ITextComponent empty = new TextComponentString("");
                sendMeta(p, headerFooterPacket(empty, empty));
                ServerScoreboard sb = server.getScoreboard();
                if (sb != null) {
                    for (ScorePlayerTeam team : sb.getTeams()) {
                        sendMeta(p, new SPacketTeams(team, 1));
                    }
                    // getDestroyPackets would advertise the still-active server display slots.
                    for (int i = 0; i < ScoreboardSlots.count(); i++) {
                        if (sb.getObjectiveInDisplaySlot(i) != null) {
                            sendMeta(p, new SPacketDisplayObjective(i, null));
                        }
                    }
                    for (ScoreObjective obj : VisibleObjectives.from(sb)) {
                        sendMeta(p, new SPacketScoreboardObjective(obj, 1));
                    }
                }
                for (Packet<?> update : UniLoginChannelGuard.bossPackets(playerId, true)) {
                    sendMeta(p, update);
                }
            } catch (Throwable t) {
                LOG.warn("UniLogin metadata hide/clear failed: {}", t.getClass().getSimpleName());
            } finally {
                rm.setListSyncBypass(playerId, prev);
            }
        });
    }

    /**
     * Sends one deliberate metadata clear/restore packet. Identity-marked because 1.13.2
     * NetworkManager defers the actual write to the Netty event-loop thread: a temporary
     * listSyncBypass flag would already be reset by the time the outbound guard runs.
     */
    private static void sendMeta(EntityPlayerMP p, Packet<?> packet) {
        UniLoginChannelGuard.markMetaBypass(packet);
        p.connection.sendPacket(packet);
    }

    @Override
    public void onInfoDisconnect(UUID playerId) {
        // No per-player metadata buffers are kept in 1.13.2; guards/states live on the channel and
        // AuthManager session, both cleaned on logout/quit. Nothing else to drop.
    }

    /** Display-slot count of this MC version (19 in 1.13.2: slots 0..18). */
    private static final class ScoreboardSlots {
        static int count() {
            try {
                int n = net.minecraft.scoreboard.Scoreboard.getDisplaySlotStrings().length;
                return n > 0 ? n : 19;
            } catch (Throwable t) {
                return 19;
            }
        }
    }

    /** Builds a 1.13.2 SPacketPlayerListHeaderFooter (private header/footer fields, no-arg ctor). */
    private static SPacketPlayerListHeaderFooter headerFooterPacket(ITextComponent header, ITextComponent footer) {
        SPacketPlayerListHeaderFooter pkt = new SPacketPlayerListHeaderFooter();
        try {
            // 1.13.2 production has NO public getHeader()/getFooter() (the MCP dev jar adds them);
            // field names are SRG (field_179703_a = header, field_179702_b = footer) and reobf
            // preserves declaration order. Collect the two instance ITextComponent fields in
            // declaration order: first = header, second = footer. Never call the dev-only getters.
            java.util.List<java.lang.reflect.Field> parts = new java.util.ArrayList<>(2);
            for (java.lang.reflect.Field f : SPacketPlayerListHeaderFooter.class.getDeclaredFields()) {
                if (ITextComponent.class.isAssignableFrom(f.getType())
                        && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    parts.add(f);
                }
            }
            if (parts.size() >= 1) {
                parts.get(0).set(pkt, header == null ? new TextComponentString("") : header);
            }
            if (parts.size() >= 2) {
                parts.get(1).set(pkt, footer == null ? new TextComponentString("") : footer);
            }
            if (parts.isEmpty()) {
                return pkt; // fields unresolved: 1.13.2 client then sees empty header/footer
            }
        } catch (Throwable ignored) {
            // keep whatever was set; an entity-less packet still decodes as empty text
        }
        return pkt;
    }

    /** Server Tab header from PlayerList's real state when this 1.13.2 build stores one; else "". */
    private ITextComponent serverTabHeader() {
        ITextComponent[] hf = serverTabHeaderFooter();
        return hf[0];
    }

    private ITextComponent serverTabFooter() {
        ITextComponent[] hf = serverTabHeaderFooter();
        return hf[1];
    }

    private ITextComponent[] serverTabHeaderFooter() {
        ITextComponent header = new TextComponentString("");
        ITextComponent footer = new TextComponentString("");
        try {
            int idx = 0;
            for (java.lang.reflect.Field f : server.getPlayerList().getClass().getDeclaredFields()) {
                if (ITextComponent.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    Object v = f.get(server.getPlayerList());
                    if (v instanceof ITextComponent) {
                        if (idx == 0) {
                            header = (ITextComponent) v;
                        } else if (idx == 1) {
                            footer = (ITextComponent) v;
                        }
                        idx++;
                    }
                }
            }
        } catch (Throwable ignored) {
            // 1.13.2 has no configured Tab header/footer fields -> send empty strings
        }
        return new ITextComponent[]{header, footer};
    }

    @Override
    public void reminderTitle(UUID playerId, String plainTitle, String subtitleLegacy) {
        runOnMain(() -> {
            EntityPlayerMP p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.sendPacket(new SPacketTitle(
                        ReminderStyle.TITLE_FADE_IN_TICKS,
                        ReminderStyle.TITLE_STAY_TICKS,
                        ReminderStyle.TITLE_FADE_OUT_TICKS));
                p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.TITLE,
                        gradientTitle(plainTitle == null ? "" : plainTitle)));
                p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.SUBTITLE,
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder title send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public void reminderTitleCustom(UUID playerId, String titleLegacy, String subtitleLegacy) {
        runOnMain(() -> {
            EntityPlayerMP p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.sendPacket(new SPacketTitle(
                        ReminderStyle.TITLE_FADE_IN_TICKS,
                        ReminderStyle.TITLE_STAY_TICKS,
                        ReminderStyle.TITLE_FADE_OUT_TICKS));
                p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.TITLE,
                        customTitle(titleLegacy == null ? "" : titleLegacy)));
                p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.SUBTITLE,
                        Components.fromLegacy(subtitleLegacy == null ? "" : subtitleLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin custom reminder title send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    /** Custom title keeps its own & colour codes and has no automatic brackets; default = gold bold. */
    private static ITextComponent customTitle(String legacy) {
        TextComponentString root = new TextComponentString("");
        root.appendSibling(Components.fromLegacy(legacy));
        return root.setStyle(new Style().setColor(TextFormatting.GOLD).setBold(true));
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

    private static ITextComponent gradientTitle(String text) {
        // Vanilla UI style v2: the whole [ Register ] / [ Login ] title is one gold, bold string
        // (brackets included); no aurora gradient/hex. Name kept for source compatibility.
        return new TextComponentString("[ " + (text == null ? "" : text) + " ]")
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
            EntityPlayerMP p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.ACTIONBAR,
                        Components.fromLegacy(actionbarLegacy == null ? "" : actionbarLegacy)));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder actionbar send failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    @Override
    public void clearReminderTitle(UUID playerId) {
        runOnMain(() -> {
            EntityPlayerMP p = player(playerId);
            if (p == null || p.connection == null) {
                return;
            }
            try {
                // Clear the persistent title/subtitle AND the actionbar (empty overlay).
                p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.CLEAR, new TextComponentString("")));
                p.connection.sendPacket(new SPacketTitle(SPacketTitle.Type.ACTIONBAR, new TextComponentString("")));
            } catch (Throwable t) {
                LOG.debug("UniLogin reminder title clear failed: {}", t.getClass().getSimpleName());
            }
        });
    }

    // ------------------------------------------------------------------ UX_STANDARD void isolation

    @Override
    public int gameMode(UUID playerId) {
        EntityPlayerMP p = player(playerId);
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
        EntityPlayerMP p = player(playerId);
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
            WorldServer ow = server.getWorld(DimensionType.OVERWORLD);
            BlockPos sp = ow.getSpawnCoordinate();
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
