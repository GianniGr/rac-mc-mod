package com.github.giannigr.racmc.asset.novalis;

import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.iso.Rac1DiscRevision;
import java.util.List;
import java.util.Map;

/**
 * In-memory Level 01 presentation only. All positions, bounds and distances use original Z-up
 * source units. Terrain is level-space; scenery meshes are class-local and shared by instances.
 * The client owns the world transform, render resources and generation check at publication.
 * As with other Rac1Texture consumers, treat the borrowed pixel buffers as read-only.
 */
public record NovalisLevelArt(long generation, Rac1DiscRevision revision, Bounds bounds,
                              List<Fragment> terrain, Map<ClassKey, Mesh> scenery, List<Instance> instances,
                              Map<TextureKey, List<Rac1Texture>> textures, NovalisLevelVisibility visibility,
                              NovalisRoomFog fog, List<Water> waters) {
    public NovalisLevelArt {
        terrain = List.copyOf(terrain);
        scenery = Map.copyOf(scenery);
        instances = List.copyOf(instances);
        textures = Map.copyOf(textures);
        waters = List.copyOf(waters);
    }

    public enum TextureTable { TERRAIN, TIE, SHRUB, MOBY, CHROME, FX }

    public enum SceneryKind { TIE, SHRUB, MOBY }

    public enum Alpha { OPAQUE, CUTOUT, BLEND }

    public record TextureKey(TextureTable table, int id) {}

    public record ClassKey(SceneryKind kind, int id) {}

    /** Texture is null for untextured draws. Mip bias is signed in native 1/16 units. */
    public record Material(TextureKey texture, boolean clampS, boolean clampT, int mipBias,
                           Alpha alpha, boolean chrome) {}

    /**
     * UVs are normalized, without clamping or modulo. RGB uses GS byte modulation (128 neutral),
     * while alpha uses 0–255. For a nonnegative light slot, take the color from the instance palette.
     */
    public record Vertex(double x, double y, double z, float u, float v, int argb,
                         float nx, float ny, float nz, int lightSlot) {}

    /** Indices refer to the owning mesh. Source strips have no implicit host backface culling. */
    public record Face(int a, int b, int c, Material material) {}

    public record Bounds(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        Bounds union(Bounds other) {
            return new Bounds(Math.min(minX, other.minX), Math.min(minY, other.minY), Math.min(minZ, other.minZ),
                    Math.max(maxX, other.maxX), Math.max(maxY, other.maxY), Math.max(maxZ, other.maxZ));
        }
    }

    /** One authored mesh tier (highest detail); native lower tiers and geomorphing are unavailable. */
    public record Mesh(List<Vertex> vertices, List<Face> faces, Bounds bounds) {
        public Mesh {
            vertices = List.copyOf(vertices);
            faces = List.copyOf(faces);
        }
    }

    /** Native tfrag table ordinal; visibility bit is independent of the ordinal. */
    public record Fragment(int id, int visibilityBit, Mesh mesh) {}

    /** Affine map from source class-local units to source level units; rows as named. */
    public record Transform(double xx, double xy, double xz, double x,
                            double yx, double yy, double yz, double y,
                            double zx, double zy, double zz, double z) {
        public double worldX(double a, double b, double c) { return xx * a + xy * b + xz * c + x; }
        public double worldY(double a, double b, double c) { return yx * a + yy * b + yz * c + y; }
        public double worldZ(double a, double b, double c) { return zx * a + zy * b + zz * c + z; }
    }

    /**
     * Native ordinal within the placement table named by key.kind(); bounds are in level space.
     * MOBY 983 is the ship spawned from level settings; 984–989 are the six generated pad arms
     * (three for 961, then three for 962). Light palette is empty when colors live on mesh vertices.
     */
    public record Instance(int id, ClassKey key, int visibilityBit, float drawDistance, Transform transform,
                           Bounds bounds, List<Integer> lightArgb) {
        public Instance {
            lightArgb = List.copyOf(lightArgb);
        }

        /** Native parent placement for a generated pad arm, or -1. */
        public int parentPlacementId() {
            return key.kind() == SceneryKind.MOBY && key.id() == 315 && id >= 984 && id <= 989
                    ? 961 + (id - 984) / 3 : -1;
        }
    }

    public enum WaterMotion { STATIC, RAPIDS_BOB, DARK_POOL_BOB }

    public enum WaterCoverage { AUTHORED_STRIPS, UNSUPPORTED_RIPPLE_SIMULATION }

    /** Coverage by original controller class; availability of live graphics also requires verified media. */
    public Map<Integer, WaterCoverage> waterCoverage() {
        return Map.of(676, WaterCoverage.AUTHORED_STRIPS, 678, WaterCoverage.AUTHORED_STRIPS,
                761, WaterCoverage.AUTHORED_STRIPS, 1225, WaterCoverage.AUTHORED_STRIPS,
                751, WaterCoverage.UNSUPPORTED_RIPPLE_SIMULATION);
    }

    public record WaterVertex(float x, float y, float z0, float z1, float u, float v) {}

    /** Ordered original FX layers. FIX is in native GS units (128 is full source contribution). */
    public record WaterLayer(TextureKey texture, int fix, float speed, float directionS, float directionT) {}

    /**
     * One native overlay triangle strip, in source level units and vertex order. ID is zero-based
     * within the controller class. Vertex RGB is GS-modulation data; use the layer's FIX for blend.
     * Positions are interpolated as {@code z0 * zBlend + z1 * (1 - zBlend)}.
     */
    public record Water(int classId, int id, Bounds bounds, List<WaterVertex> vertices, List<WaterLayer> layers,
                        int argb, WaterMotion motion, float zBlend, float wobbleAmplitude, int phaseStep) {
        public Water {
            vertices = List.copyOf(vertices);
            layers = List.copyOf(layers);
        }
    }
}
