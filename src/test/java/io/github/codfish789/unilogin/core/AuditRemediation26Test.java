package io.github.codfish789.unilogin.core;

import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.util.CommandLogRedactor;
import io.github.codfish789.unilogin.core.util.Log4jCommandFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end verification tests for the 26.4.1 audit remediation checklist (C-01..LOW-6).
 * Covers pure runtime behavior for {@link CommandLogRedactor}/{@link Log4jCommandFilter} plus
 * loader-aware wiring pins across Forge, NeoForge, and Fabric.
 */
class AuditRemediation26Test {
    private static String loaderPkg() {
        for (String pkg : new String[]{"forge", "neoforge", "fabric"}) {
            if (Files.exists(Path.of("src/main/java/io/github/codfish789/unilogin/" + pkg + "/UniLoginServer.java"))) {
                return pkg;
            }
        }
        throw new IllegalStateException("Cannot detect loader package");
    }

    private static String commandsClass(String pkg) {
        return switch (pkg) {
            case "forge" -> "ForgeCommands.java";
            case "neoforge" -> "NeoForgeCommands.java";
            case "fabric" -> "FabricCommands.java";
            default -> throw new IllegalStateException("Unknown loader: " + pkg);
        };
    }

    private static String read(String rel) throws Exception {
        return Files.readString(Path.of(rel), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    // ------------------------------------------------------------------ M-08 redactor unit tests

    @Test
    void commandLogRedactorRedactsBuiltInAndCustomAliasSecretsWhileAllowingBenignLines(@TempDir Path tmp) throws Exception {
        Path f = tmp.resolve("redactor-config.json");
        Files.writeString(f,
                "{\"configVersion\":1,\"commands\":{\"aliases\":{\"login\":\"signin\",\"register\":\"signup\","
                        + "\"changepassword\":\"chpw\",\"unregister\":\"unreg\",\"unilogin\":\"uladmin\"}}}",
                StandardCharsets.UTF_8);
        UniLoginConfig.Commands cfg = UniLoginConfig.load(f, null, false).config.commands;
        CommandLogRedactor.RuleSet rules = CommandLogRedactor.fromConfig(cfg);

        assertTrue(CommandLogRedactor.containsSensitiveArguments("Player issued server command: /login MySecret123", rules));
        assertTrue(CommandLogRedactor.containsSensitiveArguments("Command exception: /signin TopSecret!9", rules));
        assertTrue(CommandLogRedactor.containsSensitiveArguments("register Pass1234 Pass1234", rules));
        assertTrue(CommandLogRedactor.containsSensitiveArguments("Player issued server command: /signup Pass1234 Pass1234", rules));
        assertTrue(CommandLogRedactor.containsSensitiveArguments("Command exception: /chpw OldPass1 NewPass2", rules));
        assertTrue(CommandLogRedactor.containsSensitiveArguments("Command exception: /unreg OldPass1", rules));
        assertTrue(CommandLogRedactor.containsSensitiveArguments("Admin issued server command: /unilogin register Steve TempPass1!", rules));
        assertTrue(CommandLogRedactor.containsSensitiveArguments("Admin issued server command: /uladmin changepassword Steve TempPass2!", rules));

        assertEquals("Player issued server command: /login <redacted>",
                CommandLogRedactor.redact("Player issued server command: /login MySecret123", rules));
        assertEquals("Admin issued server command: /uladmin register Steve <redacted>",
                CommandLogRedactor.redact("Admin issued server command: /uladmin register Steve TempPass1!", rules));

        // Harmless commands & ordinary prose must NOT be falsely flagged.
        assertFalse(CommandLogRedactor.containsSensitiveArguments("Player issued server command: /login gui", rules));
        assertFalse(CommandLogRedactor.containsSensitiveArguments("Player issued server command: /signin GUI", rules));
        assertFalse(CommandLogRedactor.containsSensitiveArguments("Please login to continue playing on the server.", rules));
        assertFalse(CommandLogRedactor.containsSensitiveArguments("Player issued server command: /unilogin info Steve", rules));
        assertFalse(CommandLogRedactor.containsSensitiveArguments("Player issued server command: /logout", rules));

        assertDoesNotThrow(() -> Log4jCommandFilter.installOrUpdate(cfg));
    }

    // ------------------------------------------------------------------ Critical & High audit pins

    @Test
    void c01AdminPermissionEnforcedUniformlyAndActorUsesTextName() throws Exception {
        String pkg = loaderPkg();
        String cmds = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/" + commandsClass(pkg));
        int isAdminStart = cmds.indexOf("private static boolean isAdmin(");
        assertTrue(isAdminStart > 0, "isAdmin helper exists");
        int isAdminEnd = cmds.indexOf("\n    }", isAdminStart);
        String isAdmin = cmds.substring(isAdminStart, isAdminEnd);
        assertFalse(isAdmin.contains("if (player == null) return true;"),
                "C-01: non-player sources must NOT unconditionally bypass admin permission checks");
        assertFalse(isAdmin.contains("player.permissions()"),
                "C-01: must NOT bypass CommandSourceStack.permissions() via player.permissions() fallback");
        assertTrue(isAdmin.contains("source.permissions().hasPermission("),
                "C-01: must enforce source.permissions().hasPermission(required) uniformly");

        int actorStart = cmds.indexOf("private static final class Actor {");
        assertTrue(actorStart > 0, "Actor class exists");
        int actorEnd = cmds.indexOf("\n    }", actorStart + 40);
        String actor = cmds.substring(actorStart, cmds.indexOf("\n    private static ", actorStart));
        assertTrue(actor.contains("source.getTextName()"),
                "C-01: non-player audit actor name must derive from source.getTextName()");
        assertFalse(actor.contains("this.name = \"CONSOLE\";"),
                "C-01: must not hardcode CONSOLE for all non-player sources");
    }

    @Test
    void c03InventoryBackupPreservesAndRestoresAllEquipmentSlots() throws Exception {
        String pkg = loaderPkg();
        String srv = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/UniLoginServer.java");
        int ser = srv.indexOf("private static byte[] serializeInventory(");
        assertTrue(ser > 0, "serializeInventory exists");
        String serBody = srv.substring(ser, srv.indexOf("\n    }", ser) + 6);
        assertTrue(serBody.contains("EntityEquipment") && serBody.contains("EquipmentSlot.values()"),
                "C-03: serializeInventory must capture all equipment slots (armor/offhand/body/saddle)");
        assertTrue(serBody.contains("\"equipment\""), "C-03: serialized NBT writes \"equipment\" tag");

        int restore = srv.indexOf("private void beginRestoreBeforeAuth(");
        assertTrue(restore > 0, "beginRestoreBeforeAuth exists");
        String restoreBody = srv.substring(restore, srv.indexOf("private void finalizeAuthSuccess(", restore));
        assertTrue(restoreBody.contains("\"equipment\"") && restoreBody.contains("player.setItemSlot("),
                "C-03: beginRestoreBeforeAuth must restore saved equipment slots via player.setItemSlot");
    }

    @Test
    void h01SignedChatSuppressedBeforeIndexAdvanceAndCommandsInterceptedAfterLastSeen() throws Exception {
        String pkg = loaderPkg();
        String mixin = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/mixin/ServerPlayNetworkHandlerMixin.java");
        assertTrue(mixin.contains("@Inject(method = \"sendPlayerChatMessage\", at = @At(\"HEAD\"), cancellable = true)"),
                "H-01: must suppress player chat at sendPlayerChatMessage HEAD before nextChatIndex++");
        int signed = mixin.indexOf("@Inject(method = \"performSignedChatCommand\"");
        assertTrue(signed >= 0, "H-01: signed command guard is registered");
        String guard = mixin.substring(signed, mixin.indexOf("private void unilogin$onSignedCommandExecution", signed));
        assertTrue(guard.contains("@At(value = \"INVOKE\"") && guard.contains("cancellable = true")
                        && guard.contains("Lnet/minecraft/commands/Commands;performCommand(Lnet/minecraft/commands/CommandSourceStack;Lnet/minecraft/commands/ParseBox$Result;Ljava/lang/String;)V"),
                "H-01: only block dispatch after vanilla consumes last-seen updates and signed arguments");
        assertFalse(mixin.contains("@Inject(method = \"performSignedChatCommand\", at = @At(\"HEAD\")"),
                "H-01: cancelling at method entry would skip signed arguments");
        assertFalse(mixin.contains("@Inject(method = \"handleSignedChatCommand\""),
                "H-01: must not cancel handleSignedChatCommand before LastSeenMessages update");

        String filter = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/LockedPacketFilter.java");
        assertFalse(filter.contains("ClientboundPlayerChatPacket.class"),
                "H-01: LockedPacketFilter must not drop ClientboundPlayerChatPacket post-state");
    }

    @Test
    void h02ForceLoginValidatesTokenAndUsesUnifiedRestoreAndFinalizePipeline() throws Exception {
        String pkg = loaderPkg();
        String cmds = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/" + commandsClass(pkg));
        int fl = cmds.indexOf("private static int adminForceLogin(");
        assertTrue(fl > 0, "adminForceLogin exists");
        String flBody = cmds.substring(fl, cmds.indexOf("private static int adminBindUuid(", fl));
        assertTrue(flBody.contains("fs.attemptToken != token") || flBody.contains("fs.attemptToken == token"),
                "H-02: adminForceLogin callback must verify attemptToken");
        assertTrue(flBody.contains("fs.account = flr.account;"),
                "H-02: adminForceLogin must populate fs.account");
        assertTrue(flBody.contains("s.completeForceLogin(fs, online, flr.account"),
                "H-02: adminForceLogin must delegate through UniLoginServer.completeForceLogin");

        String srv = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/UniLoginServer.java");
        int cfl = srv.indexOf("void completeForceLogin(");
        assertTrue(cfl > 0, "UniLoginServer.completeForceLogin exists");
        String cflBody = srv.substring(cfl, srv.indexOf("\n    }", cfl) + 6);
        assertTrue(cflBody.contains("AUTH_METHOD_FORCE_LOGIN") && cflBody.contains("beginRestoreBeforeAuth("),
                "H-02: completeForceLogin must restore state/metadata/title via beginRestoreBeforeAuth");
    }

    @Test
    void h03IpSessionAutoLoginAndH05FailClosedNonIp() throws Exception {
        String pkg = loaderPkg();
        String srv = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/UniLoginServer.java");
        assertTrue(srv.contains("IpUtil.isConfirmedClientIp("),
                "H-05: onJoin must fail closed for non-IP strings via IpUtil.isConfirmedClientIp");
        int res = srv.indexOf("private Resolution resolve(");
        assertTrue(res > 0, "resolve() exists");
        int off = srv.indexOf("if (s.offlineArrival) {", res);
        assertTrue(off > res, "offlineArrival branch exists");
        String offBlock = srv.substring(off, srv.indexOf("return r;", off));
        assertTrue(offBlock.contains("s.ipSessionAllowed") && offBlock.contains("byName.sessionIp")
                        && offBlock.contains("byName.sessionExpireTime > now")
                        && offBlock.contains("r.kind = R_AUTO;") && offBlock.contains("r.ipSessionRenew = true;"),
                "H-03: valid IP-session offline arrivals must resolve to R_AUTO with ipSessionRenew=true");
    }

    @Test
    void h06PreJoinLockAndH07GuardedResyncBounds() throws Exception {
        String pkg = loaderPkg();
        String srv = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/UniLoginServer.java");
        int join = srv.indexOf("public void onJoin(ServerPlayer player)");
        int prep = srv.indexOf("private void onPrepared(", join);
        String joinBody = srv.substring(join, prep);
        assertFalse(joinBody.contains("hideOtherPlayersInList(player);"));
        assertFalse(joinBody.contains("clearScoreboardTeamBossBarForLocked(player);"));
        int relock = srv.indexOf("private void relockAfterLogout(");
        assertTrue(relock > 0);
        String body = srv.substring(relock, srv.indexOf("\n    }", relock));
        assertTrue(body.contains("hideOtherPlayersInList(player);"));
        assertTrue(body.contains("clearScoreboardTeamBossBarForLocked(player);"));
        if (!"fabric".equals(pkg)) {
            String pmMixin = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/mixin/PlayerManagerMixin.java");
            assertTrue(pmMixin.contains("updateEntireScoreboard") && pmMixin.contains("onPreJoinLock(player)"),
                    "H-06: Forge/NeoForge PlayerManagerMixin must register pre-join lock before updateEntireScoreboard");
        }

        String netMixin = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/mixin/ServerPlayNetworkHandlerMixin.java");
        assertTrue(netMixin.contains("packet instanceof ServerboundMovePlayerPacket")
                        && netMixin.contains("IsolationSecurityPolicy.isLockedC2SGuarded("),
                "H-07: shouldHandleMessage must allow movement and guarded interaction/container packets");
        int rb = srv.indexOf("public void resyncBlock(ServerPlayer player, BlockPos pos)");
        assertTrue(rb > 0, "resyncBlock exists");
        String rbBody = srv.substring(rb, srv.indexOf("public void resyncInventory(", rb));
        assertTrue((rbBody.contains("16.0 * 16.0") || rbBody.contains("256.0")) && rbBody.contains("hasChunkAt(pos)"),
                "H-07: resyncBlock must enforce reach <= 16 blocks and hasChunkAt(pos)");
    }

    @Test
    void m01VitalsCaptureAndProtectionFlagsAndM02AsyncDb() throws Exception {
        String pkg = loaderPkg();
        String sess = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/AuthSession.java");
        for (String field : new String[]{"savedFoodLevel", "savedSaturationLevel", "savedAirSupply", "savedFireTicks", "appliedBlindness"}) {
            assertTrue(sess.contains(field), "M-01: AuthSession missing field " + field);
        }
        String pm = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/ProtectionManager.java");
        for (String flag : new String[]{"damageImmunity", "hungerLock", "oxygenLock", "mobTargetImmunity", "blindnessEnabled"}) {
            assertTrue(pm.contains(flag), "M-01: ProtectionManager must enforce config.protection." + flag);
        }
        assertTrue(pm.contains("setFoodLevel(s.savedFoodLevel)"),
                "M-01: hungerLock must clamp to captured value instead of refilling to 20");
        assertTrue(pm.contains("p.level().getMinY() + 1"),
                "LOW-1: safeAnchorY floor must use p.level().getMinY() + 1");

        String srv = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/UniLoginServer.java");
        assertTrue(srv.contains("recordNotRegisteredIpFailureOffThread("),
                "M-02: unregistered IP failure recording must run off-thread");
        int onJoin = srv.indexOf("public void onJoin(ServerPlayer player)");
        int authExec = srv.indexOf("authPool.execute(", onJoin);
        int findBan = srv.indexOf("findIpBanUntil(", onJoin);
        assertTrue(authExec > onJoin && findBan > authExec,
                "M-02: findIpBanUntil in onJoin must run inside authPool.execute");

        String cmds = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/" + commandsClass(pkg));
        assertTrue(cmds.contains("s.authPool.execute("),
                "M-02: admin commands must execute DB/BCrypt work on s.authPool");
    }

    @Test
    void m03ClientLoginLengthAndPercentM04ClientMixinM08FakePlayerM11ParityAndPackaging() throws Exception {
        String pkg = loaderPkg();
        String state = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/client/ClientAuthState.java");
        assertTrue(state.contains("!@#%^&*"),
                "M-03: fallback whitelistRegex must include %");
        assertTrue(state.contains("password.getBytes(StandardCharsets.UTF_8).length > 128"),
                "M-03: ACTION_LOGIN must validate structural UTF-8 byte cap <= 128 rather than new-password maxLen");
        if ("fabric".equals(pkg)) {
            assertTrue(state.contains("ServerKeyNormalizer.normalize(data.ip)"),
                    "LOW-4: Fabric currentServerKey must normalize via ServerKeyNormalizer");
        } else {
            String clientCfg = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/client/ClientConfig.java");
            assertTrue(clientCfg.contains("FMLPaths.CONFIGDIR.get()"),
                    "LOW-4: Forge/NeoForge ClientConfig must use FMLPaths.CONFIGDIR");
        }

        String clientMixinsJson = read("src/main/resources/unilogin.client.mixins.json");
        assertTrue(clientMixinsJson.contains("ClientPacketListenerMixin"),
                "M-04: ClientPacketListenerMixin registered in unilogin.client.mixins.json");
        String cplMixin = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/client/mixin/ClientPacketListenerMixin.java");
        assertTrue(cplMixin.contains("method = \"sendCommand\"") && cplMixin.contains("ClientAuthState.onLocalAuthCommand(command)"),
                "M-04: ClientPacketListenerMixin hooks sendCommand -> onLocalAuthCommand");

        String srv = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/UniLoginServer.java");
        assertTrue(srv.contains("Log4jCommandFilter.installOrUpdate("), "M-08: Log4jCommandFilter installed/updated");
        assertTrue(srv.contains("isFakePlayer(player)"), "M-08: FakePlayer exemption in onJoin");
        assertTrue(srv.contains("sessions.values()"), "LOW-2: Netty duplicate checks inspect thread-safe sessions.values()");

        String commonMixin = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/mixin/ServerCommonPacketListenerMixin.java");
        assertFalse(commonMixin.contains("denyCookieResponse"), "LOW-3: no contradictory cookie response blocker");
        String cfgMixin = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/mixin/ServerConfigurationPacketListenerMixin.java");
        assertTrue(cfgMixin.contains("ensureRunningOnSameThread") && cfgMixin.contains("Shift.AFTER"),
                "LOW-2: ServerConfigurationPacketListenerMixin injects AFTER ensureRunningOnSameThread");
        String screen = read("src/main/java/io/github/codfish789/unilogin/" + pkg + "/client/LoginScreen.java");
        assertFalse(screen.contains("KEY_SPACE"), "LOW-6: unused KEY_SPACE removed");

        if ("forge".equals(pkg)) {
            String mod = read("src/main/java/io/github/codfish789/unilogin/forge/UniLoginForge.java");
            assertTrue(mod.contains("LivingAttackEvent"), "M-11: Forge uses LivingAttackEvent");
            assertFalse(mod.contains("LivingDamageEvent"), "M-11: Forge no longer uses LivingDamageEvent");
            String props = read("gradle.properties");
            assertTrue(props.contains("[26.4.1,27.1)"), "H-15: Forge version range fixed");
            assertFalse(props.contains("[26.4.1,27.1,)"), "H-15: stray comma in Forge version range removed");
        } else if ("fabric".equals(pkg)) {
            String serverMixinsJson = read("src/main/resources/unilogin.mixins.json");
            assertTrue(serverMixinsJson.contains("MobTargetMixin"), "M-11: Fabric registers MobTargetMixin");
        }

        // H-13 / H-15 build & license compliance checks
        assertTrue(Files.exists(Path.of("THIRD_PARTY_NOTICES.md")), "H-15: THIRD_PARTY_NOTICES.md present");
        String gradle = read("build.gradle");
        for (String reloc : new String[]{"org.h2", "com.mysql", "org.mariadb", "org.postgresql", "com.zaxxer.hikari", "at.favre"}) {
            assertTrue(gradle.contains("relocate '" + reloc + "'"), "H-13: build.gradle relocates " + reloc);
        }
        assertFalse(gradle.contains("relocate 'org.sqlite'"), "H-13: org.sqlite stays un-relocated for JNI NativeDB");
        assertTrue(gradle.contains("META-INF/services/java.sql.Driver"), "H-13: java.sql.Driver service file excluded");
        assertTrue(gradle.contains("THIRD_PARTY_NOTICES.md"), "H-15: THIRD_PARTY_NOTICES.md packaged into Universal Jar");
    }
}
