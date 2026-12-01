package com.github.giannigr.racmc.gold;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.junit.jupiter.api.Test;

class Rac1GoldBoltProgressTest {
    @Test
    void samePlacementAcceptsEachProfileOnceAndSurvivesNativeNbtRoundtrip() throws Exception {
        var level = new Rac1GoldBoltProgress();
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        var observer = UUID.randomUUID();
        var bolt = UUID.randomUUID();
        var replacement = UUID.randomUUID();
        assertTrue(level.collect(first, bolt));
        assertTrue(level.collect(second, bolt));
        assertTrue(level.isDirty());
        assertFalse(level.collect(first, bolt));
        assertTrue(level.ownedBy(observer).isEmpty());

        var registries = HolderLookup.Provider.create(List.<HolderLookup.RegistryLookup<?>>of().stream());
        var saved = new ByteArrayOutputStream();
        NbtIo.writeCompressed(level.save(new CompoundTag(), registries), saved);
        var loaded = Rac1GoldBoltProgress.load(
                NbtIo.readCompressed(new ByteArrayInputStream(saved.toByteArray()), NbtAccounter.unlimitedHeap()),
                registries);
        assertEquals(Set.of(bolt), loaded.ownedBy(first));
        assertEquals(Set.of(bolt), loaded.ownedBy(second));
        assertFalse(loaded.collect(first, bolt));
        assertFalse(loaded.collect(second, bolt));
        assertFalse(loaded.isDirty());
        assertTrue(loaded.collect(first, replacement));
        assertTrue(loaded.collect(observer, bolt));
        assertEquals(Set.of(bolt), loaded.ownedBy(second));
    }
}
