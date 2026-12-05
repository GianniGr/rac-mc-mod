package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaConveyors;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaTowerLift;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Unregistered binding of the exact NTSC row-564 hull and its measured Original baked shaft. */
public final class AridiaTowerLiftGeometry {
    private static final String BAKED = "0ed2cdb5b0136ad73891762b3e6a738fe550c4aa2a876e79e9c7670525c6e405";
    private static final String CLASS = "fa81683c68fb9edf0ed08c966dec5b8d4bf521cfe1748be3f9bc3b6ce5fb0756";
    private static final String HULL = "b4fe9e60ad3a9be0d16219cc3f195d5f57ce4a4714f98b6cf64829a0f236b04f";

    private final Rac1StaticCollision.Result original;
    private final TriangleMesh supplemental;
    private final BrakeCylinder brakeCylinder;
    private final List<TriangleMesh.Triangle> faces;
    private final TriangleMesh hull;
    private final AABB bounds;

    private AridiaTowerLiftGeometry(Rac1StaticCollision.Result original, List<TriangleMesh.Triangle> faces,
                                    BrakeCylinder brakeCylinder) {
        this.original = original;
        this.supplemental = new TriangleMesh(AridiaConveyors.supportFaces());
        this.brakeCylinder = brakeCylinder;
        this.faces = faces;
        this.hull = new TriangleMesh(faces);
        this.bounds = faces.stream().map(face -> new AABB(face.a(), face.b()).minmax(new AABB(face.c(), face.c())))
                .reduce(AABB::minmax).orElseThrow();
    }

    /** Prepare from one already decoded L02 archive; no media is opened or registered here. */
    public static AridiaTowerLiftGeometry prepare(Rac1DiscRevision edition, OriginalCollisionProfile profile,
            Rac1LevelAssets core, ByteBuffer gameplay) throws AssetFormatException, DiscFormatException, InterruptedIOException {
        require(edition == Rac1DiscRevision.NTSC_U_V1_00 && profile == AridiaLevel.ORIGINAL_COLLISION
                && core.level() == AridiaLevel.SOURCE_LEVEL_ID, "unverified Original Aridia edition or profile");
        var index = core.coreIndex();
        var entry = index.mobyClass(AridiaTowerLift.SOURCE_CLASS);
        require(entry != null && entry.offset() > 0, "missing class-651 collision");
        var range = index.bakedCollisionRange();
        return verify(edition, profile, slice(view(core.coreData()), range.offset(), range.size()), gameplay,
                view(core.classBlob(entry.offset())));
    }

