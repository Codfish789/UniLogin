package io.github.codfish789.unilogin.server;

import io.github.codfish789.unilogin.util.Log;
import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandManager;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Server command interception for 1.6.4.
 *
 * <p>1.6.4 Forge has no server-side CommandEvent and no Netty inbound guard. It does have a
 * replaceable {@code private final ICommandManager commandManager} on {@code MinecraftServer}.
 * At server start this class wraps the vanilla command manager: while a player is locked it
 * only lets UniLogin's own commands and the configured pre-auth whitelist through and denies
 * everything else; UniLogin commands (player or console) are routed straight to the runtime.
 * Tab completion is filtered by the same rule. If installation fails, the FML-registered
 * UniLogin commands still work, but a warning is logged and pre-auth non-UniLogin commands
 * are not intercepted (recorded in VERIFICATION.md).</p>
 */
public final class UniLoginCommandManager implements ICommandManager {

    private static final Log LOG = Log.getLogger("UniLogin");

    private final ICommandManager delegate;
    private final UniLoginRuntime runtime;

    private UniLoginCommandManager(ICommandManager delegate, UniLoginRuntime runtime) {
        this.delegate = delegate;
        this.runtime = runtime;
    }

    public static UniLoginCommandManager install(MinecraftServer server, UniLoginRuntime rt) {
        if (server == null || rt == null) {
            return null;
        }
        try {
            ICommandManager current = server.getCommandManager();
            if (current instanceof UniLoginCommandManager) {
                return (UniLoginCommandManager) current;
            }
            UniLoginCommandManager wrapper = new UniLoginCommandManager(current, rt);
            Field target = null;
            for (Class<?> c = server.getClass(); c != null && target == null; c = c.getSuperclass()) {
                Field[] fields = c.getDeclaredFields();
                for (int i = 0; i < fields.length; i++) {
                    if (ICommandManager.class.isAssignableFrom(fields[i].getType())) {
                        target = fields[i];
                        break;
                    }
                }
            }
            if (target == null) {
                throw new NoSuchFieldException("MinecraftServer ICommandManager field");
            }
            target.setAccessible(true);
            try {
                Field modifiers = Field.class.getDeclaredField("modifiers");
                modifiers.setAccessible(true);
                modifiers.setInt(target, target.getModifiers() & ~Modifier.FINAL);
            } catch (Throwable ignored) {
                // Java 8 allows replacing a final instance field after setAccessible(true) anyway
            }
            target.set(server, wrapper);
            LOG.info("UniLogin command manager hook installed (pre-auth command interception + tab filter active)");
            return wrapper;
        } catch (Throwable t) {
            LOG.error("UniLogin: command manager hook could not be installed ({}); "
                    + "pre-auth non-UniLogin commands will not be intercepted", t.toString());
            return null;
        }
    }

    private static String rootOf(String raw) {
        String line = raw == null ? "" : raw.trim();
        if (line.startsWith("/")) {
            line = line.substring(1);
        }
        int sp = line.indexOf(' ');
        String root = sp < 0 ? line : line.substring(0, sp);
        return root.toLowerCase(Locale.ROOT);
    }

    @Override
    public int executeCommand(ICommandSender sender, String raw) {
        try {
            String root = rootOf(raw);
            if (sender instanceof EntityPlayerMP) {
                EntityPlayerMP p = (EntityPlayerMP) sender;
                String name = p.getCommandSenderName();
                if (name != null && runtime.isLocked(name)) {
                    if (runtime.isOwnRoot(root)) {
                        runtime.processPlayerCommandFromManager(p, raw);
                        return 1;
                    }
                    if (runtime.isPreAuthAllowed(root)) {
                        return delegate.executeCommand(sender, raw);
                    }
                    runtime.denyLockedCommand(p);
                    return 0;
                }
                if (runtime.isOwnRoot(root)) {
                    runtime.processPlayerCommandFromManager(p, raw);
                    return 1;
                }
                return delegate.executeCommand(sender, raw);
            }
            if (runtime.isOwnRoot(root)) {
                runtime.processConsoleCommand(sender, raw);
                return 1;
            }
            return delegate.executeCommand(sender, raw);
        } catch (RuntimeException e) {
            LOG.error("UniLogin command interception error ({})", e.getClass().getSimpleName());
            return 0;
        }
    }

    @Override
    public List getPossibleCommands(ICommandSender sender, String prefix) {
        try {
            if (sender instanceof EntityPlayerMP) {
                String name = ((EntityPlayerMP) sender).getCommandSenderName();
                if (name != null && runtime.isLocked(name)) {
                    String p = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
                    List<String> out = new ArrayList<String>();
                    for (String root : runtime.allowedCommandRootsForLocked()) {
                        if (root.startsWith(p)) {
                            out.add(root);
                        }
                    }
                    return out;
                }
            }
            return delegate.getPossibleCommands(sender, prefix);
        } catch (RuntimeException e) {
            return new ArrayList<String>();
        }
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public List getPossibleCommands(ICommandSender sender) {
        try {
            if (sender instanceof EntityPlayerMP) {
                String name = ((EntityPlayerMP) sender).getCommandSenderName();
                if (name != null && runtime.isLocked(name)) {
                    java.util.Set<String> allowed = new java.util.HashSet<String>(runtime.allowedCommandRootsForLocked());
                    List delegateList = delegate.getPossibleCommands(sender);
                    List<ICommand> out = new ArrayList<ICommand>();
                    if (delegateList != null) {
                        for (Object obj : delegateList) {
                            if (obj instanceof ICommand) {
                                ICommand cmd = (ICommand) obj;
                                String cmdName = cmd.getCommandName();
                                if (cmdName != null && allowed.contains(cmdName.toLowerCase(Locale.ROOT))) {
                                    out.add(cmd);
                                }
                            }
                        }
                    }
                    return out;
                }
            }
            return delegate.getPossibleCommands(sender);
        } catch (RuntimeException e) {
            return new ArrayList<ICommand>();
        }
    }

    @Override
    public Map getCommands() {
        return delegate.getCommands();
    }

    public ICommandManager delegate() {
        return delegate;
    }
}
