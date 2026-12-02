package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisLevelArt.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisLevelDecode.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.fits;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.slice;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.u16;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.u8;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.view;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.VifCommandList;
import com.github.giannigr.racmc.asset.VifCommandList.Command;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Level 01's complete tfrag table, represented at its highest stored detail (LOD 0). */
final class NovalisLevelTerrain {
    static final int FRAGMENTS = 1004;
    private static final int HEADER_BYTES = 64;

    private NovalisLevelTerrain() {}

    static List<Fragment> read(NovalisRoomMedia source, Rac1MediaLease lease, ByteBuffer mapping,
                               NovalisLevelLights lights, NovalisLevelTextures textures)
            throws AssetFormatException, IOException {
        var terrain = coreBlock(source, 8, 12);
        require(fits(terrain, 0, 16), "missing terrain header");
        int table = terrain.getInt(0);
        require(terrain.getInt(4) == FRAGMENTS && table >= 16
                && fits(terrain, table, FRAGMENTS * HEADER_BYTES), "invalid terrain table");
        var result = new ArrayList<Fragment>(FRAGMENTS);
        int start = start(terrain, table, table);
        for (int id = 0; id < FRAGMENTS; id++) {
            checkpoint(lease);
            int at = table + id * HEADER_BYTES;
            int end = id == FRAGMENTS - 1 ? terrain.limit() : start(terrain, table, at + HEADER_BYTES);
            require(end > start && end - start <= 64 * 1024, "invalid terrain fragment extent");
            try {
                var header = slice(terrain, at, HEADER_BYTES);
                int triangles = u8(header, 0x3d);
                require(mapping.getInt(id * 8 + 4) == triangles, "stale terrain visibility key");
                var mesh = fragment(slice(terrain, start, end - start), header, lights, textures, triangles);
                result.add(new Fragment(id, mapping.getInt(id * 8), mesh));
            } catch (AssetFormatException malformed) {
                throw new AssetFormatException("Novalis terrain fragment " + id + ": " + malformed.getMessage(),
                        malformed);
            }
            start = end;
        }
        return result;
    }

    private static int start(ByteBuffer terrain, int table, int header) throws AssetFormatException {
        int offset = terrain.getInt(header + 16);
        require(offset >= FRAGMENTS * HEADER_BYTES && fits(terrain, (long) table + offset, 1),
                "terrain fragment offset outside block");
        return table + offset;
    }

    private static Mesh fragment(ByteBuffer bytes, ByteBuffer header, NovalisLevelLights lights,
                                 NovalisLevelTextures textures, int triangles) throws AssetFormatException {
        int shared = u16(header, 0x16);
        int lod1 = u16(header, 0x18);
        int lod01 = u16(header, 0x1a);
        int lod0 = shared + u8(header, 0x22) * 16;
        int rgba = u16(header, 0x1e);
        require(shared <= lod1 && lod1 <= lod01 && lod01 <= lod0 && lod0 <= rgba, "invalid LOD0 VIF lists");
        var common = unpacks(bytes, shared, lod1);
        var intermediate = unpacks(bytes, lod01, lod0);
        var highest = unpacks(bytes, lod0, rgba);
        require(common.size() == 4 && is(common.get(0), 3, 1) && common.get(0).count() == 5
                && is(common.get(1), 3, 0) && is(common.get(2), 3, 1) && is(common.get(3), 2, 1),
                "invalid common terrain VIF unpack layout");
        int materialCount = u8(header, 0x28);
        require(materialCount > 0 && common.get(1).count() == materialCount * 5, "invalid terrain material count");
        var materials = materials(view(common.get(1).data()), materialCount, textures);
        var vu = view(common.get(0).data());
        int count = u8(header, 0x3c);
        int light = u16(header, 0x30);
        require(count > 0 && light >= rgba && fits(bytes, light, 16 + count * 8)
                && light + 16 + count * 8 <= u16(header, 0x32), "invalid terrain light records");

        ByteBuffer[] positions = {view(common.get(3).data()), tier(intermediate, 2, u16(vu, 4)),
                tier(highest, 2, u16(vu, 8))};
        ByteBuffer[] info = {view(common.get(2).data()), tier(intermediate, 3, u16(vu, 4) + u16(vu, 6)),
                tier(highest, 3, u16(vu, 8) + u16(vu, 10))};
        require(common.get(3).count() == u16(vu, 0) && common.get(2).count() == u16(vu, 0) + u16(vu, 2)
                && count == u16(vu, 0) + u16(vu, 4) + u16(vu, 8), "invalid terrain vertex counts");
        var vertices = vertices(bytes, light, vu, positions, info, lights);
        var streams = highest.stream().filter(command -> is(command, 3, 2)).toList();
        require(streams.size() >= 2, "missing LOD0 strip or index stream");
        var faces = faces(view(streams.get(0).data()), streams.get(1).data(), vertices.size(), materials, triangles);
        return new Mesh(vertices, faces, bounds(vertices));
    }

