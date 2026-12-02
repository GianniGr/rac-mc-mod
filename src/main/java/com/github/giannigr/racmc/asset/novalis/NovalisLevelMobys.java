package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisLevelArt.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisLevelDecode.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.fits;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.u8;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.MobyClassReader;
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
                    mesh = mesh(scenery.blob(entry), entry, scenery, placements, at);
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
    }

    private static Mesh mesh(ByteBuffer blob, Rac1ClassEntry entry, NovalisLevelScenery scenery,
                             ByteBuffer placement, int at) throws AssetFormatException {
        require(fits(blob, 0, MobyClassReader.HEADER_SIZE), "missing moby class header");
        byte[] raw = new byte[blob.limit()];
        blob.get(0, raw);
        var reader = MobyClassReader.of(raw);
        var geometry = reader.readMesh();
        var metadata = reader.readMaterialMetadata();
        require(geometry.vertexCount() > 0 && geometry.triangleCount() > 0, "missing moby draw mesh");
        var vertices = new ArrayList<Vertex>(geometry.vertexCount());
        var materials = new HashMap<Integer, Material>();
        int r = placement.getInt(at + 0x64), g = placement.getInt(at + 0x68), b = placement.getInt(at + 0x6c);
        int set = u8(placement, at + 0x70);
        require(((r | g | b) & ~255) == 0 && set <= 15, "invalid moby ambient or light set");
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
                float nx = geometry.normals()[3 * v], ny = geometry.normals()[3 * v + 1], nz = geometry.normals()[3 * v + 2];
                int lit = scenery.lights().scenery(set, r, g, b, 255, new float[] {nx, ny, nz});
                vertices.add(new Vertex(geometry.positions()[3 * v], geometry.positions()[3 * v + 1],
                        geometry.positions()[3 * v + 2], geometry.uvs()[2 * v], geometry.uvs()[2 * v + 1],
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
        double cx = Math.cos(ax), sx = Math.sin(ax), cy = Math.cos(ay), sy = Math.sin(ay);
        double cz = Math.cos(az), sz = Math.sin(az);
        double rowY = (flags & 0x8000) == 0 ? scale : -scale;
        return new Transform(scale * cz * cy, scale * (cz * sy * sx - sz * cx),
                scale * (cz * sy * cx + sz * sx), x, rowY * sz * cy, rowY * (sz * sy * sx + cz * cx),
                rowY * (sz * sy * cx - cz * sx), y, -scale * sy, scale * cy * sx, scale * cy * cx, z);
    }
}
