package io.github.codfish789.unilogin.forge;

import java.util.LinkedHashSet;
import java.util.Set;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.rcon.RconConsoleSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Registers the UniLogin command tree, aliases and greedy argument handling. */
public final class UniLoginCommands {
    private static final Logger LOG = LoggerFactory.getLogger("UniLogin");

    private UniLoginCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        AuthManager rm = UniLoginMod.runtime();
        Config cfg = rm == null ? Config.defaults() : rm.config();
        Config.Aliases al = cfg.commands.aliases;
        registerSelf(dispatcher, "login", "l", al.login);
        registerSelf(dispatcher, "register", "reg", al.register);
        registerSelf(dispatcher, "changepassword", "cp", al.changepassword);
        registerSelf(dispatcher, "logout", null, al.logout);
        registerSelf(dispatcher, "unregister", null, al.unregister);
        registerAdmin(dispatcher, "unilogin", "ul", al.unilogin);
    }

    /**
     * task-81/85: some startup orders fire RegisterCommandsEvent before the UniLogin runtime/config
     * exists (then only defaults were registered). Once the server has started, idempotently add
     * every configured alias that is still missing from the root command tree; existing roots are
     * never overwritten/re-registered (Brigadier rejects duplicate root literals).
     */
    public static void registerConfiguredAliases(MinecraftServer server) {
        try {
            AuthManager rm = UniLoginMod.runtime();
            if (rm == null || server == null) {
                return;
            }
            Config.Aliases al = rm.config().commands.aliases;
            CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
            boolean added = false;
            added |= ensureAlias(dispatcher, "login", al.login, false);
            added |= ensureAlias(dispatcher, "register", al.register, false);
            added |= ensureAlias(dispatcher, "changepassword", al.changepassword, false);
            added |= ensureAlias(dispatcher, "logout", al.logout, false);
            added |= ensureAlias(dispatcher, "unregister", al.unregister, false);
            added |= ensureAlias(dispatcher, "unilogin", al.unilogin, true);
            if (added) {
                LOG.info("UniLogin registered configured command aliases after server start");
            }
        } catch (Throwable t) {
            LOG.warn("UniLogin command alias registration after start failed ({}); aliases may require a restart",
                    t.getClass().getSimpleName());
        }
    }

    private static boolean ensureAlias(CommandDispatcher<CommandSourceStack> dispatcher, String canonical,
                                       String alias, boolean admin) {
        if (alias == null) {
            return false;
        }
        String name = alias.trim().toLowerCase(java.util.Locale.ROOT);
        if (!name.matches("[a-z0-9_]{1,32}") || dispatcher.getRoot().getChild(name) != null) {
            return false;
        }
        LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal(name);
        if (admin) {
            node.executes(ctx -> runAdmin(ctx.getSource(), ""));
            node.then(Commands.argument("args", StringArgumentType.greedyString())
                    .executes(ctx -> runAdmin(ctx.getSource(), StringArgumentType.getString(ctx, "args"))));
        } else {
            node.executes(ctx -> runSelf(ctx.getSource(), canonical, ""));
            node.then(Commands.argument("args", StringArgumentType.greedyString())
                    .executes(ctx -> runSelf(ctx.getSource(), canonical, StringArgumentType.getString(ctx, "args"))));
        }
        dispatcher.register(node);
        return true;
    }

    private static Set<String> names(String... values) {
        Set<String> out = new LinkedHashSet<>();
        for (String v : values) {
            if (v == null) {
                continue;
            }
            String s = v.trim().toLowerCase(java.util.Locale.ROOT);
            if (s.matches("[a-z0-9_]{1,32}")) {
                out.add(s);
            }
        }
        return out;
    }

    private static void registerSelf(CommandDispatcher<CommandSourceStack> dispatcher, final String canonical,
                                     String defaultAlias, String configuredAlias) {
        for (final String name : names(canonical, defaultAlias, configuredAlias)) {
            if (dispatcher.getRoot().getChild(name) != null) {
                continue; // idempotent: early configured-alias registration or another pass already added it
            }
            LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal(name)
                    .executes(ctx -> runSelf(ctx.getSource(), canonical, ""));
            node.then(Commands.argument("args", StringArgumentType.greedyString())
                    .executes(ctx -> runSelf(ctx.getSource(), canonical, StringArgumentType.getString(ctx, "args"))));
            dispatcher.register(node);
        }
    }

    private static void registerAdmin(CommandDispatcher<CommandSourceStack> dispatcher, String canonical,
                                      String defaultAlias, String configuredAlias) {
        for (final String name : names(canonical, defaultAlias, configuredAlias)) {
            if (dispatcher.getRoot().getChild(name) != null) {
                continue;
            }
            LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal(name)
                    .executes(ctx -> runAdmin(ctx.getSource(), ""));
            node.then(Commands.argument("args", StringArgumentType.greedyString())
                    .executes(ctx -> runAdmin(ctx.getSource(), StringArgumentType.getString(ctx, "args"))));
            dispatcher.register(node);
        }
    }

    private static int runSelf(CommandSourceStack src, String canonicalRoot, String args) {
        AuthManager rm = UniLoginMod.runtime();
        if (rm == null) {
            return 0;
        }
        if (!(src.getEntity() instanceof ServerPlayer player)) {
            src.sendFailure(Components.fromLegacy(rm.i18n().text(rm.config().language.defaultLocale,
                    "unilogin.error.player_only")));
            return 0;
        }
        rm.handleSelfCommand(player.getUUID(), canonicalRoot, args);
        return 1;
    }

    static String resolveConsoleActorName(CommandSourceStack src) {
        if (src == null || src.getEntity() != null) {
            return null;
        }
        if (src.source instanceof MinecraftServer) {
            return "CONSOLE";
        }
        if (src.source instanceof RconConsoleSource) {
            return "RCON";
        }
        return null;
    }

    private static int runAdmin(CommandSourceStack src, String args) {
        AuthManager rm = UniLoginMod.runtime();
        if (rm == null) {
            return 0;
        }
        if (src.getEntity() instanceof ServerPlayer player) {
            AuthManager.Actor actor = new AuthManager.Actor(player.getUUID(), player.getScoreboardName(),
                    safeIp(player), false, rm.bridge().opLevel(player.getUUID()));
            rm.handleAdminCommand(actor, args == null ? "" : args);
            return 1;
        }
        String consoleActor = resolveConsoleActorName(src);
        if (consoleActor != null) {
            rm.handleAdminCommand(new AuthManager.Actor(null, consoleActor, null, true, 4), args == null ? "" : args);
            return 1;
        }
        // Command blocks and other non-player, non-console sources are rejected.
        src.sendFailure(Components.fromLegacy(rm.i18n().text(rm.config().language.defaultLocale,
                "unilogin.error.command_not_allowed")));
        return 0;
    }

    private static String safeIp(ServerPlayer player) {
        try {
            return ForgeBridge.normalizeIp(player.getIpAddress());
        } catch (Throwable t) {
            return null;
        }
    }
}
