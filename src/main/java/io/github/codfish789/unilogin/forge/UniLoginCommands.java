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
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.dimension.DimensionType;
import net.minecraft.world.server.ServerWorld;

/**
 * Registers the UniLogin command tree, aliases and greedy argument handling for 1.14.4
 * (commands are registered from {@code FMLServerStartingEvent#getCommandDispatcher}).
 */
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
            src.sendErrorMessage(Components.fromLegacy(rm.i18n().text(rm.config().language.defaultLocale,
                    "unilogin.error.player_only")));
            return 0;
        }
        ServerPlayerEntity player = (ServerPlayerEntity) src.getEntity();
        rm.handleSelfCommand(player.getUniqueID(), canonicalRoot, args);
        return 1;
    }

    private static int runAdmin(CommandSource src, String args) {
        AuthManager rm = UniLoginMod.runtime();
        if (rm == null) {
            return 0;
        }
        if (src.getEntity() instanceof ServerPlayerEntity) {
            ServerPlayerEntity player = (ServerPlayerEntity) src.getEntity();
            AuthManager.Actor actor = new AuthManager.Actor(player.getUniqueID(), player.getScoreboardName(),
                    safeIp(player), false, rm.bridge().opLevel(player.getUniqueID()));
            rm.handleAdminCommand(actor, args == null ? "" : args);
            return 1;
        }
        // 1.14.4 exposes no raw ICommandSource either. The vanilla dedicated console and RCON
        // sources have no entity and full permission level 4 (command blocks are level 2 by
        // default, so they are rejected). Accept a no-entity level-4 source on a dedicated server
        // (plus the "Server"/"Rcon" names for custom consoles); this is what makes RCON
        // `unilogin reload`/admin commands work on 1.14.4.
        String name = src.getName();
        boolean consoleLike = src.getEntity() == null
                && ((src.hasPermissionLevel(4) && (src.getServer() == null || src.getServer().isDedicatedServer()))
                || (src.getServer() != null && ("Server".equals(name) || "Rcon".equals(name))));
        if (consoleLike) {
            // Route admin-command replies back through the real command source so the server
            // console log and RCON clients receive them (a synthesized console actor alone only
            // reaches online players via bridge.chat).
            final CommandSource source = src;
            rm.handleAdminCommand(new AuthManager.Actor(null, "CONSOLE", null, true, 4,
                    legacy -> source.sendFeedback(Components.fromLegacy(legacy), false)),
                    args == null ? "" : args);
            return 1;
        }
        src.sendErrorMessage(Components.fromLegacy(rm.i18n().text(rm.config().language.defaultLocale,
                "unilogin.error.command_not_allowed")));
        return 0;
    }

    private static String safeIp(ServerPlayerEntity player) {
        try {
            return ForgeBridge.normalizeIp(player.getPlayerIP());
        } catch (Throwable t) {
            return null;
        }
    }
}
