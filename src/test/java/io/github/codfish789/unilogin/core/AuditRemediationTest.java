package io.github.codfish789.unilogin.core;

import com.google.gson.JsonObject;
import io.github.codfish789.unilogin.core.client.ClientConfigFile;
import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.db.Database;
import io.github.codfish789.unilogin.core.logging.LogRedactionFilter;
import io.github.codfish789.unilogin.core.security.PasswordPolicy;
import io.github.codfish789.unilogin.core.util.IpUtil;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Filter;
import org.apache.logging.log4j.core.impl.Log4jLogEvent;
import org.apache.logging.log4j.message.SimpleMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Audit remediation regression tests covering Critical, High, Medium and Low fixes for Modern Fabric.
 */
class AuditRemediationTest {

    private static String src(String rel) throws Exception {
        return new String(Files.readAllBytes(Path.of(rel)), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @Test
    void c01AdminSourcePermissionEnforcedUniformlyWithoutPlayerNullBypass() throws Exception {
        String cmds = src("src/main/java/io/github/codfish789/unilogin/fabric/FabricCommands.java");
        int idx = cmds.indexOf("private static boolean isAdmin(");
        assertTrue(idx > 0);
        String body = cmds.substring(idx, cmds.indexOf("private static int handleAdmin(", idx));
        assertFalse(body.contains("if (player == null) {\n            return true;"), "C-01: player == null must never bypass adminOpLevel");
        assertFalse(body.contains("if (player == null) return true;"), "C-01: player == null must never bypass adminOpLevel");
        assertTrue(body.contains("source.getPermissions().hasPermission(") || body.contains("source.hasPermissionLevel("),
                "C-01: permission must be checked on ServerCommandSource");
        assertTrue(cmds.contains("source.getName()"), "C-01: non-player actor name derived from source.getName()");
    }

    @Test
    void c03NbtCompoundListHelperAcceptsNonEmptyCompoundListsAndRejectsNonCompounds() throws Exception {
        Class<?> srv = Class.forName("io.github.codfish789.unilogin.fabric.UniLoginServer");
        Method m = srv.getDeclaredMethod("isCompoundList", NbtList.class);
        m.setAccessible(true);

        NbtList empty = new NbtList();
        assertTrue((Boolean) m.invoke(null, empty), "empty inventory list is valid");

        NbtList compounds = new NbtList();
        NbtCompound item = new NbtCompound();
        item.putString("id", "minecraft:diamond");
        compounds.add(item);
        assertTrue((Boolean) m.invoke(null, compounds), "C-03: non-empty NbtCompound list must pass validation");

        NbtList strings = new NbtList();
        strings.add(NbtString.of("bad"));
        assertFalse((Boolean) m.invoke(null, strings), "C-03: non-compound elements must be rejected");
        assertFalse((Boolean) m.invoke(null, new Object[]{null}), "null list must be rejected");
    }

    @Test
    void h01SignedChatSuppressedAtSendChatMessageAndSessionPacketsAllowed() throws Exception {
        String mixin = src("src/main/java/io/github/codfish789/unilogin/fabric/mixin/ServerPlayNetworkHandlerMixin.java");
        assertTrue(mixin.contains("method = \"sendChatMessage\""), "H-01: sendChatMessage HEAD suppression present");
        assertTrue(mixin.contains("method = \"handleCommandExecution\""), "H-01: signed command intercepted after last-seen validation");
        assertFalse(mixin.contains("method = \"onChatCommandSigned\""), "H-01: must not cancel onChatCommandSigned at HEAD");
        assertFalse(mixin.contains("method = \"onPlayerSession\""), "H-01: must allow PlayerSessionC2SPacket");
        assertFalse(mixin.contains("method = \"onMessageAcknowledgment\""), "H-01: must allow MessageAcknowledgmentC2SPacket");
    }

    @Test
    void h02ForceLoginRoutesThroughFullRestoreAndFinalizePipeline() throws Exception {
        String cmds = src("src/main/java/io/github/codfish789/unilogin/fabric/FabricCommands.java");
        String srv = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        assertTrue(cmds.contains("fs.attemptToken != token"), "H-02: forcelogin checks attemptToken across async hops");
        assertTrue(cmds.contains("s.completeForceLogin("), "H-02: forcelogin delegates to UniLoginServer.completeForceLogin");
        assertTrue(srv.contains("void completeForceLogin(") && srv.contains("beginRestoreBeforeAuth(fs, player, o"),
                "H-02: completeForceLogin runs pending_restore + finalizeAuthSuccess");
        assertTrue(srv.contains("o.account = rr.account;") && srv.contains("if (o.account != null) {\n                s.account = o.account;"),
                "H-02: s.account populated after self-registration");
    }

    @Test
    void h03IpSessionAutoLoginWiredInResolve() throws Exception {
        String srv = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        int idx = srv.indexOf("private Resolution resolve(");
        assertTrue(idx > 0);
        String body = srv.substring(idx, srv.indexOf("private void onPrepared(", idx));
        assertTrue(body.contains("s.ipSessionAllowed") && body.contains("byName.sessionIp")
                        && body.contains("r.kind = R_AUTO;") && body.contains("r.ipSessionRenew = true;"),
                "H-03: returning offline players with valid IP session must resolve to R_AUTO");
    }

    @Test
    void h05NonIpAddressFailsClosed() throws Exception {
        assertNull(IpUtil.normalize("local"));
        assertNull(IpUtil.normalize("<unknown>"));
        String srv = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        assertTrue(srv.contains("session.ipConfirmed = IpUtil.isConfirmedClientIp(ipRaw, config.proxy.mode, config.proxy::isTrustedProxy);"),
                "H-05: ipConfirmed must be false whenever IpUtil.normalize(ipRaw) == null");
    }

    @Test
    void h08ConfigHotReloadReadsUpdatedStringValues(@TempDir Path dir) throws Exception {
        Path cfg = dir.resolve("config.json");
        UniLoginConfig def = UniLoginConfig.defaults();
        Files.writeString(cfg, def.toPrettyJson(), StandardCharsets.UTF_8);
        UniLoginConfig.LoadResult r1 = UniLoginConfig.load(cfg, null, false);
        assertEquals("en_us", r1.config.language.defaultLocale);
        assertEquals("title", r1.config.protocol.chatReminderDisplay);

        String updated = def.toPrettyJson()
                .replace("\"defaultLocale\": \"en_us\"", "\"defaultLocale\": \"zh_cn\"")
                .replace("\"chatReminderDisplay\": \"title\"", "\"chatReminderDisplay\": \"chat\"");
        Files.writeString(cfg, updated, StandardCharsets.UTF_8);

        UniLoginConfig.LoadResult r2 = UniLoginConfig.load(cfg, r1.config, true);
        assertFalse(r2.fatal);
        assertEquals("zh_cn", r2.config.language.defaultLocale, "H-08: Builder.str must read new JSON on reload");
        assertEquals("chat", r2.config.protocol.chatReminderDisplay, "H-08: Builder.str must read new JSON on reload");
    }

    @Test
    void m01ProtectionManagerSnapshotsVitalsHonorsFlagsAndClearsMobTargets() throws Exception {
        String pm = src("src/main/java/io/github/codfish789/unilogin/fabric/ProtectionManager.java");
        assertTrue(pm.contains("snapshotVitals("), "M-01: pre-lock vitals snapshotted");
        assertTrue(pm.contains("s.savedFoodLevel") && pm.contains("s.savedSaturation")
                && pm.contains("s.savedAir") && pm.contains("s.savedFireTicks"), "M-01: clamps to pre-lock snapshot");
        assertTrue(pm.contains("damageImmunityEnabled()") && pm.contains("hungerLockEnabled()")
                && pm.contains("oxygenLockEnabled()") && pm.contains("mobTargetImmunityEnabled()")
                && pm.contains("blindnessEnabled()"), "M-01: all protection config flags honored");
        assertTrue(pm.contains("clearMobTargetsForLocked("), "M-01: mob target clear implemented");
        String mixins = src("src/main/resources/unilogin.mixins.json");
        assertTrue(mixins.contains("\"MobEntityMixin\""), "M-01: MobEntityMixin registered");
    }

    @Test
    void m02NoSyncDbOrBcryptOnMainThreadInAdminAndLogoutPaths() throws Exception {
        String cmds = src("src/main/java/io/github/codfish789/unilogin/fabric/FabricCommands.java");
        int reg = cmds.indexOf("private static int adminRegister(");
        int regPool = cmds.indexOf("s.authPool.execute(", reg);
        assertFalse(cmds.substring(reg, regPool).contains("PasswordHasher.hash"),
                "M-02: adminRegister must run PasswordHasher.hash inside authPool");
        String srv = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        int onPrep = srv.indexOf("private void onPrepared(");
        int finPrep = srv.indexOf("private void finishPrepared(", onPrep);
        assertFalse(srv.substring(onPrep, finPrep).contains("db.findIpBanUntil"),
                "M-02: onPrepared must not query db.findIpBanUntil on main thread");
        int relock = srv.indexOf("private void relockAfterLogout(");
        int detForm = srv.indexOf("private int determineForm(", relock);
        String relockBody = srv.substring(relock, detForm);
        assertTrue(relockBody.indexOf("determineForm(sess)") < relockBody.indexOf("server.execute(() -> {"),
                "M-02: relockAfterLogout must call determineForm off-thread before server.execute");
    }

    @Test
    void m03AndL05ClientLoginAllowsUpTo128Utf8BytesAndFallbackHasPercent() throws Exception {
        String state = src("src/main/java/io/github/codfish789/unilogin/fabric/client/ClientAuthState.java");
        assertFalse(state.contains("^[A-Za-z0-9_.\\\\-!@#^&*+=?]+$"), "L-05: fallback regex must include %");
        assertTrue(state.contains("^[A-Za-z0-9_.\\\\-!@#%^&*+=?]+$"), "L-05: fallback regex includes %");
        int loginIdx = state.indexOf("if (action == ProtocolConstants.ACTION_LOGIN) {");
        int elseIdx = state.indexOf("} else {", loginIdx);
        String loginBranch = state.substring(loginIdx, elseIdx);
        assertTrue(loginBranch.contains("getBytes(StandardCharsets.UTF_8).length > 128"),
                "M-03: ACTION_LOGIN validates UTF-8 byte length <= 128");
        assertFalse(loginBranch.contains("maxLen"), "M-03: ACTION_LOGIN must not enforce register maxLen");
    }

    @Test
    void m04RememberPasswordLifecycleAnd64KiBCap(@TempDir Path dir) throws Exception {
        Path cfg = dir.resolve("client.json");
        // Write > 64 KiB file and ensure ClientConfig ignores it gracefully.
        byte[] huge = new byte[70_000];
        java.util.Arrays.fill(huge, (byte) ' ');
        Files.write(cfg, huge);

        Class<?> cc = Class.forName("io.github.codfish789.unilogin.fabric.client.ClientConfig");
        Field override = cc.getDeclaredField("fileOverride");
        override.setAccessible(true);
        Method load = cc.getDeclaredMethod("load");
        load.setAccessible(true);
        Method lastMode = cc.getDeclaredMethod("lastUiMode");
        lastMode.setAccessible(true);
        Path prev = (Path) override.get(null);
        try {
            override.set(null, cfg);
            load.invoke(null);
            assertNull(lastMode.invoke(null), "M-04: oversized client.json must be rejected");
        } finally {
            override.set(null, prev);
        }

        // Verify ClientConfigFile does not perform post-move setPosixFilePermissions on target.
        String ccf = src("src/main/java/io/github/codfish789/unilogin/core/client/ClientConfigFile.java");
        assertTrue(ccf.contains("toRealPath()"), "M-04: validates parent via toRealPath");
        assertFalse(ccf.contains("Files.setPosixFilePermissions(abs,"), "M-04: no post-move chmod on abs");
        String state = src("src/main/java/io/github/codfish789/unilogin/fabric/client/ClientAuthState.java");
        assertTrue(state.contains("suppressRememberAutofill = true;"), "M-04: REAUTH/logout suppresses autofill");
        assertTrue(state.contains("onOutgoingChatCommand("), "M-04: outgoing command hook wired");
    }

    private static UniLoginConfig tempDatabaseConfig(Path dir, String type, Path dbFile) throws Exception {
        JsonObject root = new JsonObject();
        root.addProperty("configVersion", 1);
        JsonObject storage = new JsonObject();
        storage.addProperty("type", type);
        JsonObject backend = new JsonObject();
        String file = dbFile.toAbsolutePath().toString().replace('\\', '/');
        backend.addProperty("file", file);
        storage.add(type.toLowerCase(java.util.Locale.ROOT), backend);
        root.add("storage", storage);
        Path cfgFile = dir.resolve("config.json");
        Files.write(cfgFile, root.toString().getBytes(StandardCharsets.UTF_8));
        UniLoginConfig.LoadResult loaded = UniLoginConfig.load(cfgFile, null, false);
        assertFalse(loaded.fatal);
        UniLoginConfig.Storage selected = loaded.config.storage;
        assertEquals(type, selected.type);
        assertEquals(file, "H2".equals(type) ? selected.h2File : selected.sqliteFile);
        return loaded.config;
    }

    @Test
    void m06H2FallsBackFromSaToEmptyCredentials(@TempDir Path dir) throws Exception {
        // Pre-create an H2 DB with empty user/password (legacy UniLogin DB)
        Path h2Base = dir.resolve("legacy-h2");
        String url = "jdbc:h2:file:" + h2Base.toAbsolutePath().toString().replace('\\', '/');
        try (Connection c = DriverManager.getConnection(url, "", "")) {
            assertNotNull(c);
        }
        // Now open via UniLogin Database (which tries "sa"/"" first and must fall back to ""/"" on SQLState 28000).
        UniLoginConfig cfg = tempDatabaseConfig(dir, "H2", h2Base);
        Database db = new Database(cfg.storage, msg -> {}, msg -> {});
        try {
            db.init();
            assertTrue(db.isReady(), "M-06: H2 must fall back to empty credentials for legacy DBs");
        } finally {
            db.shutdown();
        }
    }

    @Test
    void m07PasswordPolicyAllowsTighteningWhileRejectingLoosening() {
        assertTrue(PasswordPolicy.isValidWhitelistRegex("^[A-Za-z0-9]+$"));
        assertTrue(PasswordPolicy.isValidWhitelistRegex("^[a-z0-9_]+$"));
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^[A-Za-z0-9 ]+$"));
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^[A-Za-z0-9$]+$"));
        assertFalse(PasswordPolicy.isValidWhitelistRegex("^.+$"));
    }

    @Test
    void m08FloatingTicksLogRedactionAndFakePlayerExemption() throws Exception {
        String mixin = src("src/main/java/io/github/codfish789/unilogin/fabric/mixin/ServerPlayNetworkHandlerMixin.java");
        assertTrue(mixin.contains("this.floatingTicks = 0;") && mixin.contains("this.vehicleFloatingTicks = 0;"),
                "M-08: floatingTicks reset while locked");

        LogRedactionFilter filter = LogRedactionFilter.instance();
        LogRedactionFilter.updateAliases(Map.of("login", "signin", "changepassword", "passwd"));
        assertEquals(Filter.Result.DENY, filter.filter(Log4jLogEvent.newBuilder()
                .setLevel(Level.INFO)
                .setMessage(new SimpleMessage("Player issued server command: /login SuperSecret123"))
                .build()));
        assertEquals(Filter.Result.DENY, filter.filter(Log4jLogEvent.newBuilder()
                .setLevel(Level.INFO)
                .setMessage(new SimpleMessage("Player issued server command: /signin SuperSecret123"))
                .build()));
        assertEquals(Filter.Result.DENY, filter.filter(Log4jLogEvent.newBuilder()
                .setLevel(Level.INFO)
                .setMessage(new SimpleMessage("Player issued server command: /passwd OldPass1 NewPass2"))
                .build()));
        assertEquals(Filter.Result.DENY, filter.filter(Log4jLogEvent.newBuilder()
                .setLevel(Level.INFO)
                .setMessage(new SimpleMessage("Player issued server command: /unilogin register Steve Secret99"))
                .build()));
        assertEquals(Filter.Result.NEUTRAL, filter.filter(Log4jLogEvent.newBuilder()
                .setLevel(Level.INFO)
                .setMessage(new SimpleMessage("Player issued server command: /help"))
                .build()));
        assertEquals(Filter.Result.NEUTRAL, filter.filter(Log4jLogEvent.newBuilder()
                .setLevel(Level.INFO)
                .setMessage(new SimpleMessage("Player issued server command: /login"))
                .build()));

        String srv = src("src/main/java/io/github/codfish789/unilogin/fabric/UniLoginServer.java");
        assertTrue(srv.contains("isFakePlayer(player)"), "M-08: FakePlayer exemption present in onJoin");
        String cmds = src("src/main/java/io/github/codfish789/unilogin/fabric/FabricCommands.java");
        assertTrue(cmds.contains("if (s == null || s.i18n == null) {\n            return 0;"),
                "M-08: usage() null-checks server/i18n");
    }

    @Test
    void m10DatabaseAtomicityInnoDbMetaAndOrphanPurge(@TempDir Path dir) throws Exception {
        String dbSrc = src("src/main/java/io/github/codfish789/unilogin/core/db/Database.java");
        assertTrue(dbSrc.contains("ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin"),
                "M-10: MySQL/MariaDB meta table specifies InnoDB utf8mb4_bin");
        int insIdx = dbSrc.indexOf("public PendingRestore insertPendingRestoreIfAbsent(");
        String insBody = dbSrc.substring(insIdx, dbSrc.indexOf("public PendingRestore backfillPendingRestoreAccount(", insIdx));
        assertTrue(insBody.contains("PRAGMA synchronous = FULL") && insBody.contains("return write(() -> {"),
                "M-10: PRAGMA synchronous FULL + INSERT + restore inside single write() callable");

        // Functional test: purge cleans stale orphan pending_restore even when 0 accounts qualify for purge.
        UniLoginConfig cfg = tempDatabaseConfig(dir, "SQLITE", dir.resolve("test.db"));
        Database db = new Database(cfg.storage, msg -> {}, msg -> {});
        try {
            db.init();
            long now = System.currentTimeMillis();
            long staleTs = now - 40L * 86_400_000L;
            db.insertPendingRestoreIfAbsent(new Database.PendingRestore(
                    "orphan-player-key", null, "minecraft:overworld",
                    0.5, 64.0, 0.5, 0f, 0f, null, null, null, staleTs, staleTs));
            Database.PurgeResult pr = db.purge(30, now, java.util.Set.of());
            assertTrue(pr.complete);
            assertEquals(0, pr.accountsDeleted);
            assertEquals(1, pr.restoresDeleted, "M-10: purge must clean stale orphan pending_restore rows");
            assertNull(db.findPendingRestore("orphan-player-key"));
        } finally {
            db.shutdown();
        }
    }
}
