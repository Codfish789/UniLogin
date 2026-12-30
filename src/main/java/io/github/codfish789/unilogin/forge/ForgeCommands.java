package io.github.codfish789.unilogin.forge;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.StringArgument;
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
import net.minecraft.commands.Commands;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;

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
final class ForgeCommands {
    private ForgeCommands() {
    }

    /** 26.4.1 Commands no longer exposes its dispatcher; remember the one handed to us by Fabric. */
    private static volatile CommandDispatcher<CommandSourceStack> lastDispatcher;

    private static UniLoginServer srv() {
        return UniLoginServer.peek();
    }

    /**
     * task-81 P2 (sec-redteam): CommandRegistrationCallback runs before onServerStarting, when
     * UniLoginServer.peek()/config is still null, so configured aliases were skipped. Re-run the
     * alias registration once the server has started and the config/server are available; existing
     * roots are not overwritten (idempotent) and reload alias refresh keeps working as before.
     * 26.4.1: Commands no longer exposes a dispatcher, so reuse the dispatcher captured by
     * {@link #register(CommandDispatcher)} during the Fabric registration callback.
     */
    static void registerConfiguredAliases(net.minecraft.server.MinecraftServer ms) {
        try {
            UniLoginServer s = srv();
            CommandDispatcher<CommandSourceStack> dispatcher = lastDispatcher;
            if (s == null || s.config == null || ms == null || dispatcher == null) {
                return;
            }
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
                UniLoginForge.LOGGER.info("[UniLogin] registered configured command aliases after server start");
            }
        } catch (Throwable t) {
            UniLoginForge.LOGGER.warn("[UniLogin] command alias registration after start failed ({}); aliases may require a restart",
                    t.getClass().getSimpleName());
        }
    }

    private static java.nio.file.Path configDir() {
        try {
            java.nio.file.Path dir = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get();
            if (dir != null) {
                return dir;
            }
        } catch (Throwable ignored) {
            // fallback for unit tests / non-FML JVM
        }
        return java.nio.file.Paths.get("config");
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        lastDispatcher = dispatcher;
        registerRoots(dispatcher, "login", "login");
        registerRoots(dispatcher, "register", "register");
        registerRoots(dispatcher, "logout", "logout");
        registerRoots(dispatcher, "changepassword", "changepassword");
        registerRoots(dispatcher, "unregister", "unregister");
        registerRoots(dispatcher, "unilogin", "admin");
        // Aliases from configuration (defaults: l, reg, cp, ul). 26.4.1 freezes the command tree
        // into Commands.ParseBox when the server constructs Commands right after this callback, so
        // aliases MUST be registered here (late registration in onServerStarted is invisible to
        // RCON / the command tree). UniLoginServer is not constructed yet during this callback, so
        // read the existing config file directly (no file is created when it is absent: the
        // built-in defaults below are identical to the generated defaults).
        Map<String, String> aliases = new LinkedHashMap<>();
        aliases.put("login", "l");
        aliases.put("register", "reg");
        aliases.put("changepassword", "cp");
        aliases.put("unilogin", "ul");
        try {
            java.nio.file.Path cfg = configDir()
                    .resolve("unilogin").resolve("config.json");
            if (java.nio.file.Files.exists(cfg)) {
                UniLoginConfig.LoadResult lr = UniLoginConfig.load(cfg, null, false);
                if (lr != null && lr.config != null && lr.config.commands != null
                        && lr.config.commands.aliases != null) {
                    aliases = lr.config.commands.aliases;
                }
            }
        } catch (Throwable t) {
            UniLoginForge.LOGGER.warn("[UniLogin] early alias config read failed ({}); using default aliases",
                    t.getClass().getSimpleName());
        }
        for (String cmd : new String[]{"login", "register", "changepassword", "logout", "unregister", "unilogin"}) {
            String alias = aliases.get(cmd);
            if (alias != null && !alias.isEmpty() && dispatcher.getRoot().getChild(alias) == null) {
                dispatcher.register(buildAlias(alias, cmd));
            }
        }
    }

    private static void registerRoots(CommandDispatcher<CommandSourceStack> dispatcher, String root, String kind) {
        LiteralArgumentBuilder<CommandSourceStack> literal = Commands.literal(root);
        switch (kind) {
            case "login":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.login"));
                literal.then(Commands.argument("args", StringArgument.greedyString())
                        .executes(ctx -> handleLogin(ctx, StringArgument.getString(ctx, "args"))));
                break;
            case "register":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.register"));
                literal.then(Commands.argument("args", StringArgument.greedyString())
                        .executes(ctx -> handleRegister(ctx, StringArgument.getString(ctx, "args"))));
                break;
            case "logout":
                literal.executes(ctx -> handleLogout(ctx));
                break;
            case "changepassword":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.changepassword"));
                literal.then(Commands.argument("args", StringArgument.greedyString())
                        .executes(ctx -> handleChangePassword(ctx, StringArgument.getString(ctx, "args"))));
                break;
            case "unregister":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.unregister"));
                literal.then(Commands.argument("args", StringArgument.greedyString())
                        .executes(ctx -> handleUnregister(ctx, StringArgument.getString(ctx, "args"))));
                break;
            case "admin":
            default:
                literal.executes(ctx -> handleAdmin(ctx, ""));
                literal.then(Commands.argument("args", StringArgument.greedyString())
                        .executes(ctx -> handleAdmin(ctx, StringArgument.getString(ctx, "args"))));
                break;
        }
        dispatcher.register(literal);
    }

    static LiteralArgumentBuilder<CommandSourceStack> buildAlias(String alias, String target) {
        LiteralArgumentBuilder<CommandSourceStack> literal = Commands.literal(alias);
        switch (target) {
            case "login":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.login"));
                literal.then(Commands.argument("args", StringArgument.greedyString())
                        .executes(ctx -> handleLogin(ctx, StringArgument.getString(ctx, "args"))));
                break;
            case "register":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.register"));
                literal.then(Commands.argument("args", StringArgument.greedyString())
                        .executes(ctx -> handleRegister(ctx, StringArgument.getString(ctx, "args"))));
                break;
            case "changepassword":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.changepassword"));
                literal.then(Commands.argument("args", StringArgument.greedyString())
                        .executes(ctx -> handleChangePassword(ctx, StringArgument.getString(ctx, "args"))));
                break;
            case "logout":
                literal.executes(ctx -> handleLogout(ctx));
                break;
            case "unregister":
                literal.executes(ctx -> usage(ctx, "unilogin.cmd.usage.unregister"));
                literal.then(Commands.argument("args", StringArgument.greedyString())
                        .executes(ctx -> handleUnregister(ctx, StringArgument.getString(ctx, "args"))));
                break;
            case "unilogin":
            default:
                literal.executes(ctx -> handleAdmin(ctx, ""));
                literal.then(Commands.argument("args", StringArgument.greedyString())
                        .executes(ctx -> handleAdmin(ctx, StringArgument.getString(ctx, "args"))));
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
            CommandDispatcher<CommandSourceStack> dispatcher = lastDispatcher;
            if (dispatcher == null) {
                return;
            }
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
            // 26.4.1: ServerCommands snapshots the Brigadier tree into Commands.ParseBox at startup;
            // mutating the dispatcher after that does not change RCON / client command dispatch.
            // Aliases configured on disk are registered in register() (early config read) at the next
            // start, so report the restart requirement honestly instead of pretending it applied.
            UniLoginForge.LOGGER.warn("[UniLogin] command alias changes in /unilogin reload require a server restart on 26.4.1 "
                    + "(the command tree is frozen at startup); aliases reloaded on next start");
        } catch (Throwable t) {
            UniLoginForge.LOGGER.warn("[UniLogin] alias refresh on reload not applied ({}); command aliases may require a restart",
                    t.getClass().getSimpleName());
        }
    }

    // ------------------------------------------------------------------ helpers

    private static int reply(CommandSourceStack source, String key, Map<String, ?> args) {
        UniLoginServer s = srv();
        if (s == null || s.i18n == null) {
            return 0;
        }
        String loc = source.getPlayer() != null ? s.localeFor(source.getPlayer()) : s.i18n.defaultLocale();
        Component t = ChatFx.render(s.i18n.format(loc, key, args), s.i18n, loc);
        try {
            source.sendSuccess(() -> t, false);
        } catch (Throwable ignored) {
            // ignore
        }
        return 1;
    }

    private static int usage(CommandContext<CommandSourceStack> ctx, String usageKey) {
        UniLoginServer s = srv();
        if (s == null || s.i18n == null) {
            return 0;
        }
        Map<String, Object> args = new LinkedHashMap<>();
        String loc = ctx.getSource().getPlayer() != null ? s.localeFor(ctx.getSource().getPlayer()) : s.i18n.defaultLocale();
        args.put("usage", I18n.stripColors(s.i18n.format(loc, usageKey, Map.of())));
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

    private static ServerPlayer requirePlayer(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer p = ctx.getSource().getPlayer();
        if (p == null) {
            reply(ctx.getSource(), "unilogin.error.player_only", Map.of());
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

    private static int handleLogin(CommandContext<CommandSourceStack> ctx, String args) {
        try {
            UniLoginServer s = srv();
            ServerPlayer p = requirePlayer(ctx);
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
            // M-08: never rethrow into vanilla Commands.performCommand (which logs the raw command line).
            UniLoginForge.LOGGER.error("[UniLogin] command 'login' failed: {}", ex.getClass().getSimpleName());
            reply(ctx.getSource(), "unilogin.error.internal_error", Map.of());
            return 0;
        }
    }

    private static int handleRegister(CommandContext<CommandSourceStack> ctx, String args) {
        try {
            UniLoginServer s = srv();
            ServerPlayer p = requirePlayer(ctx);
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
            UniLoginForge.LOGGER.error("[UniLogin] command 'register' failed: {}", ex.getClass().getSimpleName());
            reply(ctx.getSource(), "unilogin.error.internal_error", Map.of());
            return 0;
        }
    }

    private static int handleLogout(CommandContext<CommandSourceStack> ctx) {
        try {
            UniLoginServer s = srv();
            ServerPlayer p = requirePlayer(ctx);
            if (p == null || s == null) {
                return 0;
            }
            s.cmdLogout(p);
            return 1;
        } catch (Throwable ex) {
            UniLoginForge.LOGGER.error("[UniLogin] command 'logout' failed: {}", ex.getClass().getSimpleName());
            reply(ctx.getSource(), "unilogin.error.internal_error", Map.of());
            return 0;
        }
    }

    private static int handleChangePassword(CommandContext<CommandSourceStack> ctx, String args) {
        try {
            UniLoginServer s = srv();
            ServerPlayer p = requirePlayer(ctx);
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
            UniLoginForge.LOGGER.error("[UniLogin] command 'changepassword' failed: {}", ex.getClass().getSimpleName());
            reply(ctx.getSource(), "unilogin.error.internal_error", Map.of());
            return 0;
        }
    }

    private static int handleUnregister(CommandContext<CommandSourceStack> ctx, String args) {
        try {
            UniLoginServer s = srv();
            ServerPlayer p = requirePlayer(ctx);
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
            UniLoginForge.LOGGER.error("[UniLogin] command 'unregister' failed: {}", ex.getClass().getSimpleName());
            reply(ctx.getSource(), "unilogin.error.internal_error", Map.of());
            return 0;
        }
    }

    // ------------------------------------------------------------------ admin command group

    private static final class Actor {
        final CommandSourceStack source;
        final ServerPlayer player;
        final String name;
        final String uuid;
        final String ip;
        final String key;

        Actor(CommandSourceStack source, ServerPlayer player) {
            this.source = source;
            this.player = player;
            if (player != null) {
                AuthSession sess = srv().sessionOf(player);
                this.name = sess != null ? sess.username : player.getGameProfile().name();
                this.uuid = player.getUUID().toString();
                this.ip = sess != null ? sess.ip : IpUtil.normalize(player.getIpAddress());
                this.key = this.uuid;
            } else {
                // C-01: derive non-player actor identity from source.getTextName() instead of spoofing "CONSOLE".
                String rawName = source == null ? null : source.getTextName();
                String safeName = (rawName == null || rawName.trim().isEmpty()) ? "UNKNOWN_SOURCE" : rawName.trim();
                this.name = safeName;
                this.uuid = null;
                this.ip = null;
                this.key = "SRC:" + safeName;
            }
        }
    }

    /**
     * C-01: enforce source.permissions().hasPermission(required) uniformly for ALL sources
     * (players, console, RCON, command blocks, mcfunctions, /execute as). Vanilla console/RCON
     * carries OWNER permission and passes; level-2 command blocks/functions and /execute as <op>
     * keep the caller's lower source permissions and are denied when adminOpLevel >= 3.
     */
    private static boolean isAdmin(CommandSourceStack source, ServerPlayer player) {
        UniLoginServer s = srv();
        if (s == null || s.config == null || source == null) {
            return false;
        }
        int lvl = Math.max(0, Math.min(4, s.config.commands.adminOpLevel));
        if (lvl == 0) {
            return true;
        }
        Permission required = switch (lvl) {
            case 1 -> Permissions.COMMANDS_MODERATOR;
            case 2 -> Permissions.COMMANDS_GAMEMASTER;
            case 3 -> Permissions.COMMANDS_ADMIN;
            default -> Permissions.COMMANDS_OWNER;
        };
        return source.permissions().hasPermission(required);
    }

    private static int handleAdmin(CommandContext<CommandSourceStack> ctx, String rawArgs) {
        UniLoginServer s = srv();
        if (s == null) {
            return 0;
        }
        CommandSourceStack source = ctx.getSource();
        ServerPlayer p = source.getPlayer();
        Actor actor = new Actor(source, p);
        String args = rawArgs == null ? "" : rawArgs.trim();
        String[] t = tokens(args);
        if (t.length == 0 || "help".equalsIgnoreCase(t[0])) {
            return reply(source, "unilogin.cmd.help", Map.of());
        }
        String sub = t[0].toLowerCase(Locale.ROOT);
        if ("gui".equals(sub)) {
            if (p == null) {
                return reply(source, "unilogin.error.player_only", Map.of());
            }
            s.cmdLoginGui(p, false);
            return 1;
        }
        if (!"register".equals(sub) && !"unregister".equals(sub) && !"changepassword".equals(sub)
                && !"forcelogin".equals(sub) && !"unban".equals(sub) && !"info".equals(sub)
                && !"binduuid".equals(sub) && !"migrate".equals(sub) && !"reload".equals(sub) && !"purge".equals(sub)) {
            return reply(source, "unilogin.error.usage", Map.of("usage", I18n.stripColors(
                    s.i18n.format(s.i18n.defaultLocale(), "unilogin.cmd.usage.admin", Map.of()))));
        }
        if (p != null) {
            AuthSession sess = s.sessionOf(p);
            if (sess == null || sess.state != AuthState.AUTHENTICATED) {
                return reply(source, "unilogin.error.not_authenticated", Map.of());
            }
        }
        if (!isAdmin(source, p)) {
            s.audit.log("ADMIN_CMD", "WARN", actor.name, actor.uuid, actor.ip, sub, null, null, "DENIED",
                    "NO_PERMISSION", Map.of());
            return reply(source, "unilogin.error.no_permission", Map.of());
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
                    return reply(source, "unilogin.error.usage", Map.of("usage", I18n.stripColors(
                            s.i18n.format(s.i18n.defaultLocale(), "unilogin.cmd.usage.admin", Map.of()))));
            }
        } catch (Throwable ex) {
            UniLoginForge.LOGGER.error("[UniLogin] admin command '{}' failed: {}", sub, ex.getClass().getSimpleName());
            s.audit.log("ADMIN_CMD", "ERROR", actor.name, actor.uuid, actor.ip, sub, t.length > 1 ? t[1] : null, null,
                    "ERROR", "ERR_INTERNAL", Map.of());
            return reply(source, "unilogin.error.internal_error", Map.of());
        }
    }

    private static void auditCmd(UniLoginServer s, Actor actor, String sub, String target, String targetUuid,
                                 String result, String reason, Map<String, Object> detail) {
        s.audit.log("ADMIN_CMD", "ERROR".equals(result) || "DENIED".equals(result) ? "WARN" : "INFO",
                actor.name, actor.uuid, actor.ip, sub, target, targetUuid, result, reason, detail == null ? Map.of() : detail);
    }

    private static String arg(CommandSourceStack source, String key) {
        UniLoginServer s = srv();
        if (s == null || s.i18n == null) {
            return "";
        }
        String loc = source.getPlayer() != null ? s.localeFor(source.getPlayer()) : s.i18n.defaultLocale();
        return I18n.stripColors(s.i18n.format(loc, key, Map.of()));
    }

    private static int adminInfo(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 2) {
            return reply(actor.source, "unilogin.error.usage", Map.of("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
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
                final boolean fStorageErr = storageErr;
                s.server.execute(() -> {
                    if (fStorageErr) {
                        reply(actor.source, "unilogin.error.storage_unavailable", Map.of());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "info", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", Map.of());
                        reply(actor.source, "unilogin.error.target_not_found", Map.of());
                        return;
                    }
                    long now = System.currentTimeMillis();
                    reply(actor.source, "unilogin.cmd.info.header", Map.of("player", facc.usernameCanonical));
                    reply(actor.source, "unilogin.cmd.info.registered", Map.of("value", arg(actor.source, "unilogin.cmd.value.yes")));
                    reply(actor.source, "unilogin.cmd.info.source", Map.of("value", facc.authSource));
                    String uuidValue = facc.uuid != null ? facc.uuid : (facc.offlineUuid != null ? facc.offlineUuid : arg(actor.source, "unilogin.cmd.value.none"));
                    reply(actor.source, "unilogin.cmd.info.uuid", Map.of("value", uuidValue));
                    reply(actor.source, "unilogin.cmd.info.register", Map.of("time", fmtTime(facc.registerTime, actor.source),
                            "ip", facc.registerIp == null ? "-" : facc.registerIp));
                    reply(actor.source, "unilogin.cmd.info.lastLogin", Map.of(
                            "time", facc.lastLoginTime > 0 ? fmtTime(facc.lastLoginTime, actor.source) : arg(actor.source, "unilogin.cmd.value.never"),
                            "ip", facc.lastLoginIp == null ? arg(actor.source, "unilogin.cmd.value.none") : facc.lastLoginIp));
                    reply(actor.source, "unilogin.cmd.info.failures", Map.of("count", facc.failedAttempts));
                    if (facc.banUntil > now) {
                        Map<String, Object> banArgs = new LinkedHashMap<>();
                        banArgs.put("value", strip(arg(actor.source, "unilogin.cmd.value.banRemaining"),
                                "minutes", Math.max(1, (facc.banUntil - now + 59_999L) / 60_000L)));
                        reply(actor.source, "unilogin.cmd.info.ban", banArgs);
                    } else {
                        reply(actor.source, "unilogin.cmd.info.ban", Map.of("value", arg(actor.source, "unilogin.cmd.value.none")));
                    }
                    if (facc.sessionExpireTime > now && facc.sessionIp != null) {
                        Map<String, Object> sessArgs = new LinkedHashMap<>();
                        sessArgs.put("value", strip(arg(actor.source, "unilogin.cmd.value.sessionActive"), "time", fmtTime(facc.sessionExpireTime, actor.source)));
                        reply(actor.source, "unilogin.cmd.info.session", sessArgs);
                    } else {
                        reply(actor.source, "unilogin.cmd.info.session", Map.of("value", arg(actor.source, "unilogin.cmd.value.sessionNone")));
                    }
                    auditCmd(s, actor, "info", facc.usernameCanonical, facc.uuid, "SUCCESS", null,
                            Map.of("registered", true, "source", facc.authSource, "banned", facc.banUntil > now));
                });
            });
        } catch (RejectedExecutionException e) {
            auditCmd(s, actor, "info", target, null, "ERROR", "ERR_SERVER_BUSY", Map.of());
            return reply(actor.source, "unilogin.error.server_busy", Map.of());
        }
        return 1;
    }

    private static String strip(String template, String name, Object value) {
        return template.replace("{" + name + "}", String.valueOf(value));
    }

    private static String fmtTime(long epochMs, CommandSourceStack source) {
        if (epochMs <= 0) {
            return arg(source, "unilogin.cmd.value.never");
        }
        return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(epochMs));
    }

    private static int adminUnban(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 2) {
            return reply(actor.source, "unilogin.error.usage", Map.of("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        final String target = t[1];
        final String ipNorm = IpUtil.normalize(target);
        final long now = System.currentTimeMillis();
        if (ipNorm != null) {
            try {
                s.authPool.execute(() -> {
                    boolean deleted = false;
                    boolean storageErr = false;
                    try {
                        deleted = s.db.deleteIpBan(ipNorm, now);
                    } catch (Database.StorageException e) {
                        storageErr = true;
                    }
                    final boolean fDeleted = deleted;
                    final boolean fErr = storageErr;
                    s.server.execute(() -> {
                        if (fErr) {
                            auditCmd(s, actor, "unban", ipNorm, null, "ERROR", "ERR_STORAGE_UNAVAILABLE", Map.of("targetType", "IP"));
                            reply(actor.source, "unilogin.error.storage_unavailable", Map.of());
                            return;
                        }
                        auditCmd(s, actor, "unban", ipNorm, null, "SUCCESS", null, Map.of("targetType", "IP"));
                        s.audit.log("UNBAN", "INFO", actor.name, actor.uuid, actor.ip, "ip", ipNorm, null, "SUCCESS", null,
                                Map.of("targetType", "IP"));
                        reply(actor.source, fDeleted ? "unilogin.cmd.unban.ip.success" : "unilogin.cmd.unban.noop", Map.of("ip", ipNorm));
                    });
                });
            } catch (RejectedExecutionException e) {
                auditCmd(s, actor, "unban", ipNorm, null, "ERROR", "ERR_SERVER_BUSY", Map.of("targetType", "IP"));
                return reply(actor.source, "unilogin.error.server_busy", Map.of());
            }
            return 1;
        }
        final String lower = target.toLowerCase(Locale.ROOT);
        try {
            s.authPool.execute(() -> {
                Database.AccountRecord acc = null;
                boolean hadSomething = false;
                boolean storageErr = false;
                try {
                    acc = s.db.findAccountByUsernameLower(lower);
                    if (acc != null) {
                        hadSomething = acc.failedAttempts > 0 || acc.banUntil > now;
                        s.db.clearAccountFailures(acc.id, now);
                    }
                } catch (Database.StorageException e) {
                    storageErr = true;
                }
                final Database.AccountRecord facc = acc;
                final boolean fHad = hadSomething;
                final boolean fErr = storageErr;
                s.server.execute(() -> {
                    if (fErr) {
                        auditCmd(s, actor, "unban", target, null, "ERROR", "ERR_STORAGE_UNAVAILABLE", Map.of("targetType", "ACCOUNT"));
                        reply(actor.source, "unilogin.error.storage_unavailable", Map.of());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "unban", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", Map.of("targetType", "ACCOUNT"));
                        reply(actor.source, "unilogin.error.target_not_found", Map.of());
                        return;
                    }
                    auditCmd(s, actor, "unban", facc.usernameCanonical, facc.uuid, "SUCCESS", null, Map.of("targetType", "ACCOUNT"));
                    s.audit.log("UNBAN", "INFO", actor.name, actor.uuid, actor.ip, "account", facc.usernameCanonical, facc.uuid,
                            "SUCCESS", null, Map.of("targetType", "ACCOUNT"));
                    reply(actor.source, fHad ? "unilogin.cmd.unban.account.success" : "unilogin.cmd.unban.noop",
                            Map.of("player", facc.usernameCanonical));
                });
            });
        } catch (RejectedExecutionException e) {
            auditCmd(s, actor, "unban", target, null, "ERROR", "ERR_SERVER_BUSY", Map.of("targetType", "ACCOUNT"));
            return reply(actor.source, "unilogin.error.server_busy", Map.of());
        }
        return 1;
    }

    private static int adminReload(UniLoginServer s, Actor actor) {
        UniLoginConfig oldCfg = s.config;
        UniLoginConfig.LoadResult lr = s.doReload();
        if (lr.fatal) {
            auditCmd(s, actor, "reload", null, null, "ERROR", "ERR_CONFIG_INVALID", Map.of());
            reply(actor.source, "unilogin.error.generic", Map.of());
            return 1;
        }
        ForgeCommands.refreshAliases(oldCfg, lr.config);
        auditCmd(s, actor, "reload", null, null, "SUCCESS", null,
                Map.of("ignoredCount", lr.ignoredKeys.size(), "restartRequired", lr.restartRequiredKeys));
        reply(actor.source, "unilogin.cmd.reload.success", Map.of());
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
            return reply(actor.source, "unilogin.error.usage", Map.of("usage", arg(actor.source, "unilogin.cmd.usage.purge")));
        }
        int days;
        try {
            days = Integer.parseInt(t[1]);
        } catch (NumberFormatException e) {
            return reply(actor.source, "unilogin.error.invalid_argument", Map.of());
        }
        if (days < 1 || days > 36500) {
            return reply(actor.source, "unilogin.error.invalid_argument", Map.of());
        }
        if (days < s.config.commands.purgeMinDays) {
            return reply(actor.source, "unilogin.error.purge_min_days", Map.of("minDays", s.config.commands.purgeMinDays));
        }
        long now = System.currentTimeMillis();
        boolean confirm = t.length == 3 && "confirm".equalsIgnoreCase(t[2]);
        if (t.length == 3 && !confirm) {
            return reply(actor.source, "unilogin.error.usage", Map.of("usage", arg(actor.source, "unilogin.cmd.usage.purge")));
        }
        if (!confirm) {
            long expireAt = now + s.config.commands.confirmTimeoutSeconds * 1000L;
            s.pendingPurges.put(actor.key, new UniLoginServer.PurgePending(days, expireAt));
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("days", days);
            a.put("seconds", s.config.commands.confirmTimeoutSeconds);
            reply(actor.source, "unilogin.cmd.purge.prompt", a);
            auditCmd(s, actor, "purge", null, null, "PROMPT", null, Map.of("days", days));
            return 1;
        }
        UniLoginServer.PurgePending pending = s.pendingPurges.get(actor.key);
        if (pending == null || pending.expireAt < now || pending.days != days) {
            s.pendingPurges.remove(actor.key);
            auditCmd(s, actor, "purge", null, null, "DENIED", "ERR_CONFIRM_REQUIRED", Map.of("days", days));
            return reply(actor.source, "unilogin.error.confirm_required", Map.of());
        }
        s.pendingPurges.remove(actor.key);
        Set<Long> onlineIds = new HashSet<>();
        for (ServerPlayer p : s.server.getPlayerList().getPlayers()) {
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
                    if (result.complete && result.accountsDeleted == 0 && result.restoresDeleted == 0) {
                        reply(actor.source, "unilogin.cmd.purge.none", Map.of());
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
                            Map.of("days", fdays, "accountsDeleted", result.accountsDeleted, "restoresDeleted", result.restoresDeleted,
                                    "cutoff", System.currentTimeMillis() - fdays * 86_400_000L));
                });
            });
        } catch (RejectedExecutionException e) {
            auditCmd(s, actor, "purge", null, null, "ERROR", "ERR_SERVER_BUSY", Map.of("days", fdays));
            return reply(actor.source, "unilogin.error.server_busy", Map.of());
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
            return reply(actor.source, "unilogin.error.usage", Map.of("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        String target = t[1];
        String password = t[2];
        String lower = target.toLowerCase(Locale.ROOT);
        ResultCode policyErr = PasswordPolicy.validateNewPassword(password, target, s.config.security.rules());
        if (policyErr != null) {
            auditCmd(s, actor, "register", target, null, "DENIED", policyErr.symbol(), Map.of());
            return reply(actor.source, UniLoginServer.errorKeyFor(policyErr.code()), policyArgs(s));
        }
        ServerPlayer online = s.server.getPlayerList().getPlayer(target);
        UUID preId = online != null ? online.getUUID() : null;
        UniLoginPreAuthEvent pre = new UniLoginPreAuthEvent(System.currentTimeMillis(), preId, target, AuthSource.OFFLINE,
                AuthMethod.PASSWORD, true);
        ApiRuntime.dispatch(pre);
        if (pre.isCancelled()) {
            auditCmd(s, actor, "register", target, null, "DENIED", "ERR_PREAUTH_DENIED", Map.of());
            return reply(actor.source, "unilogin.error.preauth_denied", Map.of());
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
                    // M-02: run BCrypt hashing on authPool, never on the server main thread.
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
                                Map.of("authSource", "OFFLINE", "registerIp", "ADMIN"));
                        reply(actor.source, "unilogin.cmd.register.success", Map.of("player", target));
                    } else if (frr != null && frr.code == ResultCode.ERR_ALREADY_REGISTERED) {
                        auditCmd(s, actor, "register", target, null, "DENIED", "ERR_ALREADY_REGISTERED", Map.of());
                        reply(actor.source, "unilogin.error.already_registered", Map.of());
                    } else {
                        auditCmd(s, actor, "register", target, null, fresult, freason == null ? "ERR_STORAGE_UNAVAILABLE" : freason, Map.of());
                        reply(actor.source, "unilogin.error.storage_unavailable", Map.of());
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            return reply(actor.source, "unilogin.error.server_busy", Map.of());
        }
        return 1;
    }

    private static int adminUnregister(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 2 || !validTargetName(t[1])) {
            return reply(actor.source, "unilogin.error.usage", Map.of("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        try {
            s.authPool.execute(() -> {
                Database.AccountRecord acc = null;
                boolean deleted = false;
                boolean storageErr = false;
                try {
                    acc = s.db.findAccountByUsernameLower(lower);
                    if (acc != null) {
                        deleted = s.db.deleteAccount(acc.id);
                    }
                } catch (Database.StorageException e) {
                    storageErr = true;
                }
                final Database.AccountRecord facc = acc;
                final boolean fDeleted = deleted;
                final boolean fErr = storageErr;
                s.server.execute(() -> {
                    if (fErr) {
                        auditCmd(s, actor, "unregister", target, null, "ERROR", "ERR_STORAGE_UNAVAILABLE", Map.of());
                        reply(actor.source, "unilogin.error.storage_unavailable", Map.of());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "unregister", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", Map.of());
                        reply(actor.source, "unilogin.error.target_not_found", Map.of());
                        return;
                    }
                    if (!fDeleted) {
                        auditCmd(s, actor, "unregister", facc.usernameCanonical, facc.uuid, "ERROR", "ERR_STORAGE_UNAVAILABLE", Map.of());
                        reply(actor.source, "unilogin.error.storage_unavailable", Map.of());
                        return;
                    }
                    ServerPlayer online = s.server.getPlayerList().getPlayer(facc.usernameCanonical);
                    AuthSession sess = online != null ? s.sessionOf(online) : null;
                    if (online != null && sess != null) {
                        boolean wasAuthed = sess.state == AuthState.AUTHENTICATED;
                        if (wasAuthed) {
                            sess.state = AuthState.UNAUTHENTICATED;
                            ApiRuntime.dispatch(new UniLoginLogoutEvent(System.currentTimeMillis(), sess.playerId, sess.username, LogoutReason.ADMIN_RESET));
                        }
                        s.chat(online, "unilogin.kick.unregistered", Map.of());
                        if (sess.hello) {
                            s.send(sess, new io.github.codfish789.unilogin.core.protocol.Messages.Kick(ResultCode.ERR_ADMIN_DISCONNECT.code(), 0));
                        }
                        s.disconnect(online, "unilogin.kick.unregistered", Map.of());
                        s.closeSessionPublic(sess, "admin-unregister");
                    }
                    auditCmd(s, actor, "unregister", facc.usernameCanonical, facc.uuid, "SUCCESS", null, Map.of("online", online != null));
                    reply(actor.source, "unilogin.cmd.unregister.success", Map.of("player", facc.usernameCanonical));
                });
            });
        } catch (RejectedExecutionException e) {
            auditCmd(s, actor, "unregister", target, null, "ERROR", "ERR_SERVER_BUSY", Map.of());
            return reply(actor.source, "unilogin.error.server_busy", Map.of());
        }
        return 1;
    }

    private static int adminChangePassword(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 3 || !validTargetName(t[1]) || t[2].isEmpty()) {
            return reply(actor.source, "unilogin.error.usage", Map.of("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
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
                boolean storageErr = false;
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
                    storageErr = true;
                }
                final Database.AccountRecord facc = acc;
                final ResultCode fPolicyErr = policyErr;
                final Database.ChangeResult fcr = cr;
                final boolean fErr = storageErr;
                s.server.execute(() -> {
                    if (fErr) {
                        auditCmd(s, actor, "changepassword", facc != null ? facc.usernameCanonical : target,
                                facc != null ? facc.uuid : null, "ERROR", "ERR_STORAGE_UNAVAILABLE", Map.of());
                        reply(actor.source, "unilogin.error.storage_unavailable", Map.of());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "changepassword", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", Map.of());
                        reply(actor.source, "unilogin.error.target_not_found", Map.of());
                        return;
                    }
                    if (fPolicyErr != null) {
                        auditCmd(s, actor, "changepassword", facc.usernameCanonical, facc.uuid, "DENIED", fPolicyErr.symbol(), Map.of());
                        reply(actor.source, UniLoginServer.errorKeyFor(fPolicyErr.code()), policyArgs(s));
                        return;
                    }
                    final String targetName = facc.usernameCanonical;
                    final String targetUuid = facc.uuid;
                    if (fcr == Database.ChangeResult.OK) {
                        ServerPlayer online = s.server.getPlayerList().getPlayer(targetName);
                        if (online != null && (actor.player == null || !online.getUUID().equals(actor.player.getUUID()))) {
                            AuthSession sess = s.sessionOf(online);
                            if (sess != null) {
                                boolean wasAuthed = sess.state == AuthState.AUTHENTICATED;
                                if (wasAuthed) {
                                    ApiRuntime.dispatch(new UniLoginLogoutEvent(System.currentTimeMillis(), sess.playerId, sess.username, LogoutReason.ADMIN_PASSWORD_CHANGE));
                                }
                                if (sess.hello) {
                                    s.send(sess, new io.github.codfish789.unilogin.core.protocol.Messages.Kick(ResultCode.ERR_ADMIN_DISCONNECT.code(), 0));
                                }
                                s.disconnect(online, "unilogin.kick.passwordChanged", Map.of());
                                s.closeSessionPublic(sess, "admin-changepassword");
                            }
                        }
                        auditCmd(s, actor, "changepassword", targetName, targetUuid, "SUCCESS", null, Map.of("adminReset", true));
                        reply(actor.source, "unilogin.cmd.changepassword.success", Map.of("player", targetName));
                    } else if (fcr == Database.ChangeResult.NOT_FOUND) {
                        auditCmd(s, actor, "changepassword", targetName, targetUuid, "DENIED", "ERR_TARGET_NOT_FOUND", Map.of());
                        reply(actor.source, "unilogin.error.target_not_found", Map.of());
                    } else {
                        auditCmd(s, actor, "changepassword", targetName, targetUuid, "ERROR", "ERR_STORAGE_UNAVAILABLE", Map.of());
                        reply(actor.source, "unilogin.error.storage_unavailable", Map.of());
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            return reply(actor.source, "unilogin.error.server_busy", Map.of());
        }
        return 1;
    }

    private static int adminForceLogin(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 2 || !validTargetName(t[1])) {
            return reply(actor.source, "unilogin.error.usage", Map.of("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        String target = t[1];
        ServerPlayer online = s.server.getPlayerList().getPlayer(target);
        if (online == null) {
            auditCmd(s, actor, "forcelogin", target, null, "DENIED", "ERR_TARGET_NOT_ONLINE", Map.of());
            return reply(actor.source, "unilogin.error.target_not_online", Map.of());
        }
        AuthSession sess = s.sessionOf(online);
        if (sess == null || sess.closed) {
            return reply(actor.source, "unilogin.error.target_not_online", Map.of());
        }
        if (sess.state == AuthState.AUTHENTICATED || sess.state == AuthState.EXEMPT) {
            auditCmd(s, actor, "forcelogin", sess.username, sess.playerId.toString(), "DENIED", "ERR_ALREADY_AUTHENTICATED", Map.of());
            return reply(actor.source, "unilogin.error.already_authenticated", Map.of());
        }
        if (sess.inFlight || sess.state == AuthState.AUTHENTICATING) {
            auditCmd(s, actor, "forcelogin", sess.username, sess.playerId.toString(), "DENIED", "ERR_REQUEST_IN_FLIGHT", Map.of());
            return reply(actor.source, "unilogin.error.in_flight", Map.of());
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
                    // H-02: validate attemptToken, inFlight and state before starting force-login commit.
                    if (s.sessionOf(online) != fs || fs.closed || fs.attemptToken != token
                            || fs.inFlight || fs.state != AuthState.UNAUTHENTICATED) {
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "DENIED", "ERR_TARGET_NOT_FOUND", Map.of());
                        reply(actor.source, "unilogin.error.target_not_found", Map.of());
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
                        auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "DENIED", "ERR_PREAUTH_DENIED", Map.of());
                        reply(actor.source, "unilogin.error.preauth_denied", Map.of());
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
                                    // H-02: populate fs.account and delegate through beginRestoreBeforeAuth / finalizeAuthSuccess.
                                    fs.account = flr.account;
                                    s.completeForceLogin(fs, online, flr.account, token,
                                            () -> {
                                                auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "SUCCESS", null, Map.of());
                                                reply(actor.source, "unilogin.cmd.forcelogin.success", Map.of("player", fs.username));
                                            },
                                            () -> {
                                                auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "ERROR", "ERR_RESTORE_FAILED", Map.of());
                                                reply(actor.source, "unilogin.error.restore_failed", Map.of());
                                            });
                                } else if (flr != null && flr.status == Database.AccountStatus.BANNED) {
                                    fs.inFlight = false;
                                    fs.state = AuthState.UNAUTHENTICATED;
                                    auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "DENIED", "ERR_ACCOUNT_TEMP_BANNED", Map.of());
                                    reply(actor.source, "unilogin.error.account_temp_banned", Map.of("minutes", Math.max(1, (flr.banRemainingMs + 59_999L) / 60_000L)));
                                } else {
                                    fs.inFlight = false;
                                    fs.state = AuthState.UNAUTHENTICATED;
                                    auditCmd(s, actor, "forcelogin", fs.username, fs.playerId.toString(), "ERROR", "ERR_STORAGE_UNAVAILABLE", Map.of());
                                    reply(actor.source, "unilogin.error.storage_unavailable", Map.of());
                                }
                            });
                        });
                    } catch (RejectedExecutionException e) {
                        fs.inFlight = false;
                        fs.state = AuthState.UNAUTHENTICATED;
                        reply(actor.source, "unilogin.error.server_busy", Map.of());
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            return reply(actor.source, "unilogin.error.server_busy", Map.of());
        }
        return 1;
    }

    private static int adminBindUuid(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 3 || !validTargetName(t[1])) {
            return reply(actor.source, "unilogin.error.usage", Map.of("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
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
            auditCmd(s, actor, "binduuid", target, null, "DENIED", "ERR_INVALID_ARGUMENT", Map.of());
            return reply(actor.source, "unilogin.error.invalid_argument", Map.of());
        }
        final String lower = target.toLowerCase(Locale.ROOT);
        try {
            s.authPool.execute(() -> {
                Database.AccountRecord acc = null;
                Database.BindOutcome bo = null;
                boolean offlineCollision = false;
                boolean storageErr = false;
                try {
                    acc = s.db.findAccountByUsernameLower(lower);
                    if (acc != null) {
                        if (canonicalUuid.equals(acc.offlineUuid)) {
                            offlineCollision = true;
                        } else {
                            bo = s.db.bindUuidAdmin(acc.id, canonicalUuid, System.currentTimeMillis());
                        }
                    }
                } catch (Database.StorageException e) {
                    storageErr = true;
                }
                final Database.AccountRecord facc = acc;
                final Database.BindOutcome fbo = bo;
                final boolean fOffline = offlineCollision;
                final boolean fErr = storageErr;
                s.server.execute(() -> {
                    if (fErr) {
                        auditCmd(s, actor, "binduuid", target, canonicalUuid, "ERROR", "ERR_STORAGE_UNAVAILABLE", Map.of());
                        reply(actor.source, "unilogin.error.storage_unavailable", Map.of());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "binduuid", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", Map.of());
                        reply(actor.source, "unilogin.error.target_not_found", Map.of());
                        return;
                    }
                    if (fOffline) {
                        auditCmd(s, actor, "binduuid", facc.usernameCanonical, null, "DENIED", "ERR_INVALID_ARGUMENT", Map.of());
                        reply(actor.source, "unilogin.error.invalid_argument", Map.of());
                        return;
                    }
                    switch (fbo.status) {
                        case OK: {
                            s.audit.log("MIGRATION", "INFO", actor.name, actor.uuid, actor.ip, "admin_binduuid", facc.usernameCanonical,
                                    canonicalUuid, "SUCCESS", null, Map.of("oldSource", facc.authSource, "newSource", "PREMIUM_VERIFIED", "boundUuid", canonicalUuid));
                            auditCmd(s, actor, "binduuid", facc.usernameCanonical, canonicalUuid, "SUCCESS", null, Map.of("boundUuid", canonicalUuid));
                            reply(actor.source, "unilogin.cmd.binduuid.success", Map.of("player", facc.usernameCanonical, "uuid", canonicalUuid));
                            break;
                        }
                        case UUID_ALREADY_BOUND:
                            auditCmd(s, actor, "binduuid", facc.usernameCanonical, canonicalUuid, "DENIED", "ERR_UUID_ALREADY_BOUND", Map.of());
                            reply(actor.source, "unilogin.error.uuid_already_bound", Map.of());
                            break;
                        case UUID_IN_USE:
                            auditCmd(s, actor, "binduuid", facc.usernameCanonical, canonicalUuid, "DENIED", "ERR_UUID_IN_USE", Map.of());
                            reply(actor.source, "unilogin.error.uuid_in_use", Map.of());
                            break;
                        default:
                            auditCmd(s, actor, "binduuid", facc.usernameCanonical, canonicalUuid, "DENIED", "ERR_TARGET_NOT_FOUND", Map.of());
                            reply(actor.source, "unilogin.error.target_not_found", Map.of());
                            break;
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            auditCmd(s, actor, "binduuid", target, canonicalUuid, "ERROR", "ERR_SERVER_BUSY", Map.of());
            return reply(actor.source, "unilogin.error.server_busy", Map.of());
        }
        return 1;
    }

    private static int adminMigrate(UniLoginServer s, Actor actor, String[] t) {
        if (t.length != 2 || !validTargetName(t[1])) {
            return reply(actor.source, "unilogin.error.usage", Map.of("usage", arg(actor.source, "unilogin.cmd.usage.admin")));
        }
        final String target = t[1];
        final String lower = target.toLowerCase(Locale.ROOT);
        final long now = System.currentTimeMillis();
        final UniLoginServer.PendingMigration pm = s.pendingMigration(lower, now);
        try {
            s.authPool.execute(() -> {
                Database.AccountRecord acc = null;
                Database.BindOutcome bo = null;
                boolean uuidAlreadyDifferent = false;
                boolean storageErr = false;
                try {
                    acc = s.db.findAccountByUsernameLower(lower);
                    if (acc != null && pm != null) {
                        if (acc.uuid != null && !acc.uuid.equals(pm.uuid)) {
                            uuidAlreadyDifferent = true;
                        } else {
                            bo = s.db.bindUuidAdmin(acc.id, pm.uuid, now);
                        }
                    }
                } catch (Database.StorageException e) {
                    storageErr = true;
                }
                final Database.AccountRecord facc = acc;
                final Database.BindOutcome fbo = bo;
                final boolean fDiff = uuidAlreadyDifferent;
                final boolean fErr = storageErr;
                s.server.execute(() -> {
                    if (fErr) {
                        auditCmd(s, actor, "migrate", target, null, "ERROR", "ERR_STORAGE_UNAVAILABLE", Map.of());
                        reply(actor.source, "unilogin.error.storage_unavailable", Map.of());
                        return;
                    }
                    if (facc == null) {
                        auditCmd(s, actor, "migrate", target, null, "DENIED", "ERR_TARGET_NOT_FOUND", Map.of());
                        reply(actor.source, "unilogin.error.target_not_found", Map.of());
                        return;
                    }
                    if (pm == null) {
                        auditCmd(s, actor, "migrate", facc.usernameCanonical, null, "DENIED", "ERR_NO_PENDING_MIGRATION", Map.of());
                        reply(actor.source, "unilogin.error.no_pending_migration", Map.of());
                        return;
                    }
                    if (fDiff) {
                        auditCmd(s, actor, "migrate", facc.usernameCanonical, pm.uuid, "DENIED", "ERR_UUID_ALREADY_BOUND", Map.of());
                        reply(actor.source, "unilogin.error.uuid_already_bound", Map.of());
                        return;
                    }
                    switch (fbo.status) {
                        case OK: {
                            s.pendingMigrations.remove(lower);
                            s.audit.log("MIGRATION", "INFO", actor.name, actor.uuid, actor.ip, "admin_migrate", facc.usernameCanonical,
                                    pm.uuid, "SUCCESS", null, Map.of("oldSource", facc.authSource, "newSource", "PREMIUM_VERIFIED", "boundUuid", pm.uuid));
                            auditCmd(s, actor, "migrate", facc.usernameCanonical, pm.uuid, "SUCCESS", null, Map.of("boundUuid", pm.uuid));
                            reply(actor.source, "unilogin.cmd.migrate.success", Map.of("player", facc.usernameCanonical, "uuid", pm.uuid));
                            break;
                        }
                        case UUID_IN_USE:
                            auditCmd(s, actor, "migrate", facc.usernameCanonical, pm.uuid, "DENIED", "ERR_UUID_IN_USE", Map.of());
                            reply(actor.source, "unilogin.error.uuid_in_use", Map.of());
                            break;
                        case UUID_ALREADY_BOUND:
                            auditCmd(s, actor, "migrate", facc.usernameCanonical, pm.uuid, "DENIED", "ERR_UUID_ALREADY_BOUND", Map.of());
                            reply(actor.source, "unilogin.error.uuid_already_bound", Map.of());
                            break;
                        default:
                            auditCmd(s, actor, "migrate", facc.usernameCanonical, pm.uuid, "DENIED", "ERR_TARGET_NOT_FOUND", Map.of());
                            reply(actor.source, "unilogin.error.target_not_found", Map.of());
                            break;
                    }
                });
            });
        } catch (RejectedExecutionException e) {
            auditCmd(s, actor, "migrate", target, null, "ERROR", "ERR_SERVER_BUSY", Map.of());
            return reply(actor.source, "unilogin.error.server_busy", Map.of());
        }
        return 1;
    }
}
