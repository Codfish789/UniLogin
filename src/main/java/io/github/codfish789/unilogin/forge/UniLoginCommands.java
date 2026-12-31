package io.github.codfish789.unilogin.forge;

import java.lang.reflect.Field;
import java.util.LinkedHashSet;
import java.util.Set;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import io.github.codfish789.unilogin.UniLoginMod;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.rcon.RconConsoleSource;

/** Registers the UniLogin command tree, aliases and greedy argument handling. */
public final class UniLoginCommands {
    private static volatile Field SOURCE_FIELD;
    private static volatile boolean SOURCE_FIELD_RESOLVED;

    private UniLoginCommands() {
    }

    public static void registerConfiguredAliases(MinecraftServer server) {
        if (server == null || server.getCommands() == null) {
            return;
        }
        register(server.getCommands().getDispatcher());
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

    private static Field resolveSourceField() {
        if (!SOURCE_FIELD_RESOLVED) {
            synchronized (UniLoginCommands.class) {
                if (!SOURCE_FIELD_RESOLVED) {
                    Field found = null;
                    for (String name : new String[]{"source", "f_81288_"}) {
                        try {
                            Field f = CommandSourceStack.class.getDeclaredField(name);
                            if (CommandSource.class.isAssignableFrom(f.getType())) {
                                f.setAccessible(true);
                                found = f;
                                break;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    if (found == null) {
                        for (Field f : CommandSourceStack.class.getDeclaredFields()) {
                            if (CommandSource.class.isAssignableFrom(f.getType())) {
                                f.setAccessible(true);
                                found = f;
                                break;
                            }
                        }
                    }
                    SOURCE_FIELD = found;
                    SOURCE_FIELD_RESOLVED = true;
                }
            }
        }
        return SOURCE_FIELD;
    }

    /**
     * Strictly resolves real console/RCON sources by inspecting the underlying {@link CommandSource}
     * field on {@link CommandSourceStack} (never trusting text names, coordinates, or permission
     * level heuristics). Returns {@code "CONSOLE"}, {@code "RCON"}, or {@code null} for any other
     * non-player source (command blocks, minecarts, functions, datapacks, /execute wrappers).
     */
    static String resolveConsoleActorName(CommandSourceStack src) {
        if (src == null || src.getEntity() != null) {
            return null;
        }
        Field f = resolveSourceField();
        if (f == null) {
            return null;
        }
        try {
            Object underlying = f.get(src);
            if (underlying instanceof MinecraftServer) {
                return "CONSOLE";
            }
            if (underlying instanceof RconConsoleSource) {
                return "RCON";
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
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
        // Command blocks, datapacks, functions, and spoofed non-console sources are rejected fail-closed.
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
