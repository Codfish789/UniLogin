package io.github.codfish789.unilogin.forge;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagFloat;
import net.minecraft.nbt.CompressedStreamTools;

import net.minecraft.world.border.WorldBorder;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestoredPlayerDataTest {
    @Test
    void completeLandingColumnMustFitWithinTheWorldBorder() {
        WorldBorder border = new WorldBorder();
        border.setCenter(0.0, 0.0);
        border.setTransition(5.0);
        assertTrue(ForgeBridge.safeSpawnColumn(border, -2, 1));
        assertTrue(ForgeBridge.safeSpawnColumn(border, 1, -2));
        assertFalse(ForgeBridge.safeSpawnColumn(border, -3, 0));
        assertFalse(ForgeBridge.safeSpawnColumn(border, 2, 0));
        assertFalse(ForgeBridge.safeSpawnColumn(border, 0, 2));
        assertFalse(ForgeBridge.safeSpawnColumn(border, 0, -3));
    }

    @Test
    void savedDataMustMatchPlayerInventoryPositionDimensionAndRotation() {
        UUID player = UUID.randomUUID();
        NBTTagCompound tag = new NBTTagCompound();
        tag.putUniqueId("UUID", player);
        tag.putInt("Dimension", 0);
        NBTTagList position = new NBTTagList();
        position.add(new NBTTagDouble(4.5));
        position.add(new NBTTagDouble(72));
        position.add(new NBTTagDouble(-3.25));
        tag.put("Pos", position);
        NBTTagList rotation = new NBTTagList();
        rotation.add(new NBTTagFloat(15f));
        rotation.add(new NBTTagFloat(3f));
        tag.put("Rotation", rotation);
        NBTTagList inventory = new NBTTagList();
        NBTTagCompound item = new NBTTagCompound();
        item.putString("id", "minecraft:diamond");
        item.putByte("Count", (byte) 7);
        item.putByte("Slot", (byte) 0);
        inventory.add(item);
        double[] target = {4.5, 72, -3.25, 15, 3};
        assertFalse(ForgeBridge.matchesPlayerSave(tag, player, 0, target, inventory));
        tag.put("Inventory", inventory.copy());
        assertTrue(ForgeBridge.matchesPlayerSave(tag, player, 0, target, inventory));
        assertFalse(ForgeBridge.matchesPlayerSave(tag, UUID.randomUUID(), 0, target, inventory));
        assertFalse(ForgeBridge.matchesPlayerSave(tag, player, -1, target, inventory));
        assertFalse(ForgeBridge.matchesPlayerSave(tag, player, 0, target, new NBTTagList()));
        for (int i = 0; i < target.length; i++) {
            double[] stale = target.clone();
            stale[i]++;
            assertFalse(ForgeBridge.matchesPlayerSave(tag, player, 0, stale, inventory));
        }
        item.putByte("Count", (byte) 6);
        assertFalse(ForgeBridge.matchesPlayerSave(tag, player, 0, target, inventory));
    }

    @Test
    void missingOrWrongInventoryTagIsNotAnEmptyInventory() throws Exception {
        NBTTagCompound invalid = new NBTTagCompound();
        assertNull(ForgeBridge.decodeInventoryNbtGzip(compress(invalid)));
        invalid.putString("Inventory", "broken");
        assertNull(ForgeBridge.decodeInventoryNbtGzip(compress(invalid)));
        NBTTagList unrelated = new NBTTagList();
        unrelated.add(new NBTTagDouble(7));
        invalid.put("Inventory", unrelated);
        assertNull(ForgeBridge.decodeInventoryNbtGzip(compress(invalid)));
        byte[] empty = ForgeBridge.encodeInventoryNbtGzip(new NBTTagList());
        assertTrue(ForgeBridge.decodeInventoryNbtGzip(empty).isEmpty());
    }

    private static byte[] compress(NBTTagCompound tag) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream stream = new DataOutputStream(new GZIPOutputStream(bytes))) {
            CompressedStreamTools.write(tag, stream);
        }
        return bytes.toByteArray();
    }
}
