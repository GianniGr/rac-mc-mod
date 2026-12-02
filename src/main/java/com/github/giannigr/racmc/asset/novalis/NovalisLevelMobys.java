package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisLevelArt.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisLevelDecode.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.fits;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.slice;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.u8;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.MobyClassReader;
import com.github.giannigr.racmc.asset.Rac1Animation;
import com.github.giannigr.racmc.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.asset.Rac1Skeleton;
import com.github.giannigr.racmc.asset.Rac1SkinnedMesh;
import com.github.giannigr.racmc.disc.Rac1ClassEntry;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

/** Level 01 inert structural mobys, plus the paired pads and their Gold-room display scenery. */
final class NovalisLevelMobys {
    private static final int PLACEMENTS = 983;
    private static final int STRIDE = 0x78;
    private static final int OUTER_PAD = 961;
    private static final int GOLD_PAD = 962;
    private static final int SHIP = 531;
    private static final int ARM = 315;
    // See ReRAC ae1e343 moby_update_catalogue.md. Actor, pickup, effects and trigger classes
    // are not scenery. These mesh-backed props are rendered in their authored, rest transforms.
    private static final Set<Integer> SCENERY = Set.of(66, 280, 304, 310, 695, 701, 703, 704, 705, 715,
            726, 729, 746, 754, 768, 769, 778, 1135, 1456, 1457, 1458, 1459, 1460, 1461, 1462, 1463, 1464, 1465);

    private NovalisLevelMobys() {}

    static void read(NovalisRoomMedia source, Rac1MediaLease lease, ByteBuffer mapping, NovalisLevelScenery scenery)
            throws AssetFormatException, IOException {
        var placements = table(source.gameplay(), 0x44, PLACEMENTS, STRIDE);
        // Validate the original reciprocals through the same bounded source rule as the room.
        NovalisRoomProps.pad(source.gameplay(), placements);
        var bits = new HashMap<Integer, Integer>();
        for (int at = (NovalisLevelTerrain.FRAGMENTS + NovalisLevelScenery.TIES) * 8;
             at < mapping.limit(); at += 8) {
            bits.putIfAbsent(mapping.getInt(at + 4), mapping.getInt(at));
        }
        for (int id = 0; id < PLACEMENTS; id++) {
            int at = id * STRIDE;
            require(placements.getInt(at) == STRIDE, "invalid moby placement record size");
            int clazz = placements.getInt(at + 0x18);
            if (!SCENERY.contains(clazz)) continue;
            checkpoint(lease);
            try {
                var key = new ClassKey(SceneryKind.MOBY, clazz);
                var transform = transform(placements, at);
                var mesh = scenery.meshes().get(key);
                if (mesh == null) {
                    var entry = source.coreIndex().mobyClass(clazz);
                    var tint = new Tint(placements.getInt(at + 0x64), placements.getInt(at + 0x68),
                            placements.getInt(at + 0x6c), u8(placements, at + 0x70));
                    mesh = mesh(scenery.blob(entry), entry, scenery, tint);
                    scenery.meshes().put(key, mesh);
                }
                float distance = placements.getInt(at + 0x20);
                require(distance >= 0 && distance <= 4096, "invalid moby draw distance");
                int bit = placements.getInt(at + 0x5c) == 0
                        ? bits.getOrDefault(placements.getInt(at + 0x0c), NovalisLevelVisibility.ALWAYS_VISIBLE)
                        : NovalisLevelVisibility.ALWAYS_VISIBLE;
                scenery.addInstance(id, key, bit, distance, transform, mesh, List.of());
            } catch (AssetFormatException malformed) {
                throw new AssetFormatException("Novalis moby " + id + " (class " + clazz + "): "
                        + malformed.getMessage(), malformed);
            }
        }
        checkpoint(lease);
        addShip(source, scenery);
        addArms(source, scenery, placements);
    }

