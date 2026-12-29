package io.github.codfish789.unilogin.fabric;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Locale;
import java.util.UUID;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;

import io.github.codfish789.unilogin.UniLoginFabric;
import io.github.codfish789.unilogin.core.config.Config;
import io.github.codfish789.unilogin.core.runtime.AuthManager;

import net.minecraft.class_3893;
import net.minecraft.class_3915;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.ServerPlayerEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.Console;

/**
 * 1.13.2 Fabric command integration:
 * <ul>
 *   <li>{@link #routeChat} — chat packets are handled in the per-connection inbound guard
 *       (there is no Forge CommandEvent/ServerChatEvent on Fabric). UniLogin roots are executed
 *       directly against {@link AuthManager} so passwords never reach vanilla command dispatch or
 *       logs; non-whitelisted commands/plain chat from locked players are dropped with the
 *       localized hint; authenticated players' ordinary chat/commands pass through to vanilla.</li>
 *   <li>{@link #register} — registers the real command tree (canonical names + configured
 *       aliases) on the vanilla Brigadier dispatcher for the server console / RCON and for
 *       vanilla-dispatched usage.</li>
 * </ul>
 */
public final class UniLoginCommands {
    private UniLoginCommands() {
    }

    private static boolean eq(String root, String... names) {
        if (root == null) {
            return false;
        }
        for (String n : names) {
            if (n != null && root.equals(n.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /** Maps any configured/canonical UniLogin root to its canonical command name. */
    static String canonicalRoot(Config cfg, String root) {
        Config.Aliases al = cfg.commands.aliases;
        if (eq(root, "login", "l", al.login)) {
            return "login";
        }
        if (eq(root, "register", "reg", al.register)) {
            return "register";
        }
        if (eq(root, "changepassword", "cp", al.changepassword)) {
            return "changepassword";
        }
        if (eq(root, "logout", al.logout)) {
            return "logout";
        }
        if (eq(root, "unregister", al.unregister)) {
            return "unregister";
        }
        if (eq(root, "unilogin", "ul", al.unilogin)) {
            return "unilogin";
        }
        return null;
    }

    private static boolean preAuthWhitelisted(Config cfg, String root) {
        for (String w : cfg.commands.preAuthWhitelist) {
            if (w != null && root.equals(w.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Handles one inbound chat message from a player (called on the Netty thread).
     *
     * @return true when the packet was consumed by UniLogin (must not reach vanilla)
     */
    public static boolean routeChat(final UUID uuid, final String rawMessage) {
        final AuthManager rm = UniLoginFabric.runtime();
        if (rm == null || uuid == null) {
            return false;
        }
        final String raw = rawMessage == null ? "" : rawMessage;
        if (!raw.startsWith("/")) {
            if (rm.isLocked(uuid)) {
                rm.bridge().runOnMain(new Runnable() {
                    @Override
                    public void run() {
                        rm.sendLocalized(uuid, "unilogin.chat.missingSlash", "prefix", rm.prefix(uuid));
                    }
                });
                return true;
            }
            return false;
        }
        final Config cfg = rm.config();
        String s = raw.substring(1);
        int idx = 0;
        while (idx < s.length() && Character.isWhitespace(s.charAt(idx))) {
            idx++;
        }
        s = s.substring(idx);
        String root;
        String rest;
        int sp = s.indexOf(' ');
        if (sp < 0) {
            root = s;
            rest = "";
        } else {
            root = s.substring(0, sp);
            rest = s.substring(sp + 1);
        }
        root = root.toLowerCase(Locale.ROOT);
        int colon = root.indexOf(':');
        if (colon >= 0) {
            root = root.substring(colon + 1); // strip namespace (unilogin:login etc.)
        }
        final String canonical = canonicalRoot(cfg, root);
        final String args = rest;
        if (canonical != null && !"unilogin".equals(canonical)) {
            rm.bridge().runOnMain(new Runnable() {
                @Override
                public void run() {
                    rm.handleSelfCommand(uuid, canonical, args);
                }
            });
            return true;
        }
        if ("unilogin".equals(canonical)) {
            if (rm.isLocked(uuid) && !"gui".equalsIgnoreCase(args.trim())) {
                rm.bridge().runOnMain(new Runnable() {
                    @Override
                    public void run() {
                        rm.sendLocalized(uuid, "unilogin.error.command_not_allowed");
                    }
                });
                return true;
            }
            rm.bridge().runOnMain(new Runnable() {
                @Override
                public void run() {
                    MinecraftServer server = UniLoginFabric.server();
                    ServerPlayerEntity p = server == null ? null : server.getPlayerManager().getPlayer(uuid);
                    if (p == null) {
                        return;
                    }
                    AuthManager.Actor actor = new AuthManager.Actor(uuid, p.getGameProfile().getName(),
                            rm.bridge().playerIp(uuid), false, rm.bridge().opLevel(uuid));
                    rm.handleAdminCommand(actor, args);
                }
            });
            return true;
        }
        if (rm.isLocked(uuid)) {
            if (preAuthWhitelisted(cfg, root)) {
                return false; // vanilla handles the whitelisted pre-auth command
            }
            rm.bridge().runOnMain(new Runnable() {
                @Override
                public void run() {
                    rm.sendLocalized(uuid, "unilogin.error.command_not_allowed");
                }
            });
            return true;
        }
        return false; // authenticated: vanilla chat/commands pass through
    }

    // ------------------------------------------------------------------ Brigadier registration

    public static void register(CommandManager manager) {
        if (manager == null) {
            return;
        }
        try {
            CommandDispatcher<class_3915> dispatcher = manager.method_17518();
            AuthManager rm = UniLoginFabric.runtime();
            Config cfg = rm == null ? Config.defaults() : rm.config();
            Config.Aliases al = cfg.commands.aliases;
            registerSelf(dispatcher, "login", "l", al.login);
            registerSelf(dispatcher, "register", "reg", al.register);
            registerSelf(dispatcher, "changepassword", "cp", al.changepassword);
            registerSelf(dispatcher, "logout", null, al.logout);
            registerSelf(dispatcher, "unregister", null, al.unregister);
            registerAdmin(dispatcher, "unilogin", "ul", al.unilogin);
            UniLoginFabric.LOG.info("UniLogin commands registered on the vanilla dispatcher");
        } catch (Throwable t) {
            UniLoginFabric.LOG.error("UniLogin command registration failed: {}", t.getClass().getSimpleName());
        }
    }

    private static java.util.Set<String> names(String... values) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (String v : values) {
            if (v == null) {
                continue;
            }
            String s = v.trim().toLowerCase(Locale.ROOT);
            if (s.matches("[a-z0-9_]{1,32}")) {
                out.add(s);
            }
        }
        return out;
    }

    private static void registerSelf(CommandDispatcher<class_3915> dispatcher, final String canonical,
                                     String defaultAlias, String configuredAlias) {
        for (final String name : names(canonical, defaultAlias, configuredAlias)) {
            LiteralArgumentBuilder<class_3915> node = CommandManager.method_17529(name)
                    .executes(ctx -> runSelf(ctx.getSource(), canonical, ""));
            node.then(CommandManager.method_17530("args", StringArgumentType.greedyString())
                    .executes(ctx -> runSelf(ctx.getSource(), canonical, StringArgumentType.getString(ctx, "args"))));
            dispatcher.register(node);
        }
    }

    private static void registerAdmin(CommandDispatcher<class_3915> dispatcher, String canonical,
                                      String defaultAlias, String configuredAlias) {
        for (final String name : names(canonical, defaultAlias, configuredAlias)) {
            LiteralArgumentBuilder<class_3915> node = CommandManager.method_17529(name)
                    .executes(ctx -> runAdmin(ctx.getSource(), ""));
            node.then(CommandManager.method_17530("args", StringArgumentType.greedyString())
                    .executes(ctx -> runAdmin(ctx.getSource(), StringArgumentType.getString(ctx, "args"))));
            dispatcher.register(node);
        }
    }

    private static final Field SOURCE_OUTPUT_FIELD = findSourceOutputField();

    private static Field findSourceOutputField() {
        for (Field f : class_3915.class.getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers()) && class_3893.class.isAssignableFrom(f.getType())) {
                try {
                    f.setAccessible(true);
                    return f;
                } catch (Throwable ignored) {
                    // try next
                }
            }
        }
        return null;
    }

    private static Object commandOutput(class_3915 src) {
        if (src == null || SOURCE_OUTPUT_FIELD == null) {
            return null;
        }
        try {
            return SOURCE_OUTPUT_FIELD.get(src);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int sourcePermLevel(class_3915 src) {
        if (src == null) {
            return 0;
        }
        for (int lvl = 4; lvl >= 1; lvl--) {
            if (src.method_17575(lvl)) {
                return lvl;
            }
        }
        return 0;
    }

    /**
     * C-01: Validates non-player admin command sources strictly against the real CommandOutput
     * instance ({@link MinecraftServer} or RCON {@link Console}) plus permission level 4,
     * rejecting command blocks, datapack functions, entities, and spoofed "Server"/"Rcon" names.
     */
    public static boolean isAuthorizedNonPlayerSource(Entity entity, Object output, boolean hasLevel4) {
        if (entity != null || !hasLevel4 || output == null) {
            return false;
        }
        return output instanceof MinecraftServer || output instanceof Console;
    }

    public static String nonPlayerActorName(Object output) {
        if (output instanceof Console) {
            return "RCON";
        }
        if (output instanceof MinecraftServer) {
            return "CONSOLE";
        }
        return "UNKNOWN";
    }

    private static int runSelf(class_3915 src, String canonicalRoot, String args) {
        AuthManager rm = UniLoginFabric.runtime();
        if (rm == null) {
            return 0;
        }
        Entity e = src.method_17469();
        Object output = commandOutput(src);
        if (!(e instanceof ServerPlayerEntity)) {
            src.method_17459(Components.fromLegacy(rm.i18n().text(rm.config().language.defaultLocale,
                    "unilogin.error.player_only")), false);
            return 0;
        }
        if (output != null && output != e) {
            src.method_17459(Components.fromLegacy(rm.i18n().text(rm.config().language.defaultLocale,
                    "unilogin.error.command_not_allowed")), false);
            return 0;
        }
        ServerPlayerEntity p = (ServerPlayerEntity) e;
        rm.handleSelfCommand(p.getUuid(), canonicalRoot, args == null ? "" : args);
        return 1;
    }

    private static int runAdmin(class_3915 src, String args) {
        AuthManager rm = UniLoginFabric.runtime();
        if (rm == null) {
            return 0;
        }
        Entity e = src.method_17469();
        Object output = commandOutput(src);
        if (e instanceof ServerPlayerEntity) {
            // C-01: Reject /execute as <player> from another player, command block, or function.
            if (output != null && output != e) {
                src.method_17459(Components.fromLegacy(rm.i18n().text(rm.config().language.defaultLocale,
                        "unilogin.error.command_not_allowed")), false);
                return 0;
            }
            ServerPlayerEntity p = (ServerPlayerEntity) e;
            int effectiveOp = Math.min(rm.bridge().opLevel(p.getUuid()), sourcePermLevel(src));
            AuthManager.Actor actor = new AuthManager.Actor(p.getUuid(), p.getGameProfile().getName(),
                    rm.bridge().playerIp(p.getUuid()), false, effectiveOp);
            rm.handleAdminCommand(actor, args == null ? "" : args);
            return 1;
        }
        if (isAuthorizedNonPlayerSource(e, output, src.method_17575(4))) {
            final class_3915 source = src;
            String actorName = nonPlayerActorName(output);
            rm.handleAdminCommand(new AuthManager.Actor(null, actorName, null, true, 4,
                    legacy -> source.method_17459(Components.fromLegacy(legacy), false)),
                    args == null ? "" : args);
            return 1;
        }
        src.method_17459(Components.fromLegacy(rm.i18n().text(rm.config().language.defaultLocale,
                "unilogin.error.command_not_allowed")), false);
        return 0;
    }
}
