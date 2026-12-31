package io.github.codfish789.unilogin.server;

import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;

import java.util.Collections;
import java.util.List;

/**
 * 1.6.4 FML command bridge: registers UniLogin's command roots with the vanilla
 * {@code ServerCommandManager} so they appear in help/tab completion and remain usable as a
 * fallback if {@link UniLoginCommandManager} could not be installed. Commands are actually
 * dispatched by {@link UniLoginRuntime}. When the command manager wrapper is active it
 * intercepts these roots first, so this bridge is mostly a completion/fallback path.
 */
public final class UniLoginCommand implements ICommand {

    private final String name;

    public UniLoginCommand(String name) {
        this.name = name;
    }

    @Override
    public String getCommandName() {
        return name;
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/" + name;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List getCommandAliases() {
        return Collections.emptyList();
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) {
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt == null) {
            return;
        }
        StringBuilder sb = new StringBuilder("/").append(name);
        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                sb.append(' ').append(args[i]);
            }
        }
        if (sender instanceof EntityPlayerMP) {
            rt.processPlayerCommandFromManager((EntityPlayerMP) sender, sb.toString());
        } else {
            rt.processConsoleCommand(sender, sb.toString());
        }
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        // Own permission checks happen in UniLoginRuntime (authenticated OP4 / console).
        return true;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List addTabCompletionOptions(ICommandSender sender, String[] args) {
        return null;
    }

    @Override
    public boolean isUsernameIndex(String[] args, int index) {
        return false;
    }

    @Override
    public int compareTo(Object o) {
        if (o instanceof ICommand) {
            return name.compareTo(((ICommand) o).getCommandName());
        }
        return 0;
    }
}
