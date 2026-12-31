package io.github.codfish789.unilogin.fabric;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import net.minecraft.world.dimension.DimensionType;

import org.junit.jupiter.api.Test;

class FabricBridgeTeleportTest {
    @Test
    void restoreResolvesVanillaDimensionsWithoutARegistryDefault() {
        assertSame(DimensionType.OVERWORLD, FabricBridge.teleportDimension("minecraft:overworld"));
        assertSame(DimensionType.THE_NETHER, FabricBridge.teleportDimension("the_nether"));
        assertSame(DimensionType.THE_END, FabricBridge.teleportDimension("minecraft:the_end"));
        assertNull(FabricBridge.teleportDimension("example:missing_world"));
    }
}
