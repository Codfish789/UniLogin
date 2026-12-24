package io.github.codfish789.unilogin.forge;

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
import net.minecraft.entity.player.ServerPlayerEntity;

/** Registers the UniLogin command tree, aliases and greedy argument handling. */
public final class UniLoginCommands {
    private UniLoginCommands() {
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
        // 1.16.5 does not expose the raw ICommandSource; the vanilla server console uses the
        // text name "Server" and RCON uses "Rcon". Command blocks also allow custom names, so the
        // name alone is not sufficient: additionally require the exact position/level/dimension of
        // the vanilla console/RCON source (overworld shared-spawn corner, no entity). Command
        // blocks use block-center positions (+0.5) and are therefore rejected even if renamed.
        String name = src.getTextName();
        boolean consoleLike = src.getServer() != null && ("Server".equals(name) || "Rcon".equals(name));
        if (consoleLike) {
            try {
                net.minecraft.world.server.ServerWorld ow =
                        src.getServer().getLevel(net.minecraft.world.World.OVERWORLD);
                consoleLike = src.getEntity() == null && src.getLevel() == ow
                        && src.getPosition().equals(net.minecraft.util.math.vector.Vector3d.atLowerCornerOf(
                                ow.getSharedSpawnPos()));
            } catch (Throwable t) {
                consoleLike = false;
            }
        }
        if (consoleLike) {
            // Route admin-command replies back through the real command source so the server
            // console log and RCON clients receive them (a synthesized console actor alone only
            // reaches online players via bridge.chat).
            final CommandSource source = src;
            rm.handleAdminCommand(new AuthManager.Actor(null, "CONSOLE", null, true, 4,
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
