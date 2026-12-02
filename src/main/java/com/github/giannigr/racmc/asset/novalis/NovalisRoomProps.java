package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisRoomArt.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.*;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.MobyClassReader;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Authored inert placements, in the bind pose. ReRAC ae1e343 gameplay.rs and moby_skinning_lighting.md. */
public final class NovalisRoomProps {
    private static final int PLACEMENTS = 983;
    private static final int PLACEMENT_BYTES = 0x78;
    private static final int PAD_CLASS = 1135;
    private static final int ENTRY_PAD = 961;
    private static final int RETURN_PAD = 962;
    private static final Material CHROME = new Material(new TextureKey(TextureTable.CHROME, 0),
            true, true, 0, true, true);

    private NovalisRoomProps() {}

    /** The exterior and isolated Gold room both rely on the same pair of source pads. */
    public static void verifyPads(ByteBuffer gameplay, ByteBuffer placements) throws AssetFormatException {
        pad(gameplay, placements);
    }

    static ByteBuffer placements(ByteBuffer gameplay) throws AssetFormatException {
        int section = gameplay.getInt(0x44);
        require(section > 0 && fits(gameplay, section, 16) && gameplay.getInt(section) == PLACEMENTS,
                "Missing Novalis placed art");
        return slice(gameplay, section + 16, PLACEMENTS * PLACEMENT_BYTES);
    }

    static Pad pad(ByteBuffer gameplay, ByteBuffer placements) throws AssetFormatException {
        int entry = ENTRY_PAD * PLACEMENT_BYTES;
        int room = RETURN_PAD * PLACEMENT_BYTES;
        require(placements.getInt(entry + 0x18) == PAD_CLASS && placements.getInt(room + 0x18) == PAD_CLASS
                && placements.getInt(entry + 0x0c) == 402 && placements.getInt(room + 0x0c) == 403,
                "Novalis pad placement identity mismatch");
        int links = gameplay.getInt(0x50);
        require(links > 0, "Missing Novalis pad link fixups");
        require(placements.getInt(entry + 0x58) == 860 && placements.getInt(room + 0x58) == 861
                && link(gameplay, 860) == RETURN_PAD
                && link(gameplay, 861) == ENTRY_PAD, "Pad placements are not reciprocal");
        int matches = 0;
        boolean terminated = false;
        for (int at = links; fits(gameplay, at, 8); at += 8) {
            int id = gameplay.getInt(at);
            if (id < 0) {
                terminated = true;
                break;
            }
            if ((id == 860 || id == 861) && gameplay.getInt(at + 4) == 0) {
                matches |= 1 << (id - 860);
            }
        }
        require(terminated && matches == 3, "Missing reciprocal pad link fixups");
        var pad = new Pad(placements.getFloat(room + 0x30), placements.getFloat(room + 0x34),
                placements.getFloat(room + 0x38), placements.getFloat(room + 0x44));
        require(Double.isFinite(pad.x()) && Double.isFinite(pad.y()) && Double.isFinite(pad.z())
                && Double.isFinite(pad.sourceYaw()), "Invalid return pad transform");
        return pad;
    }

    private static int link(ByteBuffer gameplay, int index) throws AssetFormatException {
        int table = gameplay.getInt(0x54);
        int data = gameplay.getInt(0x58);
        require(table > 0 && data > 0 && fits(gameplay, table + (long) index * 8, 8), "Missing pad pvars");
        int entry = table + index * 8;
        int offset = gameplay.getInt(entry);
        require(offset >= 0 && gameplay.getInt(entry + 4) == 0x50
                && fits(gameplay, data + (long) offset, 0x50), "Invalid pad pvar range");
        return gameplay.getInt(data + offset);
    }

    static List<Prop> read(NovalisRoomMedia media, ByteBuffer placements, NovalisRoomLights lights,
                           NovalisRoomTextures textures) throws AssetFormatException {
        var props = new ArrayList<Prop>(23);
        add(media, placements, lights, textures, props, RETURN_PAD, PAD_CLASS);
        add(media, placements, lights, textures, props, 295, 66);
        add(media, placements, lights, textures, props, 308, 310);
        for (int ordinal = 0; ordinal < 10; ordinal++) {
            add(media, placements, lights, textures, props, 298 + ordinal, 304);
            add(media, placements, lights, textures, props, 965 + ordinal, 1456 + ordinal);
        }
        return props;
    }

