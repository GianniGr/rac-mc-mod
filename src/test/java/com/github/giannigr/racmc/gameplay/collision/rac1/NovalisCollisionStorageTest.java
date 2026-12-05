package com.github.giannigr.racmc.gameplay.collision.rac1;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldRoom;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarRaceCourse;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NovalisCollisionStorageTest {
    private static final String DIGEST = "a".repeat(64);
    private static final NovalisCollisionIdentity ORIGINAL = new NovalisCollisionIdentity(1, DIGEST);
    private static final NovalisCollisionIdentity NATIVE = NovalisCollisionIdentity.NATIVE;
    private static final String STAMP = "racmc:novalis_collision_profile";
    @TempDir Path world;

    @Test
    void everySavedProfileSelectsItsReferenceArchiveWithoutChangingVersions() throws Exception {
        var archiveNumbers = Map.of(NovalisLevel.LEVEL, 1, NovalisGoldRoom.LEVEL, 1, AridiaLevel.KEY, 2,
                KerwanLevel.LEVEL, 3, RilgarRaceCourse.LEVEL, 5);
        assertEquals(archiveNumbers.keySet(), OriginalCollisionProfiles.BY_LEVEL.keySet());
        for (var entry : OriginalCollisionProfiles.BY_LEVEL.entrySet()) {
            for (var profile : entry.getValue()) {
                assertEquals(archiveNumbers.get(entry.getKey()), OriginalCollisionProfiles.archive(profile).number());
                for (String digest : profile.digests()) {
                    var identity = new NovalisCollisionIdentity(profile.version(), digest);
                    assertSame(profile, OriginalCollisionProfiles.require(entry.getKey(), identity));
                }
            }
        }
    }

    @Test
    void activationIsExplicitAndImmutable() throws Exception {
        assertEquals(NATIVE, NovalisCollisionStorage.read(world));
        assertFalse(NovalisCollisionStorage.hasRegionStorage(world));
        NovalisCollisionStorage.activate(world, ORIGINAL);
        assertEquals(ORIGINAL, NovalisCollisionStorage.read(world));
        assertThrows(IOException.class, () -> NovalisCollisionStorage.activate(world, ORIGINAL));
        assertEquals(ORIGINAL, NovalisCollisionStorage.read(world));
        Files.writeString(world.resolve("racmc_novalis_collision"), "malformed");
        assertThrows(IOException.class, () -> NovalisCollisionStorage.read(world));
    }

    @Test
    void rejectsUnmarkedGeneratedAndWrongOwnershipButKeepsEmptyProtochunks() throws Exception {
        var pos = new ChunkPos(-8, -13);
        for (String stage : new String[]{"noise", "full"}) {
            assertThrows(IOException.class, () -> NovalisCollisionStorage.checkChunk(pos, chunk(stage, null), ORIGINAL));
            assertDoesNotThrow(() -> NovalisCollisionStorage.checkChunk(pos, chunk(stage, null), NATIVE));
            assertDoesNotThrow(() -> NovalisCollisionStorage.checkChunk(pos, chunk(stage, "1:" + DIGEST), ORIGINAL));
            assertThrows(IOException.class, () -> NovalisCollisionStorage.checkChunk(pos, chunk(stage, "1:" + DIGEST), NATIVE));
            assertThrows(IOException.class, () -> NovalisCollisionStorage.checkChunk(pos, chunk(stage, "1:" + "b".repeat(64)), ORIGINAL));
        }
        var proto = chunk("biomes", null);
        assertDoesNotThrow(() -> NovalisCollisionStorage.checkChunk(pos, proto, ORIGINAL));
        var sections = new ListTag();
        var section = new CompoundTag();
        var states = new CompoundTag();
        var state = new CompoundTag();
        state.putString("Name", "minecraft:glass");
        var palette = new ListTag();
        palette.add(state);
        states.put("palette", palette);
        section.put("block_states", states);
        sections.add(section);
        proto.put("sections", sections);
        assertThrows(IOException.class, () -> NovalisCollisionStorage.checkChunk(pos, proto, ORIGINAL));
        assertDoesNotThrow(() -> NovalisCollisionStorage.checkChunk(pos, proto, NATIVE));
    }

    @Test
    void markerProfileDoesNotUpgradeAnExistingOriginalExterior() throws Exception {
        var old = NovalisExteriorProfile.LEGACY;
        var markerProfile = NovalisExteriorProfile.MARKERS_ONLY;
        var wallProfile = NovalisExteriorProfile.CAVE_WALL;
        String digest = "27da02a2ddcbb41775aa544a412737cdf5742aa30af55a3d89fecdd5d285374e";
        var legacy = new NovalisCollisionIdentity(old.version(), digest);
        var markers = new NovalisCollisionIdentity(2, digest);
        var wall = new NovalisCollisionIdentity(3, digest);
        assertEquals(List.of(NovalisExteriorProfile.CHAIRMAN_BRIDGE, wallProfile, markerProfile, old),
                OriginalCollisionProfiles.BY_LEVEL.get(NovalisLevel.LEVEL));
        assertSame(old, OriginalCollisionProfiles.require(NovalisLevel.LEVEL, legacy));
        assertSame(markerProfile, OriginalCollisionProfiles.require(NovalisLevel.LEVEL, markers));
        assertSame(wallProfile, OriginalCollisionProfiles.require(NovalisLevel.LEVEL, wall));
        assertFalse(NovalisCaveWall.supports(markers));
        assertTrue(NovalisCaveWall.supports(wall));
        assertFalse(NovalisExteriorProfile.usesTravelMarkersOnly(old));
        assertTrue(NovalisExteriorProfile.usesTravelMarkersOnly(markerProfile));
        assertTrue(NovalisExteriorProfile.usesTravelMarkersOnly(wallProfile));
        NovalisCollisionStorage.activate(world, legacy);
        assertThrows(IOException.class, () -> NovalisCollisionStorage.activate(world, markers));
        assertEquals(legacy, NovalisCollisionStorage.read(world));
        assertThrows(IOException.class, () -> NovalisCollisionStorage.checkChunk(
                new ChunkPos(-8, -13), chunk("full", "1:" + digest), markers));
        assertDoesNotThrow(() -> NovalisCollisionStorage.checkChunk(
                new ChunkPos(-8, -13), chunk("full", "2:" + digest), markers));
        assertThrows(IOException.class, () -> NovalisCollisionStorage.checkChunk(
                new ChunkPos(-8, -13), chunk("full", "2:" + digest), wall));
        assertDoesNotThrow(() -> NovalisCollisionStorage.checkChunk(
                new ChunkPos(-8, -13), chunk("full", "3:" + digest), wall));
        assertThrows(IOException.class, () -> NovalisCollisionMedia.loadMatching(() -> null,
                Map.of(NovalisLevel.LEVEL, wall)));
        assertThrows(IOException.class, () -> NovalisCollisionMedia.loadMatching(() -> {
            fail("An unsupported wall digest must not open a media lease");
            return null;
        }, Map.of(NovalisLevel.LEVEL, new NovalisCollisionIdentity(3, DIGEST))));
    }

    @Test
    void chairmanProfileIsTheFreshIntegratedDefaultAndKeepsExactIdentityChecks() throws Exception {
        var bridge = NovalisExteriorProfile.CHAIRMAN_BRIDGE;
        var identity = new NovalisCollisionIdentity(bridge.version(), bridge.digests().iterator().next());
        assertTrue(NovalisExteriorProfile.usesTravelMarkersOnly(bridge));
        assertTrue(NovalisCaveWall.supports(identity));
        assertFalse(NovalisExteriorProfile.hasChairmanBridge(new NovalisCollisionIdentity(3, identity.digest())));
        assertSame(bridge, OriginalCollisionProfiles.freshProfile(NovalisLevel.LEVEL, true));
        assertSame(NovalisExteriorProfile.CAVE_WALL, OriginalCollisionProfiles.freshProfile(NovalisLevel.LEVEL, false));
        assertSame(bridge, OriginalCollisionProfiles.require(NovalisLevel.LEVEL, identity));
        assertThrows(IOException.class, () -> OriginalCollisionProfiles.require(NovalisLevel.LEVEL,
                new NovalisCollisionIdentity(bridge.version(), DIGEST)));
        assertThrows(IllegalArgumentException.class,
                () -> new NovalisCollisionMedia.Prepared(bridge, identity, null, null));
    }

    @Test
    void freshIntegratedWorldWithoutMediaCanStillStartNative() throws Exception {
        var storage = LevelStorageSource.createDefault(world);
        try (var fresh = storage.validateAndCreateAccess("native-fallback")) {
            var opened = new AtomicInteger();
            NovalisCollisionWorld.integratedLaunch(fresh, true, () -> {
                opened.incrementAndGet();
                return null;
            });
            assertEquals(1, opened.get());
            assertEquals(NATIVE, NovalisCollisionStorage.read(fresh.getLevelPath(LevelResource.ROOT)));
        }
    }

    @Test
    void chairmanStateCodecIsBoundToV4AndTheVerifiedCollider() {
        var profile = NovalisExteriorProfile.CHAIRMAN_BRIDGE;
        var identity = new NovalisCollisionIdentity(profile.version(), profile.digests().iterator().next());
        var digest = com.github.giannigr.racmc.games.rac1.asset.level.NovalisChairmanBridgeMedia.COLLIDER_DIGEST;
        var waiting = new NovalisCollisionNetwork.BridgeState(identity, digest, false);
        var crossed = new NovalisCollisionNetwork.BridgeState(identity, digest, true);
        assertTrue(crossed.advances(waiting));
        assertFalse(waiting.advances(crossed));
        assertFalse(crossed.advances(crossed));
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (boolean deployed : new boolean[] {false, true}) {
                var state = new NovalisCollisionNetwork.BridgeState(identity, digest, deployed);
                buffer.clear();
                NovalisCollisionNetwork.BridgeState.CODEC.encode(buffer, state);
                assertEquals(state, NovalisCollisionNetwork.BridgeState.CODEC.decode(buffer));
                assertFalse(buffer.isReadable());
            }
            buffer.clear();
            buffer.writeVarInt(identity.profile());
            buffer.writeUtf(identity.digest(), 64);
            buffer.writeUtf(digest, 64);
            buffer.writeByte(2);
            assertThrows(IllegalArgumentException.class, () -> NovalisCollisionNetwork.BridgeState.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
        assertThrows(IllegalArgumentException.class, () -> new NovalisCollisionNetwork.BridgeState(
                new NovalisCollisionIdentity(3, identity.digest()), digest, true));
        assertThrows(IllegalArgumentException.class, () -> new NovalisCollisionNetwork.BridgeState(identity, DIGEST, true));
    }

    @Test
    void savedMarkerExteriorPreflightKeepsIdentityAndRegionUnchanged() throws Exception {
        var markerProfile = NovalisExteriorProfile.MARKERS_ONLY;
        var identity = new NovalisCollisionIdentity(2, markerProfile.digests().iterator().next());
        var storage = LevelStorageSource.createDefault(world);
        try (var existing = storage.validateAndCreateAccess("marker-save")) {
            var root = existing.getLevelPath(LevelResource.ROOT);
            NovalisCollisionStorage.activate(root, identity);
            var record = root.resolve("racmc_novalis_collision");
            byte[] originalRecord = Files.readAllBytes(record);
            var directory = Files.createDirectories(NovalisCollisionStorage.regionDirectory(root));
            var file = directory.resolve("r.-1.-1.mca");
            var pos = new ChunkPos(-8, -13);
            try (var region = new RegionFile(new RegionStorageInfo("test", NovalisLevel.LEVEL, "chunk"),
                    file, directory, false); var stream = region.getChunkDataOutputStream(pos)) {
                var edited = chunk("full", "2:" + identity.digest());
                edited.putString("p169_edit_witness", "existing v2 region payload");
                NbtIo.write(edited, stream);
            }
            byte[] originalRegion = Files.readAllBytes(file);
            var opened = new AtomicInteger();
            assertThrows(IllegalStateException.class, () -> NovalisCollisionWorld.integratedLaunch(existing, true, () -> {
                opened.incrementAndGet();
                return null;
            }));
            assertEquals(1, opened.get(), "A saved v2 profile needs its previously admitted baked media");
            assertEquals(identity, NovalisCollisionStorage.read(root));
            assertThrows(IOException.class, () -> NovalisCollisionStorage.activate(root,
                    new NovalisCollisionIdentity(3, identity.digest())));
            assertArrayEquals(originalRecord, Files.readAllBytes(record));
            assertArrayEquals(originalRegion, Files.readAllBytes(file));
        }
    }

    @Test
    void freshCatalogKeepsItsOrderAndNativeFallbackDimensions() throws IOException {
        var order = List.of(NovalisLevel.LEVEL, NovalisGoldRoom.LEVEL, AridiaLevel.KEY, KerwanLevel.LEVEL,
                RilgarRaceCourse.LEVEL);
        assertEquals(order, List.copyOf(OriginalCollisionProfiles.BY_LEVEL.keySet()));
        assertEquals(order, List.copyOf(NovalisCollisionStorage.LEVELS.keySet()));
        var kerwan = List.of(KerwanLevel.ORIGINAL_COLLISION, KerwanLevel.BAKED_COLLISION);
        assertEquals(kerwan, OriginalCollisionProfiles.BY_LEVEL.get(KerwanLevel.LEVEL));
        for (var profile : kerwan) {
            for (String digest : profile.digests()) {
                var identity = new NovalisCollisionIdentity(profile.version(), digest);
                assertSame(profile, OriginalCollisionProfiles.require(KerwanLevel.LEVEL, identity));
            }
        }
        assertThrows(IOException.class, () -> OriginalCollisionProfiles.require(KerwanLevel.LEVEL, ORIGINAL));
        assertThrows(IOException.class, () -> OriginalCollisionProfiles.require(RilgarRaceCourse.LEVEL, ORIGINAL));
        var rilgar = RilgarCollisionProfile.ORIGINAL;
        var district = RilgarCollisionProfile.DISTRICT;
        assertSame(district, OriginalCollisionProfiles.BY_LEVEL.get(RilgarRaceCourse.LEVEL).getFirst());
        for (String digest : rilgar.digests()) {
            assertSame(rilgar, OriginalCollisionProfiles.require(RilgarRaceCourse.LEVEL,
                    new NovalisCollisionIdentity(rilgar.version(), digest)));
            assertSame(district, OriginalCollisionProfiles.require(RilgarRaceCourse.LEVEL,
                    new NovalisCollisionIdentity(district.version(), digest)));
        }
    }

    @Test
    void preflightReadsExistingRegionsWithoutChangingBytes() throws Exception {
        var directory = Files.createDirectories(NovalisCollisionStorage.regionDirectory(world));
        var file = directory.resolve("r.-1.-1.mca");
        var pos = new ChunkPos(-8, -13);
        try (var region = new RegionFile(new RegionStorageInfo("test", NovalisLevel.LEVEL, "chunk"),
                file, directory, false); var stream = region.getChunkDataOutputStream(pos)) {
            NbtIo.write(chunk("full", "1:" + DIGEST), stream);
        }
        byte[] before = Files.readAllBytes(file);
        assertTrue(NovalisCollisionStorage.hasRegionStorage(world));
        assertThrows(IOException.class, () -> NovalisCollisionStorage.checkOwnership(world, NATIVE));
        assertDoesNotThrow(() -> NovalisCollisionStorage.checkOwnership(world, ORIGINAL));
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test
    void configurationPayloadContainsOnlyBoundedIdentity() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var offer = new NovalisCollisionNetwork.Offer(java.util.Map.of(NovalisLevel.LEVEL, ORIGINAL), "");
            NovalisCollisionNetwork.Offer.CODEC.encode(buffer, offer);
            assertEquals(68 + NovalisLevel.LEVEL.location().toString().length(), buffer.readableBytes());
            assertEquals(offer, NovalisCollisionNetwork.Offer.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
            NovalisCollisionNetwork.Confirm.CODEC.encode(buffer, new NovalisCollisionNetwork.Confirm(java.util.Map.of(), ""));
            assertEquals(1, buffer.readableBytes());
            assertEquals(java.util.Map.of(), NovalisCollisionNetwork.Confirm.CODEC.decode(buffer).identities());
            buffer.writeVarInt(33);
            assertThrows(IllegalArgumentException.class, () -> NovalisCollisionNetwork.Offer.CODEC.decode(buffer));
            buffer.clear();
            var other = com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel.LEVEL;
            var secondVersion = new NovalisCollisionIdentity(2, DIGEST);
            var paired = new NovalisCollisionNetwork.Offer(java.util.Map.of(
                    NovalisLevel.LEVEL, ORIGINAL, other, secondVersion), "");
            NovalisCollisionNetwork.Offer.CODEC.encode(buffer, paired);
            assertEquals(paired, NovalisCollisionNetwork.Offer.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
            buffer.writeVarInt(2);
            for (int i = 0; i < 2; i++) {
                buffer.writeResourceLocation(other.location()).writeVarInt(2).writeUtf(DIGEST);
            }
            assertThrows(IllegalArgumentException.class, () -> NovalisCollisionNetwork.Offer.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void configurationRequiresTheStoneDigestInBothDirectionsWithoutChangingTheGeometryIdentity() throws Exception {
        var identities = java.util.Map.of(NovalisLevel.LEVEL, new NovalisCollisionIdentity(2, DIGEST));
        String stoneTop = "562fada6e095692cdab4408e7c85849a2cfd73ae38b3f787f4f88d026f64eb8c";
        var offer = new NovalisCollisionNetwork.Offer(identities, stoneTop);
        var match = new NovalisCollisionNetwork.Confirm(identities, stoneTop);
        var missing = new NovalisCollisionNetwork.Confirm(identities, "");
        var different = new NovalisCollisionNetwork.Confirm(identities, "0".repeat(64));
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            NovalisCollisionNetwork.Offer.CODEC.encode(buffer, offer);
            assertEquals(offer, NovalisCollisionNetwork.Offer.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
            NovalisCollisionNetwork.Confirm.CODEC.encode(buffer, match);
            assertTrue(offer.matches(NovalisCollisionNetwork.Confirm.CODEC.decode(buffer)));
            assertFalse(buffer.isReadable());
            assertFalse(offer.matches(missing));
            assertFalse(offer.matches(different));
            assertDoesNotThrow(() -> NovalisCollisionMedia.requireMatchingStoneTop(stoneTop, offer.stoneTopDigest()));
            assertThrows(IOException.class, () -> NovalisCollisionMedia.requireMatchingStoneTop(stoneTop, ""));
            assertThrows(IOException.class, () -> NovalisCollisionMedia.requireMatchingStoneTop("", stoneTop));
            assertThrows(IOException.class, () -> NovalisCollisionMedia.requireMatchingStoneTop(stoneTop, different.stoneTopDigest()));
        } finally {
            buffer.release();
        }
    }

    @Test
    void guestMustConfirmTheServersStandingTaxiAndExactKerwanRoutes() {
        var identities = Map.of(KerwanLevel.LEVEL, new NovalisCollisionIdentity(2, DIGEST),
                RilgarRaceCourse.LEVEL, new NovalisCollisionIdentity(2, DIGEST));
        var movers = new NovalisCollisionNetwork.Movers(true, DIGEST);
        var offer = new NovalisCollisionNetwork.Offer(identities, "", movers);
        var match = new NovalisCollisionNetwork.Confirm(identities, "", movers);
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            NovalisCollisionNetwork.Offer.CODEC.encode(buffer, offer);
            assertEquals(offer, NovalisCollisionNetwork.Offer.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
            NovalisCollisionNetwork.Confirm.CODEC.encode(buffer, match);
            assertTrue(offer.matches(NovalisCollisionNetwork.Confirm.CODEC.decode(buffer)));
            assertFalse(buffer.isReadable());
            assertFalse(offer.matches(new NovalisCollisionNetwork.Confirm(identities, "")));
            assertFalse(offer.matches(new NovalisCollisionNetwork.Confirm(identities, "",
                    new NovalisCollisionNetwork.Movers(false, DIGEST))));
            assertFalse(offer.matches(new NovalisCollisionNetwork.Confirm(identities, "",
                    new NovalisCollisionNetwork.Movers(true, "b".repeat(64)))));
        } finally {
            buffer.release();
        }
    }

    @Test
    void integratedLaunchConsultsTheHostSelectionOnlyForGenuineCreation() throws Exception {
        var storage = LevelStorageSource.createDefault(world);
        var opened = new AtomicInteger();
        NovalisCollisionMedia.Source unavailableSelection = () -> {
            opened.incrementAndGet();
            throw new IOException("No verified current media selection");
        };
        try (var existing = storage.validateAndCreateAccess("existing")) {
            Files.createFile(existing.getLevelPath(LevelResource.ROOT).resolve("level.dat"));
            NovalisCollisionWorld.integratedLaunch(existing, true, unavailableSelection);
        }
        try (var ambiguous = storage.validateAndCreateAccess("ambiguous")) {
            var region = Files.createDirectories(NovalisCollisionStorage.regionDirectory(ambiguous.getLevelPath(LevelResource.ROOT)));
            Files.createFile(region.resolve("unrecognized-record"));
            NovalisCollisionWorld.integratedLaunch(ambiguous, true, unavailableSelection);
        }
        assertEquals(0, opened.get());
        try (var fresh = storage.validateAndCreateAccess("fresh")) {
            assertThrows(IllegalStateException.class, () -> NovalisCollisionWorld.integratedLaunch(fresh, true, unavailableSelection));
            assertEquals(1, opened.get());
            assertEquals(NATIVE, NovalisCollisionStorage.read(fresh.getLevelPath(LevelResource.ROOT)));
        }
        try (var freshNative = storage.validateAndCreateAccess("fresh-native")) {
            NovalisCollisionWorld.integratedLaunch(freshNative, true, () -> null);
            assertEquals(NATIVE, NovalisCollisionStorage.read(freshNative.getLevelPath(LevelResource.ROOT)));
        }
    }

    private static CompoundTag chunk(String stage, String stamp) {
        var result = new CompoundTag();
        result.putInt("xPos", -8);
        result.putInt("zPos", -13);
        result.putString("Status", "minecraft:" + stage);
        if (stamp != null) {
            var attachments = new CompoundTag();
            attachments.putString(STAMP, stamp);
            result.put(AttachmentHolder.ATTACHMENTS_NBT_KEY, attachments);
        }
        return result;
    }
}
