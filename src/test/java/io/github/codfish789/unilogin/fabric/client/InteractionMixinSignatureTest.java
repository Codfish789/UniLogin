package io.github.codfish789.unilogin.fabric.client;

import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.world.World;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 1.18.2 real-client regression: interactBlock/interactItem take a World parameter (1.20.1 does not);
 * the interaction-lock Mixin @Inject signatures must include it or GameJoin crashes while loading
 * ClientPlayerInteractionManager (invalid injection descriptor). Mirrors 1.16.5 b0e1809.
 */
class InteractionMixinSignatureTest {
    @Test
    void interactionSignaturesTakeWorldAndMixinDeclaresIt() throws Exception {
        assertNotNull(ClientPlayerInteractionManager.class.getMethod("interactBlock",
                ClientPlayerEntity.class, ClientWorld.class, Hand.class, BlockHitResult.class));
        assertNotNull(ClientPlayerInteractionManager.class.getMethod("interactItem",
                PlayerEntity.class, World.class, Hand.class));
        String src = new String(Files.readAllBytes(Paths.get(
                "src/main/java/io/github/codfish789/unilogin/fabric/client/mixin/ClientPlayerInteractionManagerMixin.java")),
                StandardCharsets.UTF_8);
        assertTrue(src.contains("unilogin$guardInteractBlock(ClientPlayerEntity player, ClientWorld world, Hand hand,"),
                "interactBlock @Inject must take ClientWorld world");
        assertTrue(src.contains("unilogin$guardInteractItem(PlayerEntity player, World world, Hand hand,"),
                "interactItem @Inject must take World world");
    }
}