    private static Mesh mesh(ByteBuffer blob, Rac1ClassEntry entry, NovalisLevelScenery scenery,
                             Tint tint) throws AssetFormatException {
        require(fits(blob, 0, MobyClassReader.HEADER_SIZE), "missing moby class header");
        byte[] raw = new byte[blob.limit()];
        blob.get(0, raw);
        var reader = MobyClassReader.of(raw);
        var geometry = reader.readMesh();
        var metadata = reader.readMaterialMetadata();
        require(geometry.vertexCount() > 0 && geometry.triangleCount() > 0, "missing moby draw mesh");
        float[] positions = geometry.positions();
        float[] normals = geometry.normals();
        if (entry.classNumber() == SHIP) {
            positions = new float[positions.length];
            normals = new float[normals.length];
            poseParkedShip(reader, geometry, positions, normals);
        }
        var vertices = new ArrayList<Vertex>(geometry.vertexCount());
        var materials = new HashMap<Integer, Material>();
        require(((tint.r() | tint.g() | tint.b()) & ~255) == 0 && tint.set() <= 15,
                "invalid moby ambient or light set");
        var faces = new ArrayList<Face>(geometry.triangleCount());
        int triangle = 0;
        for (var packet : metadata.packets()) {
            if (packet.metal()) continue;
            for (var state : packet.materials()) {
                int selector = state.textureSelector();
                require(selector >= -1 && selector < entry.textureSlots().length, "invalid moby texture selector");
                var texture = selector < 0 ? null
                        : new TextureKey(TextureTable.MOBY, Byte.toUnsignedInt(entry.textureSlots()[selector]));
                int s = (int) state.clamp();
                int t = (int) (state.clamp() >>> 32);
                require((s == 0 || s == 1) && (t == 0 || t == 1), "unsupported moby sampler");
                materials.put(selector, scenery.textures().material(texture, s == 1, t == 1,
                        (short) state.tex1(), false));
            }
            byte[] factors = packet.normalMultipliers();
            int end = vertices.size() + packet.vertexCount();
            require(end <= geometry.vertexCount(), "moby multiplier stream exceeds vertices");
            for (int i = 0; i < packet.vertexCount(); i++) {
                int v = vertices.size();
                float nx = normals[3 * v], ny = normals[3 * v + 1], nz = normals[3 * v + 2];
                int lit = scenery.lights().scenery(tint.set(), tint.r(), tint.g(), tint.b(), 255,
                        new float[] {nx, ny, nz});
                vertices.add(new Vertex(positions[3 * v], positions[3 * v + 1], positions[3 * v + 2],
                        geometry.uvs()[2 * v], geometry.uvs()[2 * v + 1],
                        multiply(lit, factors, i * 4), nx, ny, nz, -1));
            }
            // MobyClassReader appends faces in packet order, including packets which carry GS state.
            while (triangle < geometry.triangleCount() && geometry.indices()[3 * triangle] < end
                    && geometry.indices()[3 * triangle + 1] < end && geometry.indices()[3 * triangle + 2] < end) {
                Material material = materials.get(geometry.materials()[triangle]);
                require(material != null, "missing moby packet material");
                faces.add(new Face(geometry.indices()[3 * triangle], geometry.indices()[3 * triangle + 1],
                        geometry.indices()[3 * triangle + 2], material));
                triangle++;
            }
        }
        require(vertices.size() == geometry.vertexCount() && faces.size() == geometry.triangleCount(),
                "moby mesh output totals disagree");
        return new Mesh(vertices, faces, bounds(vertices));
    }

    private static void poseParkedShip(MobyClassReader reader, MobyClassReader.Mesh geometry,
                                       float[] positions, float[] normals) throws AssetFormatException {
        int sequence = reader.sequenceOffset(1);
        require(sequence > 0, "missing parked ship pose");
        var keys = reader.readSequence(sequence);
        require(keys.times().length == 1, "parked ship pose must have one key");
        var rig = reader.readSkeleton();
        var skeleton = new Rac1Skeleton(rig.inverseBind(), rig.parents(), rig.restTranslations());
        var animation = new Rac1Animation("novalis_parked", keys.times(), false, keys.rotations(),
                keys.translationKeys(), keys.translationJoints(), keys.translationValues(),
                keys.scaleKeys(), keys.scaleJoints(), keys.scaleValues(), keys.scaleInherited());
        var skin = new Rac1SkinnedMesh(geometry.positions(), geometry.normals(), geometry.uvs(), geometry.indices(),
                geometry.materials(), geometry.joints(), geometry.weights());
        float[] matrices = Rac1AnimationEvaluator.evaluate(skeleton, animation, 0, reader.scale());
        Rac1AnimationEvaluator.pose(skin, matrices, positions, normals);
    }

