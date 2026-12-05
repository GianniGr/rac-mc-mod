package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelDecode.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.TieClassReader;
import com.github.giannigr.racmc.games.rac1.disc.Rac1ClassEntry;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Static core class geometry and original placements, keyed independently of draw order. */
final class Rac1LevelScenery {
    private static final int TIE_STRIDE = 0xe0;
    private final Rac1LevelMedia source;
    private final Rac1LevelTextures textures;
    private final Rac1LevelLights lights;
    private final Map<ClassKey, Mesh> meshes = new LinkedHashMap<>();
    private final List<Instance> instances = new ArrayList<>();
    private final TreeSet<Integer> shrubStarts = new TreeSet<>();

    Rac1LevelScenery(Rac1LevelMedia source, Rac1LevelTextures textures, Rac1LevelLights lights) {
        this.source = source;
        this.textures = textures;
        this.lights = lights;
    }

    Map<ClassKey, Mesh> meshes() { return meshes; }

    List<Instance> instances() { return instances; }

    void read(Rac1MediaLease lease, ByteBuffer mapping) throws AssetFormatException, IOException {
        var index = source.index();
        int start = index.getInt(0x2c);
        int count = index.getInt(0x28);
        require(count == source.profile().shrubClasses() && start > 0 && fits(index, start, count * 48),
                "invalid shrub class table");
        var shrubClasses = new LinkedHashMap<Integer, ShrubClass>();
        for (int i = 0; i < count; i++) {
            int at = start + i * 48;
            int offset = index.getInt(at);
            int id = index.getInt(at + 4);
            byte[] slots = new byte[16];
            index.get(at + 16, slots);
            require(offset > 0 && offset < source.coreBytes().length && shrubStarts.add(offset)
                    && shrubClasses.putIfAbsent(id, new ShrubClass(offset, id, slots)) == null,
                    "invalid shrub class entry");
        }
        ties(lease, mapping);
        shrubs(lease, shrubClasses);
    }

    ByteBuffer blob(Rac1ClassEntry entry) throws AssetFormatException {
        require(entry != null, "missing scenery class");
        return blob(entry.offset());
    }

    private ByteBuffer blob(int start) throws AssetFormatException {
        require(start > 0 && start < source.coreBytes().length, "missing scenery class offset");
        int size = source.coreIndex().blockSize(start);
        Integer shrubEnd = shrubStarts.higher(start);
        if (shrubEnd != null) size = Math.min(size, shrubEnd - start);
        require(size >= 64 && size <= 512 * 1024 && start <= source.coreBytes().length - size,
                "invalid scenery class extent");
        return slice(view(source.coreBytes()), start, size);
    }

    private void ties(Rac1MediaLease lease, ByteBuffer mapping) throws AssetFormatException, IOException {
        int count = source.profile().ties();
        var placements = table(source.gameplay(), 0x34, count, TIE_STRIDE);
        for (int i = 0; i < count; i++) {
            checkpoint(lease);
            int at = i * TIE_STRIDE;
            int mapped = (source.profile().terrain() + i) * 8;
            require(mapping.getInt(mapped + 4) == placements.getInt(at + 0x0c), "stale tie visibility key");
            int distance = tieDistance(placements, at);
            if (distance == 0) {
                continue; // TieProc does not draw a zero-distance instance.
            }
            var key = new ClassKey(SceneryKind.TIE, placements.getInt(at));
            Mesh mesh = meshes.get(key);
            if (mesh == null) {
                var entry = source.coreIndex().tieClass(key.id());
                try {
                    mesh = tieMesh(blob(entry), entry);
                } catch (AssetFormatException malformed) {
                    throw new AssetFormatException("Tie class " + key.id() + ": " + malformed.getMessage(),
                            malformed);
                }
                meshes.put(key, mesh);
            }
            var transform = matrix(placements, at + 0x10);
            var palette = palette(mesh, 64, transform, placements.getInt(at + 0xd0), placements, at + 0x50, true);
            addInstance(i, key, mapping.getInt(mapped), distance, transform, mesh, palette);
        }
    }

