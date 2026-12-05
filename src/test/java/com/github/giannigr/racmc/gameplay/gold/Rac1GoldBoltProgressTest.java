package com.github.giannigr.racmc.gameplay.gold;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldBoltSites;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import org.junit.jupiter.api.Test;

class Rac1GoldBoltProgressTest {
    private static final HolderLookup.Provider REGISTRIES = HolderLookup.Provider.create(Stream.empty());

    @Test
    void samePlacementAcceptsOneProfileGloballyAcrossReentryAndNativeNbtRoundtrip() throws Exception {
        var progress = new Rac1GoldBoltProgress();
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        var bolt = UUID.randomUUID();
        var replacement = UUID.randomUUID();

        try (var winner = progress.reserve(bolt); var otherSite = progress.reserve(replacement)) {
            assertNotNull(winner);
            assertNotNull(otherSite);
            assertNull(progress.reserve(bolt));
            assertTrue(winner.commit(first));
            assertFalse(winner.commit(second));
            assertTrue(progress.isDirty());
            assertEquals(1, progress.count(first));
            assertEquals(0, progress.count(second));
            assertTrue(otherSite.commit(second));
        }

        var loaded = roundtrip(progress);
        assertEquals(1, loaded.count(first));
        assertEquals(1, loaded.count(second));
        assertTrue(loaded.consumed(bolt));
        assertTrue(loaded.consumed(replacement));
        try (var retired = loaded.reserve(bolt)) {
            assertFalse(retired.commit(second));
        }
        assertFalse(loaded.isDirty());
    }

    @Test
    void legacyOwnersUnionRetiresOldSitesWithoutReassigningEitherProfile() throws Exception {
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        var unknown = UUID.randomUUID();
        var shared = UUID.randomUUID();
        var onlyFirst = UUID.randomUUID();
        var onlySecond = UUID.randomUUID();
        var invalidOwnerBolt = UUID.randomUUID();
        var owners = new ListTag();
        owners.add(owner(first, shared, onlyFirst, onlyFirst));
        owners.add(owner(first, shared)); // duplicate legacy row
        owners.add(owner(second, shared, onlySecond));
        var invalidOwner = owner(unknown, invalidOwnerBolt);
        invalidOwner.put("Player", new IntArrayTag(new int[] {1, 2}));
        owners.add(invalidOwner);
        var legacy = new CompoundTag();
        legacy.put("Owners", owners);

        var loaded = Rac1GoldBoltProgress.load(legacy, REGISTRIES);
        assertFalse(loaded.isDirty());
        var savedAgain = roundtrip(loaded);
        assertEquals(2, savedAgain.count(first));
        assertEquals(2, savedAgain.count(second));
        assertEquals(0, savedAgain.count(unknown));
        assertTrue(savedAgain.consumed(shared));
        assertTrue(savedAgain.consumed(onlyFirst));
        assertTrue(savedAgain.consumed(onlySecond));
        assertFalse(savedAgain.consumed(invalidOwnerBolt));
        assertEquals(legacy.getAllKeys(), savedAgain.save(new CompoundTag(), REGISTRIES).getAllKeys());
    }

    @Test
    void originalSiteAddsOneReceiptPerProfileToAnExistingWorld() throws Exception {
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();
        var legacySite = UUID.randomUUID();
        var originalSite = NovalisGoldBoltSites.SITES.getFirst().receipt();
        var owners = new ListTag();
        owners.add(owner(first, legacySite));
        var legacy = new CompoundTag();
        legacy.put("Owners", owners);
        var progress = Rac1GoldBoltProgress.load(legacy, REGISTRIES);
        assertFalse(progress.owns(first, originalSite));
        assertEquals(1, progress.count(first));
        for (var player : new UUID[] {first, second}) {
            try (var receipt = progress.reserve(originalSite)) {
                assertTrue(receipt.commitPersonal(player));
                assertFalse(receipt.commitPersonal(player));
            }
        }
        var loaded = roundtrip(progress);
        assertEquals(2, loaded.count(first));
        assertEquals(1, loaded.count(second));
        assertTrue(loaded.owns(first, originalSite));
        assertTrue(loaded.owns(second, originalSite));
        try (var oldSite = loaded.reserve(legacySite); var receipt = loaded.reserve(originalSite)) {
            assertFalse(oldSite.commit(second));
            assertFalse(receipt.commitPersonal(first));
            assertFalse(receipt.commitPersonal(second));
        }
        assertFalse(loaded.isDirty());
    }

    @Test
    void abandonThenRetryReleasesReservationAndOldCloseCannotReleaseNewOwner() {
        var progress = new Rac1GoldBoltProgress();
        var bolt = UUID.randomUUID();
        var player = UUID.randomUUID();
        var vetoed = progress.reserve(bolt);
        vetoed.close();
        assertFalse(progress.consumed(bolt));
        assertFalse(progress.isDirty());
        assertFalse(vetoed.commit(player));

        try (var retry = progress.reserve(bolt)) {
            vetoed.close();
            assertNull(progress.reserve(bolt));
            assertTrue(retry.commit(player));
            assertEquals(1, progress.count(player));
        }
    }

    private static CompoundTag owner(UUID profile, UUID... placements) {
        var owner = new CompoundTag();
        owner.putUUID("Player", profile);
        var ids = new ListTag();
        for (var placement : placements) ids.add(NbtUtils.createUUID(placement));
        ids.add(new IntArrayTag(new int[] {1, 2, 3}));
        owner.put("Bolts", ids);
        return owner;
    }

    private static Rac1GoldBoltProgress roundtrip(Rac1GoldBoltProgress progress) throws Exception {
        var saved = new ByteArrayOutputStream();
        NbtIo.writeCompressed(progress.save(new CompoundTag(), REGISTRIES), saved);
        return Rac1GoldBoltProgress.load(
                NbtIo.readCompressed(new ByteArrayInputStream(saved.toByteArray()), NbtAccounter.unlimitedHeap()),
                REGISTRIES);
    }
}
