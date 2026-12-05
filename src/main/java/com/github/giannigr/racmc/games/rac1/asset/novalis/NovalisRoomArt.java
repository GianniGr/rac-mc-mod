package com.github.giannigr.racmc.games.rac1.asset.novalis;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import java.util.List;
import java.util.Map;

/** Private in-memory scene in original Z-up world units. The client supplies the room transform. */
public record NovalisRoomArt(List<Triangle> terrain, List<Prop> props,
                             Map<TextureKey, List<Rac1Texture>> textures, Pad pad, NovalisRoomFog fog) {
    public NovalisRoomArt {
        terrain = List.copyOf(terrain);
        props = List.copyOf(props);
        textures = Map.copyOf(textures);
    }

    public enum TextureTable { TERRAIN, MOBY, CHROME }

    public record TextureKey(TextureTable table, int id) {}

    public record Material(TextureKey texture, boolean clampS, boolean clampT, int mipBias,
                           boolean blend, boolean chrome) {}

    /** RGB is in GS byte units (128 is unmodified modulation); alpha is in Minecraft byte units. */
    public record Vertex(double x, double y, double z, float u, float v, int argb,
                         float nx, float ny, float nz) {}

    public record Triangle(Vertex a, Vertex b, Vertex c, Material material) {}

    public record Prop(int placementId, int classId, List<Triangle> triangles) {
        public Prop {
            triangles = List.copyOf(triangles);
        }
    }

    public record Pad(double x, double y, double z, double sourceYaw) {}
}
