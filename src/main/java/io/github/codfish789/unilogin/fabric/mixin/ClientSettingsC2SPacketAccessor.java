package io.github.codfish789.unilogin.fabric.mixin;

import net.minecraft.network.packet.c2s.play.ClientSettingsC2SPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Reads the client locale from the 1.16.5 ClientSettingsC2SPacket (no public getter in Yarn 1.16.5). */
@Mixin(ClientSettingsC2SPacket.class)
public interface ClientSettingsC2SPacketAccessor {
    @Accessor("language")
    String unilogin$language();
}