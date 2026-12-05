package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Adds the at-rest collision of the lightposts already drawn in Kerwan's first-route presentation. */
public final class KerwanLightpostCollision {
    public static final int CLASS_ID = 1827;
    public static final List<Integer> PLACEMENTS = List.of(990, 994, 1019, 1020);
    private static final int LONGITUDE = 24;
    private static final int LATITUDE = 12;

    private KerwanLightpostCollision() {}

    public static Rac1StaticCollision.Result load(Rac1MediaLease lease, Rac1CollisionProfile profile) throws Exception {
        var baked = Rac1StaticCollision.load(lease, Rac1ArtLevel.KERWAN.number(), profile);
        var media = Rac1LevelMedia.read(lease, Rac1ArtLevel.KERWAN);
        var entry = media.coreIndex().mobyClass(CLASS_ID);
        require(entry != null && entry.offset() > 0, "Missing Kerwan lightpost class");
        var core = view(media.coreBytes());
        var model = slice(core, entry.offset(), media.coreIndex().blockSize(entry.offset()));
        require(fits(model, 0, 0x28), "Missing Kerwan lightpost class header");
        double vertexScale = model.getFloat(0x24) / 1024.0;
        require(vertexScale > 0 && vertexScale < 1 / 1024.0, "Invalid lightpost class scale");
        int collider = model.getInt(0x10);
        require(collider >= 0x28 && fits(model, collider, 16L + 32 + 16 * 8 + 26 * 4),
                "Missing Kerwan lightpost collider");
        require(model.getInt(collider) == 0 && model.getInt(collider + 4) == 32
                && model.getInt(collider + 8) == 26 * 4 && model.getInt(collider + 12) == 16 * 8,
                "Unexpected Kerwan lightpost collider sections");
        int sphere = collider + 16;
        int mask = model.getShort(sphere + 2);
        require(u8(model, sphere) == 1 && mask < 0 && (mask & 3) != 0, "Missing rigid lightpost sphere");
        var sphereCenter = new Vec3(model.getFloat(sphere + 16), model.getFloat(sphere + 20), model.getFloat(sphere + 24))
                .scale(vertexScale);
        double sphereRadius = model.getFloat(sphere + 28) * vertexScale;
        require(Rac1CollisionProfile.Transform.bounded(sphereCenter) && sphereRadius > 0 && sphereRadius < 4,
                "Invalid Kerwan lightpost sphere");

        var placements = Rac1LevelDecode.table(media.gameplay(), 0x44, media.profile().mobys(), Rac1LevelMobys.STRIDE);
        var added = new ArrayList<Triangle>();
        var types = new ArrayList<>(baked.solidSurfaceTypes());
        var digest = MessageDigest.getInstance("SHA-256");
        digest.update("rac1-kerwan-baked-and-lightposts-v2\0".getBytes(StandardCharsets.US_ASCII));
        digest.update(HexFormat.of().parseHex(baked.geometrySha256()));
        var hash = ByteBuffer.allocate(1 + 9 * Double.BYTES);
        AABB bounds = baked.solidBounds().orElseThrow();
        int vertexStart = sphere + 32;
        int faceStart = vertexStart + 16 * 8;
        for (int id : PLACEMENTS) {
            int row = id * Rac1LevelMobys.STRIDE;
            require(placements.getInt(row) == Rac1LevelMobys.STRIDE && placements.getInt(row + 0x18) == CLASS_ID,
                    "Missing authored Kerwan lightpost placement");
            var pose = Rac1LevelMobys.transform(placements, row);
            Vec3[] vertices = new Vec3[16];
            for (int i = 0; i < vertices.length; i++) {
                int at = vertexStart + i * 8;
                vertices[i] = point(profile, pose, new Vec3(model.getShort(at), model.getShort(at + 2),
                        model.getShort(at + 4)).scale(vertexScale));
            }
            int first = added.size();
            for (int i = 0; i < 26; i++) {
                int at = faceStart + i * 4;
                int a = u8(model, at), b = u8(model, at + 1), c = u8(model, at + 2), type = u8(model, at + 3);
                require(a < vertices.length && b < vertices.length && c < vertices.length
                        && profile.isSolid(type), "Invalid Kerwan lightpost triangle");
                added.add(new Triangle(vertices[a], vertices[b], vertices[c]));
                types.add(type);
            }
            int postTriangles = added.size();
            sphere(profile, pose, sphereCenter, sphereRadius, added);
            types.addAll(java.util.Collections.nCopies(added.size() - postTriangles, 31));
            for (int i = first; i < added.size(); i++) {
                var triangle = added.get(i);
                hash.clear().put((byte) (int) types.get(baked.mesh().size() + i));
                for (Vec3 point : List.of(triangle.a(), triangle.b(), triangle.c())) {
                    hash.putDouble(point.x + 0.0).putDouble(point.y + 0.0).putDouble(point.z + 0.0);
                }
                digest.update(hash.array());
                bounds = bounds.minmax(new AABB(triangle.a(), triangle.b())).minmax(new AABB(triangle.c(), triangle.c()));
            }
        }
        lease.checkValid();
        return new Rac1StaticCollision.Result(baked.mesh().withAdditionalTriangles(added), types, baked.waterFaces(), baked.contactFaces(),
                Optional.of(bounds), HexFormat.of().formatHex(digest.digest()), baked.census(),
                baked.bakedSolidCount(), baked.blocksPerSourceUnit());
    }

    private static Vec3 point(Rac1CollisionProfile profile, Rac1LevelArt.Transform pose, Vec3 point) {
        return profile.transform().sourceToWorld(pose.worldX(point.x, point.y, point.z),
                pose.worldY(point.x, point.y, point.z), pose.worldZ(point.x, point.y, point.z));
    }

    // Tessellate the source sphere into the same sweep/ray mesh used for the rigid triangles.
    private static void sphere(Rac1CollisionProfile profile, Rac1LevelArt.Transform pose, Vec3 center, double radius,
            List<Triangle> triangles) {
        Vec3 top = point(profile, pose, center.add(0, 0, radius));
        Vec3 bottom = point(profile, pose, center.add(0, 0, -radius));
        Vec3[] previous = null;
        for (int latitude = 1; latitude < LATITUDE; latitude++) {
            double pitch = Math.PI * latitude / LATITUDE;
            double vertical = radius * StrictMath.cos(pitch);
            double horizontal = radius * StrictMath.sin(pitch);
            var ring = new Vec3[LONGITUDE];
            for (int j = 0; j < LONGITUDE; j++) {
                double yaw = 2 * Math.PI * j / LONGITUDE;
                ring[j] = point(profile, pose, center.add(horizontal * StrictMath.cos(yaw),
                        horizontal * StrictMath.sin(yaw), vertical));
            }
            for (int j = 0; j < LONGITUDE; j++) {
                int next = (j + 1) % LONGITUDE;
                if (previous == null) {
                    triangles.add(new Triangle(top, ring[j], ring[next]));
                } else {
                    triangles.add(new Triangle(previous[j], ring[j], ring[next]));
                    triangles.add(new Triangle(previous[j], ring[next], previous[next]));
                }
                if (latitude == LATITUDE - 1) triangles.add(new Triangle(ring[j], bottom, ring[next]));
            }
            previous = ring;
        }
    }
}