    static AridiaTowerLiftGeometry verify(Rac1DiscRevision edition, OriginalCollisionProfile profile,
            ByteBuffer bakedBlock, ByteBuffer gameplay, ByteBuffer clazz)
            throws AssetFormatException, InterruptedIOException {
        require(edition == Rac1DiscRevision.NTSC_U_V1_00 && profile == AridiaLevel.ORIGINAL_COLLISION
                && bakedBlock.limit() == 1_134_784, "unverified Original Aridia edition or profile");
        var rows = Rac1LevelDecode.table(gameplay, 0x44, 775, 0x78);
        int at = AridiaTowerLift.PLACEMENT * 0x78;
        require(rows.getInt(at) == 0x78 && rows.getInt(at + 0x18) == AridiaTowerLift.SOURCE_CLASS
                && rows.getInt(at + 0x58) == 588 && rows.getFloat(at + 0x1c) == 1
                && rows.getFloat(at + 0x30) == 124 && rows.getFloat(at + 0x34) == 274
                && rows.getFloat(at + 0x38) == 61 && rows.getFloat(at + 0x3c) == 0
                && rows.getFloat(at + 0x40) == 0 && rows.getFloat(at + 0x44) == 0
                && (rows.getInt(at + 0x60) & 0x8100) == 0, "unverified NTSC row 564");

        long index = (long) gameplay.getInt(0x54) + 588 * 8;
        require(gameplay.getInt(0x54) > 0 && fits(gameplay, index, 8), "missing row-564 pvar entry");
        int length = gameplay.getInt((int) index + 4);
        long pvar = (long) gameplay.getInt(0x58) + gameplay.getInt((int) index);
        require(gameplay.getInt(0x58) > 0 && gameplay.getInt((int) index) >= 0
                && length >= 0xa8 && fits(gameplay, pvar, length)
                && gameplay.getInt((int) pvar + 0xa0) == 0 && gameplay.getInt((int) pvar + 0xa4) == 0,
                "unverified row-564 cylinder selector or initial state");
        long cylinder = gameplay.getInt(0x68) + 16L;
        require(gameplay.getInt(0x68) > 0 && fits(gameplay, cylinder, 128), "missing cylinder 0");
        var volume = slice(gameplay, (int) cylinder, 128);
        require(volume.getFloat(0x30) == 124 && volume.getFloat(0x34) == 274 && volume.getFloat(0x38) == 43
                && volume.getFloat(0x28) == 17.75f, "unverified row-564 stop geometry");
        // The retained cylinder has a circular radius of two source units, not a +/-2 square.
        // Ignore the tiny sine residue from its horizontal half-turn, not a tilt or shear.
        require(volume.getFloat(0) == -2 && volume.getFloat(0x14) == -2
                && nearZero(volume.getFloat(4)) && nearZero(volume.getFloat(8))
                && nearZero(volume.getFloat(0x10)) && nearZero(volume.getFloat(0x18))
                && nearZero(volume.getFloat(0x20)) && nearZero(volume.getFloat(0x24)),
                "unverified row-564 braking cylinder axes");
        var brakeCylinder = new BrakeCylinder(AridiaLevel.sourceToWorld(volume.getFloat(0x30),
                volume.getFloat(0x34), volume.getFloat(0x38)), -volume.getFloat(0), volume.getFloat(0x28));

        require(clazz.limit() == 4928 && digest(clazz).equals(CLASS) && clazz.getInt(0x10) == 160
                && digest(slice(clazz, 160, 16 + 18 * 8 + 32 * 4)).equals(HULL), "unverified class-651 collision");
        var faces = Rac1RigidMobyCollision.decodeComplete(clazz, 18, 32, 31).stream()
                .map(Rac1RigidMobyCollision.Face::triangle)
                .map(face -> new TriangleMesh.Triangle(direction(face.a()), direction(face.b()), direction(face.c())))
                .toList();
        var baked = Rac1CollisionTree.decode(bakedBlock, AridiaLevel.COLLISION);
        require(BAKED.equals(baked.geometrySha256()) && baked.mesh().size() == 44_131
                && baked.bakedSolidCount() == baked.mesh().size() && baked.blocksPerSourceUnit() == 1
                && baked.solidBounds().filter(profile.footprint()::contains).isPresent(),
                "unverified Original Aridia shaft mesh");
        return new AridiaTowerLiftGeometry(baked, faces, brakeCylinder);
    }

    public Rac1StaticCollision.Result original() { return original; }
    /** The exact prepared receiver mesh, without the separately bound conveyor caps. */
    public TriangleMesh baked() { return original.mesh(); }
    public TriangleMesh supplemental() { return supplemental; }
    public BrakeCylinder brakeCylinder() { return brakeCylinder; }
    public TriangleMesh hull() { return hull; }
    public AABB localBounds() { return bounds; }

    public List<TriangleMesh.Triangle> posedFaces(Vec3 pivot) {
        return faces.stream().map(face -> new TriangleMesh.Triangle(face.a().add(pivot), face.b().add(pivot),
                face.c().add(pivot))).toList();
    }

    private static Vec3 direction(Vec3 source) {
        return AridiaLevel.sourceToWorldDirection(source.x, source.y, source.z);
    }

    private static boolean nearZero(float value) {
        return Math.abs(value) <= 1e-6f;
    }

    public record BrakeCylinder(Vec3 center, double radius, double halfHeight) {
        public boolean contains(Vec3 bodyPoint) {
            var relative = bodyPoint.subtract(center);
            return relative.horizontalDistanceSqr() < radius * radius && Math.abs(relative.y) <= halfHeight;
        }
    }

    private static String digest(ByteBuffer bytes) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(bytes.duplicate());
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
