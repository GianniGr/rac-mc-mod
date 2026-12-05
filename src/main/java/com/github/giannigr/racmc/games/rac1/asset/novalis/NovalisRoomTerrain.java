package com.github.giannigr.racmc.games.rac1.asset.novalis;

import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomArt.*;
import static com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomMedia.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelTerrain;
import com.github.giannigr.racmc.games.rac1.asset.VifCommandList;
import com.github.giannigr.racmc.games.rac1.asset.VifCommandList.Command;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The native 1992 closure only. Layout: ReRAC ae1e343 tfrag_rac1.md and occlusion_rac1.md. */
final class NovalisRoomTerrain {
    private static final int TFRAGS = 1004;
    private static final int TIES = 1508;
    private static final int MOBYS = 398;
    private static final int MASK = 1992;
    private static final int HEADER_BYTES = 64;
    private static final List<Integer> ROOM = List.of(50, 83, 138, 145, 208, 238, 260, 388, 447,
            456, 477, 507, 537, 611, 619, 656, 660, 701, 743, 747, 759, 887, 976, 995);
    private static final Map<Integer, Integer> TRIANGLES_PER_TEXTURE = Map.of(47, 48, 48, 256,
            49, 128, 52, 384, 55, 48, 59, 392, 64, 48, 67, 128, 72, 96);

    private NovalisRoomTerrain() {}

    static List<Triangle> read(NovalisRoomMedia media, NovalisRoomLights lights, Pad pad)
            throws AssetFormatException {
        ByteBuffer core = view(media.coreBytes());
        int terrainOffset = media.index().getInt(8);
        int gridOffset = media.index().getInt(12);
        int gridEnd = media.index().getInt(16);
        require(terrainOffset >= 0 && gridOffset > terrainOffset && gridEnd > gridOffset,
                "Missing terrain or visibility grid");
        ByteBuffer terrain = slice(core, terrainOffset, gridOffset - terrainOffset);
        require(fits(terrain, 0, 16), "Missing terrain header");
        int table = terrain.getInt(0);
        require(terrain.getInt(4) == TFRAGS && table >= 16
                && fits(terrain, table, TFRAGS * HEADER_BYTES), "Unexpected terrain header table");
        var mask = roomMask(slice(core, gridOffset, gridEnd - gridOffset), pad);
        var selected = selected(media, terrain, table, mask);
        require(selected.equals(ROOM), "Mask 1992 does not name the surveyed room");
        List<Triangle> triangles = new ArrayList<>(1528);
        for (int id : selected) {
            int header = table + id * HEADER_BYTES;
            int start = fragmentStart(terrain, table, header);
            int end = id == TFRAGS - 1 ? terrain.limit()
                    : fragmentStart(terrain, table, header + HEADER_BYTES);
            require(end > start, "Invalid selected terrain fragment size");
            try {
                readFragment(slice(terrain, start, end - start), slice(terrain, header, HEADER_BYTES),
                        lights, triangles);
            } catch (AssetFormatException malformed) {
                throw new AssetFormatException("Novalis room terrain fragment " + id + ": "
                        + malformed.getMessage(), malformed);
            }
        }
        var counts = new TreeMap<Integer, Integer>();
        for (Triangle triangle : triangles) {
            counts.merge(triangle.material().texture().id(), 1, Integer::sum);
        }
        require(triangles.size() == 1528 && counts.equals(TRIANGLES_PER_TEXTURE),
                "Unexpected room terrain/material triangle counts");
        return triangles;
    }

    private static int fragmentStart(ByteBuffer terrain, int table, int header) throws AssetFormatException {
        int offset = terrain.getInt(header + 16);
        require(offset >= TFRAGS * HEADER_BYTES && fits(terrain, (long) table + offset, 1),
                "Terrain fragment offset outside terrain block");
        return table + offset;
    }

    private static ByteBuffer roomMask(ByteBuffer grid, Pad pad) throws AssetFormatException {
        require(fits(grid, 0, 8), "Visibility grid header missing");
        int masks = grid.getInt(0);
        require(masks >= 8 && fits(grid, masks, (MASK + 1) * 128), "Missing room visibility mask");
        var tree = slice(grid, 0, masks);
        int yNode = treeSlot(tree, 4, (int) (pad.z() / 4)) * 4;
        int xNode = treeSlot(tree, yNode, (int) (pad.y() / 4)) * 4;
        require(yNode >= 8 && xNode >= 8 && treeSlot(tree, xNode, (int) (pad.x() / 4)) == MASK,
                "Return pad does not fall in the room visibility mask");
        return slice(grid, masks + MASK * 128, 128);
    }

    private static int treeSlot(ByteBuffer grid, int node, int coordinate) throws AssetFormatException {
        require(node >= 4 && fits(grid, node, 4), "Missing room visibility grid node");
        int count = u16(grid, node + 2);
        int slot = coordinate - u16(grid, node);
        require(slot >= 0 && slot < count && fits(grid, node + 4, count * 2), "Missing room visibility cell");
        return u16(grid, node + 4 + slot * 2);
    }