    private static void add(NovalisRoomMedia media, ByteBuffer placements, NovalisRoomLights lights,
                            NovalisRoomTextures textures, List<Prop> props, int id, int clazz)
            throws AssetFormatException {
        try {
            var placement = Placement.read(placements, id, clazz);
            var entry = media.coreIndex().mobyClass(clazz);
            require(entry != null && entry.offset() > 0, "Missing placed model class");
            int size = media.coreIndex().blockSize(entry.offset());
            require(size >= MobyClassReader.HEADER_SIZE && size <= 512 * 1024
                    && entry.offset() <= media.coreBytes().length - size, "Invalid placed model class bounds");
            byte[] blob = Arrays.copyOfRange(media.coreBytes(), entry.offset(), entry.offset() + size);
            var reader = MobyClassReader.of(blob);
            var geometry = reader.readMesh();
            var materials = new HashMap<Integer, Material>();
            var packets = reader.readMaterialMetadata().packets();
            for (var packet : packets) {
                for (var source : packet.materials()) {
                    if (packet.metal()) {
                        require(source.textureSelector() == -2, "Unexpected placed-model metal map");
                    } else {
                        var material = normalMaterial(source, entry.textureSlots(), textures);
                        var previous = materials.putIfAbsent(source.textureSelector(), material);
                        require(previous == null || previous.equals(material), "Conflicting prop sampler state");
                    }
                }
            }
            var vertices = new ArrayList<Vertex>(geometry.vertexCount());
            for (var packet : packets) {
                if (packet.metal()) {
                    continue;
                }
                byte[] multipliers = packet.normalMultipliers();
                for (int local = 0; local < packet.vertexCount(); local++) {
                    int i = vertices.size();
                    require(i < geometry.vertexCount(), "Prop light stream exceeds its mesh");
                    float[] point = placement.rotate(geometry.positions()[i * 3],
                            geometry.positions()[i * 3 + 1], geometry.positions()[i * 3 + 2]);
                    float[] normal = placement.rotate(geometry.normals()[i * 3],
                            geometry.normals()[i * 3 + 1], geometry.normals()[i * 3 + 2]);
                    int color = lights.prop(4, normal, placement.r(), placement.g(), placement.b(), false);
                    color = multiply(color, multipliers, local * 4);
                    vertices.add(placement.vertex(point, normal, geometry.uvs()[i * 2],
                            geometry.uvs()[i * 2 + 1], color));
                }
            }
            require(vertices.size() == geometry.vertexCount() && geometry.triangleCount() > 0,
                    "Missing placed model vertices or triangles");
            var triangles = new ArrayList<Triangle>(geometry.triangleCount());
            for (int i = 0; i < geometry.triangleCount(); i++) {
                var material = materials.get(geometry.materials()[i]);
                require(material != null, "Missing placed model triangle material");
                triangles.add(new Triangle(vertices.get(geometry.indices()[3 * i]),
                        vertices.get(geometry.indices()[3 * i + 1]), vertices.get(geometry.indices()[3 * i + 2]), material));
            }
            if (clazz >= 1456 && clazz <= 1465) {
                appendChrome(reader, lights, placement, triangles);
                textures.add(CHROME.texture());
            }
            props.add(new Prop(id, clazz, triangles));
        } catch (AssetFormatException malformed) {
            throw new AssetFormatException("Novalis room placement " + id + " (class " + clazz + "): "
                    + malformed.getMessage(), malformed);
        }
    }

    private static Material normalMaterial(MobyClassReader.PacketMaterial source, byte[] slots,
                                           NovalisRoomTextures textures)
            throws AssetFormatException {
        int selector = source.textureSelector();
        require(selector >= -1 && selector < slots.length, "Invalid placed-model material selector");
        TextureKey texture = selector < 0 ? null : new TextureKey(TextureTable.MOBY, Byte.toUnsignedInt(slots[selector]));
        int wrapS = (int) source.clamp();
        int wrapT = (int) (source.clamp() >>> 32);
        require((wrapS == 0 || wrapS == 1) && (wrapT == 0 || wrapT == 1), "Unsupported placed-model sampler");
        textures.add(texture);
        return new Material(texture, wrapS == 1, wrapT == 1, 0, textures.blends(texture), false);
    }

