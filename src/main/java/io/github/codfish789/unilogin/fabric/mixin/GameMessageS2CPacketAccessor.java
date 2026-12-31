package io.github.codfish789.unilogin.fabric.mixin;

import net.minecraft.network.MessageType;
import net.minecraft.network.packet.s2c.play.GameMessageS2CPacket;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.UUID;

/**
 * 1.16.5-Fabric retrofit: the dedicated {@code server.jar} runtime does not contain the client-only
 * {@code getMessage()}, {@code getLocation()} and {@code getSender()} getters of
 * {@link GameMessageS2CPacket} (Yarn's merged named jar has them, so calling them compiles and
 * unit-tests pass, but the remapped jar throws {@code NoSuchMethodError} on a real Fabric server).
 * Field access through Mixin accessors uses the fields that are present in the dedicated server
 * ({@code message}/{@code location}/{@code sender} -> intermediary fields) and works at runtime.
 */
@Mixin(GameMessageS2CPacket.class)
public interface GameMessageS2CPacketAccessor {
    @Accessor("message")
    Text unilogin$message();

    @Accessor("location")
    MessageType unilogin$location();

    @Accessor("sender")
    UUID unilogin$sender();
}
