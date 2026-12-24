package io.github.codfish789.unilogin.server;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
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
 */
public final class UniLoginCommand extends CommandBase {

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
    public int getRequiredPermissionLevel() {
        return 0;
    }

    @Override
    public boolean checkPermission(MinecraftServer server, ICommandSender sender) {
        return true; // own permission checks in UniLoginRuntime (authenticated OP / console)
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
    public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] args, BlockPos targetPos) {
        return Collections.emptyList();
    }

    @Override
    public boolean isUsernameIndex(String[] args, int index) {
        return false;
    }
}