    private static int multiply(int color, byte[] factors, int at) {
        int result = Math.min(255, (color >>> 24) * Byte.toUnsignedInt(factors[at + 3]) / 128) << 24;
        for (int channel = 0; channel < 3; channel++) {
            int shift = 16 - 8 * channel;
            int value = ((color >> shift) & 255) * Byte.toUnsignedInt(factors[at + channel]) / 128;
            result |= Math.min(255, value) << shift;
        }
        return result;
    }

    private static void appendChrome(MobyClassReader reader, NovalisRoomLights lights, Placement placement,
                                     List<Triangle> triangles) throws AssetFormatException {
        // The ten inert display classes have a one-slot bind-pose palette.
        require(reader.jointCount() == 1, "Unsupported display chrome palette");
        var packets = reader.readMetalPackets();
        require(!packets.isEmpty(), "Missing display chrome");
        float scale = reader.scale() / 1024;
        for (var packet : packets) {
            var vertices = new ArrayList<Vertex>(packet.vertices().size());
            for (var vertex : packet.vertices()) {
                float[] position = placement.rotate(vertex.x() * scale, vertex.y() * scale, vertex.z() * scale);
                var sourceNormal = lights.normal(vertex.normalAzimuth(), vertex.normalElevation());
                var normal = placement.rotate(sourceNormal[0], sourceNormal[1], sourceNormal[2]);
                vertices.add(placement.vertex(position, normal, 0, 0, lights.prop(4, normal, 112, 112, 112, true)));
            }
            var corners = packet.corners();
            for (int i = 2; i < corners.size(); i++) {
                if (!corners.get(i).noKick()) {
                    var a = vertices.get(corners.get(i - 2).vertex());
                    var b = vertices.get(corners.get(i - 1).vertex());
                    var c = vertices.get(corners.get(i).vertex());
                    triangles.add((i & 1) == 0 ? new Triangle(a, b, c, CHROME) : new Triangle(b, a, c, CHROME));
                }
            }
        }
    }

    private record Placement(double x, double y, double z, double scale, int r, int g, int b, double[] rows) {
        static Placement read(ByteBuffer placements, int id, int clazz) throws AssetFormatException {
            var bytes = slice(placements, id * PLACEMENT_BYTES, PLACEMENT_BYTES);
            require(bytes.getInt(0) == PLACEMENT_BYTES && bytes.getInt(0x18) == clazz
                    && bytes.getInt(0x5c) == 1 && bytes.getInt(0x70) == 4
                    && bytes.getInt(0x4c) == 0 && (bytes.getInt(0x60) & 0x8100) == 0,
                    "Unexpected placement identity or transform mode");
            double x = bytes.getFloat(0x30), y = bytes.getFloat(0x34), z = bytes.getFloat(0x38);
            double pitch = bytes.getFloat(0x3c), roll = bytes.getFloat(0x40), yaw = bytes.getFloat(0x44);
            double scale = bytes.getFloat(0x1c);
            require(Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z) && Double.isFinite(pitch)
                    && Double.isFinite(roll) && Double.isFinite(yaw) && scale > 0 && scale <= 8,
                    "Non-finite or out-of-range model transform");
            int r = bytes.getInt(0x64), g = bytes.getInt(0x68), b = bytes.getInt(0x6c);
            require(r == 17 && g == 17 && b == 17, "Unexpected placed-model ambient");
            double cx = Math.cos(pitch), sx = Math.sin(pitch), cy = Math.cos(roll), sy = Math.sin(roll);
            double cz = Math.cos(yaw), sz = Math.sin(yaw);
            double[] rows = {cz * cy, cz * sy * sx - sz * cx, cz * sy * cx + sz * sx,
                    sz * cy, sz * sy * sx + cz * cx, sz * sy * cx - cz * sx, -sy, cy * sx, cy * cx};
            return new Placement(x, y, z, scale, r, g, b, rows);
        }

        float[] rotate(float a, float b, float c) {
            return new float[] {(float) (a * rows[0] + b * rows[1] + c * rows[2]),
                    (float) (a * rows[3] + b * rows[4] + c * rows[5]),
                    (float) (a * rows[6] + b * rows[7] + c * rows[8])};
        }

        Vertex vertex(float[] p, float[] n, float u, float v, int color) {
            return new Vertex(x + scale * p[0], y + scale * p[1], z + scale * p[2],
                    u, v, color, n[0], n[1], n[2]);
        }
    }
}
