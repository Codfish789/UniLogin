package io.github.codfish789.unilogin.core;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.CommandNode;
import io.github.codfish789.unilogin.api.AuthSource;
import io.github.codfish789.unilogin.api.LogoutReason;
import io.github.codfish789.unilogin.api.RegistrationTrigger;
import io.github.codfish789.unilogin.api.event.UniLoginLogoutEvent;
import io.github.codfish789.unilogin.api.event.UniLoginRegisterEvent;
import io.github.codfish789.unilogin.core.AuthManager.Session;
import io.github.codfish789.unilogin.crypto.PasswordHasher;
import io.github.codfish789.unilogin.protocol.Protocol;
import io.github.codfish789.unilogin.storage.Account;
import io.github.codfish789.unilogin.storage.AccountDao;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.rcon.RconConsoleSource;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Brigadier command surface (RUNTIME.md §6): /login, /register, /logout, /changepassword,
 * /unregister, /unilogin (admin subcommands + gui/help) and configurable aliases.
 * Passwords are read as greedy strings (never parsed by Brigadier selectors) and never echoed.
 */
public final class UniLoginCommands {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");
    private static final Set<String> registeredAliases = new HashSet<>();
    private static final Map<String, PendingPurge> pendingPurges = new ConcurrentHashMap<>();
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC);
    private static final String[] ROOT_NAMES = {"login", "register", "logout", "changepassword", "unregister", "unilogin"};

    private static final class PendingPurge {
        final int days;
        final long expireAt;

        PendingPurge(int days, long expireAt) {
            this.days = days;
            this.expireAt = expireAt;
        }
    }

    private UniLoginCommands() {
    }

    private static AuthManager auth() {
        return UniLoginRuntime.auth();
    }

    private static Config cfg() {
        AuthManager a = auth();
        return a != null ? a.config() : ConfigLoader.defaults();
    }

    // ------------------------------------------------------------------ registration

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        ensureRoots(d);
        syncAliases(d);
    }

    private static void ensureRoots(CommandDispatcher<CommandSourceStack> d) {
        if (d.getRoot().getChild("login") != null) {
            return;
        }
        d.register(net.minecraft.commands.Commands.literal("login")
                .executes(c -> usage(c, "unilogin.cmd.usage.login"))
                .then(net.minecraft.commands.Commands.argument("args", StringArgumentType.greedyString())
                        .executes(c -> onLogin(c, arg(c)))));
        d.register(net.minecraft.commands.Commands.literal("register")
                .executes(c -> usage(c, "unilogin.cmd.usage.register"))
                .then(net.minecraft.commands.Commands.argument("args", StringArgumentType.greedyString())
                        .executes(c -> onRegister(c, arg(c)))));
        d.register(net.minecraft.commands.Commands.literal("logout")
                .executes(UniLoginCommands::onLogout));
        d.register(net.minecraft.commands.Commands.literal("changepassword")
                .executes(c -> usage(c, "unilogin.cmd.usage.changepassword"))
                .then(net.minecraft.commands.Commands.argument("args", StringArgumentType.greedyString())
                        .executes(c -> onChangePassword(c, arg(c)))));
        d.register(net.minecraft.commands.Commands.literal("unregister")
                .executes(c -> usage(c, "unilogin.cmd.usage.unregister"))
                .then(net.minecraft.commands.Commands.argument("args", StringArgumentType.greedyString())
                        .executes(c -> onUnregister(c, arg(c)))));
        d.register(net.minecraft.commands.Commands.literal("unilogin")
                .executes(c -> onUnilogin(c, ""))
                .then(net.minecraft.commands.Commands.argument("args", StringArgumentType.greedyString())
                        .executes(c -> onUnilogin(c, arg(c)))));
    }

    /** Re-registers aliases after a reload (removes stale aliases, adds current ones). */
    public static void syncAliases(CommandDispatcher<CommandSourceStack> d) {
        Config cfg = cfg();
        for (String old : new ArrayList<>(registeredAliases)) {
            boolean rootName = false;
            for (String r : ROOT_NAMES) {
                if (r.equals(old)) {
                    rootName = true;
                    break;
                }
            }
            if (!rootName) {
                d.getRoot().getChildren().removeIf(n -> n.getName().equals(old));
            }
        }
        registeredAliases.clear();
        addAlias(d, cfg.aliasLogin, "login");
        addAlias(d, cfg.aliasRegister, "register");
        addAlias(d, cfg.aliasChangepassword, "changepassword");
        addAlias(d, cfg.aliasLogout, "logout");
        addAlias(d, cfg.aliasUnregister, "unregister");
        addAlias(d, cfg.aliasUnilogin, "unilogin");
    }

    private static void addAlias(CommandDispatcher<CommandSourceStack> d, String alias, String root) {
        if (alias == null || alias.isEmpty() || alias.equalsIgnoreCase(root)) {
            return;
        }
        // M-10: never clobber existing vanilla/mod commands with configured aliases.
        if (d.getRoot().getChild(alias) != null) {
            LOG.warn("UniLogin: skipping command alias '{}' for '{}' because a command with that name already exists", alias, root);
            return;
        }
        // M-10: explicit literal nodes (never Brigadier redirect nodes, which fail for 0-arg / greedy-arg roots).
        switch (root) {
            case "login":
                d.register(net.minecraft.commands.Commands.literal(alias)
                        .executes(c -> usage(c, "unilogin.cmd.usage.login"))
                        .then(net.minecraft.commands.Commands.argument("args", StringArgumentType.greedyString())
                                .executes(c -> onLogin(c, arg(c)))));
                break;
            case "register":
                d.register(net.minecraft.commands.Commands.literal(alias)
                        .executes(c -> usage(c, "unilogin.cmd.usage.register"))
                        .then(net.minecraft.commands.Commands.argument("args", StringArgumentType.greedyString())
                                .executes(c -> onRegister(c, arg(c)))));
                break;
            case "logout":
                d.register(net.minecraft.commands.Commands.literal(alias)
                        .executes(UniLoginCommands::onLogout));
                break;
            case "changepassword":
                d.register(net.minecraft.commands.Commands.literal(alias)
                        .executes(c -> usage(c, "unilogin.cmd.usage.changepassword"))
                        .then(net.minecraft.commands.Commands.argument("args", StringArgumentType.greedyString())
                                .executes(c -> onChangePassword(c, arg(c)))));
                break;
            case "unregister":
                d.register(net.minecraft.commands.Commands.literal(alias)
                        .executes(c -> usage(c, "unilogin.cmd.usage.unregister"))
                        .then(net.minecraft.commands.Commands.argument("args", StringArgumentType.greedyString())
                                .executes(c -> onUnregister(c, arg(c)))));
                break;
            case "unilogin":
                d.register(net.minecraft.commands.Commands.literal(alias)
                        .executes(c -> onUnilogin(c, ""))
                        .then(net.minecraft.commands.Commands.argument("args", StringArgumentType.greedyString())
                                .executes(c -> onUnilogin(c, arg(c)))));
                break;
            default:
                return;
        }
        registeredAliases.add(alias);
    }

    private static String arg(CommandContext<CommandSourceStack> ctx) {
        return StringArgumentType.getString(ctx, "args");
    }

    private static ServerPlayer player(CommandSourceStack src) {
        Entity e = src.getEntity();
        return e instanceof ServerPlayer p ? p : null;
    }

    /** C-01 pure policy helper: delegates to {@link SecurityPolicies#canExecuteAdmin}. */
    public static boolean canExecuteAdmin(boolean isPlayer, boolean playerAuthenticated,
                                          boolean hasEntity, boolean isTrustedConsoleOrRcon,
                                          boolean hasRequiredPermission) {
        return SecurityPolicies.canExecuteAdmin(isPlayer, playerAuthenticated, hasEntity,
                isTrustedConsoleOrRcon, hasRequiredPermission);
    }

    /** C-01 pure policy helper: delegates to {@link SecurityPolicies#resolveActorName}. */
    public static String resolveActorName(String playerName, String textName,
                                          boolean isMinecraftServer, boolean isRcon) {
        return SecurityPolicies.resolveActorName(playerName, textName, isMinecraftServer, isRcon);
    }

    private static String localeOf(CommandSourceStack src) {
        AuthManager a = auth();
        if (a == null) {
            return "en_us";
        }
        ServerPlayer p = player(src);
        if (p != null) {
            Session s = a.session(p.getUUID());
            if (s != null) {
                return s.locale;
            }
        }
        return a.config().defaultLocale;
    }

    private static void reply(CommandSourceStack src, String key, Map<String, String> params) {
        AuthManager a = auth();
        Map<String, String> pm = params == null ? java.util.Collections.emptyMap() : params;
        if (a == null) {
            src.sendSystemMessage(Component.literal(key));
            return;
        }
        ServerPlayer p = player(src);
        if (p != null) {
            p.sendSystemMessage(McText.chat(a.i18n(), localeOf(src), key, pm));
        } else {
            src.sendSystemMessage(Component.literal(a.i18n().plain(a.config().defaultLocale, key, pm)));
        }
    }

    private static int usage(CommandContext<CommandSourceStack> ctx, String usageKey) {
        AuthManager a = auth();
        String usage = a == null ? usageKey : a.i18n().plain(localeOf(ctx.getSource()), usageKey, java.util.Collections.emptyMap());
        reply(ctx.getSource(), "unilogin.error.usage", Map.of("usage", usage));
        return 0;
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return m;
    }

    private static boolean validTargetName(String name) {
        if (name == null || name.isEmpty() || name.length() > 16) {
            return false;
        }
        if (name.toLowerCase(Locale.ROOT).length() > 32) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return false;
            }
        }
        return true;
    }

    private static String fmtTime(long ms, String neverText) {
        return ms <= 0 ? neverText : UTC.format(Instant.ofEpochMilli(ms));
    }

    private static void auditAdmin(AuthManager a, CommandSourceStack src, String action, String target, String result,
                                   String reason, Map<String, Object> detail) {
        String actor = actorName(src);
        String actorUuid = null;
        String actorIp = null;
        ServerPlayer p = player(src);
        if (p != null) {
            actorUuid = p.getUUID().toString();
            Session s = a.session(p.getUUID());
            if (s != null && s.arrival != null) {
                actorIp = s.arrival.effectiveIp;
            }
        }
        a.audit().record("ADMIN_CMD", "INFO", actor, actorUuid, actorIp, action, target, null, result,
                reason, detail == null ? java.util.Collections.emptyMap() : detail);
    }

    private static boolean hasAdmin(AuthManager a, CommandSourceStack src, String sub) {
        ServerPlayer p = player(src);
        boolean hasPerm = src.hasPermission(a.config().adminOpLevel);
        if (p != null) {
            return canExecuteAdmin(true, a.isAuthenticated(p.getUUID()), true, false, hasPerm);
        }
        boolean trustedConsole = src.source instanceof MinecraftServer || src.source instanceof RconConsoleSource;
        return canExecuteAdmin(false, false, src.getEntity() != null, trustedConsole, hasPerm);
    }

    private static void denied(AuthManager a, CommandSourceStack src, String sub, String target) {
        auditAdmin(a, src, sub, target, "DENIED", "NO_PERMISSION", null);
        reply(src, "unilogin.error.no_permission", java.util.Collections.emptyMap());
    }


    // ------------------------------------------------------------------ player commands

    private static int onLogin(CommandContext<CommandSourceStack> ctx, String args) {
        CommandSourceStack src = ctx.getSource();
        try {
            ServerPlayer p = player(src);
            if (p == null) {
                reply(src, "unilogin.error.player_only", java.util.Collections.emptyMap());
                return 0;
            }
            AuthManager a = auth();
            if (a == null) {
                return 0;
            }
            if (args == null || args.isEmpty()) {
                return usage(ctx, "unilogin.cmd.usage.login");
            }
            if ("gui".equals(args)) {
                a.requestGuiFromCommand(p);
                return 1;
            }
            a.commandLogin(p, args);
            return 1;
        } catch (Throwable t) {
            LOG.error("UniLogin: /login command failed ({})", t.getClass().getSimpleName());
            reply(src, "unilogin.error.internal_error", java.util.Collections.emptyMap());
            return 0;
        }
    }

    private static int onRegister(CommandContext<CommandSourceStack> ctx, String args) {
        CommandSourceStack src = ctx.getSource();
        try {
            ServerPlayer p = player(src);
            if (p == null) {
                reply(src, "unilogin.error.player_only", java.util.Collections.emptyMap());
                return 0;
            }
            AuthManager a = auth();
            if (a == null) {
                return 0;
            }
            String[] tok = args == null ? new String[0] : args.split(" ", -1);
            if (tok.length != 2 || tok[0].isEmpty() || tok[1].isEmpty()) {
                return usage(ctx, "unilogin.cmd.usage.register");
            }
            a.commandRegister(p, tok[0], tok[1]);
            return 1;
        } catch (Throwable t) {
            LOG.error("UniLogin: /register command failed ({})", t.getClass().getSimpleName());
            reply(src, "unilogin.error.internal_error", java.util.Collections.emptyMap());
            return 0;
        }
    }

    private static int onChangePassword(CommandContext<CommandSourceStack> ctx, String args) {
        CommandSourceStack src = ctx.getSource();
        try {
            ServerPlayer p = player(src);
            if (p == null) {
                reply(src, "unilogin.error.player_only", java.util.Collections.emptyMap());
                return 0;
            }
            AuthManager a = auth();
            if (a == null) {
                return 0;
            }
            String[] tok = args == null ? new String[0] : args.split(" ", -1);
            if (tok.length != 2 || tok[0].isEmpty() || tok[1].isEmpty()) {
                return usage(ctx, "unilogin.cmd.usage.changepassword");
            }
            a.commandChangePassword(p, tok[0], tok[1]);
            return 1;
        } catch (Throwable t) {
            LOG.error("UniLogin: /changepassword command failed ({})", t.getClass().getSimpleName());
            reply(src, "unilogin.error.internal_error", java.util.Collections.emptyMap());
            return 0;
        }
    }

    private static int onLogout(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        try {
            ServerPlayer p = player(src);
            if (p == null) {
                reply(src, "unilogin.error.player_only", java.util.Collections.emptyMap());
                return 0;
            }
            AuthManager a = auth();
            if (a == null) {
                return 0;
            }
            a.commandLogout(p);
            return 1;
        } catch (Throwable t) {
            LOG.error("UniLogin: /logout command failed ({})", t.getClass().getSimpleName());
            reply(src, "unilogin.error.internal_error", java.util.Collections.emptyMap());
            return 0;
        }
    }

    private static int onUnregister(CommandContext<CommandSourceStack> ctx, String args) {
        CommandSourceStack src = ctx.getSource();
        try {
            ServerPlayer p = player(src);
            if (p == null) {
                reply(src, "unilogin.error.player_only", java.util.Collections.emptyMap());
                return 0;
            }
            AuthManager a = auth();
            if (a == null) {
                return 0;
            }
            if (args == null || args.isEmpty() || args.indexOf(' ') >= 0) {
                return usage(ctx, "unilogin.cmd.usage.unregister");
            }
            a.commandUnregister(p, args);
            return 1;
        } catch (Throwable t) {
            LOG.error("UniLogin: /unregister command failed ({})", t.getClass().getSimpleName());
            reply(src, "unilogin.error.internal_error", java.util.Collections.emptyMap());
            return 0;
        }
    }

    // ------------------------------------------------------------------ /unilogin

    private static int onUnilogin(CommandContext<CommandSourceStack> ctx, String args) {
        CommandSourceStack src = ctx.getSource();
        AuthManager a = auth();
        if (a == null) {
            reply(src, "unilogin.error.internal_error", java.util.Collections.emptyMap());
            return 0;
        }
        String trimmed = args == null ? "" : args.strip();
        if (trimmed.isEmpty() || "help".equalsIgnoreCase(trimmed)) {
            ServerPlayer p = player(src);
            if (p != null && !a.isAuthenticated(p.getUUID())) {
                reply(src, "unilogin.error.command_not_allowed", java.util.Collections.emptyMap());
                return 0;
            }
            reply(src, "unilogin.cmd.help", java.util.Collections.emptyMap());
            return 1;
        }
        String[] parts = trimmed.split(" ", 3);
        String sub = parts[0].toLowerCase(Locale.ROOT);
        String rest = trimmed.substring(parts[0].length()).stripLeading();

        if ("gui".equals(sub)) {
            ServerPlayer p = player(src);
            if (p == null) {
                reply(src, "unilogin.error.player_only", java.util.Collections.emptyMap());
                return 0;
            }
            a.requestGuiFromCommand(p);
            return 1;
        }
        if (!hasAdmin(a, src, sub)) {
            denied(a, src, sub, null);
            return 0;
        }
        try {
            switch (sub) {
                case "register":
                    return adminRegister(src, a, rest);
                case "unregister":
                    return adminUnregister(src, a, rest);
                case "changepassword":
                    return adminChangePassword(src, a, rest);
                case "forcelogin":
                    return adminForceLogin(src, a, rest);
                case "unban":
                    return adminUnban(src, a, rest);
                case "info":
                    return adminInfo(src, a, rest);
                case "binduuid":
                    return adminBindUuid(src, a, rest);
                case "migrate":
                    return adminMigrate(src, a, rest);
                case "reload":
                    return adminReload(src, a, rest);
                case "purge":
                    return adminPurge(src, a, rest);
                default:
                    reply(src, "unilogin.error.invalid_argument", java.util.Collections.emptyMap());
                    return 0;
            }
        } catch (Throwable t) {
            reply(src, "unilogin.error.internal_error", java.util.Collections.emptyMap());
            return 0;
        }
    }

    private static int adminRegister(CommandSourceStack src, AuthManager a, String rest) {
        String[] parts = rest.split(" ", 2);
        if (parts.length < 2 || !validTargetName(parts[0]) || parts[1].isEmpty()) {
            return adminUsage(src, "unilogin.cmd.usage.admin");
        }
        final String target = parts[0];
        final String password = parts[1];
        final Config cfg = a.config();
        int policy = AuthLogic.validateNewPassword(cfg, password, target);
        if (policy != 0) {
            Map<String, String> p = params("min", Integer.toString(cfg.minPasswordLength), "max", Integer.toString(cfg.maxPasswordLength));
            reply(src, AuthManager.errorKeyFor(policy), p);
            auditAdmin(a, src, "register", target, "DENIED", "ERR_PASSWORD_POLICY", null);
            return 0;
        }
        boolean submitted = a.submitAuth(() -> {
            try {
                final String hash = PasswordHasher.hash(password, cfg.bcryptCost);
                final long now = System.currentTimeMillis();
                final String lower = target.toLowerCase(Locale.ROOT);
                Integer id = a.storage().write(c -> {
                    if (AccountDao.findByName(c, cfg.tablePrefix, lower, false) != null) {
                        return -1;
                    }
                    Account na = new Account();
                    na.usernameLower = lower;
                    na.usernameCanonical = target;
                    na.uuid = null;
                    na.offlineUuid = ApiBridge.offlineUuid(target).toString();
                    na.authSource = "OFFLINE";
                    na.passwordHash = hash;
                    na.registerIp = "ADMIN";
                    na.registerTime = now;
                    na.passwordUpdatedAt = now;
                    na.updatedAt = now;
                    try {
                        return (int) AccountDao.insert(c, cfg.tablePrefix, na);
                    } catch (SQLException e) {
                        if (UniqueViolation.matches(e)) {
                            return -1;
                        }
                        throw e;
                    }
                });
                a.postToMain(() -> {
                    if (id == null || id < 0) {
                        reply(src, "unilogin.error.already_registered", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "register", target, "DENIED", "ERR_ALREADY_REGISTERED", null);
                        return;
                    }
                    Session ts = a.sessionByName(target);
                    ApiBridge.dispatch(new UniLoginRegisterEvent(now, ts == null ? null : ts.uuid, target,
                            AuthSource.OFFLINE, RegistrationTrigger.ADMIN_REGISTER));
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("authSource", "OFFLINE");
                    detail.put("registerIp", "ADMIN");
                    auditAdmin(a, src, "register", target, "SUCCESS", null, detail);
                    a.audit().record("REGISTER", "INFO", actorName(src), actorUuid(src), null, "admin", target, null,
                            "SUCCESS", null, detail);
                    reply(src, "unilogin.cmd.register.success", Map.of("player", target));
                });
            } catch (Throwable t) {
                a.postToMain(() -> {
                    reply(src, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap());
                    auditAdmin(a, src, "register", target, "ERROR", "STORAGE_UNAVAILABLE", null);
                });
            }
        });
        if (!submitted) {
            reply(src, "unilogin.error.server_busy", java.util.Collections.emptyMap());
            return 0;
        }
        return 1;
    }

    private static String actorName(CommandSourceStack src) {
        ServerPlayer p = player(src);
        return resolveActorName(p == null ? null : p.getGameProfile().getName(),
                src.getTextName(),
                src.source instanceof MinecraftServer,
                src.source instanceof RconConsoleSource);
    }

    private static String actorUuid(CommandSourceStack src) {
        ServerPlayer p = player(src);
        return p == null ? null : p.getUUID().toString();
    }

    private static int adminUnregister(CommandSourceStack src, AuthManager a, String rest) {
        String target = rest.strip();
        if (target.isEmpty() || target.indexOf(' ') >= 0 || !validTargetName(target)) {
            return adminUsage(src, "unilogin.cmd.usage.admin");
        }
        final Config cfg = a.config();
        final String lower = target.toLowerCase(Locale.ROOT);
        boolean submitted = a.submitAuth(() -> {
            try {
                final long now = System.currentTimeMillis();
                String[] foundName = new String[1];
                boolean deleted = a.storage().write(c -> {
                    Account acc = AccountDao.findByName(c, cfg.tablePrefix, lower, a.storage().useForUpdate());
                    if (acc == null) {
                        return false;
                    }
                    foundName[0] = acc.usernameCanonical;
                    return AccountDao.deleteById(c, cfg.tablePrefix, acc.id);
                });
                a.postToMain(() -> {
                    if (!deleted) {
                        reply(src, "unilogin.error.target_not_found", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "unregister", target, "DENIED", "ERR_TARGET_NOT_FOUND", null);
                        return;
                    }
                    Session ts = a.sessionByName(target);
                    boolean online = ts != null;
                    if (ts != null) {
                        boolean wasAuth = ts.state == AuthManager.State.AUTHENTICATED;
                        if (wasAuth) {
                            ApiBridge.dispatch(new UniLoginLogoutEvent(now, ts.uuid, ts.username, LogoutReason.ADMIN_RESET));
                        }
                        a.adminKick(ts, "unilogin.kick.unregistered", null, false);
                    }
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("online", online);
                    auditAdmin(a, src, "unregister", foundName[0], "SUCCESS", null, detail);
                    reply(src, "unilogin.cmd.unregister.success", Map.of("player", foundName[0]));
                });
            } catch (Throwable t) {
                a.postToMain(() -> {
                    reply(src, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap());
                    auditAdmin(a, src, "unregister", target, "ERROR", "STORAGE_UNAVAILABLE", null);
                });
            }
        });
        if (!submitted) {
            reply(src, "unilogin.error.server_busy", java.util.Collections.emptyMap());
            return 0;
        }
        return 1;
    }

    private static int adminChangePassword(CommandSourceStack src, AuthManager a, String rest) {
        String[] parts = rest.split(" ", 2);
        if (parts.length < 2 || parts[1].isEmpty() || !validTargetName(parts[0])) {
            return adminUsage(src, "unilogin.cmd.usage.admin");
        }
        final String target = parts[0];
        final String newPassword = parts[1];
        final Config cfg = a.config();
        int policy = AuthLogic.validateNewPassword(cfg, newPassword, target);
        if (policy != 0) {
            Map<String, String> p = params("min", Integer.toString(cfg.minPasswordLength), "max", Integer.toString(cfg.maxPasswordLength));
            reply(src, AuthManager.errorKeyFor(policy), p);
            auditAdmin(a, src, "changepassword", target, "DENIED", "ERR_PASSWORD_POLICY", null);
            return 0;
        }
        final String lower = target.toLowerCase(Locale.ROOT);
        boolean submitted = a.submitAuth(() -> {
            try {
                final String newHash = PasswordHasher.hash(newPassword, cfg.bcryptCost);
                final long now = System.currentTimeMillis();
                Account updated = a.storage().write(c -> {
                    Account acc = AccountDao.findByName(c, cfg.tablePrefix, lower, a.storage().useForUpdate());
                    if (acc == null) {
                        return null;
                    }
                    acc.passwordHash = newHash;
                    acc.passwordUpdatedAt = now;
                    acc.failedAttempts = 0;
                    acc.firstFailTime = 0;
                    acc.banUntil = 0;
                    acc.sessionIp = null;
                    acc.sessionExpireTime = 0;
                    acc.sessionEpoch = acc.sessionEpoch + 1;
                    acc.updatedAt = now;
                    AccountDao.update(c, cfg.tablePrefix, acc);
                    return acc;
                });
                a.postToMain(() -> {
                    if (updated == null) {
                        reply(src, "unilogin.error.target_not_found", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "changepassword", target, "DENIED", "ERR_TARGET_NOT_FOUND", null);
                        return;
                    }
                    Session ts = a.sessionByName(target);
                    ServerPlayer self = player(src);
                    if (ts != null && ts.state == AuthManager.State.AUTHENTICATED && (self == null || !self.getUUID().equals(ts.uuid))) {
                        ApiBridge.dispatch(new UniLoginLogoutEvent(now, ts.uuid, ts.username, LogoutReason.ADMIN_PASSWORD_CHANGE));
                        a.adminKick(ts, "unilogin.kick.passwordChanged", null, false);
                    }
                    auditAdmin(a, src, "changepassword", updated.usernameCanonical, "SUCCESS", null, null);
                    a.audit().record("PASSWORD_CHANGE", "INFO", actorName(src), actorUuid(src), null, "admin",
                            updated.usernameCanonical, null, "SUCCESS", null, java.util.Collections.emptyMap());
                    reply(src, "unilogin.cmd.changepassword.success", Map.of("player", updated.usernameCanonical));
                });
            } catch (Throwable t) {
                a.postToMain(() -> {
                    reply(src, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap());
                    auditAdmin(a, src, "changepassword", target, "ERROR", "STORAGE_UNAVAILABLE", null);
                });
            }
        });
        if (!submitted) {
            reply(src, "unilogin.error.server_busy", java.util.Collections.emptyMap());
            return 0;
        }
        return 1;
    }

    private static int adminForceLogin(CommandSourceStack src, AuthManager a, String rest) {
        String target = rest.strip();
        if (target.isEmpty() || target.indexOf(' ') >= 0 || !validTargetName(target)) {
            return adminUsage(src, "unilogin.cmd.usage.admin");
        }
        final Config cfg = a.config();
        final String lower = target.toLowerCase(Locale.ROOT);
        boolean submitted = a.submitAuth(() -> {
            try {
                final long now = System.currentTimeMillis();
                Account before = a.storage().read(c -> AccountDao.findByName(c, cfg.tablePrefix, lower, false));
                a.postToMain(() -> {
                    Session ts = a.sessionByName(target);
                    if (ts == null || (ts.state != AuthManager.State.UNAUTHENTICATED && ts.state != AuthManager.State.AUTHENTICATING)) {
                        reply(src, "unilogin.error.target_not_online", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "forcelogin", target, "DENIED", "ERR_TARGET_NOT_ONLINE", null);
                        return;
                    }
                    if (before == null) {
                        reply(src, "unilogin.error.target_not_found", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "forcelogin", target, "DENIED", "ERR_TARGET_NOT_FOUND", null);
                        return;
                    }
                    if (before.banUntil > now) {
                        reply(src, "unilogin.error.account_temp_banned", Map.of("minutes", Long.toString(Math.max(1L, (before.banUntil - now + 59_999L) / 60_000L))));
                        auditAdmin(a, src, "forcelogin", target, "DENIED", "ERR_ACCOUNT_TEMP_BANNED", null);
                        return;
                    }
                    boolean allow = a.dispatchPreAuthPublic(ts.uuid, ts.username, AuthLogic.sourceOf(before),
                            io.github.codfish789.unilogin.api.AuthMethod.FORCE_LOGIN, false);
                    if (!allow) {
                        reply(src, "unilogin.error.preauth_denied", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "forcelogin", target, "DENIED", "ERR_PREAUTH_DENIED", null);
                        return;
                    }
                    ts.attemptToken++;
                    ts.inFlight = false;
                    boolean submitted2 = a.submitAuth(() -> {
                        try {
                            Account updated = a.storage().write(c -> {
                                Account cur = AccountDao.findById(c, cfg.tablePrefix, before.id, a.storage().useForUpdate());
                                if (cur == null) {
                                    return null;
                                }
                                if (cur.banUntil > now) {
                                    return cur;
                                }
                                cur.lastLoginTime = now;
                                cur.lastLoginIp = ts.arrival == null ? "CONSOLE" : ts.arrival.effectiveIp;
                                cur.failedAttempts = 0;
                                cur.firstFailTime = 0;
                                cur.banUntil = 0;
                                cur.sessionIp = null;
                                cur.sessionExpireTime = 0;
                                cur.sessionEpoch = cur.sessionEpoch + 1;
                                cur.updatedAt = now;
                                AccountDao.update(c, cfg.tablePrefix, cur);
                                return cur;
                            });
                            a.postToMain(() -> {
                                if (updated == null) {
                                    reply(src, "unilogin.error.target_not_online", java.util.Collections.emptyMap());
                                    return;
                                }
                                if (updated.banUntil > now) {
                                    reply(src, "unilogin.error.account_temp_banned", Map.of("minutes", Long.toString(Math.max(1L, (updated.banUntil - now + 59_999L) / 60_000L))));
                                    return;
                                }
                                if (a.session(ts.uuid) != ts || (ts.state != AuthManager.State.UNAUTHENTICATED
                                        && ts.state != AuthManager.State.AUTHENTICATING)) {
                                    reply(src, "unilogin.error.target_not_online", java.util.Collections.emptyMap());
                                    auditAdmin(a, src, "forcelogin", target, "DENIED", "ERR_TARGET_NOT_ONLINE", null);
                                    return;
                                }
                                if (!a.completeNonSubmitSuccess(ts, updated, io.github.codfish789.unilogin.api.AuthMethod.FORCE_LOGIN, true)) {
                                    auditAdmin(a, src, "forcelogin", updated.usernameCanonical, "ERROR", "ERR_RESTORE_FAILED", null);
                                    reply(src, "unilogin.error.restore_failed", java.util.Collections.emptyMap());
                                    return;
                                }
                                auditAdmin(a, src, "forcelogin", updated.usernameCanonical, "SUCCESS", null, null);
                                reply(src, "unilogin.cmd.forcelogin.success", Map.of("player", updated.usernameCanonical));
                            });
                        } catch (Throwable t) {
                            a.postToMain(() -> {
                                reply(src, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap());
                                auditAdmin(a, src, "forcelogin", target, "ERROR", "STORAGE_UNAVAILABLE", null);
                            });
                        }
                    });
                    if (!submitted2) {
                        reply(src, "unilogin.error.server_busy", java.util.Collections.emptyMap());
                    }
                });
            } catch (Throwable t) {
                a.postToMain(() -> {
                    reply(src, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap());
                    auditAdmin(a, src, "forcelogin", target, "ERROR", "STORAGE_UNAVAILABLE", null);
                });
            }
        });
        if (!submitted) {
            reply(src, "unilogin.error.server_busy", java.util.Collections.emptyMap());
            return 0;
        }
        return 1;
    }

    private static int adminUnban(CommandSourceStack src, AuthManager a, String rest) {
        String target = rest.strip();
        if (target.isEmpty() || target.indexOf(' ') >= 0) {
            return adminUsage(src, "unilogin.cmd.usage.admin");
        }
        final Config cfg = a.config();
        boolean submitted = a.submitAuth(() -> {
            try {
                final long now = System.currentTimeMillis();
                String ip = IpUtil.normalize(target);
                if (ip != null) {
                    boolean existed = a.storage().write(c -> AccountDao.unbanIp(c, cfg.tablePrefix, ip));
                    a.postToMain(() -> {
                        Map<String, Object> detail = new LinkedHashMap<>();
                        detail.put("targetType", "IP");
                        detail.put("existed", existed);
                        auditAdmin(a, src, "unban", ip, "SUCCESS", null, detail);
                        a.audit().record("UNBAN", "INFO", actorName(src), actorUuid(src), null, "ip", ip, null,
                                existed ? "SUCCESS" : "NOOP", null, detail);
                        reply(src, existed ? "unilogin.cmd.unban.ip.success" : "unilogin.cmd.unban.noop", Map.of("ip", ip));
                    });
                    return;
                }
                final String lower = target.toLowerCase(Locale.ROOT);
                boolean existed = a.storage().write(c -> AccountDao.unbanAccount(c, cfg.tablePrefix, lower, now));
                a.postToMain(() -> {
                    if (!existed) {
                        reply(src, "unilogin.error.target_not_found", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "unban", target, "DENIED", "ERR_TARGET_NOT_FOUND", null);
                        return;
                    }
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("targetType", "ACCOUNT");
                    auditAdmin(a, src, "unban", target.toLowerCase(Locale.ROOT), "SUCCESS", null, detail);
                    a.audit().record("UNBAN", "INFO", actorName(src), actorUuid(src), null, "account", lower, null,
                            "SUCCESS", null, detail);
                    reply(src, "unilogin.cmd.unban.account.success", Map.of("player", target));
                });
            } catch (Throwable t) {
                a.postToMain(() -> {
                    reply(src, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap());
                    auditAdmin(a, src, "unban", target, "ERROR", "STORAGE_UNAVAILABLE", null);
                });
            }
        });
        if (!submitted) {
            reply(src, "unilogin.error.server_busy", java.util.Collections.emptyMap());
            return 0;
        }
        return 1;
    }

    private static int adminInfo(CommandSourceStack src, AuthManager a, String rest) {
        String target = rest.strip();
        if (target.isEmpty() || target.indexOf(' ') >= 0 || !validTargetName(target)) {
            return adminUsage(src, "unilogin.cmd.usage.admin");
        }
        final Config cfg = a.config();
        final String lower = target.toLowerCase(Locale.ROOT);
        boolean submitted = a.submitAuth(() -> {
            try {
                Account acc = a.storage().read(c -> AccountDao.findByName(c, cfg.tablePrefix, lower, false));
                a.postToMain(() -> {
                    if (acc == null) {
                        reply(src, "unilogin.error.target_not_found", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "info", target, "DENIED", "ERR_TARGET_NOT_FOUND", null);
                        return;
                    }
                    String yes = a.i18n().plain(localeOf(src), "unilogin.cmd.value.yes", java.util.Collections.emptyMap());
                    String no = a.i18n().plain(localeOf(src), "unilogin.cmd.value.no", java.util.Collections.emptyMap());
                    String none = a.i18n().plain(localeOf(src), "unilogin.cmd.value.none", java.util.Collections.emptyMap());
                    String never = a.i18n().plain(localeOf(src), "unilogin.cmd.value.never", java.util.Collections.emptyMap());
                    long now = System.currentTimeMillis();
                    String uuidValue = acc.uuid != null ? acc.uuid : (acc.offlineUuid != null ? acc.offlineUuid : none);
                    String banValue = acc.banUntil > now
                            ? a.i18n().plain(localeOf(src), "unilogin.cmd.value.banRemaining",
                            Map.of("minutes", Long.toString(Math.max(1L, (acc.banUntil - now + 59_999L) / 60_000L))))
                            : none;
                    String sessionValue = acc.sessionExpireTime > now
                            ? a.i18n().plain(localeOf(src), "unilogin.cmd.value.sessionActive",
                            Map.of("time", fmtTime(acc.sessionExpireTime, never)))
                            : a.i18n().plain(localeOf(src), "unilogin.cmd.value.sessionNone", java.util.Collections.emptyMap());
                    reply(src, "unilogin.cmd.info.header", Map.of("player", acc.usernameCanonical));
                    reply(src, "unilogin.cmd.info.registered", Map.of("value", yes));
                    reply(src, "unilogin.cmd.info.source", Map.of("value", acc.authSource));
                    reply(src, "unilogin.cmd.info.uuid", Map.of("value", uuidValue));
                    reply(src, "unilogin.cmd.info.register", Map.of("time", fmtTime(acc.registerTime, never), "ip", acc.registerIp));
                    reply(src, "unilogin.cmd.info.lastLogin", Map.of("time", fmtTime(acc.lastLoginTime, never),
                            "ip", acc.lastLoginIp == null ? none : acc.lastLoginIp));
                    reply(src, "unilogin.cmd.info.failures", Map.of("count", Integer.toString(acc.failedAttempts)));
                    reply(src, "unilogin.cmd.info.ban", Map.of("value", banValue));
                    reply(src, "unilogin.cmd.info.session", Map.of("value", sessionValue));
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("registered", true);
                    detail.put("source", acc.authSource);
                    detail.put("banned", acc.banUntil > now);
                    auditAdmin(a, src, "info", acc.usernameCanonical, "SUCCESS", null, detail);
                });
            } catch (Throwable t) {
                a.postToMain(() -> {
                    reply(src, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap());
                    auditAdmin(a, src, "info", target, "ERROR", "STORAGE_UNAVAILABLE", null);
                });
            }
        });
        if (!submitted) {
            reply(src, "unilogin.error.server_busy", java.util.Collections.emptyMap());
            return 0;
        }
        return 1;
    }

    private static UUID parseCanonicalUuid(String text) {
        try {
            UUID u = UUID.fromString(text);
            return u.toString().equalsIgnoreCase(text) ? u : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static int adminBindUuid(CommandSourceStack src, AuthManager a, String rest) {
        String[] parts = rest.split(" ");
        if (parts.length != 2 || !validTargetName(parts[0])) {
            return adminUsage(src, "unilogin.cmd.usage.admin");
        }
        final String target = parts[0];
        final UUID uuid = parseCanonicalUuid(parts[1]);
        if (uuid == null) {
            reply(src, "unilogin.error.invalid_argument", java.util.Collections.emptyMap());
            auditAdmin(a, src, "binduuid", target, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return 0;
        }
        final Config cfg = a.config();
        final String lower = target.toLowerCase(Locale.ROOT);
        boolean submitted = a.submitAuth(() -> {
            try {
                final long now = System.currentTimeMillis();
                final String[] status = new String[1];
                final Account[] out = new Account[1];
                a.storage().write(c -> {
                    Account acc = AccountDao.findByName(c, cfg.tablePrefix, lower, a.storage().useForUpdate());
                    if (acc == null) {
                        status[0] = "NOT_FOUND";
                        return null;
                    }
                    String u = uuid.toString();
                    if (u.equals(acc.uuid)) {
                        status[0] = "NOOP";
                        out[0] = acc;
                        return null;
                    }
                    if (u.equals(acc.offlineUuid)) {
                        status[0] = "INVALID";
                        return null;
                    }
                    if (acc.uuid != null && !acc.uuid.isEmpty()) {
                        status[0] = "ALREADY_BOUND";
                        return null;
                    }
                    if (AccountDao.uuidTakenByOther(c, cfg.tablePrefix, u, acc.id)) {
                        status[0] = "IN_USE";
                        return null;
                    }
                    acc.uuid = u;
                    acc.authSource = "PREMIUM_VERIFIED";
                    acc.sessionIp = null;
                    acc.sessionExpireTime = 0;
                    acc.sessionEpoch = acc.sessionEpoch + 1;
                    acc.updatedAt = now;
                    AccountDao.update(c, cfg.tablePrefix, acc);
                    out[0] = acc;
                    status[0] = "OK";
                    return null;
                });
                a.postToMain(() -> {
                    String st = status[0] == null ? "NOT_FOUND" : status[0];
                    switch (st) {
                        case "NOT_FOUND":
                            reply(src, "unilogin.error.target_not_found", java.util.Collections.emptyMap());
                            auditAdmin(a, src, "binduuid", target, "DENIED", "ERR_TARGET_NOT_FOUND", null);
                            return;
                        case "INVALID":
                            reply(src, "unilogin.error.invalid_argument", java.util.Collections.emptyMap());
                            auditAdmin(a, src, "binduuid", target, "DENIED", "ERR_INVALID_ARGUMENT", null);
                            return;
                        case "ALREADY_BOUND":
                            reply(src, "unilogin.error.uuid_already_bound", java.util.Collections.emptyMap());
                            auditAdmin(a, src, "binduuid", target, "DENIED", "ERR_UUID_ALREADY_BOUND", null);
                            return;
                        case "IN_USE":
                            reply(src, "unilogin.error.uuid_in_use", java.util.Collections.emptyMap());
                            auditAdmin(a, src, "binduuid", target, "DENIED", "ERR_UUID_IN_USE", null);
                            return;
                        default:
                            break;
                    }
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("boundUuid", uuid.toString());
                    detail.put("oldSource", out[0].authSource);
                    detail.put("newSource", "PREMIUM_VERIFIED");
                    detail.put("noop", "NOOP".equals(st));
                    auditAdmin(a, src, "binduuid", out[0].usernameCanonical, "NOOP".equals(st) ? "NOOP" : "SUCCESS", null, detail);
                    if (!"NOOP".equals(st)) {
                        a.audit().record("MIGRATION", "INFO", actorName(src), actorUuid(src), null, "admin_binduuid",
                                out[0].usernameCanonical, uuid.toString(), "SUCCESS", null, detail);
                    }
                    reply(src, "unilogin.cmd.binduuid.success", Map.of("player", out[0].usernameCanonical, "uuid", uuid.toString()));
                });
            } catch (Throwable t) {
                a.postToMain(() -> {
                    reply(src, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap());
                    auditAdmin(a, src, "binduuid", target, "ERROR", "STORAGE_UNAVAILABLE", null);
                });
            }
        });
        if (!submitted) {
            reply(src, "unilogin.error.server_busy", java.util.Collections.emptyMap());
            return 0;
        }
        return 1;
    }

    private static int adminMigrate(CommandSourceStack src, AuthManager a, String rest) {
        String target = rest.strip();
        if (target.isEmpty() || target.indexOf(' ') >= 0 || !validTargetName(target)) {
            return adminUsage(src, "unilogin.cmd.usage.admin");
        }
        final Config cfg = a.config();
        final String lower = target.toLowerCase(Locale.ROOT);
        boolean submitted = a.submitAuth(() -> {
            try {
                final long now = System.currentTimeMillis();
                PendingMigrations.Entry pending = a.pendingMigrations().peek(lower, now, cfg.pendingTtlMinutes);
                final String[] status = new String[1];
                final Account[] out = new Account[1];
                final String pendingUuid = pending == null ? null : pending.uuid;
                if (pending == null) {
                    a.postToMain(() -> {
                        reply(src, "unilogin.error.no_pending_migration", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "migrate", target, "DENIED", "ERR_NO_PENDING_MIGRATION", null);
                    });
                    return;
                }
                a.storage().write(c -> {
                    Account acc = AccountDao.findByName(c, cfg.tablePrefix, lower, a.storage().useForUpdate());
                    if (acc == null) {
                        status[0] = "NOT_FOUND";
                        return null;
                    }
                    if (acc.uuid != null && acc.uuid.equals(pendingUuid)) {
                        if (acc.isPremiumVerified()) {
                            status[0] = "NOOP";
                            out[0] = acc;
                            return null;
                        }
                        acc.authSource = "PREMIUM_VERIFIED";
                        acc.sessionIp = null;
                        acc.sessionExpireTime = 0;
                        acc.sessionEpoch = acc.sessionEpoch + 1;
                        acc.updatedAt = now;
                        AccountDao.update(c, cfg.tablePrefix, acc);
                        out[0] = acc;
                        status[0] = "OK";
                        return null;
                    }
                    if (acc.uuid != null && !acc.uuid.isEmpty()) {
                        status[0] = "ALREADY_BOUND";
                        return null;
                    }
                    if (!acc.isOfflineSource()) {
                        status[0] = "ALREADY_BOUND";
                        return null;
                    }
                    if (AccountDao.uuidTakenByOther(c, cfg.tablePrefix, pendingUuid, acc.id)) {
                        status[0] = "IN_USE";
                        return null;
                    }
                    acc.uuid = pendingUuid;
                    acc.authSource = "PREMIUM_VERIFIED";
                    acc.sessionIp = null;
                    acc.sessionExpireTime = 0;
                    acc.sessionEpoch = acc.sessionEpoch + 1;
                    acc.updatedAt = now;
                    AccountDao.update(c, cfg.tablePrefix, acc);
                    out[0] = acc;
                    status[0] = "OK";
                    return null;
                });
                a.postToMain(() -> {
                    String st = status[0] == null ? "NOT_FOUND" : status[0];
                    if ("NOT_FOUND".equals(st)) {
                        reply(src, "unilogin.error.target_not_found", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "migrate", target, "DENIED", "ERR_TARGET_NOT_FOUND", null);
                        return;
                    }
                    if ("ALREADY_BOUND".equals(st)) {
                        reply(src, "unilogin.error.uuid_already_bound", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "migrate", target, "DENIED", "ERR_UUID_ALREADY_BOUND", null);
                        return;
                    }
                    if ("IN_USE".equals(st)) {
                        reply(src, "unilogin.error.uuid_in_use", java.util.Collections.emptyMap());
                        auditAdmin(a, src, "migrate", target, "DENIED", "ERR_UUID_IN_USE", null);
                        return;
                    }
                    a.pendingMigrations().remove(lower);
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("oldSource", "OFFLINE");
                    detail.put("newSource", "PREMIUM_VERIFIED");
                    detail.put("boundUuid", pendingUuid);
                    auditAdmin(a, src, "migrate", out[0].usernameCanonical, "SUCCESS", null, detail);
                    a.audit().record("MIGRATION", "INFO", actorName(src), actorUuid(src), null, "admin_migrate",
                            out[0].usernameCanonical, pendingUuid, "SUCCESS", null, detail);
                    reply(src, "unilogin.cmd.migrate.success", Map.of("player", out[0].usernameCanonical, "uuid", pendingUuid));
                });
            } catch (Throwable t) {
                a.postToMain(() -> {
                    reply(src, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap());
                    auditAdmin(a, src, "migrate", target, "ERROR", "STORAGE_UNAVAILABLE", null);
                });
            }
        });
        if (!submitted) {
            reply(src, "unilogin.error.server_busy", java.util.Collections.emptyMap());
            return 0;
        }
        return 1;
    }

    private static int adminReload(CommandSourceStack src, AuthManager a, String rest) {
        if (!rest.strip().isEmpty()) {
            return adminUsage(src, "unilogin.cmd.usage.admin");
        }
        // Config reload is small file I/O and runs here on the server thread (documented).
        ConfigLoader.ReloadOutcome out = a.reloadConfig();
        if (!out.ok) {
            reply(src, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap());
            auditAdmin(a, src, "reload", null, "ERROR", "RELOAD_FAILED", null);
            return 0;
        }
        try {
            MinecraftServer server = src.getServer();
            if (server != null) {
                syncAliases(server.getCommands().getDispatcher());
            }
        } catch (Throwable ignored) {
            // alias re-registration is best effort
        }
        reply(src, "unilogin.cmd.reload.success", java.util.Collections.emptyMap());
        if (!out.invalidKeys.isEmpty()) {
            reply(src, "unilogin.cmd.reload.ignored", Map.of("count", Integer.toString(out.invalidKeys.size()),
                    "keys", String.join(",", out.invalidKeys)));
        }
        if (!out.restartRequired.isEmpty()) {
            reply(src, "unilogin.cmd.reload.restartRequired", Map.of("keys", String.join(",", out.restartRequired)));
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("invalidKeys", out.invalidKeys);
        detail.put("restartRequired", out.restartRequired);
        auditAdmin(a, src, "reload", null, "SUCCESS", null, detail);
        return 1;
    }

    private static int adminPurge(CommandSourceStack src, AuthManager a, String rest) {
        String[] parts = rest.strip().split("\\s+");
        if (parts.length < 1 || parts.length > 2 || parts[0].isEmpty()) {
            return adminUsage(src, "unilogin.cmd.usage.purge");
        }
        final Config cfg = a.config();
        final int days;
        try {
            days = Integer.parseInt(parts[0]);
        } catch (NumberFormatException e) {
            reply(src, "unilogin.error.invalid_argument", java.util.Collections.emptyMap());
            auditAdmin(a, src, "purge", null, "DENIED", "ERR_INVALID_ARGUMENT", null);
            return 0;
        }
        if (days < 1 || days > 36500) {
            reply(src, "unilogin.error.invalid_argument", java.util.Collections.emptyMap());
            return 0;
        }
        if (days < cfg.purgeMinDays) {
            reply(src, "unilogin.error.purge_min_days", Map.of("minDays", Integer.toString(cfg.purgeMinDays)));
            return 0;
        }
        boolean confirm = parts.length == 2 && "confirm".equalsIgnoreCase(parts[1]);
        ServerPlayer purgePlayer = player(src);
        final String actorKey = purgePlayer == null ? "NONPLAYER:" + actorName(src) : purgePlayer.getUUID().toString();
        if (!confirm) {
            long expireAt = System.currentTimeMillis() + cfg.confirmTimeoutSeconds * 1000L;
            pendingPurges.put(actorKey, new PendingPurge(days, expireAt));
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("days", days);
            detail.put("expireAt", expireAt);
            auditAdmin(a, src, "purge", null, "PROMPT", null, detail);
            reply(src, "unilogin.cmd.purge.prompt", Map.of("days", Integer.toString(days),
                    "seconds", Integer.toString(cfg.confirmTimeoutSeconds)));
            return 1;
        }
        PendingPurge pending = pendingPurges.get(actorKey);
        long now = System.currentTimeMillis();
        if (pending == null || pending.expireAt < now || pending.days != days) {
            reply(src, "unilogin.error.confirm_required", java.util.Collections.emptyMap());
            auditAdmin(a, src, "purge", null, "DENIED", "ERR_CONFIRM_REQUIRED", null);
            return 0;
        }
        pendingPurges.remove(actorKey);
        boolean submitted = a.submitAuth(() -> {
            try {
                final long cutoff = now - days * 86_400_000L;
                int accounts = 0;
                int restores = 0;
                boolean partial = false;
                Set<String> online = new HashSet<>();
                for (Session s : a.sessions()) {
                    if (s.state != AuthManager.State.CLOSED) {
                        online.add(s.usernameLower);
                    }
                }
                try {
                    for (int i = 0; i < 2000; i++) {
                        final long nowBatch = System.currentTimeMillis();
                        AccountDao.PurgeBatch b = a.storage().write(c -> AccountDao.purgeBatch(c, cfg.tablePrefix, cutoff, nowBatch, online, 500));
                        accounts += b.accountsDeleted;
                        restores += b.restoresDeleted;
                        if (b.candidates < 500 || b.accountsDeleted == 0) {
                            break;
                        }
                    }
                } catch (Throwable t) {
                    partial = true;
                }
                final int fAccounts = accounts;
                final int fRestores = restores;
                final boolean fPartial = partial;
                a.postToMain(() -> {
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("days", days);
                    detail.put("cutoff", cutoff);
                    detail.put("accountsDeleted", fAccounts);
                    detail.put("restoreRowsDeleted", fRestores);
                    detail.put("partial", fPartial);
                    auditAdmin(a, src, "purge", null, fPartial ? "ERROR" : "SUCCESS", fPartial ? "PURGE_PARTIAL" : null, detail);
                    if (fPartial) {
                        reply(src, "unilogin.cmd.purge.partial", Map.of("accounts", Integer.toString(fAccounts),
                                "restores", Integer.toString(fRestores)));
                    } else if (fAccounts == 0 && fRestores == 0) {
                        reply(src, "unilogin.cmd.purge.none", java.util.Collections.emptyMap());
                    } else {
                        reply(src, "unilogin.cmd.purge.success", Map.of("accounts", Integer.toString(fAccounts),
                                "restores", Integer.toString(fRestores)));
                    }
                });
            } catch (Throwable t) {
                auditAdmin(a, src, "purge", null, "ERROR", "PURGE_FAILED", null);
                a.postToMain(() -> reply(src, "unilogin.error.storage_unavailable", java.util.Collections.emptyMap()));
            }
        });
        if (!submitted) {
            reply(src, "unilogin.error.server_busy", java.util.Collections.emptyMap());
            return 0;
        }
        return 1;
    }

    private static int adminUsage(CommandSourceStack src, String usageKey) {
        AuthManager a = auth();
        String usage = a == null ? usageKey : a.i18n().plain(localeOf(src), usageKey, java.util.Collections.emptyMap());
        reply(src, "unilogin.error.usage", Map.of("usage", usage));
        return 0;
    }
}
