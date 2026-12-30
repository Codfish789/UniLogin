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

import net.minecraft.command.CommandSource;
import net.minecraft.command.Commands;
import net.minecraft.command.ICommandSource;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.network.rcon.RConConsoleSource;
import net.minecraft.server.MinecraftServer;

/** Registers the UniLogin command tree, aliases and greedy argument handling. */
public final class UniLoginCommands {
    private static volatile Field SOURCE_FIELD;
    private static volatile boolean SOURCE_FIELD_RESOLVED;

    private UniLoginCommands() {
    }

    public static void registerConfiguredAliases(MinecraftServer server) {
        try {
            if (server == null || UniLoginMod.runtime() == null) {
                return;
            }
            register(server.getCommands().getDispatcher());
        } catch (Throwable ignored) {
            // optional aliases; never disrupt startup
        }
    }

    static Object unwrapRawSource(CommandSource src) {
        if (src == null) {
            return null;
        }
        Field f = resolveSourceField();
        if (f == null) {
            return null;
        }
        try {
            return f.get(src);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Field resolveSourceField() {
        if (!SOURCE_FIELD_RESOLVED) {
            synchronized (UniLoginCommands.class) {
                if (!SOURCE_FIELD_RESOLVED) {
                    Field found = null;
                    for (String name : new String[]{"field_197041_c", "source"}) {
                        try {
                            Field f = CommandSource.class.getDeclaredField(name);
                            if (ICommandSource.class.isAssignableFrom(f.getType())) {
                                f.setAccessible(true);
                                found = f;
                                break;
                            }
                        } catch (Throwable ignored) {
                            // try next name
                        }
                    }
                    if (found == null) {
                        for (Field f : CommandSource.class.getDeclaredFields()) {
                            if (ICommandSource.class.equals(f.getType())) {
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

    static String resolveConsoleActorName(CommandSource src) {
        if (src == null || src.getEntity() != null) {
            return null;
        }
        Object raw = unwrapRawSource(src);
        if (raw instanceof MinecraftServer) {
            return "CONSOLE";
        }
        if (raw instanceof RConConsoleSource) {
            return "RCON";
        }
        return null;
    }

    public static void register(CommandDispatcher<CommandSource> dispatcher) {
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

    private static void registerSelf(CommandDispatcher<CommandSource> dispatcher, final String canonical,
                                     String defaultAlias, String configuredAlias) {
        for (final String name : names(canonical, defaultAlias, configuredAlias)) {
            if (dispatcher.getRoot().getChild(name) != null) {
                continue;
            }
            LiteralArgumentBuilder<CommandSource> node = Commands.literal(name)
                    .executes(ctx -> runSelf(ctx.getSource(), canonical, ""));
            node.then(Commands.argument("args", StringArgumentType.greedyString())
                    .executes(ctx -> runSelf(ctx.getSource(), canonical, StringArgumentType.getString(ctx, "args"))));
            dispatcher.register(node);
        }
    }

    private static void registerAdmin(CommandDispatcher<CommandSource> dispatcher, String canonical,
                                      String defaultAlias, String configuredAlias) {
        for (final String name : names(canonical, defaultAlias, configuredAlias)) {
            if (dispatcher.getRoot().getChild(name) != null) {
                continue;
            }
            LiteralArgumentBuilder<CommandSource> node = Commands.literal(name)
                    .executes(ctx -> runAdmin(ctx.getSource(), ""));
            node.then(Commands.argument("args", StringArgumentType.greedyString())
                    .executes(ctx -> runAdmin(ctx.getSource(), StringArgumentType.getString(ctx, "args"))));
            dispatcher.register(node);
        }
    }

    private static int runSelf(CommandSource src, String canonicalRoot, String args) {
        AuthManager rm = UniLoginMod.runtime();
        if (rm == null) {
            return 0;
        }
        if (!(src.getEntity() instanceof ServerPlayerEntity)) {
            src.sendFailure(Components.fromLegacy(rm.i18n().text(rm.config().language.defaultLocale,
                    "unilogin.error.player_only")));
            return 0;
        }
        ServerPlayerEntity player = (ServerPlayerEntity) src.getEntity();
        rm.handleSelfCommand(player.getUUID(), canonicalRoot, args);
        return 1;
    }

    private static int runAdmin(CommandSource src, String args) {
        AuthManager rm = UniLoginMod.runtime();
        if (rm == null) {
            return 0;
        }
        if (src.getEntity() instanceof ServerPlayerEntity) {
            ServerPlayerEntity player = (ServerPlayerEntity) src.getEntity();
            AuthManager.Actor actor = new AuthManager.Actor(player.getUUID(), player.getScoreboardName(),
                    safeIp(player), false, rm.bridge().opLevel(player.getUUID()));
            rm.handleAdminCommand(actor, args == null ? "" : args);
            return 1;
        }
        String actorName = resolveConsoleActorName(src);
        if (actorName != null) {
            final CommandSource source = src;
            rm.handleAdminCommand(new AuthManager.Actor(null, actorName, null, true, 4,
                    legacy -> source.sendSuccess(Components.fromLegacy(legacy), false)),
                    args == null ? "" : args);
            return 1;
        }
        src.sendFailure(Components.fromLegacy(rm.i18n().text(rm.config().language.defaultLocale,
                "unilogin.error.command_not_allowed")));
        return 0;
    }

    private static String safeIp(ServerPlayerEntity player) {
        try {
            return ForgeBridge.normalizeIp(player.getIpAddress());
        } catch (Throwable t) {
            return null;
        }
    }
}
