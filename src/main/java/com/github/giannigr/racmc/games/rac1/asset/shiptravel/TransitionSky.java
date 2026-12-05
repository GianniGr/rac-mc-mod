package com.github.giannigr.racmc.games.rac1.asset.shiptravel;

import static com.github.giannigr.racmc.games.rac1.asset.shiptravel.TransitionArchive.require;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Mesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.Rac1TextureReader;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.ShipTravelMedia.SkyShell;
import com.github.giannigr.racmc.games.rac1.asset.shiptravel.TransitionArchive.Data;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Six ordered transition sky shells, retaining unsigned 4.12 UV and GS vertex colour semantics. */
final class TransitionSky {
    private static final int SHELL_COUNT = 6;
    private static final int CLUSTER_COUNT = 38;
    private static final int TRIANGLES_PER_SHELL = 768;
    private static final int MAX_VERTICES = 1024;
    private static final int CLUSTER_HEADER = 0x20;

    private TransitionSky() {}

    static List<SkyShell> decode(Data data) throws IOException {
        require(data.u16(6) == SHELL_COUNT && data.u16(12) == SHELL_COUNT, "sky shell/texture count");
        int textureTable = data.i32(0x10);
        int textureBase = data.i32(0x14);
        Data defs = data.span(textureTable, SHELL_COUNT * 16);
        Data pixels = data.slice(textureBase, data.size());
        var textures = new ArrayList<Rac1Texture>(SHELL_COUNT);
        for (int i = 0; i < SHELL_COUNT; i++) {
            int row = i * 16;
            textures.add(TransitionArchive.indexed(pixels, defs.i32(row + 4), pixels, defs.i32(row),
                    defs.i32(row + 8), defs.i32(row + 12)));
        }
        var output = new ArrayList<SkyShell>(SHELL_COUNT);
        for (int i = 0; i < SHELL_COUNT; i++) {
            output.add(shell(data, data.i32(0x20 + i * 4), i != 0, textures));
        }
        return List.copyOf(output);
    }

    private static SkyShell shell(Data data, int at, boolean textured, List<Rac1Texture> textures) throws IOException {
        Data header = data.span(at, 16 + CLUSTER_COUNT * CLUSTER_HEADER);
        require(header.i32(0) == CLUSTER_COUNT && header.i32(4) == (textured ? 0 : 1), "sky cluster count/flags");
        float[] positions = new float[MAX_VERTICES * 3];
        float[] uvs = new float[MAX_VERTICES * 2];
        int[] colours = new int[MAX_VERTICES];
        int[] indices = new int[TRIANGLES_PER_SHELL * 3];
        int[] materials = new int[TRIANGLES_PER_SHELL];
        int vertex = 0;
        int triangle = 0;
        int material = -1;
        for (int i = 0; i < CLUSTER_COUNT; i++) {
            int row = 16 + i * CLUSTER_HEADER;
            int count = header.u16(row + 0x14);
            int faces = header.u16(row + 0x16);
            require(count > 0 && count <= 256 && vertex + count <= MAX_VERTICES
                    && triangle + faces <= TRIANGLES_PER_SHELL, "sky cluster counts");
            Data cluster = data.span(header.i32(row + 0x10), header.u16(row + 0x1e));
            Data points = cluster.span(header.u16(row + 0x18), count * 8);
            Data attributes = cluster.span(header.u16(row + 0x1a), count * 4);
            Data triangles = cluster.span(header.u16(row + 0x1c), faces * 4);
            for (int j = 0; j < count; j++) {
                int point = j * 8;
                int attr = j * 4;
                int target = vertex + j;
                positions[target * 3] = points.i16(point);
                positions[target * 3 + 1] = points.i16(point + 2);
                positions[target * 3 + 2] = points.i16(point + 4);
                if (textured) {
                    uvs[target * 2] = attributes.u16(attr) / 4096f;
                    uvs[target * 2 + 1] = attributes.u16(attr + 2) / 4096f;
                    colours[target] = (Rac1TextureReader.alpha(points.u8(point + 6)) << 24) | 0xffffff;
                } else {
                    int rgba = attributes.i32(attr);
                    colours[target] = (Rac1TextureReader.alpha(rgba >>> 24) << 24)
                            | ((rgba & 0xff) << 16) | (rgba & 0xff00) | ((rgba >>> 16) & 0xff);
                }
            }
            for (int j = 0; j < faces; j++) {
                int face = j * 4;
                for (int corner = 0; corner < 3; corner++) {
                    int local = triangles.u8(face + corner);
                    require(local < count, "sky triangle index");
                    indices[triangle * 3 + corner] = vertex + local;
                }
                int slot = triangles.u8(face + 3);
                if (textured) {
                    require(slot < textures.size() && (material == -1 || material == slot), "sky shell texture slot");
                    material = slot;
                } else {
                    require(slot == 0xff, "Gouraud sky texture marker");
                }
                materials[triangle++] = material;
            }
            vertex += count;
        }
        require(triangle == TRIANGLES_PER_SHELL, "sky shell triangle count");
        var mesh = new Rac1Mesh(Arrays.copyOf(positions, vertex * 3), new float[vertex * 3],
                Arrays.copyOf(uvs, vertex * 2), indices, materials);
        return new SkyShell(mesh, Arrays.copyOf(colours, vertex), textured ? textures.get(material) : null);
    }
}