    private static List<Integer> selected(NovalisRoomMedia media, ByteBuffer terrain, int table, ByteBuffer mask)
            throws AssetFormatException {
        int size = 16 + (TFRAGS + TIES + MOBYS) * 8;
        int at = media.gameplay().getInt(0x8c);
        require(at > 0, "Missing native gameplay mapping");
        var mapping = slice(media.gameplay(), at, size);
        require(mapping.equals(slice(media.mapping(), 0, size)) && mapping.getInt(0) == TFRAGS
                && mapping.getInt(4) == TIES && mapping.getInt(8) == MOBYS, "Stale room visibility mapping");
        var selected = new ArrayList<Integer>();
        for (int i = 0; i < TFRAGS + TIES; i++) {
            int record = 16 + i * 8;
            int bit = mapping.getInt(record);
            require(bit >= 0 && bit < 1024, "Invalid visibility bit");
            if (i < TFRAGS) {
                require(mapping.getInt(record + 4) == u8(terrain, table + i * HEADER_BYTES + 0x3d),
                        "Visibility triangle key mismatch");
            }
            if ((u8(mask, bit / 8) & (1 << (bit % 8))) != 0) {
                require(i < TFRAGS && (bit == 37 || bit == 211), "Unexpected room visibility dependency");
                selected.add(i);
            }
        }
        return selected;
    }

    private static void readFragment(ByteBuffer bytes, ByteBuffer header, NovalisRoomLights lights,
                                     List<Triangle> triangles) throws AssetFormatException {
        int shared = u16(header, 0x16);
        int lod1 = u16(header, 0x18);
        int lod01 = u16(header, 0x1a);
        int lod0 = shared + u8(header, 0x22) * 16;
        int rgba = u16(header, 0x1e);
        require(shared <= lod1 && lod1 <= lod01 && lod01 <= lod0 && lod0 <= rgba,
                "Invalid LOD0 VIF lists");
        var common = unpacks(bytes, shared, lod1);
        var intermediate = unpacks(bytes, lod01, lod0);
        var highest = unpacks(bytes, lod0, rgba);
        require(common.size() == 4 && is(common.get(0), 3, 1) && common.get(0).count() == 5
                && is(common.get(1), 3, 0) && is(common.get(2), 3, 1) && is(common.get(3), 2, 1),
                "Invalid common terrain VIF unpack layout");
        int materialCount = u8(header, 0x28);
        require(materialCount > 0 && common.get(1).count() == materialCount * 5, "Invalid AD-GIF count");
        var materials = materials(view(common.get(1).data()), materialCount);
        var vu = view(common.get(0).data());
        int count = u8(header, 0x3c);
        int lightOffset = u16(header, 0x30);
        require(count > 0 && lightOffset >= rgba && fits(bytes, lightOffset, 16 + count * 8)
                && lightOffset + 16 + count * 8 <= u16(header, 0x32), "Invalid terrain light records");

        ByteBuffer[] positions = new ByteBuffer[3];
        ByteBuffer[] info = new ByteBuffer[3];
        positions[0] = view(common.get(3).data());
        info[0] = view(common.get(2).data());
        positions[1] = tier(intermediate, 2, u16(vu, 4));
        info[1] = tier(intermediate, 3, u16(vu, 4) + u16(vu, 6));
        positions[2] = tier(highest, 2, u16(vu, 8));
        info[2] = tier(highest, 3, u16(vu, 8) + u16(vu, 10));
        require(common.get(3).count() == u16(vu, 0)
                && common.get(2).count() == u16(vu, 0) + u16(vu, 2)
                && count == u16(vu, 0) + u16(vu, 4) + u16(vu, 8), "Invalid terrain vertex counts");
        var vertices = vertices(bytes, lightOffset, vu, positions, info, lights);
        var streams = highest.stream().filter(command -> is(command, 3, 2)).toList();
        require(streams.size() >= 2, "Missing LOD0 strips and indices");
        strips(view(streams.get(0).data()), streams.get(1).data(), vertices, materials,
                u8(header, 0x3d), triangles);
    }

    private static List<Command> unpacks(ByteBuffer bytes, int start, int end) throws AssetFormatException {
        require((start % 4) == 0 && (end % 4) == 0 && fits(bytes, start, end - start),
                "Unaligned or truncated terrain VIF list");
        byte[] list = new byte[end - start];
        bytes.get(start, list);
        return VifCommandList.read(list).unpacks();
    }

    private static boolean is(Command command, int elementsMinusOne, int width) {
        return command.components() == elementsMinusOne && command.width() == width;
    }