    private Mesh tieMesh(ByteBuffer blob, Rac1ClassEntry entry) throws AssetFormatException {
        require(fits(blob, 0, TieClassReader.HEADER_SIZE), "missing tie header");
        int normals = blob.getInt(0x0c);
        require(fits(blob, normals, 64 * 8) && normals >= TieClassReader.HEADER_SIZE, "missing tie normals");
        int table = blob.getInt(0);
        int packets = u8(blob, 0x20);
        require(table >= TieClassReader.HEADER_SIZE && packets > 0 && fits(blob, table, packets * 16),
                "invalid tie packet table");
        byte[] raw = new byte[blob.limit()];
        blob.get(0, raw);
        var reader = TieClassReader.of(raw);
        require(reader.classNumber() == entry.classNumber() && Float.isFinite(reader.scale()) && reader.scale() > 0,
                "invalid tie class identity or scale");
        var geometry = reader.readGeometry();
        var vertices = new ArrayList<Vertex>(geometry.vertexCount());
        var normal = reader.lightNormals();
        for (int i = 0; i < packets; i++) {
            int header = table + i * 16;
            long start = table + (long) blob.getInt(header);
            require(fits(blob, start, 0x2c), "invalid tie palette packet");
            int data = (int) start;
            int dinky = u8(blob, data + 0x2a), fat = u8(blob, data + 0x2b);
            int colours = data + u8(blob, header + 0x0a) * 16;
            int fatStart = (dinky + 3) & ~3;
            require(fits(blob, colours, fatStart + fat * 4) && vertices.size() + dinky + fat <= geometry.vertexCount(),
                    "truncated tie light slots");
            for (int local = 0; local < dinky + fat; local++) {
                int slot = u8(blob, colours + (local < dinky ? local : fatStart + (local - dinky) * 4));
                require(slot < 64, "invalid tie light slot");
                int v = vertices.size();
                vertices.add(new Vertex(geometry.positions()[3 * v], geometry.positions()[3 * v + 1],
                        geometry.positions()[3 * v + 2], tieUv(geometry.uvs()[2 * v]),
                        tieUv(geometry.uvs()[2 * v + 1]),
                        0xff808080, normal[3 * slot], normal[3 * slot + 1], normal[3 * slot + 2], slot));
            }
        }
        require(vertices.size() == geometry.vertexCount() && geometry.triangleCount() == blob.getInt(0x54),
                "tie mesh totals disagree");
        int materialCount = reader.textureCount();
        int materialsAt = blob.getInt(0x2c);
        require(materialCount > 0 && materialCount <= 16 && fits(blob, materialsAt, materialCount * 80),
                "invalid tie material table");
        var materials = new Material[materialCount];
        for (int i = 0; i < materialCount; i++) {
            int at = materialsAt + i * 80;
            require(u8(blob, at + 0x08) == 6 && u8(blob, at + 0x18) == 0x14
                    && u8(blob, at + 0x38) == 8, "invalid tie material registers");
            int texture = Byte.toUnsignedInt(entry.textureSlots()[i]);
            materials[i] = textures.material(new TextureKey(TextureTable.TIE, texture),
                    blob.getInt(at + 0x30) == 1, blob.getInt(at + 0x34) == 1, blob.getShort(at + 16), false);
        }
        var faces = new ArrayList<Face>(geometry.triangleCount());
        for (int i = 0; i < geometry.triangleCount(); i++) {
            int slot = geometry.materials()[i];
            require(slot >= 0 && slot < materialCount, "invalid tie face material");
            faces.add(new Face(geometry.indices()[3 * i], geometry.indices()[3 * i + 1],
                    geometry.indices()[3 * i + 2], materials[slot]));
        }
        return new Mesh(vertices, faces, bounds(vertices));
    }

    private static float tieUv(float unsigned) {
        return (short) Math.round(unsigned * 4096) / 4096f;
    }

    record ShrubClass(int offset, int id, byte[] slots) {}

