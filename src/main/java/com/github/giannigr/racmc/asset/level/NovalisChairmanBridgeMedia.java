package com.github.giannigr.racmc.asset.level;

import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.fits;
import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.require;
import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.slice;
import static com.github.giannigr.racmc.asset.level.Rac1LevelBytes.u8;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.novalis.NovalisLevel;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.world.phys.Vec3;

/** Level 01 class 746. Source collision is separate from the decoded render shell. */
public final class NovalisChairmanBridgeMedia {
    public static final String COLLIDER_DIGEST = "f1d72974ccfb34fe98b57119bc7243b0da5ffa929f1a250646a92244446c3799";
    private static final int CLASS_ID = NovalisChairmanBridgePose.MOBY_CLASS;
    private static final int COLLISION_OFFSET = 0x10;
    private static final int HEADER_BYTES = 16;
    private static final int VERTICES = 36;
    private static final int FACES = 60;
    private static final int VERTEX_BYTES = VERTICES * 8;
    private static final int FACE_BYTES = FACES * 4;
    private static final int COLLISION_BYTES = HEADER_BYTES + VERTEX_BYTES + FACE_BYTES;

    private NovalisChairmanBridgeMedia() {}

    public static Geometry read(Rac1MediaLease lease) throws Exception {
        var source = Rac1LevelMedia.read(lease, Rac1ArtLevel.NOVALIS);
        var halves = NovalisChairmanBridgePose.readPair(Rac1MobyPlacement.table(source));
        var scenery = new Rac1LevelScenery(source, new Rac1LevelTextures(source), new Rac1LevelLights(source));
        var blob = scenery.blob(source.coreIndex().mobyClass(CLASS_ID));
        var shell = Rac1LevelMobys.reader(blob);
        var art = shell.readMesh();
        require(art.vertexCount() == 756 && art.triangleCount() == 625 && shell.scale() == .34614593f,
                "Unexpected Chairman bridge render topology or class scale");
        int offset = blob.getInt(COLLISION_OFFSET);
        require(offset >= COLLISION_OFFSET + Integer.BYTES && fits(blob, offset, COLLISION_BYTES),
                "Missing Chairman bridge collision section");
        ByteBuffer collision = slice(blob, offset, COLLISION_BYTES);
        var digest = MessageDigest.getInstance("SHA-256");
        digest.update(collision.duplicate());
        require(COLLIDER_DIGEST.equals(HexFormat.of().formatHex(digest.digest())),
                "Unverified Chairman bridge collision topology");
        var geometry = new Geometry(halves, decodeFaces(collision, shell.scale()));
        lease.checkValid();
        return geometry;
    }

    static List<Triangle> decodeFaces(ByteBuffer collision, double classScale) throws AssetFormatException {
        require(fits(collision, 0, COLLISION_BYTES) && collision.getInt(0) == 0 && collision.getInt(4) == 0
                && collision.getInt(8) == FACE_BYTES && collision.getInt(12) == VERTEX_BYTES,
                "Unexpected Chairman bridge collision extent");
        require(Double.isFinite(classScale) && classScale > 0 && classScale <= 1, "Invalid Chairman bridge scale");
        var points = new ArrayList<Vec3>(VERTICES);
        for (int i = HEADER_BYTES; i < HEADER_BYTES + VERTEX_BYTES; i += 8) {
            points.add(new Vec3(collision.getShort(i), collision.getShort(i + 2), collision.getShort(i + 4))
                    .scale(classScale / 1024));
        }
        var triangles = new ArrayList<Triangle>(FACES);
        for (int i = HEADER_BYTES + VERTEX_BYTES; i < COLLISION_BYTES; i += 4) {
            int a = u8(collision, i), b = u8(collision, i + 2), c = u8(collision, i + 1);
            require(a < VERTICES && b < VERTICES && c < VERTICES, "Chairman bridge vertex index outside section");
            Vec3 first = points.get(a), second = points.get(b), third = points.get(c);
            require(second.subtract(first).cross(third.subtract(first)).lengthSqr() > 1e-14,
                    "Degenerate Chairman bridge face");
            triangles.add(new Triangle(first, second, third));
        }
        return List.copyOf(triangles);
    }

    public record Frame(Map<Integer, Rac1LevelArt.Transform> poses, List<Triangle> faces) {
        public Frame {
            poses = Map.copyOf(poses);
            faces = List.copyOf(faces);
        }
    }

    public static final class Geometry {
        private final List<NovalisChairmanBridgePose.Half> halves;
        private final List<Triangle> local;
        private final double maxRadius;

        Geometry(List<NovalisChairmanBridgePose.Half> halves, List<Triangle> local) {
            this.halves = List.copyOf(halves);
            this.local = List.copyOf(local);
            maxRadius = local.stream().mapToDouble(face -> Math.max(NovalisChairmanBridgePose.worldRadius(face.a()),
                    Math.max(NovalisChairmanBridgePose.worldRadius(face.b()),
                            NovalisChairmanBridgePose.worldRadius(face.c())))).max().orElseThrow();
        }

        public Frame frame(double raise) {
            var poses = new LinkedHashMap<Integer, Rac1LevelArt.Transform>();
            var placed = new ArrayList<Triangle>(halves.size() * local.size());
            for (var half : halves) {
                var pose = half.sample(raise);
                poses.put(half.row(), pose);
                for (var triangle : local) {
                    placed.add(new Triangle(place(pose, triangle.a()), place(pose, triangle.b()), place(pose, triangle.c())));
                }
            }
            return new Frame(poses, placed);
        }

        /** Maximum displacement of any point of a face from its midpoint pose in this interval. */
        public double midpointPadding(double oldRaise, double newRaise) {
            return maxRadius * 2 * Math.sin(NovalisChairmanBridgePose.pitchSpan(oldRaise, newRaise) / 4);
        }

        private static Vec3 place(Rac1LevelArt.Transform pose, Vec3 point) {
            return NovalisLevel.sourceToWorld(pose.worldX(point.x, point.y, point.z),
                    pose.worldY(point.x, point.y, point.z), pose.worldZ(point.x, point.y, point.z));
        }
    }
}