    private static List<Command> unpacks(ByteBuffer bytes, int start, int end) throws AssetFormatException {
        require(start % 4 == 0 && end % 4 == 0 && fits(bytes, start, end - start),
                "unaligned or truncated terrain VIF list");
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
                "terrain VIF tier does not match VU header");
        return view(count == 0 ? new byte[0] : matches.getFirst().data());
    }

    private static Material[] materials(ByteBuffer bytes, int count, NovalisLevelTextures textures)
            throws AssetFormatException {
        var result = new Material[count];
        int[] registers = {0x06, 0x14, 0x08, 0x34, 0x36};
        for (int material = 0; material < count; material++) {
            int at = material * 80;
            for (int i = 0; i < registers.length; i++) {
                require(u8(bytes, at + i * 16 + 8) == registers[i], "unexpected terrain GS register");
            }
            int wrapS = bytes.getInt(at + 32), wrapT = bytes.getInt(at + 36);
            require(bytes.getInt(at + 20) == 4 && (wrapS == 0 || wrapS == 1) && (wrapT == 0 || wrapT == 1),
                    "unsupported terrain GS sampler");
            result[material] = textures.material(new TextureKey(TextureTable.TERRAIN, bytes.getInt(at)),
                    wrapS == 1, wrapT == 1, bytes.getShort(at + 16), false);
        }
        return result;
    }

    private static List<Vertex> vertices(ByteBuffer data, int light, ByteBuffer vu, ByteBuffer[] positions,
                                         ByteBuffer[] info, NovalisLevelLights lights) throws AssetFormatException {
        int x = data.getInt(light), y = data.getInt(light + 4), z = data.getInt(light + 8);
        var sites = new ArrayList<Vertex>();
        for (int tier = 0; tier < positions.length; tier++) {
            for (int i = 0; i < u16(vu, tier * 4); i++) {
                int p = i * 6;
                int l = light + 16 + sites.size() * 8;
                var n = lights.normal(u8(data, l + 2), u8(data, l + 3));
                int argb = lights.packed(u16(data, l + 6), u16(data, l + 4), n[0], n[1], n[2]);
                sites.add(new Vertex((x + (long) positions[tier].getShort(p)) / 1024.0,
                        (y + (long) positions[tier].getShort(p + 2)) / 1024.0,
                        (z + (long) positions[tier].getShort(p + 4)) / 1024.0, 0, 0, argb, n[0], n[1], n[2], -1));
            }
        }
        var expanded = new ArrayList<Vertex>();
        for (ByteBuffer tier : info) {
            for (int at = 0; at < tier.limit(); at += 8) {
                int word = u16(tier, at + 6);
                require(word % 2 == 0 && word / 2 < sites.size(), "invalid VU terrain position address");
                var p = sites.get(word / 2);
                expanded.add(new Vertex(p.x(), p.y(), p.z(), NovalisRoomTerrain.uv(tier.getShort(at)),
                        NovalisRoomTerrain.uv(tier.getShort(at + 2)), p.argb(), p.nx(), p.ny(), p.nz(), -1));
            }
        }
        require(expanded.size() <= 256, "terrain vertex indices exceed native capacity");
        return expanded;
    }

    static List<Face> faces(ByteBuffer strips, byte[] indices, int vertices, Material[] materials, int expected)
            throws AssetFormatException {
        var result = new ArrayList<Face>(expected);
        require(strips.limit() % 4 == 0 && expected > 0, "invalid terrain strip extent or triangle count");
        Material material = null;
        int next = 0;
        for (int at = 0; at < strips.limit(); at += 4) {
            int count = strips.get(at);
            if (count == 0) {
                require(result.size() == expected && indices.length - next < 4, "terrain strip totals disagree");
                return result;
            }
            if (count < 0) {
                int offset = strips.get(at + 2);
                if (at == 0 || strips.get(at + 1) >= 0 || offset >= 0) {
                    require(offset >= 0 && offset % 5 == 0 && offset / 5 < materials.length,
                            "invalid terrain material switch");
                    material = materials[offset / 5];
                }
                count += 128;
            }
            require(material != null && count != 1 && count != 2 && next <= indices.length - count
                    && result.size() + Math.max(0, count - 2) <= expected, "invalid terrain strip run");
            for (int i = next; i < next + count; i++) {
                require(Byte.toUnsignedInt(indices[i]) < vertices, "invalid terrain strip vertex");
            }
            for (int i = 0; i < count - 2; i++) {
                int a = Byte.toUnsignedInt(indices[next + i]), b = Byte.toUnsignedInt(indices[next + i + 1]);
                int c = Byte.toUnsignedInt(indices[next + i + 2]);
                result.add((i & 1) == 0 ? new Face(a, b, c, material) : new Face(b, a, c, material));
            }
            next += count;
        }
        throw new AssetFormatException("Novalis terrain strip terminator missing");
    }
}
