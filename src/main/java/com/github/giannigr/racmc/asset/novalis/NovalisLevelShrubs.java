package com.github.giannigr.racmc.asset.novalis;

import static com.github.giannigr.racmc.asset.novalis.NovalisLevelArt.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisLevelDecode.*;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.fits;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.u16;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.u8;
import static com.github.giannigr.racmc.asset.novalis.NovalisRoomMedia.view;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.VifCommandList;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Level 01 shrub mesh tier (no distance billboard or wind deformation). */
final class NovalisLevelShrubs {
    private static final int GS_SLOTS = 0xa8;

    private NovalisLevelShrubs() {}

    static Mesh mesh(ByteBuffer blob, NovalisLevelScenery.ShrubClass entry, NovalisLevelTextures textures)
            throws AssetFormatException {
        int packets = u16(blob, 0x28);
        float scale = blob.getFloat(0x20) / 1024;
        require(u16(blob, 0x24) == entry.id() && packets > 0 && packets <= 256
                && fits(blob, 0x40, packets * 8) && Float.isFinite(scale) && scale > 0, "invalid shrub header");
        int normals = blob.getInt(0x2c);
        require(normals >= 0x40 && fits(blob, normals, 24 * 8), "missing shrub normals");
        var vertices = new ArrayList<Vertex>();
        var faces = new ArrayList<Face>();
        Material active = null;
        for (int p = 0; p < packets; p++) {
            int at = 0x40 + p * 8;
            int offset = blob.getInt(at), size = blob.getInt(at + 4);
            require(offset >= 0x40 + packets * 8 && size > 0 && size <= 4096 && size % 4 == 0
                    && fits(blob, offset, size), "invalid shrub packet range");
            byte[] raw = new byte[size];
            blob.get(offset, raw);
            var unpack = VifCommandList.read(raw).unpacks();
            require(unpack.size() == 3 && unpack.get(0).components() == 3 && unpack.get(0).width() == 0
                    && unpack.get(1).components() == 3 && unpack.get(1).width() == 1
                    && unpack.get(2).components() == 3 && unpack.get(2).width() == 1, "invalid shrub VIF lists");
            var ctrl = view(unpack.get(0).data());
            var pos = view(unpack.get(1).data());
            var uv = view(unpack.get(2).data());
            int materials = ctrl.getInt(0), tags = ctrl.getInt(4), count = ctrl.getInt(8);
            require(materials > 0 && materials <= 16 && tags > 0 && tags <= 64 && count >= 6 && count <= 58
                    && 16L + tags * 16L + materials * 64L == ctrl.limit()
                    && count * 8 == pos.limit() && pos.limit() == uv.limit(), "invalid shrub packet counts");
            int stop = 2;
            while (stop < count && uv.getShort(stop * 8 + 6) >= 0) stop++;
            require(stop + 4 == count, "invalid shrub vertex stop marker");
            int[] gs = new int[GS_SLOTS];
            Arrays.fill(gs, -1);
            for (int i = 0; i < tags; i++) {
                write(gs, ctrl.getInt(16 + i * 16 + 12), 1, -2 - i);
            }
            var states = new Material[materials];
            for (int i = 0; i < materials; i++) {
                int ad = 16 + tags * 16 + i * 64;
                int slot = ctrl.getInt(ad + 48);
                int s = ctrl.getInt(ad + 16), t = ctrl.getInt(ad + 20);
                require(slot >= 0 && slot < entry.slots().length && (s == 0 || s == 1) && (t == 0 || t == 1)
                        && u8(ctrl, ad + 8) == 0x14 && u8(ctrl, ad + 24) == 8
                        && u8(ctrl, ad + 40) == 0x34 && u8(ctrl, ad + 56) == 6, "invalid shrub material");
                var key = new TextureKey(TextureTable.SHRUB, Byte.toUnsignedInt(entry.slots()[slot]));
                states[i] = textures.material(key, s == 1, t == 1, ctrl.getShort(ad), false);
                write(gs, ctrl.getInt(ad + 12), 5, -128 - i * 5);
            }
            int first = vertices.size();
            for (int i = 0; i < count; i++) {
                int v = i * 8;
                int light = u16(uv, v + 6) & 0x7fff;
                require(light < 24 && uv.getShort(v + 4) == 4096, "invalid shrub normal index or Q");
                int n = normals + light * 8;
                write(gs, pos.getShort(v + 6), 3, i * 3);
                vertices.add(new Vertex(pos.getShort(v) * scale, pos.getShort(v + 2) * scale,
                        pos.getShort(v + 4) * scale, uv.getShort(v) / 4096f, uv.getShort(v + 2) / 4096f,
                        0xff808080, blob.getShort(n) / 32768f, blob.getShort(n + 2) / 32768f,
                        blob.getShort(n + 4) / 32768f, light));
            }
            active = draw(ctrl, gs, states, first, active, faces);
        }
        require(!faces.isEmpty(), "empty shrub mesh");
        return new Mesh(vertices, faces, bounds(vertices));
    }

    private static void write(int[] slots, int at, int width, int marker) throws AssetFormatException {
        require(at >= 0 && at <= slots.length - width, "shrub packet slot outside GS buffer");
        int step = marker < 0 ? -1 : 1;
        for (int i = 0; i < width; i++) slots[at + i] = marker + i * step;
    }

    private static Material draw(ByteBuffer ctrl, int[] gs, Material[] states, int first,
                                 Material material, List<Face> faces) throws AssetFormatException {
        int cursor = 0;
        while (cursor < gs.length) {
            int marker = gs[cursor];
            if (marker <= -128) {
                int slot = -128 - marker;
                require(slot % 5 == 0 && slot / 5 < states.length && cursor <= gs.length - 5,
                        "invalid shrub material placement");
                for (int i = 1; i < 5; i++) {
                    require(gs[cursor + i] == marker - i, "overwritten shrub material placement");
                }
                material = states[slot / 5];
                cursor += 5;
                continue;
            }
            require(marker <= -2 && material != null, "missing shrub draw tag or material");
            int tag = 16 + (-2 - marker) * 16;
            int header = u16(ctrl, tag);
            int count = header & 0x7fff;
            int mode = (int) (ctrl.getLong(tag) >>> 47) & 7;
            require(count >= 3 && count <= (gs.length - cursor - 1) / 3 && (mode == 3 || mode == 4)
                    && (mode == 4 || count % 3 == 0), "invalid shrub draw topology");
            int[] indices = new int[count];
            for (int i = 0; i < count; i++) {
                int v = cursor + 1 + i * 3;
                int slot = gs[v];
                require(slot >= 0 && slot % 3 == 0 && gs[v + 1] == slot + 1 && gs[v + 2] == slot + 2,
                        "unwritten shrub vertex slot");
                indices[i] = first + slot / 3;
            }
            for (int i = 2; i < count; i += mode == 3 ? 3 : 1) {
                int a = indices[i - 2], b = indices[i - 1], c = indices[i];
                faces.add(mode == 4 && (i & 1) != 0 ? new Face(b, a, c, material) : new Face(a, b, c, material));
            }
            if ((header & 0x8000) != 0) return material;
            cursor += 1 + 3 * count;
        }
        throw new AssetFormatException("Novalis shrub packet lacks end-of-packet GIF tag");
    }
}