    private static void addShip(NovalisRoomMedia source, NovalisLevelScenery scenery) throws AssetFormatException {
        // Level-loader spawn, not a row in the gameplay Moby table. ReRAC moby_update_catalogue.md.
        var gameplay = source.gameplay();
        int at = gameplay.getInt(0);
        require(at > 0 && fits(gameplay, at, 0x3c), "missing ship settings");
        double x = gameplay.getFloat(at + 0x2c), y = gameplay.getFloat(at + 0x30);
        double z = gameplay.getFloat(at + 0x34), yaw = gameplay.getFloat(at + 0x38);
        require(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) && Double.isFinite(yaw)
                && x > 0, "invalid landed ship transform");
        var entry = source.coreIndex().mobyClass(SHIP);
        var key = new ClassKey(SceneryKind.MOBY, SHIP);
        var mesh = mesh(scenery.blob(entry), entry, scenery, new Tint(64, 64, 64, 0));
        scenery.meshes().put(key, mesh);
        scenery.addInstance(PLACEMENTS, key, NovalisLevelVisibility.ALWAYS_VISIBLE, 255,
                affine(x, y, z, 0, 0, yaw, 1, 1), mesh, List.of());
    }

    private static void addArms(NovalisRoomMedia source, NovalisLevelScenery scenery, ByteBuffer placements)
            throws AssetFormatException {
        var entry = source.coreIndex().mobyClass(ARM);
        var key = new ClassKey(SceneryKind.MOBY, ARM);
        var mesh = mesh(scenery.blob(entry), entry, scenery, new Tint(17, 17, 17, 4));
        scenery.meshes().put(key, mesh);
        var gameplay = source.gameplay();
        int table = gameplay.getInt(0x54), data = gameplay.getInt(0x58);
        for (int parent = OUTER_PAD; parent <= GOLD_PAD; parent++) {
            int at = parent * STRIDE;
            int pvar = placements.getInt(at + 0x58);
            require(table > 0 && data > 0 && pvar >= 0 && fits(gameplay, table + (long) pvar * 8, 8),
                    "missing pad arm pvars");
            int row = table + pvar * 8;
            int offset = gameplay.getInt(row), length = gameplay.getInt(row + 4);
            require(offset >= 0 && length == 0x50 && fits(gameplay, data + (long) offset, length),
                    "invalid pad arm pvar extent");
            var pose = slice(gameplay, data + offset, length);
            double spread = pose.getFloat(0x20), tilt = pose.getFloat(0x24);
            require(spread >= 0 && spread <= 1 && tilt >= 0 && tilt <= 1, "invalid pad arm pose");
            for (int arm = 0; arm < 3; arm++) {
                double az = placements.getFloat(at + 0x44) + arm * (2 * Math.PI / 3);
                double ay = Math.toRadians(-20);
                double distance = spread * 2.4 - 1.2;
                var radial = affine(0, 0, 0, 0, ay, az, 1, 1);
                double x = placements.getFloat(at + 0x30) + distance * radial.xx();
                double y = placements.getFloat(at + 0x34) + distance * radial.xy();
                double z = placements.getFloat(at + 0x38) - 0.4 + distance * radial.xz();
                var transform = affine(x, y, z, 0, ay - tilt * Math.PI / 3, az, 1, 1);
                scenery.addInstance(PLACEMENTS + 1 + (parent - OUTER_PAD) * 3 + arm, key,
                        NovalisLevelVisibility.ALWAYS_VISIBLE, 64, transform, mesh, List.of());
            }
        }
    }

    private static int multiply(int color, byte[] factors, int at) {
        int result = Math.min(255, (color >>> 24) * Byte.toUnsignedInt(factors[at + 3]) / 128) << 24;
        for (int c = 0; c < 3; c++) {
            int shift = 16 - 8 * c;
            result |= Math.min(255, (color >>> shift & 255) * Byte.toUnsignedInt(factors[at + c]) / 128) << shift;
        }
        return result;
    }

    private static Transform transform(ByteBuffer data, int at) throws AssetFormatException {
        double scale = data.getFloat(at + 0x1c);
        double x = data.getFloat(at + 0x30), y = data.getFloat(at + 0x34), z = data.getFloat(at + 0x38);
        double ax = data.getFloat(at + 0x3c), ay = data.getFloat(at + 0x40), az = data.getFloat(at + 0x44);
        int flags = data.getInt(at + 0x60);
        require(scale > 0 && scale <= 16 && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Double.isFinite(ax) && Double.isFinite(ay) && Double.isFinite(az) && (flags & 0x100) == 0,
                "unsupported moby placement transform");
        double rowY = (flags & 0x8000) == 0 ? scale : -scale;
        return affine(x, y, z, ax, ay, az, scale, rowY);
    }

    private static Transform affine(double x, double y, double z, double ax, double ay, double az,
                                    double scale, double rowY) {
        double cx = Math.cos(ax), sx = Math.sin(ax), cy = Math.cos(ay), sy = Math.sin(ay);
        double cz = Math.cos(az), sz = Math.sin(az);
        return new Transform(scale * cz * cy, scale * (cz * sy * sx - sz * cx),
                scale * (cz * sy * cx + sz * sx), x, rowY * sz * cy, rowY * (sz * sy * sx + cz * cx),
                rowY * (sz * sy * cx - cz * sx), y, -scale * sy, scale * cy * sx, scale * cy * cx, z);
    }

    private record Tint(int r, int g, int b, int set) {}
}