    private static ByteBuffer tier(List<Command> list, int shape, int count) throws AssetFormatException {
        var matches = list.stream().filter(command -> is(command, shape, 1)).toList();
        require(count == 0 ? matches.isEmpty() : matches.size() == 1 && matches.getFirst().count() == count,
                "Terrain VIF tier does not match the VU header");
        return view(count == 0 ? new byte[0] : matches.getFirst().data());
    }

    private static Material[] materials(ByteBuffer bytes, int count) throws AssetFormatException {
        var result = new Material[count];
        int[] registers = {0x06, 0x14, 0x08, 0x34, 0x36};
        for (int material = 0; material < count; material++) {
            int at = material * 80;
            for (int i = 0; i < registers.length; i++) {
                require(u8(bytes, at + i * 16 + 8) == registers[i], "Unexpected terrain GS register");
            }
            int texture = bytes.getInt(at);
            int mipBias = bytes.getShort(at + 16);
            int wrapS = bytes.getInt(at + 32);
            int wrapT = bytes.getInt(at + 36);
            require(TRIANGLES_PER_TEXTURE.containsKey(texture) && bytes.getInt(at + 20) == 4
                    && (wrapS == 0 || wrapS == 1) && (wrapT == 0 || wrapT == 1), "Unsupported terrain GS material");
            result[material] = new Material(new TextureKey(TextureTable.TERRAIN, texture),
                    wrapS == 1, wrapT == 1, mipBias, false, false);
        }
        return result;
    }

    private static Vertex[] vertices(ByteBuffer data, int light, ByteBuffer vu, ByteBuffer[] positions,
                                     ByteBuffer[] info, NovalisRoomLights lights) throws AssetFormatException {
        int vertex = 0;
        int x = data.getInt(light);
        int y = data.getInt(light + 4);
        int z = data.getInt(light + 8);
        var shared = new ArrayList<Vertex>();
        for (int tier = 0; tier < 3; tier++) {
            for (int i = 0; i < u16(vu, tier * 4); i++, vertex++) {
                int p = i * 6;
                int l = light + 16 + vertex * 8;
                var normal = lights.normal(u8(data, l + 2), u8(data, l + 3));
                int rgba = lights.terrain(u16(data, l + 6), u16(data, l + 4), normal);
                shared.add(new Vertex((x + (long) positions[tier].getShort(p)) / 1024.0,
                        (y + (long) positions[tier].getShort(p + 2)) / 1024.0,
                        (z + (long) positions[tier].getShort(p + 4)) / 1024.0,
                        0, 0, rgba, normal[0], normal[1], normal[2]));
            }
        }
        var vertices = new ArrayList<Vertex>();
        for (ByteBuffer tier : info) {
            for (int at = 0; at < tier.limit(); at += 8) {
                int word = u16(tier, at + 6);
                require((word % 2) == 0 && word / 2 < shared.size(), "Invalid VU terrain position address");
                var p = shared.get(word / 2);
                vertices.add(new Vertex(p.x(), p.y(), p.z(), uv(tier.getShort(at)), uv(tier.getShort(at + 2)),
                        p.argb(), p.nx(), p.ny(), p.nz()));
            }
        }
        return vertices.toArray(Vertex[]::new);
    }

    static float uv(short stored) {
        return Rac1LevelTerrain.uv(stored);
    }

    static void strips(ByteBuffer strips, byte[] indices, Vertex[] vertices, Material[] materials,
                       int expected, List<Triangle> out) throws AssetFormatException {
        int first = out.size();
        int next = 0;
        Material material = null;
        for (int at = 0; at < strips.limit(); at += 4) {
            int count = strips.get(at);
            if (count == 0) {
                require(out.size() - first == expected && indices.length - next < 4,
                        "LOD0 terrain strip counts do not match header");
                return;
            }
            if (count < 0) {
                int offset = strips.get(at + 2);
                if (at == 0 || strips.get(at + 1) >= 0 || offset >= 0) {
                    require(offset >= 0 && offset % 5 == 0 && offset / 5 < materials.length,
                            "Invalid terrain AD-GIF switch");
                    material = materials[offset / 5];
                }
                count += 128;
            }
            require(material != null && count != 1 && count != 2 && next <= indices.length - count,
                    "Invalid terrain strip run");
            for (int i = 0; i < count; i++) {
                require(Byte.toUnsignedInt(indices[next + i]) < vertices.length, "Invalid terrain strip vertex");
            }
            for (int i = 0; i < count - 2; i++) {
                Vertex a = vertices[Byte.toUnsignedInt(indices[next + i])];
                Vertex b = vertices[Byte.toUnsignedInt(indices[next + i + 1])];
                Vertex c = vertices[Byte.toUnsignedInt(indices[next + i + 2])];
                out.add((i & 1) == 0 ? new Triangle(a, b, c, material) : new Triangle(b, a, c, material));
            }
            next += count;
        }
        throw new AssetFormatException("Novalis room: missing LOD0 terrain strip terminator.");
    }
}
