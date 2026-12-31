package io.github.codfish789.unilogin.fabric.mixin;

import net.minecraft.network.packet.s2c.play.PlayerListS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;

/**
 * 1.16.5-Fabric retrofit: {@code PlayerListS2CPacket.getEntries()} and {@code getAction()} are
 * client-side getters used only by the vanilla client packet handler; the dedicated 1.16.5 server
 * jar strips them (Yarn merged named jar still has them, so direct calls compile but throw
 * {@code NoSuchMethodError} on a real Fabric server). The {@code action}/{@code entries} fields
 * exist in the dedicated server, so the locked-info filter reads them through Mixin accessors.
 */
@Mixin(PlayerListS2CPacket.class)
public interface PlayerListS2CPacketAccessor {
    @Accessor("action")
    PlayerListS2CPacket.Action unilogin$action();

    @Accessor("entries")
    List<PlayerListS2CPacket.Entry> unilogin$entries();
}