    private void shrubs(Rac1MediaLease lease, Map<Integer, ShrubClass> classes)
            throws AssetFormatException, IOException {
        int count = source.profile().shrubs();
        var placements = table(source.gameplay(), 0x3c, count, 0x70);
        for (int i = 0; i < count; i++) {
            checkpoint(lease);
            int at = i * 0x70;
            var key = new ClassKey(SceneryKind.SHRUB, placements.getInt(at));
            Mesh mesh = meshes.get(key);
            if (mesh == null) {
                var entry = classes.get(key.id());
                try {
                    require(entry != null, "missing shrub class");
                    mesh = Rac1LevelShrubs.mesh(blob(entry.offset()), entry, textures);
                } catch (AssetFormatException malformed) {
                    throw new AssetFormatException("Shrub class " + key.id() + ": " + malformed.getMessage(),
                            malformed);
                }
                meshes.put(key, mesh);
            }
            var transform = matrix(placements, at + 0x10);
            var palette = palette(mesh, 24, transform, placements.getInt(at + 0x60), placements, at + 0x50, false);
            addInstance(i, key, Rac1LevelVisibility.ALWAYS_VISIBLE, shrubDistance(placements, at),
                    transform, mesh, palette);
        }
    }

    private List<Integer> palette(Mesh mesh, int slots, Transform transform, int selector,
                                  ByteBuffer placements, int ambient, boolean tie) throws AssetFormatException {
        var palette = new Integer[slots];
        for (Vertex vertex : mesh.vertices()) {
            int slot = vertex.lightSlot();
            if (palette[slot] != null) continue;
            float[] n = worldNormal(transform, vertex);
            palette[slot] = tie ? lights.sceneryPacked(selector, u16(placements, ambient + slot * 2), n)
                    : lights.scenery(selector, placements.getInt(ambient), placements.getInt(ambient + 4),
                            placements.getInt(ambient + 8), 255, n);
        }
        var result = new ArrayList<Integer>(slots);
        for (Integer color : palette) result.add(color == null ? 0xff808080 : color);
        return result;
    }

    static float[] worldNormal(Transform t, Vertex v) {
        double x = t.worldX(v.nx(), v.ny(), v.nz()) - t.x();
        double y = t.worldY(v.nx(), v.ny(), v.nz()) - t.y();
        double z = t.worldZ(v.nx(), v.ny(), v.nz()) - t.z();
        double length = Math.sqrt(x * x + y * y + z * z);
        return length > 0 ? new float[] {(float) (x / length), (float) (y / length), (float) (z / length)}
                : new float[3];
    }

    void addInstance(int id, ClassKey key, int bit, float distance, Transform transform, Mesh mesh,
                     List<Integer> palette) {
        addInstance(id, key, bit, distance, transform, mesh, palette, -1);
    }

    void addInstance(int id, ClassKey key, int bit, float distance, Transform transform, Mesh mesh,
                     List<Integer> palette, int parent) {
        instances.add(new Instance(id, key, bit, distance, transform, transformBounds(mesh.bounds(), transform),
                palette, parent));
    }

    Rac1LevelTextures textures() { return textures; }

    Rac1LevelLights lights() { return lights; }

    static int tieDistance(ByteBuffer placements, int at) throws AssetFormatException {
        // TieInstance stores a signed i32 here; the shrub field at the same offset is a float.
        int distance = placements.getInt(at + 4);
        require(distance >= 0 && distance <= 4096, "invalid tie draw distance");
        return distance;
    }

    static float shrubDistance(ByteBuffer placements, int at) throws AssetFormatException {
        float distance = placements.getFloat(at + 4);
        require(Float.isFinite(distance) && distance >= 0 && distance <= 4096, "invalid shrub draw distance");
        return distance;
    }

    private static Transform matrix(ByteBuffer data, int at) throws AssetFormatException {
        for (int i = 0; i < 16; i++) {
            require(Float.isFinite(data.getFloat(at + 4 * i)), "non-finite scenery matrix");
        }
        return new Transform(data.getFloat(at), data.getFloat(at + 16), data.getFloat(at + 32),
                data.getFloat(at + 48), data.getFloat(at + 4), data.getFloat(at + 20), data.getFloat(at + 36),
                data.getFloat(at + 52), data.getFloat(at + 8), data.getFloat(at + 24), data.getFloat(at + 40),
                data.getFloat(at + 56));
    }
}
