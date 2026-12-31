package io.github.codfish789.unilogin.server;

import net.minecraft.command.CommandException;
import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;

import java.util.Collections;
import java.util.List;

/**
 * Vanilla command bridge (used by dedicated console/RCON and as a fallback if the Netty
 * inbound guard is unavailable). Player chat commands are normally intercepted earlier in
 * the pipeline so their plaintext never reaches the vanilla command logger.
 *
 * <p>1.10.2 uses the post-1.10 {@link ICommand} contract: {@code getName/getUsage/getAliases/
 * execute(server, sender, args)/checkPermission(server, sender)/getTabCompletions(...)}.</p>
 */
public final class UniLoginCommand implements ICommand {

    private final String root;

    public UniLoginCommand(String root) {
        this.root = root;
    }

    @Override
    public String getName() {
        return root;
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "/" + root;
    }

    @Override
    public List<String> getAliases() {
        return Collections.emptyList();
    }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        UniLoginRuntime rt = UniLoginRuntime.get();
        if (rt == null) {
            return;
        }
        StringBuilder sb = new StringBuilder("/").append(root);
        for (String a : args) {
            sb.append(' ').append(a);
        }
        if (sender instanceof EntityPlayerMP) {
            rt.processPlayerCommandBridge((EntityPlayerMP) sender, sb.toString());
        } else {
            rt.processConsoleCommand(sender, sb.toString());
        }
    }

    @Override
    public boolean checkPermission(MinecraftServer server, ICommandSender sender) {
        return true; // own permission checks in UniLoginRuntime (authenticated OP / console)
    }

    @Override
    public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] args, BlockPos pos) {
        return Collections.emptyList();
    }

    @Override
    public boolean isUsernameIndex(String[] args, int index) {
        return false;
    }

    @Override
    public int compareTo(ICommand other) {
        return getName().compareTo(other.getName());
    }
}
