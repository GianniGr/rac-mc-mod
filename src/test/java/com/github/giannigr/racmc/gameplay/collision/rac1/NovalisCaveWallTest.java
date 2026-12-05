package com.github.giannigr.racmc.gameplay.collision.rac1;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.Rac1ExplosiveHits;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NovalisCaveWallTest {
    static final NovalisCollisionIdentity PROFILE = new NovalisCollisionIdentity(3,
            "27da02a2ddcbb41775aa544a412737cdf5742aa30af55a3d89fecdd5d285374e");

    @Test void receiptReopensOnlyExactRowClassAndProfile(@TempDir Path temp) throws Exception {
        var old = new NovalisCollisionIdentity(1, PROFILE.digest());
        var oldMarkers = new NovalisCollisionIdentity(2, PROFILE.digest());
        var receipt = new NovalisCaveWall.Receipt(new CompoundTag());
        assertFalse(receipt.matches(PROFILE));
        assertFalse(receipt.record(old));
        assertFalse(receipt.record(oldMarkers));
        assertTrue(receipt.record(PROFILE));
        assertFalse(receipt.record(PROFILE));
        Path file = temp.resolve("wall.nbt");
        NbtIo.writeCompressed(receipt.save(new CompoundTag(), RegistryAccess.EMPTY), file);
        var saved = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        var reload = new NovalisCaveWall.Receipt(saved);
        assertTrue(reload.matches(PROFILE));
        assertFalse(reload.matches(old));
        assertFalse(reload.matches(oldMarkers));
        assertFalse(reload.record(PROFILE));
        saved.getCompound("wall").putInt("class", 704);
        saved.getCompound("wall").putInt("placement", 718);
        var other = new NovalisCaveWall.Receipt(saved);
        assertFalse(other.matches(PROFILE));
        assertFalse(other.record(PROFILE));
    }

    @Test void networkRequiresMatchingDimensionRowClassAndAdmittedProfile() {
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (boolean open : new boolean[] {false, true}) {
                var state = new NovalisCollisionNetwork.WallState(NovalisLevel.LEVEL, 857, 729, PROFILE, open);
                NovalisCollisionNetwork.WallState.CODEC.encode(buffer, state);
                assertEquals(state, NovalisCollisionNetwork.WallState.CODEC.decode(buffer));
            }
            assertThrows(IllegalArgumentException.class,
                    () -> new NovalisCollisionNetwork.WallState(Level.OVERWORLD, 857, 729, PROFILE, true));
            assertThrows(IllegalArgumentException.class,
                    () -> new NovalisCollisionNetwork.WallState(NovalisLevel.LEVEL, 718, 729, PROFILE, true));
            assertThrows(IllegalArgumentException.class,
                    () -> new NovalisCollisionNetwork.WallState(NovalisLevel.LEVEL, 857, 704, PROFILE, true));
            assertThrows(IllegalArgumentException.class,
                    () -> new NovalisCollisionNetwork.WallState(
                            NovalisLevel.LEVEL, 857, 729, NovalisCollisionIdentity.NATIVE, true));
            assertThrows(IllegalArgumentException.class,
                    () -> new NovalisCollisionNetwork.WallState(
                            NovalisLevel.LEVEL, 857, 729, new NovalisCollisionIdentity(2, PROFILE.digest()), true));
        } finally {
            buffer.release();
        }
    }

    @Test void onlyNewProfileReadsWallAndCannotFallBackWhenItIsMissing() throws Exception {
        var invalidWall = new IOException("Malformed wall data");
        assertNull(NovalisCollisionMedia.prepareCaveWall(NovalisExteriorProfile.LEGACY, () -> {
            throw invalidWall;
        }));
        assertNull(NovalisCollisionMedia.prepareCaveWall(NovalisExteriorProfile.MARKERS_ONLY, () -> {
            throw invalidWall;
        }));
        assertSame(invalidWall, assertThrows(IOException.class,
                () -> NovalisCollisionMedia.prepareCaveWall(NovalisExteriorProfile.CAVE_WALL, () -> {
                    throw invalidWall;
                })));
        assertThrows(IOException.class,
                () -> NovalisCollisionMedia.prepareCaveWall(NovalisExteriorProfile.CAVE_WALL, () -> null));
        var geometry = Rac1ExplosiveHits.Geometry.prepare(new TriangleMesh(List.of()), List.of(face(0)));
        assertSame(geometry, NovalisCollisionMedia.prepareCaveWall(NovalisExteriorProfile.CAVE_WALL, () -> geometry));
    }

    @Test void precomputedViewsPreserveBakedFacesAndIdentifyOnlyTheAppendedWall() {
        var baked = new TriangleMesh(List.of(face(1)));
        var geometry = Rac1ExplosiveHits.Geometry.prepare(baked, List.of(face(0)));
        var from = new Vec3(-1, .2, .2);
        var to = new Vec3(2, .2, .2);
        assertSame(baked, geometry.baked());
        assertTrue(geometry.owns(geometry.intact().clip(from, to).orElseThrow()));
        assertFalse(geometry.owns(geometry.intact().clip(to, from).orElseThrow()));
        assertFalse(geometry.owns(baked.clip(from, to).orElseThrow()));
    }

    private static TriangleMesh.Triangle face(double x) {
        return new TriangleMesh.Triangle(new Vec3(x, 0, 0), new Vec3(x, 1, 0), new Vec3(x, 0, 1));
    }
}
