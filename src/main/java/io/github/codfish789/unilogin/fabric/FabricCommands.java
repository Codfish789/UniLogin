package io.github.codfish789.unilogin.fabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.AuthState;
import io.github.codfish789.unilogin.api.LogoutReason;
import io.github.codfish789.unilogin.api.event.UniLoginAuthSuccessEvent;
import io.github.codfish789.unilogin.api.event.UniLoginLogoutEvent;
import io.github.codfish789.unilogin.api.event.UniLoginPreAuthEvent;
import io.github.codfish789.unilogin.api.event.UniLoginRegisterEvent;
import io.github.codfish789.unilogin.api.AuthMethod;
import io.github.codfish789.unilogin.api.RegistrationTrigger;
import io.github.codfish789.unilogin.core.api.ApiRuntime;
import io.github.codfish789.unilogin.core.config.UniLoginConfig;
import io.github.codfish789.unilogin.core.db.Database;
import io.github.codfish789.unilogin.core.i18n.I18n;
import io.github.codfish789.unilogin.core.protocol.ProtocolConstants;
import io.github.codfish789.unilogin.core.protocol.ResultCode;
import io.github.codfish789.unilogin.core.security.PasswordHasher;
import io.github.codfish789.unilogin.core.security.PasswordPolicy;
import io.github.codfish789.unilogin.core.util.IpUtil;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;

/**
 * Brigadier commands for UniLogin: /login, /register, /logout, /changepassword, /unregister and the
 * admin /unilogin command group. Chat command arguments arrive as a single greedy string so that
 * all whitelisted password symbols are accepted; tokens are split on single spaces exactly as the
 * contract specifies. Passwords are never echoed or logged.
 */
final class FabricCommands {

    /** 1.16.5 ServerCommandSource.getPlayer() declares Checked CommandSyntaxException; console has none. */
    private static ServerPlayerEntity playerOrNull(ServerCommandSource source) {
        if (source == null) {
            return null;
        }
        try {
            return source.getPlayer();
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return null;
        }
    }

    private FabricCommands() {
    }

    private static UniLoginServer srv() {
        return UniLoginServer.peek();
    }

    /**
     * task-81 P2: CommandRegistrationCallback runs before onServerStarting, when
     * UniLoginServer.peek()/config is still null, so configured aliases were skipped. Re-run the
     * alias registration once the server has started and the config/server are available; existing
     * roots are not overwritten (idempotent) and reload alias refresh keeps working as before.
     */
    static void registerConfiguredAliases(net.minecraft.server.MinecraftServer ms) {
        try {
            UniLoginServer s = srv();
            if (s == null || s.config == null || ms == null) {
                return;
            }
            CommandDispatcher<ServerCommandSource> dispatcher = ms.getCommandManager().getDispatcher();
            boolean added = false;
            for (String cmd : new String[]{"login", "register", "changepassword", "logout", "unregister", "unilogin"}) {
                String alias = s.config.commands.aliases.get(cmd);
                if (alias == null || alias.isEmpty()) {
                    continue;
                }
                if (dispatcher.getRoot().getChild(alias) == null) {
                    dispatcher.register(buildAlias(alias, cmd));
                    added = true;
                }
            }
            if (added) {
                UniLoginFabric.LOGGER.info("[UniLogin] registered configured command aliases after server start");
            }
        } catch (Throwable t) {
            UniLoginFabric.LOGGER.warn("[UniLogin] command alias registration after start failed ({}); aliases may require a restart",
                    t.getClass().getSimpleName());
        }
    }

    static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        registerRoots(dispatcher, "login", "login");
        registerRoots(dispatcher, "register", "register");
        registerRoots(dispatcher, "logout", "logout");
        registerRoots(dispatcher, "changepassword", "changepassword");
        registerRoots(dispatcher, "unregister", "unregister");
        registerRoots(dispatcher, "unilogin", "admin");
        // Aliases from configuration (defaults: l, reg, cp, ul).
        UniLoginServer s = srv();
        if (s != null) {
            for (String cmd : new String[]{"login", "register", "changepassword", "logout", "unregister", "unilogin"}) {
                String alias = s.config.commands.aliases.get(cmd);
                if (alias != null && !alias.isEmpty()) {
                    dispatcher.register(buildAlias(alias, cmd));
                }
            }
        }
    }

    private static void registerRoots(CommandDispatcher<ServerCommandSource> dispatcher, String root, String kind) {
        LiteralArgumentBuilder<ServerCommandSource> literal = CommandManager.literal(root);
        switch (kind) {
            case "login":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.login"));
                literal.then(CommandManager.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> handleLogin(ctx, StringArgumentType.getString(ctx, "args"))));
                break;
            case "register":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.register"));
                literal.then(CommandManager.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> handleRegister(ctx, StringArgumentType.getString(ctx, "args"))));
                break;
            case "logout":
                literal.executes(ctx -> handleLogout(ctx));
                break;
            case "changepassword":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.changepassword"));
                literal.then(CommandManager.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> handleChangePassword(ctx, StringArgumentType.getString(ctx, "args"))));
                break;
            case "unregister":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.unregister"));
                literal.then(CommandManager.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> handleUnregister(ctx, StringArgumentType.getString(ctx, "args"))));
                break;
            case "admin":
            default:
                literal.executes(ctx -> handleAdmin(ctx, ""));
                literal.then(CommandManager.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> handleAdmin(ctx, StringArgumentType.getString(ctx, "args"))));
                break;
        }
        dispatcher.register(literal);
    }

    static LiteralArgumentBuilder<ServerCommandSource> buildAlias(String alias, String target) {
        LiteralArgumentBuilder<ServerCommandSource> literal = CommandManager.literal(alias);
        switch (target) {
            case "login":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.login"));
                literal.then(CommandManager.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> handleLogin(ctx, StringArgumentType.getString(ctx, "args"))));
                break;
            case "register":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.register"));
                literal.then(CommandManager.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> handleRegister(ctx, StringArgumentType.getString(ctx, "args"))));
                break;
            case "changepassword":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.changepassword"));
                literal.then(CommandManager.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> handleChangePassword(ctx, StringArgumentType.getString(ctx, "args"))));
                break;
            case "logout":
                literal.executes(ctx -> handleLogout(ctx));
                break;
            case "unregister":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.unregister"));
                literal.then(CommandManager.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> handleUnregister(ctx, StringArgumentType.getString(ctx, "args"))));
                break;
            case "unilogin":
            default:
                literal.executes(ctx -> handleAdmin(ctx, ""));
                literal.then(CommandManager.argument("args", StringArgumentType.greedyString())
                        .executes(ctx -> handleAdmin(ctx, StringArgumentType.getString(ctx, "args"))));
                break;
        }
        return literal;
    }

    /** Best-effort runtime alias refresh after /unilogin reload. */
    static void refreshAliases(UniLoginConfig oldCfg, UniLoginConfig newCfg) {
        UniLoginServer s = srv();
        if (s == null || s.server == null) {
            return;
        }
        try {
            CommandDispatcher<ServerCommandSource> dispatcher = s.server.getCommandManager().getDispatcher();
            List<String> toRemove = new ArrayList<>();
            List<String[]> toAdd = new ArrayList<>();
            for (String cmd : new String[]{"login", "register", "changepassword", "logout", "unregister", "unilogin"}) {
                String oldA = oldCfg.commands.aliases.get(cmd);
                String newA = newCfg.commands.aliases.get(cmd);
                if (oldA == null ? newA == null : oldA.equals(newA)) {
                    continue;
                }
                if (oldA != null && !oldA.isEmpty()) {
                    toRemove.add(oldA);
                }
                if (newA != null && !newA.isEmpty()) {
                    toAdd.add(new String[]{newA, cmd});
                }
            }
            if (toRemove.isEmpty() && toAdd.isEmpty()) {
                return;
            }
            dispatcher.getRoot().getChildren().removeIf(n -> toRemove.contains(n.getName()));
            for (String[] pair : toAdd) {
                dispatcher.register(buildAlias(pair[0], pair[1]));
            }
        } catch (Throwable t) {
            UniLoginFabric.LOGGER.warn("[UniLogin] alias refresh on reload not applied ({}); command aliases may require a restart",
                    t.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------ helpers

    private static int reply(ServerCommandSource source, String key, Map<String, ?> args) {
        UniLoginServer s = srv();
        if (s == null || s.i18n == null) {
            return 0;
        }
        String loc = playerOrNull(source) != null ? s.localeFor(playerOrNull(source)) : s.i18n.defaultLocale();
        Text t = ChatFx.render(s.i18n.format(loc, key, args), s.i18n, loc);
        try {
            source.sendFeedback(t, false);
        } catch (Throwable ignored) {
            // ignore
        }
        return 1;
    }

    private static int usage(CommandContext<ServerCommandSource> ctx, String usageKey) {
        UniLoginServer s = srv();
        if (s == null || s.i18n == null) {
            return 0;
        }
        Map<String, Object> args = new LinkedHashMap<>();
        String loc = playerOrNull(ctx.getSource()) != null ? s.localeFor(playerOrNull(ctx.getSource())) : s.i18n.defaultLocale();
        args.put("usage", I18n.stripColors(s.i18n.format(loc, usageKey, io.github.codfish789.unilogin.core.util.J8.map())));
        return reply(ctx.getSource(), "unilogin.error.usage", args);
    }

    private static String[] tokens(String args) {
        if (args == null) {
            return new String[0];
        }
        String t = args.trim();
        if (t.isEmpty()) {
            return new String[0];
        }
        return t.split("\\s+");
    }

    /** Splits exactly on single spaces; multiple spaces yield empty tokens (usage error, no trimming of passwords). */
    private static String[] strictTokens(String args) {
        if (args == null || args.isEmpty()) {
            return new String[0];
        }
        return args.split(" ", -1);
    }

    private static ServerPlayerEntity requirePlayer(CommandContext<ServerCommandSource> ctx) {
        ServerPlayerEntity p = playerOrNull(ctx.getSource());
        if (p == null) {
            reply(ctx.getSource(), "unilogin.error.player_only", io.github.codfish789.unilogin.core.util.J8.map());
            return null;
        }
        return p;
    }

    private static Map<String, Object> policyArgs(UniLoginServer s) {
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("min", s.config.security.password.minLength);
        a.put("max", s.config.security.password.maxLength);
        a.put("limit", s.config.registration.maxAccountsPerIp);
        a.put("millis", 1000);
        return a;
    }

    // ------------------------------------------------------------------ player commands

    private static int handleLogin(CommandContext<ServerCommandSource> ctx, String args) {
        try {
            UniLoginServer s = srv();
            ServerPlayerEntity p = requirePlayer(ctx);
            if (p == null || s == null) {
                return 0;
            }
            if ("gui".equalsIgnoreCase(args.trim())) {
                s.cmdLoginGui(p, true);
                return 1;
            }
            if (args.isEmpty() || args.indexOf(' ') >= 0 || args.indexOf('\t') >= 0) {
                return usage(ctx, "unilogin.cmd.usage.login");
            }
            s.cmdSubmitPassword(p, ProtocolConstants.ACTION_LOGIN, args, null);
            return 1;
        } catch (Throwable ex) {
            UniLoginFabric.LOGGER.error("[UniLogin] player command 'login' failed: {}", ex.getClass().getSimpleName());
            return reply(ctx.getSource(), "unilogin.error.internal_error", io.github.codfish789.unilogin.core.util.J8.map());
        }
    }

    private static int handleRegister(CommandContext<ServerCommandSource> ctx, String args) {
        try {
            UniLoginServer s = srv();
            ServerPlayerEntity p = requirePlayer(ctx);
            if (p == null || s == null) {
                return 0;
            }
            String[] t = strictTokens(args);
            if (t.length != 2 || t[0].isEmpty() || t[1].isEmpty()) {
                return usage(ctx, "unilogin.cmd.usage.register");
            }
            s.cmdSubmitPassword(p, ProtocolConstants.ACTION_REGISTER, t[0], t[1]);
            return 1;
        } catch (Throwable ex) {
            UniLoginFabric.LOGGER.error("[UniLogin] player command 'register' failed: {}", ex.getClass().getSimpleName());
            return reply(ctx.getSource(), "unilogin.error.internal_error", io.github.codfish789.unilogin.core.util.J8.map());
        }
    }

    private static int handleLogout(CommandContext<ServerCommandSource> ctx) {
        try {
            UniLoginServer s = srv();
            ServerPlayerEntity p = requirePlayer(ctx);
            if (p == null || s == null) {
                return 0;
            }
            s.cmdLogout(p);
            return 1;
        } catch (Throwable ex) {
            UniLoginFabric.LOGGER.error("[UniLogin] player command 'logout' failed: {}", ex.getClass().getSimpleName());
            return reply(ctx.getSource(), "unilogin.error.internal_error", io.github.codfish789.unilogin.core.util.J8.map());
        }
    }

    private static int handleChangePassword(CommandContext<ServerCommandSource> ctx, String args) {
        try {
            UniLoginServer s = srv();
            ServerPlayerEntity p = requirePlayer(ctx);
            if (p == null || s == null) {
                return 0;
            }
            String[] t = strictTokens(args);
            if (t.length != 2 || t[0].isEmpty() || t[1].isEmpty()) {
                return usage(ctx, "unilogin.cmd.usage.changepassword");
            }
            s.cmdChangePassword(p, t[0], t[1]);
            return 1;
        } catch (Throwable ex) {
            UniLoginFabric.LOGGER.error("[UniLogin] player command 'changepassword' failed: {}", ex.getClass().getSimpleName());
            return reply(ctx.getSource(), "unilogin.error.internal_error", io.github.codfish789.unilogin.core.util.J8.map());
        }
    }

    private static int handleUnregister(CommandContext<ServerCommandSource> ctx, String args) {
        try {
            UniLoginServer s = srv();
            ServerPlayerEntity p = requirePlayer(ctx);
            if (p == null || s == null) {
                return 0;
            }
            String[] t = strictTokens(args);
            if (t.length != 1 || t[0].isEmpty()) {
                return usage(ctx, "unilogin.cmd.usage.unregister");
            }
            s.cmdUnregister(p, t[0]);
            return 1;
        } catch (Throwable ex) {
            UniLoginFabric.LOGGER.error("[UniLogin] player command 'unregister' failed: {}", ex.getClass().getSimpleName());
            return reply(ctx.getSource(), "unilogin.error.internal_error", io.github.codfish789.unilogin.core.util.J8.map());
        }
    }

    // ------------------------------------------------------------------ admin command group

    private static final class Actor {
        final ServerCommandSource source;
        final ServerPlayerEntity player;
        final String name;
        final String uuid;
        final String ip;
        final String key;

        Actor(ServerCommandSource source, ServerPlayerEntity player) {
            this.source = source;
            this.player = player;
            if (player != null) {
                AuthSession sess = srv().sessionOf(player);
                this.name = sess != null ? sess.username : player.getGameProfile().getName();
                this.uuid = player.getUuid().toString();
                this.ip = sess != null ? sess.ip : IpUtil.normalize(player.getIp());
                this.key = this.uuid;
            } else {
                String srcName = source != null ? source.getName() : null;
                this.name = (srcName == null || srcName.isEmpty()) ? "CONSOLE" : srcName;
                this.uuid = null;
                this.ip = null;
                this.key = "SRC:" + this.name;
            }
        }
    }

    /** C-01: enforce adminOpLevel uniformly on ServerCommandSource for ALL sources. */
    private static boolean isAdmin(ServerCommandSource source, ServerPlayerEntity player) {
        UniLoginServer s = srv();
        if (s == null || source == null) {
            return false;
        }
        return source.hasPermissionLevel(s.config.commands.adminOpLevel);
    }

    private static int handleAdmin(CommandContext<ServerCommandSource> ctx, String rawArgs) {
        UniLoginServer s = srv();
        if (s == null) {
            return 0;
        }
        ServerCommandSource source = ctx.getSource();
        ServerPlayerEntity p = playerOrNull(source);
        Actor actor = new Actor(source, p);
        String args = rawArgs == null ? "" : rawArgs.trim();
        String[] t = tokens(args);
        if (t.length == 0 || "help".equalsIgnoreCase(t[0])) {
            return reply(source, "unilogin.cmd.help", io.github.codfish789.unilogin.core.util.J8.map());
        }
        String sub = t[0].toLowerCase(Locale.ROOT);
        if ("gui".equals(sub)) {
            if (p == null) {
                return reply(source, "unilogin.error.player_only", io.github.codfish789.unilogin.core.util.J8.map());
            }
            s.cmdLoginGui(p, false);
            return 1;
        }
        if (!"register".equals(sub) && !"unregister".equals(sub) && !"changepassword".equals(sub)
                && !"forcelogin".equals(sub) && !"unban".equals(sub) && !"info".equals(sub)
                && !"binduuid".equals(sub) && !"migrate".equals(sub) && !"reload".equals(sub) && !"purge".equals(sub)) {
            return reply(source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", I18n.stripColors(
                    s.i18n.format(s.i18n.defaultLocale(), "unilogin.cmd.usage.admin", io.github.codfish789.unilogin.core.util.J8.map()))));
        }
        if (p != null) {
            AuthSession sess = s.sessionOf(p);
            if (sess == null || sess.state != AuthState.AUTHENTICATED) {
                return reply(source, "unilogin.error.not_authenticated", io.github.codfish789.unilogin.core.util.J8.map());
            }
        }
        if (!isAdmin(source, p)) {
            s.audit.log("ADMIN_CMD", "WARN", actor.name, actor.uuid, actor.ip, sub, null, null, "DENIED",
                    "NO_PERMISSION", io.github.codfish789.unilogin.core.util.J8.map());
            return reply(source, "unilogin.error.no_permission", io.github.codfish789.unilogin.core.util.J8.map());
        }
        try {
            switch (sub) {
                case "info":
                    return adminInfo(s, actor, t);
                case "unban":
                    return adminUnban(s, actor, t);
                case "reload":
                    return adminReload(s, actor);
                case "purge":
                    return adminPurge(s, actor, t);
                case "register":
                    return adminRegister(s, actor, t);
                case "unregister":
                    return adminUnregister(s, actor, t);
                case "changepassword":
                    return adminChangePassword(s, actor, t);
                case "forcelogin":
                    return adminForceLogin(s, actor, t);
                case "binduuid":
                    return adminBindUuid(s, actor, t);
                case "migrate":
                    return adminMigrate(s, actor, t);
                default:
                    return reply(source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", I18n.stripColors(
                            s.i18n.format(s.i18n.defaultLocale(), "unilogin.cmd.usage.admin", io.github.codfish789.unilogin.core.util.J8.map()))));
            }
        } catch (Throwable ex) {
            UniLoginFabric.LOGGER.error("[UniLogin] admin command '{}' failed: {}", sub, ex.getClass().getSimpleName());
            s.audit.log("ADMIN_CMD", "ERROR", actor.name, actor.uuid, actor.ip, sub, t.length > 1 ? t[1] : null, null,
                    "ERROR", "ERR_INTERNAL", io.github.codfish789.unilogin.core.util.J8.map());
            return reply(source, "unilogin.error.internal_error", io.github.codfish789.unilogin.core.util.J8.map());
        }
    }

    private static void auditCmd(UniLoginServer s, Actor actor, String sub, String target, String targetUuid,
                                 String result, String reason, Map<String, Object> detail) {
        s.audit.log("ADMIN_CMD", "ERROR".equals(result) || "DENIED".equals(result) ? "WARN" : "INFO",
                actor.name, actor.uuid, actor.ip, sub, target, targetUuid, result, reason, detail == null ? io.github.codfish789.unilogin.core.util.J8.map() : detail);
    }

    private static String arg(ServerCommandSource source, String key) {
        UniLoginServer s = srv();
        String loc = playerOrNull(source) != null ? s.localeFor(playerOrNull(source)) : s.i18n.defaultLocale();
        return I18n.stripColors(s.i18n.format(loc, key, io.github.codfish789.unilogin.core.util.J8.map()));
    }

    private static int adminInfo(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 2) {
            return reply(actor.source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        try {
            s.authPool.execute(() -> {
                Database.AccountRecord acc = null;
                boolean storageErr = false;
                try {
                    acc = s.db.findAccountByUsernameLower(lower);
                } catch (Database.StorageException e) {
                    storageErr = true;
                }
                final Database.AccountRecord facc = acc;
                final boolean fErr = storageErr;
                s.server.execute(() -> {
                    if (fErr) {
                        reply(actor.source, "unilogin.error.storage_unavailable", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "info", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.target_not_found", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    long now = System.currentTimeMillis();
                    reply(actor.source, "unilogin.cmd.info.header", io.github.codfish789.unilogin.core.util.J8.map("player", facc.usernameCanonical));
                    reply(actor.source, "unilogin.cmd.info.registered", io.github.codfish789.unilogin.core.util.J8.map("value", arg(actor.source, "unilogin.cmd.value.yes")));
                    reply(actor.source, "unilogin.cmd.info.source", io.github.codfish789.unilogin.core.util.J8.map("value", facc.authSource));
                    String uuidValue = facc.uuid != null ? facc.uuid : (facc.offlineUuid != null ? facc.offlineUuid : arg(actor.source, "unilogin.cmd.value.none"));
                    reply(actor.source, "unilogin.cmd.info.uuid", io.github.codfish789.unilogin.core.util.J8.map("value", uuidValue));
                    reply(actor.source, "unilogin.cmd.info.register", io.github.codfish789.unilogin.core.util.J8.map("time", fmtTime(facc.registerTime, actor.source),
                            "ip", facc.registerIp == null ? "-" : facc.registerIp));
                    reply(actor.source, "unilogin.cmd.info.lastLogin", io.github.codfish789.unilogin.core.util.J8.map(
                            "time", facc.lastLoginTime > 0 ? fmtTime(facc.lastLoginTime, actor.source) : arg(actor.source, "unilogin.cmd.value.never"),
                            "ip", facc.lastLoginIp == null ? arg(actor.source, "unilogin.cmd.value.none") : facc.lastLoginIp));
                    reply(actor.source, "unilogin.cmd.info.failures", io.github.codfish789.unilogin.core.util.J8.map("count", facc.failedAttempts));
                    if (facc.banUntil > now) {
                        Map<String, Object> banArgs = new LinkedHashMap<>();
                        banArgs.put("value", strip(arg(actor.source, "unilogin.cmd.value.banRemaining"),
                                "minutes", Math.max(1, (facc.banUntil - now + 59_999L) / 60_000L)));
                        reply(actor.source, "unilogin.cmd.info.ban", banArgs);
                    } else {
                        reply(actor.source, "unilogin.cmd.info.ban", io.github.codfish789.unilogin.core.util.J8.map("value", arg(actor.source, "unilogin.cmd.value.none")));
                    }
                    if (facc.sessionExpireTime > now && facc.sessionIp != null) {
                        Map<String, Object> sessArgs = new LinkedHashMap<>();
                        sessArgs.put("value", strip(arg(actor.source, "unilogin.cmd.value.sessionActive"), "time", fmtTime(facc.sessionExpireTime, actor.source)));
                        reply(actor.source, "unilogin.cmd.info.session", sessArgs);
                    } else {
                        reply(actor.source, "unilogin.cmd.info.session", io.github.codfish789.unilogin.core.util.J8.map("value", arg(actor.source, "unilogin.cmd.value.sessionNone")));
                    }
                    auditCmd(s, actor, "info", facc.usernameCanonical, facc.uuid, "SUCCESS", null,
                            io.github.codfish789.unilogin.core.util.J8.map("registered", true, "source", facc.authSource, "banned", facc.banUntil > now));
                });
            });
        } catch (RejectedExecutionException e) {
            return reply(actor.source, "unilogin.error.server_busy", io.github.codfish789.unilogin.core.util.J8.map());
        }
        return 1;
    }

    private static String strip(String template, String name, Object value) {
        return template.replace("{" + name + "}", String.valueOf(value));
    }

    private static String fmtTime(long epochMs, ServerCommandSource source) {
        if (epochMs <= 0) {
            return arg(source, "unilogin.cmd.value.never");
        }
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(epochMs));
    }

    private static int adminUnban(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 2) {
            return reply(actor.source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        final String target = t[1];
        final String ipNorm = IpUtil.normalize(target);
        try {
            s.authPool.execute(() -> {
                long now = System.currentTimeMillis();
                if (ipNorm != null) {
                    boolean deleted = false;
                    boolean err = false;
                    try {
                        deleted = s.db.deleteIpBan(ipNorm, now);
                    } catch (Database.StorageException e) {
                        err = true;
                    }
                    final boolean fDeleted = deleted;
                    final boolean fErr = err;
                    s.server.execute(() -> {
                        if (fErr) {
                            auditCmd(s, actor, "unban", ipNorm, null, "ERROR", "ERR_STORAGE_UNAVAILABLE", io.github.codfish789.unilogin.core.util.J8.map("targetType", "IP"));
                            reply(actor.source, "unilogin.error.storage_unavailable", io.github.codfish789.unilogin.core.util.J8.map());
                            return;
                        }
                        auditCmd(s, actor, "unban", ipNorm, null, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map("targetType", "IP"));
                        s.audit.log("UNBAN", "INFO", actor.name, actor.uuid, actor.ip, "ip", ipNorm, null, "SUCCESS", null,
                                io.github.codfish789.unilogin.core.util.J8.map("targetType", "IP"));
                        reply(actor.source, fDeleted ? "unilogin.cmd.unban.ip.success" : "unilogin.cmd.unban.noop", io.github.codfish789.unilogin.core.util.J8.map("ip", ipNorm));
                    });
                    return;
                }
                String lower = target.toLowerCase(Locale.ROOT);
                Database.AccountRecord acc = null;
                boolean hadSomething = false;
                boolean err = false;
                try {
                    acc = s.db.findAccountByUsernameLower(lower);
                    if (acc != null) {
                        hadSomething = acc.failedAttempts > 0 || acc.banUntil > now;
                        s.db.clearAccountFailures(acc.id, now);
                    }
                } catch (Database.StorageException e) {
                    err = true;
                }
                final Database.AccountRecord facc = acc;
                final boolean fHad = hadSomething;
                final boolean fErr = err;
                s.server.execute(() -> {
                    if (fErr) {
                        auditCmd(s, actor, "unban", target, null, "ERROR", "ERR_STORAGE_UNAVAILABLE", io.github.codfish789.unilogin.core.util.J8.map("targetType", "ACCOUNT"));
                        reply(actor.source, "unilogin.error.storage_unavailable", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "unban", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", io.github.codfish789.unilogin.core.util.J8.map("targetType", "ACCOUNT"));
                        reply(actor.source, "unilogin.error.target_not_found", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    auditCmd(s, actor, "unban", facc.usernameCanonical, facc.uuid, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map("targetType", "ACCOUNT"));
                    s.audit.log("UNBAN", "INFO", actor.name, actor.uuid, actor.ip, "account", facc.usernameCanonical, facc.uuid,
                            "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map("targetType", "ACCOUNT"));
                    reply(actor.source, fHad ? "unilogin.cmd.unban.account.success" : "unilogin.cmd.unban.noop",
                            io.github.codfish789.unilogin.core.util.J8.map("player", facc.usernameCanonical));
                });
            });
        } catch (RejectedExecutionException e) {
            return reply(actor.source, "unilogin.error.server_busy", io.github.codfish789.unilogin.core.util.J8.map());
        }
        return 1;
    }

    private static int adminReload(UniLoginServer s, Actor actor) {
        UniLoginConfig oldCfg = s.config;
        UniLoginConfig.LoadResult lr = s.doReload();
        if (lr.fatal) {
            auditCmd(s, actor, "reload", null, null, "ERROR", "ERR_CONFIG_INVALID", io.github.codfish789.unilogin.core.util.J8.map());
            reply(actor.source, "unilogin.error.generic", io.github.codfish789.unilogin.core.util.J8.map());
            return 1;
        }
        FabricCommands.refreshAliases(oldCfg, lr.config);
        auditCmd(s, actor, "reload", null, null, "SUCCESS", null,
                io.github.codfish789.unilogin.core.util.J8.map("ignoredCount", lr.ignoredKeys.size(), "restartRequired", lr.restartRequiredKeys));
        reply(actor.source, "unilogin.cmd.reload.success", io.github.codfish789.unilogin.core.util.J8.map());
        if (!lr.ignoredKeys.isEmpty()) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("count", lr.ignoredKeys.size());
            a.put("keys", String.join(",", lr.ignoredKeys));
            reply(actor.source, "unilogin.cmd.reload.ignored", a);
        }
        if (!lr.restartRequiredKeys.isEmpty()) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("keys", String.join(",", lr.restartRequiredKeys));
            reply(actor.source, "unilogin.cmd.reload.restartRequired", a);
        }
        return 1;
    }

    private static int adminPurge(UniLoginServer s, Actor actor, String[] t) {
        if (t.length < 2 || t.length > 3) {
            return reply(actor.source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", arg(actor.source, "unilogin.cmd.usage.purge")));
        }
        int days;
        try {
            days = Integer.parseInt(t[1]);
        } catch (NumberFormatException e) {
            return reply(actor.source, "unilogin.error.invalid_argument", io.github.codfish789.unilogin.core.util.J8.map());
        }
        if (days < 1 || days > 36500) {
            return reply(actor.source, "unilogin.error.invalid_argument", io.github.codfish789.unilogin.core.util.J8.map());
        }
        if (days < s.config.commands.purgeMinDays) {
            return reply(actor.source, "unilogin.error.purge_min_days", io.github.codfish789.unilogin.core.util.J8.map("minDays", s.config.commands.purgeMinDays));
        }
        long now = System.currentTimeMillis();
        boolean confirm = t.length == 3 && "confirm".equalsIgnoreCase(t[2]);
        if (t.length == 3 && !confirm) {
            return reply(actor.source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", arg(actor.source, "unilogin.cmd.usage.purge")));
        }
        if (!confirm) {
            long expireAt = now + s.config.commands.confirmTimeoutSeconds * 1000L;
            s.pendingPurges.put(actor.key, new UniLoginServer.PurgePending(days, expireAt));
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("days", days);
            a.put("seconds", s.config.commands.confirmTimeoutSeconds);
            reply(actor.source, "unilogin.cmd.purge.prompt", a);
            auditCmd(s, actor, "purge", null, null, "PROMPT", null, io.github.codfish789.unilogin.core.util.J8.map("days", days));
            return 1;
        }
        UniLoginServer.PurgePending pending = s.pendingPurges.get(actor.key);
        if (pending == null || pending.expireAt < now || pending.days != days) {
            s.pendingPurges.remove(actor.key);
            auditCmd(s, actor, "purge", null, null, "DENIED", "ERR_CONFIRM_REQUIRED", io.github.codfish789.unilogin.core.util.J8.map("days", days));
            return reply(actor.source, "unilogin.error.confirm_required", io.github.codfish789.unilogin.core.util.J8.map());
        }
        s.pendingPurges.remove(actor.key);
        Set<Long> onlineIds = new HashSet<>();
        for (ServerPlayerEntity p : s.server.getPlayerManager().getPlayerList()) {
            AuthSession sess = s.sessionOf(p);
            if (sess != null && sess.account != null) {
                onlineIds.add(sess.account.id);
            }
        }
        final int fdays = days;
        try {
            s.authPool.execute(() -> {
                Database.PurgeResult pr;
                try {
                    pr = s.db.purge(fdays, System.currentTimeMillis(), onlineIds);
                } catch (Database.StorageException e) {
                    pr = new Database.PurgeResult(0, 0, false);
                }
                final Database.PurgeResult result = pr;
                s.server.execute(() -> {
                    if (result.complete && result.accountsDeleted == 0) {
                        reply(actor.source, "unilogin.cmd.purge.none", io.github.codfish789.unilogin.core.util.J8.map());
                    } else if (result.complete) {
                        Map<String, Object> a = new LinkedHashMap<>();
                        a.put("accounts", result.accountsDeleted);
                        a.put("restores", result.restoresDeleted);
                        reply(actor.source, "unilogin.cmd.purge.success", a);
                    } else {
                        Map<String, Object> a = new LinkedHashMap<>();
                        a.put("accounts", result.accountsDeleted);
                        a.put("restores", result.restoresDeleted);
                        reply(actor.source, "unilogin.cmd.purge.partial", a);
                    }
                    auditCmd(s, actor, "purge", null, null, result.complete ? "SUCCESS" : "ERROR",
                            result.complete ? null : "ERR_STORAGE_UNAVAILABLE",
                            io.github.codfish789.unilogin.core.util.J8.map("days", fdays, "accountsDeleted", result.accountsDeleted, "restoresDeleted", result.restoresDeleted,
                                    "cutoff", System.currentTimeMillis() - fdays * 86_400_000L));
                });
            });
        } catch (RejectedExecutionException e) {
            auditCmd(s, actor, "purge", null, null, "ERROR", "ERR_SERVER_BUSY", io.github.codfish789.unilogin.core.util.J8.map("days", fdays));
            return reply(actor.source, "unilogin.error.server_busy", io.github.codfish789.unilogin.core.util.J8.map());
        }
        return 1;
    }

    private static boolean validTargetName(String target) {
        if (target == null || target.isEmpty() || target.length() > 16) {
            return false;
        }
        for (int i = 0; i < target.length(); i++) {
            char c = target.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        return true;
    }

    private static int adminRegister(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 3 || !validTargetName(t[1]) || t[2].isEmpty()) {
            return reply(actor.source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        String target = t[1];
        String password = t[2];
        String lower = target.toLowerCase(Locale.ROOT);
        ResultCode policyErr = PasswordPolicy.validateNewPassword(password, target, s.config.security.rules());
        if (policyErr != null) {
            auditCmd(s, actor, "register", target, null, "DENIED", policyErr.symbol(), io.github.codfish789.unilogin.core.util.J8.map());
            return reply(actor.source, UniLoginServer.errorKeyFor(policyErr.code()), policyArgs(s));
        }
        ServerPlayerEntity online = s.server.getPlayerManager().getPlayer(target);
        UUID preId = online != null ? online.getUuid() : null;
        UniLoginPreAuthEvent pre = new UniLoginPreAuthEvent(System.currentTimeMillis(), preId, target, AuthSource.OFFLINE,
                AuthMethod.PASSWORD, true);
        ApiRuntime.dispatch(pre);
        if (pre.isCancelled()) {
            auditCmd(s, actor, "register", target, null, "DENIED", "ERR_PREAUTH_DENIED", io.github.codfish789.unilogin.core.util.J8.map());
            return reply(actor.source, "unilogin.error.preauth_denied", io.github.codfish789.unilogin.core.util.J8.map());
        }
        final int bcryptCost = s.config.security.hash.bcryptCost;
        try {
            s.authPool.execute(() -> {
                String result = "SUCCESS";
                String reason = null;
                Database.RegisterResult rr = null;
                try {
                    Database.RegisterParams rp = new Database.RegisterParams();
                    rp.usernameLower = lower;
                    rp.usernameCanonical = target;
                    rp.uuid = null;
                    rp.offlineUuid = UniLoginServer.offlineUuid(target);
                    rp.authSource = "OFFLINE";
                    rp.passwordHash = PasswordHasher.hash(password, bcryptCost, s.random);
                    rp.registerIp = "ADMIN";
                    rp.now = System.currentTimeMillis();
                    rp.maxAccountsPerIp = 0;
                    rp.ipLimitApplies = false;
                    rp.autoLogin = false;
                    rr = s.db.register(rp);
                } catch (Database.StorageException e) {
                    result = "ERROR";
                    reason = "ERR_STORAGE_UNAVAILABLE";
                }
                final Database.RegisterResult frr = rr;
                final String fresult = result;
                final String freason = reason;
                s.server.execute(() -> {
                    if (frr != null && frr.code == ResultCode.OK) {
                        ApiRuntime.dispatch(new UniLoginRegisterEvent(System.currentTimeMillis(), preId, target,
                                AuthSource.OFFLINE, RegistrationTrigger.ADMIN_REGISTER));
                        auditCmd(s, actor, "register", target, frr.account.uuid, "SUCCESS", null,
                                io.github.codfish789.unilogin.core.util.J8.map("authSource", "OFFLINE", "registerIp", "ADMIN"));
                        reply(actor.source, "unilogin.cmd.register.success", io.github.codfish789.unilogin.core.util.J8.map("player", target));
                    } else if (frr != null && frr.code == ResultCode.ERR_ALREADY_REGISTERED) {
                        auditCmd(s, actor, "register", target, null, "DENIED", "ERR_ALREADY_REGISTERED", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.already_registered", io.github.codfish789.unilogin.core.util.J8.map());
                    } else {
                        auditCmd(s, actor, "register", target, null, fresult, freason == null ? "ERR_STORAGE_UNAVAILABLE" : freason, io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.storage_unavailable", io.github.codfish789.unilogin.core.util.J8.map());
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            return reply(actor.source, "unilogin.error.server_busy", io.github.codfish789.unilogin.core.util.J8.map());
        }
        return 1;
    }

    private static int adminUnregister(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 2 || !validTargetName(t[1])) {
            return reply(actor.source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        try {
            s.authPool.execute(() -> {
                Database.AccountRecord acc = null;
                boolean deleted = false;
                boolean err = false;
                try {
                    acc = s.db.findAccountByUsernameLower(lower);
                    if (acc != null) {
                        deleted = s.db.deleteAccount(acc.id);
                    }
                } catch (Database.StorageException e) {
                    err = true;
                }
                final Database.AccountRecord facc = acc;
                final boolean fDeleted = deleted;
                final boolean fErr = err;
                s.server.execute(() -> {
                    if (fErr) {
                        auditCmd(s, actor, "unregister", target, null, "ERROR", "ERR_STORAGE_UNAVAILABLE", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.storage_unavailable", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "unregister", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.target_not_found", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    if (!fDeleted) {
                        auditCmd(s, actor, "unregister", facc.usernameCanonical, facc.uuid, "ERROR", "ERR_STORAGE_UNAVAILABLE", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.storage_unavailable", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    ServerPlayerEntity online = s.server.getPlayerManager().getPlayer(facc.usernameCanonical);
                    AuthSession sess = online != null ? s.sessionOf(online) : null;
                    if (online != null && sess != null) {
                        boolean wasAuthed = sess.state == AuthState.AUTHENTICATED;
                        if (wasAuthed) {
                            sess.state = AuthState.UNAUTHENTICATED;
                            ApiRuntime.dispatch(new UniLoginLogoutEvent(System.currentTimeMillis(), sess.playerId, sess.username, LogoutReason.ADMIN_RESET));
                        }
                        s.chat(online, "unilogin.kick.unregistered", io.github.codfish789.unilogin.core.util.J8.map());
                        if (sess.hello) {
                            s.send(sess, new io.github.codfish789.unilogin.core.protocol.Messages.Kick(ResultCode.ERR_ADMIN_DISCONNECT.code(), 0));
                        }
                        s.disconnect(online, "unilogin.kick.unregistered", io.github.codfish789.unilogin.core.util.J8.map());
                        s.closeSessionPublic(sess, "admin-unregister");
                    }
                    auditCmd(s, actor, "unregister", facc.usernameCanonical, facc.uuid, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map("online", online != null));
                    reply(actor.source, "unilogin.cmd.unregister.success", io.github.codfish789.unilogin.core.util.J8.map("player", facc.usernameCanonical));
                });
            });
        } catch (RejectedExecutionException e) {
            return reply(actor.source, "unilogin.error.server_busy", io.github.codfish789.unilogin.core.util.J8.map());
        }
        return 1;
    }

    private static int adminChangePassword(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 3 || !validTargetName(t[1]) || t[2].isEmpty()) {
            return reply(actor.source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        final String target = t[1];
        final String newPassword = t[2];
        final String lower = target.toLowerCase(Locale.ROOT);
        final PasswordPolicy.Rules rules = s.config.security.rules();
        final int bcryptCost = s.config.security.hash.bcryptCost;
        try {
            s.authPool.execute(() -> {
                Database.AccountRecord acc = null;
                ResultCode policyErr = null;
                Database.ChangeResult cr = null;
                boolean lookupErr = false;
                try {
                    acc = s.db.findAccountByUsernameLower(lower);
                    if (acc != null) {
                        policyErr = PasswordPolicy.validateNewPassword(newPassword, acc.usernameCanonical, rules);
                        if (policyErr == null) {
                            String newHash = PasswordHasher.hash(newPassword, bcryptCost, s.random);
                            cr = s.db.changePassword(acc.id, null, newHash, true, System.currentTimeMillis());
                        }
                    }
                } catch (Database.StorageException e) {
                    if (acc == null) {
                        lookupErr = true;
                    } else {
                        cr = null;
                    }
                }
                final Database.AccountRecord facc = acc;
                final ResultCode fPolicyErr = policyErr;
                final Database.ChangeResult fcr = cr;
                final boolean fLookupErr = lookupErr;
                s.server.execute(() -> {
                    if (fLookupErr) {
                        reply(actor.source, "unilogin.error.storage_unavailable", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "changepassword", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.target_not_found", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    if (fPolicyErr != null) {
                        auditCmd(s, actor, "changepassword", facc.usernameCanonical, facc.uuid, "DENIED", fPolicyErr.symbol(), io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, UniLoginServer.errorKeyFor(fPolicyErr.code()), policyArgs(s));
                        return;
                    }
                    String targetName = facc.usernameCanonical;
                    String targetUuid = facc.uuid;
                    if (fcr == Database.ChangeResult.OK) {
                        ServerPlayerEntity online = s.server.getPlayerManager().getPlayer(targetName);
                        if (online != null && (actor.player == null || !online.getUuid().equals(actor.player.getUuid()))) {
                            AuthSession sess = s.sessionOf(online);
                            if (sess != null) {
                                boolean wasAuthed = sess.state == AuthState.AUTHENTICATED;
                                if (wasAuthed) {
                                    ApiRuntime.dispatch(new UniLoginLogoutEvent(System.currentTimeMillis(), sess.playerId, sess.username, LogoutReason.ADMIN_PASSWORD_CHANGE));
                                }
                                if (sess.hello) {
                                    s.send(sess, new io.github.codfish789.unilogin.core.protocol.Messages.Kick(ResultCode.ERR_ADMIN_DISCONNECT.code(), 0));
                                }
                                s.disconnect(online, "unilogin.kick.passwordChanged", io.github.codfish789.unilogin.core.util.J8.map());
                                s.closeSessionPublic(sess, "admin-changepassword");
                            }
                        }
                        auditCmd(s, actor, "changepassword", targetName, targetUuid, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map("adminReset", true));
                        reply(actor.source, "unilogin.cmd.changepassword.success", io.github.codfish789.unilogin.core.util.J8.map("player", targetName));
                    } else if (fcr == Database.ChangeResult.NOT_FOUND) {
                        auditCmd(s, actor, "changepassword", targetName, targetUuid, "DENIED", "ERR_TARGET_NOT_FOUND", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.target_not_found", io.github.codfish789.unilogin.core.util.J8.map());
                    } else {
                        auditCmd(s, actor, "changepassword", targetName, targetUuid, "ERROR", "ERR_STORAGE_UNAVAILABLE", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.storage_unavailable", io.github.codfish789.unilogin.core.util.J8.map());
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            return reply(actor.source, "unilogin.error.server_busy", io.github.codfish789.unilogin.core.util.J8.map());
        }
        return 1;
    }

    private static int adminForceLogin(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 2 || !validTargetName(t[1])) {
            return reply(actor.source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        String target = t[1];
        ServerPlayerEntity online = s.server.getPlayerManager().getPlayer(target);
        if (online == null) {
            auditCmd(s, actor, "forcelogin", target, null, "DENIED", "ERR_TARGET_NOT_ONLINE", io.github.codfish789.unilogin.core.util.J8.map());
            return reply(actor.source, "unilogin.error.target_not_online", io.github.codfish789.unilogin.core.util.J8.map());
        }
        AuthSession sess = s.sessionOf(online);
        if (sess == null || sess.closed) {
            return reply(actor.source, "unilogin.error.target_not_online", io.github.codfish789.unilogin.core.util.J8.map());
        }
        if (sess.state == AuthState.AUTHENTICATED || sess.state == AuthState.EXEMPT) {
            auditCmd(s, actor, "forcelogin", sess.username, sess.playerId.toString(), "DENIED", "ERR_ALREADY_AUTHENTICATED", io.github.codfish789.unilogin.core.util.J8.map());
            return reply(actor.source, "unilogin.error.already_authenticated", io.github.codfish789.unilogin.core.util.J8.map());
        }
        if (sess.inFlight || sess.state == AuthState.AUTHENTICATING) {
            auditCmd(s, actor, "forcelogin", sess.username, sess.playerId.toString(), "DENIED", "ERR_REQUEST_IN_FLIGHT", io.github.codfish789.unilogin.core.util.J8.map());
            return reply(actor.source, "unilogin.error.in_flight", io.github.codfish789.unilogin.core.util.J8.map());
        }
        final long token = ++sess.attemptToken;
        final AuthSession fs = sess;
        try {
            s.authPool.execute(() -> {
                Database.AccountRecord acc;
                try {
                    acc = s.db.findAccountByUsernameLower(fs.usernameLower);
                } catch (Database.StorageException e) {
                    acc = null;
                }
                final Database.AccountRecord facc = acc;
                s.server.execute(() -> {
                    if (s.sessionOf(online) != fs || fs.closed || fs.attemptToken != token
                            || fs.inFlight || fs.state != AuthState.UNAUTHENTICATED) {
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "DENIED", "ERR_TARGET_NOT_FOUND", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.target_not_found", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    UniLoginPreAuthEvent pre = new UniLoginPreAuthEvent(System.currentTimeMillis(), fs.playerId, fs.username,
                            AuthSource.valueOf(facc.authSource), AuthMethod.FORCE_LOGIN, false);
                    ApiRuntime.dispatch(pre);
                    if (s.sessionOf(online) != fs || fs.closed || fs.attemptToken != token
                            || fs.inFlight || fs.state != AuthState.UNAUTHENTICATED) {
                        return;
                    }
                    if (pre.isCancelled()) {
                        s.emitFailurePublic(fs, 36, AuthMethod.FORCE_LOGIN, 0, 0);
                        auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "DENIED", "ERR_PREAUTH_DENIED", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.preauth_denied", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    fs.inFlight = true;
                    fs.state = AuthState.AUTHENTICATING;
                    try {
                        s.authPool.execute(() -> {
                            Database.LoginResult lr;
                            try {
                                Database.LoginParams lp = new Database.LoginParams();
                                lp.accountId = facc.id;
                                lp.expectedPasswordHash = null;
                                lp.expectedSource = facc.authSource;
                                lp.now = System.currentTimeMillis();
                                lp.ip = fs.ip;
                                lp.grantIpSession = false;
                                lp.sessionExpireTime = 0;
                                lr = s.db.completeLogin(lp);
                            } catch (Database.StorageException e) {
                                lr = null;
                            }
                            final Database.LoginResult flr = lr;
                            s.server.execute(() -> {
                                if (!UniLoginServer.AuthAttempt.isPending(s.sessionOf(online), fs, token)) {
                                    return;
                                }
                                if (flr != null && flr.status == Database.AccountStatus.OK && flr.account != null) {
                                    s.completeForceLogin(fs, online, token, flr.account,
                                            () -> {
                                                auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map());
                                                reply(actor.source, "unilogin.cmd.forcelogin.success", io.github.codfish789.unilogin.core.util.J8.map("player", fs.username));
                                            },
                                            () -> {
                                                auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "ERROR", "ERR_RESTORE_FAILED", io.github.codfish789.unilogin.core.util.J8.map());
                                                reply(actor.source, "unilogin.error.restore_failed", io.github.codfish789.unilogin.core.util.J8.map());
                                            });
                                } else if (flr != null && flr.status == Database.AccountStatus.BANNED) {
                                    fs.inFlight = false;
                                    fs.state = AuthState.UNAUTHENTICATED;
                                    auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "DENIED", "ERR_ACCOUNT_TEMP_BANNED", io.github.codfish789.unilogin.core.util.J8.map());
                                    reply(actor.source, "unilogin.error.account_temp_banned", io.github.codfish789.unilogin.core.util.J8.map("minutes", Math.max(1, (flr.banRemainingMs + 59_999L) / 60_000L)));
                                } else {
                                    fs.inFlight = false;
                                    fs.state = AuthState.UNAUTHENTICATED;
                                    auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "ERROR", "ERR_STORAGE_UNAVAILABLE", io.github.codfish789.unilogin.core.util.J8.map());
                                    reply(actor.source, "unilogin.error.storage_unavailable", io.github.codfish789.unilogin.core.util.J8.map());
                                }
                            });
                        });
                    } catch (RejectedExecutionException e) {
                        fs.inFlight = false;
                        fs.state = AuthState.UNAUTHENTICATED;
                        reply(actor.source, "unilogin.error.server_busy", io.github.codfish789.unilogin.core.util.J8.map());
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            return reply(actor.source, "unilogin.error.server_busy", io.github.codfish789.unilogin.core.util.J8.map());
        }
        return 1;
    }

    private static int adminBindUuid(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 3 || !validTargetName(t[1])) {
            return reply(actor.source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        final String target = t[1];
        String uuidRaw = t[2];
        final String canonicalUuid;
        try {
            UUID parsed = UUID.fromString(uuidRaw);
            canonicalUuid = parsed.toString();
            if (!canonicalUuid.equals(uuidRaw)) {
                throw new IllegalArgumentException();
            }
        } catch (RuntimeException e) {
            auditCmd(s, actor, "binduuid", target, null, "DENIED", "ERR_INVALID_ARGUMENT", io.github.codfish789.unilogin.core.util.J8.map());
            return reply(actor.source, "unilogin.error.invalid_argument", io.github.codfish789.unilogin.core.util.J8.map());
        }
        final String lower = target.toLowerCase(Locale.ROOT);
        try {
            s.authPool.execute(() -> {
                Database.AccountRecord acc = null;
                Database.BindOutcome bo = null;
                boolean invalidOfflineUuid = false;
                boolean err = false;
                try {
                    acc = s.db.findAccountByUsernameLower(lower);
                    if (acc != null) {
                        if (canonicalUuid.equals(acc.offlineUuid)) {
                            invalidOfflineUuid = true;
                        } else {
                            bo = s.db.bindUuidAdmin(acc.id, canonicalUuid, System.currentTimeMillis());
                        }
                    }
                } catch (Database.StorageException e) {
                    err = true;
                }
                final Database.AccountRecord facc = acc;
                final Database.BindOutcome fbo = bo;
                final boolean fInvalid = invalidOfflineUuid;
                final boolean fErr = err;
                s.server.execute(() -> {
                    if (fErr) {
                        auditCmd(s, actor, "binduuid", target, canonicalUuid, "ERROR", "ERR_STORAGE_UNAVAILABLE", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.storage_unavailable", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "binduuid", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.target_not_found", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    if (fInvalid) {
                        auditCmd(s, actor, "binduuid", facc.usernameCanonical, null, "DENIED", "ERR_INVALID_ARGUMENT", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.invalid_argument", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    switch (fbo.status) {
                        case OK: {
                            s.audit.log("MIGRATION", "INFO", actor.name, actor.uuid, actor.ip, "admin_binduuid", facc.usernameCanonical,
                                    canonicalUuid, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map("oldSource", facc.authSource, "newSource", "PREMIUM_VERIFIED", "boundUuid", canonicalUuid));
                            auditCmd(s, actor, "binduuid", facc.usernameCanonical, canonicalUuid, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map("boundUuid", canonicalUuid));
                            reply(actor.source, "unilogin.cmd.binduuid.success", io.github.codfish789.unilogin.core.util.J8.map("player", facc.usernameCanonical, "uuid", canonicalUuid));
                            break;
                        }
                        case UUID_ALREADY_BOUND:
                            auditCmd(s, actor, "binduuid", facc.usernameCanonical, canonicalUuid, "DENIED", "ERR_UUID_ALREADY_BOUND", io.github.codfish789.unilogin.core.util.J8.map());
                            reply(actor.source, "unilogin.error.uuid_already_bound", io.github.codfish789.unilogin.core.util.J8.map());
                            break;
                        case UUID_IN_USE:
                            auditCmd(s, actor, "binduuid", facc.usernameCanonical, canonicalUuid, "DENIED", "ERR_UUID_IN_USE", io.github.codfish789.unilogin.core.util.J8.map());
                            reply(actor.source, "unilogin.error.uuid_in_use", io.github.codfish789.unilogin.core.util.J8.map());
                            break;
                        default:
                            auditCmd(s, actor, "binduuid", facc.usernameCanonical, canonicalUuid, "DENIED", "ERR_TARGET_NOT_FOUND", io.github.codfish789.unilogin.core.util.J8.map());
                            reply(actor.source, "unilogin.error.target_not_found", io.github.codfish789.unilogin.core.util.J8.map());
                            break;
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            return reply(actor.source, "unilogin.error.server_busy", io.github.codfish789.unilogin.core.util.J8.map());
        }
        return 1;
    }

    private static int adminMigrate(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 2 || !validTargetName(t[1])) {
            return reply(actor.source, "unilogin.error.usage", io.github.codfish789.unilogin.core.util.J8.map("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        final long now = System.currentTimeMillis();
        final UniLoginServer.PendingMigration pm = s.pendingMigration(lower, now);
        try {
            s.authPool.execute(() -> {
                Database.AccountRecord acc = null;
                Database.BindOutcome bo = null;
                boolean alreadyBoundOther = false;
                boolean err = false;
                try {
                    acc = s.db.findAccountByUsernameLower(lower);
                    if (acc != null && pm != null) {
                        if (acc.uuid != null && !acc.uuid.equals(pm.uuid)) {
                            alreadyBoundOther = true;
                        } else {
                            bo = s.db.bindUuidAdmin(acc.id, pm.uuid, now);
                        }
                    }
                } catch (Database.StorageException e) {
                    err = true;
                }
                final Database.AccountRecord facc = acc;
                final Database.BindOutcome fbo = bo;
                final boolean fAlreadyOther = alreadyBoundOther;
                final boolean fErr = err;
                s.server.execute(() -> {
                    if (fErr) {
                        auditCmd(s, actor, "migrate", target, null, "ERROR", "ERR_STORAGE_UNAVAILABLE", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.storage_unavailable", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "migrate", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.target_not_found", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    if (pm == null) {
                        auditCmd(s, actor, "migrate", facc.usernameCanonical, null, "DENIED", "ERR_NO_PENDING_MIGRATION", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.no_pending_migration", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    if (fAlreadyOther) {
                        auditCmd(s, actor, "migrate", facc.usernameCanonical, pm.uuid, "DENIED", "ERR_UUID_ALREADY_BOUND", io.github.codfish789.unilogin.core.util.J8.map());
                        reply(actor.source, "unilogin.error.uuid_already_bound", io.github.codfish789.unilogin.core.util.J8.map());
                        return;
                    }
                    switch (fbo.status) {
                        case OK: {
                            s.pendingMigrations.remove(lower);
                            s.audit.log("MIGRATION", "INFO", actor.name, actor.uuid, actor.ip, "admin_migrate", facc.usernameCanonical,
                                    pm.uuid, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map("oldSource", facc.authSource, "newSource", "PREMIUM_VERIFIED", "boundUuid", pm.uuid));
                            auditCmd(s, actor, "migrate", facc.usernameCanonical, pm.uuid, "SUCCESS", null, io.github.codfish789.unilogin.core.util.J8.map("boundUuid", pm.uuid));
                            reply(actor.source, "unilogin.cmd.migrate.success", io.github.codfish789.unilogin.core.util.J8.map("player", facc.usernameCanonical, "uuid", pm.uuid));
                            break;
                        }
                        case UUID_IN_USE:
                            auditCmd(s, actor, "migrate", facc.usernameCanonical, pm.uuid, "DENIED", "ERR_UUID_IN_USE", io.github.codfish789.unilogin.core.util.J8.map());
                            reply(actor.source, "unilogin.error.uuid_in_use", io.github.codfish789.unilogin.core.util.J8.map());
                            break;
                        case UUID_ALREADY_BOUND:
                            auditCmd(s, actor, "migrate", facc.usernameCanonical, pm.uuid, "DENIED", "ERR_UUID_ALREADY_BOUND", io.github.codfish789.unilogin.core.util.J8.map());
                            reply(actor.source, "unilogin.error.uuid_already_bound", io.github.codfish789.unilogin.core.util.J8.map());
                            break;
                        default:
                            auditCmd(s, actor, "migrate", facc.usernameCanonical, pm.uuid, "DENIED", "ERR_TARGET_NOT_FOUND", io.github.codfish789.unilogin.core.util.J8.map());
                            reply(actor.source, "unilogin.error.target_not_found", io.github.codfish789.unilogin.core.util.J8.map());
                            break;
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            return reply(actor.source, "unilogin.error.server_busy", io.github.codfish789.unilogin.core.util.J8.map());
        }
        return 1;
    }
}
