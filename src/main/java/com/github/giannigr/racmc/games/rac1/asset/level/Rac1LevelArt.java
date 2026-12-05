package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * In-memory retail level presentation. All positions, bounds and distances use original Z-up
 * source units. Terrain is level-space; scenery meshes are class-local and shared by instances.
 * Sky directions are camera-local and do not contribute to bounds or visibility.
 * The client owns the world transform, render resources and generation check at publication.
 * As with other Rac1Texture consumers, treat the borrowed pixel buffers as read-only.
 */
public record Rac1LevelArt(Rac1ArtLevel level, long generation, Rac1DiscRevision revision, Bounds bounds,
                              List<Fragment> terrain, Map<ClassKey, Mesh> scenery, List<Instance> instances,
                              Map<TextureKey, List<Rac1Texture>> textures, Rac1LevelVisibility visibility,
                              Rac1LevelFog fog, List<Water> waters,
                              Optional<RilgarSeaMedia.Presentation> rilgarSea,
                              Optional<AridiaLiquidMedia.Controller> aridiaLiquid,
                               Optional<AridiaLiquidMedia.Mud> aridiaMud,
                               Optional<Rac1LevelSky> sky) {
    public Rac1LevelArt(Rac1ArtLevel level, long generation, Rac1DiscRevision revision, Bounds bounds,
                        List<Fragment> terrain, Map<ClassKey, Mesh> scenery, List<Instance> instances,
                        Map<TextureKey, List<Rac1Texture>> textures, Rac1LevelVisibility visibility,
                        Rac1LevelFog fog, List<Water> waters) {
        this(level, generation, revision, bounds, terrain, scenery, instances, textures, visibility, fog,
                waters, Optional.empty(), Optional.empty(), Optional.empty());
    }

    public Rac1LevelArt(Rac1ArtLevel level, long generation, Rac1DiscRevision revision, Bounds bounds,
                        List<Fragment> terrain, Map<ClassKey, Mesh> scenery, List<Instance> instances,
                        Map<TextureKey, List<Rac1Texture>> textures, Rac1LevelVisibility visibility,
                        Rac1LevelFog fog, List<Water> waters, Optional<RilgarSeaMedia.Presentation> rilgarSea,
                        Optional<AridiaLiquidMedia.Controller> aridiaLiquid) {
        this(level, generation, revision, bounds, terrain, scenery, instances, textures, visibility, fog,
                waters, rilgarSea, aridiaLiquid, Optional.empty());
    }

    public Rac1LevelArt(Rac1ArtLevel level, long generation, Rac1DiscRevision revision, Bounds bounds,
                        List<Fragment> terrain, Map<ClassKey, Mesh> scenery, List<Instance> instances,
                        Map<TextureKey, List<Rac1Texture>> textures, Rac1LevelVisibility visibility,
                        Rac1LevelFog fog, List<Water> waters, Optional<RilgarSeaMedia.Presentation> rilgarSea,
                        Optional<AridiaLiquidMedia.Controller> aridiaLiquid,
                        Optional<AridiaLiquidMedia.Mud> aridiaMud) {
        this(level, generation, revision, bounds, terrain, scenery, instances, textures, visibility, fog,
                waters, rilgarSea, aridiaLiquid, aridiaMud, Optional.empty());
    }

    public Rac1LevelArt {
        terrain = List.copyOf(terrain);
        scenery = Map.copyOf(scenery);
        instances = List.copyOf(instances);
        textures = Map.copyOf(textures);
        waters = List.copyOf(waters);
        if (level != Rac1ArtLevel.RILGAR_RACE_COURSE || !RilgarSeaMedia.supports(revision)) {
            rilgarSea = Optional.empty();
        } else {
            rilgarSea = rilgarSea.filter(sea -> sea.revision() == revision);
        }
        if (level != Rac1ArtLevel.ARIDIA || !AridiaLiquidMedia.matchesController(revision, aridiaLiquid.orElse(null))) {
            aridiaMud = Optional.empty();
        }
    }

    public Optional<AridiaLiquidMedia.Geometry> aridiaMudGeometry() {
        return aridiaMud.map(AridiaLiquidMedia.Mud::geometry);
    }

    public enum TextureTable { TERRAIN, TIE, SHRUB, MOBY, CHROME, FX }

    public enum SceneryKind { TIE, SHRUB, MOBY }

    public enum Alpha { OPAQUE, CUTOUT, ENTITY_CUTOUT, BLEND }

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
    public record Mesh(List<Vertex> vertices, List<Face> faces, Bounds bounds, DryMotion dryMotion) {
        public Mesh(List<Vertex> vertices, List<Face> faces, Bounds bounds) {
            this(vertices, faces, bounds, null);
        }

        public Mesh {
            vertices = List.copyOf(vertices);
            faces = List.copyOf(faces);
        }
    }

    /** Sampled local mesh poses for level scenery without gameplay motion. */
    public record DryMotion(boolean reactsToRunning, List<DryPose> poses, float duration) {
        public DryMotion {
            poses = List.copyOf(poses);
        }
    }

    public record DryPose(float seconds, Mesh mesh) {}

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
     * Generated props can carry a native parent placement ID; otherwise this is -1.
     * Light palette is empty when colors live on mesh vertices.
     */
    public record Instance(int id, ClassKey key, int visibilityBit, float drawDistance, Transform transform,
                           Bounds bounds, List<Integer> lightArgb, int parentPlacementId) {
        public Instance {
            lightArgb = List.copyOf(lightArgb);
        }

        public Instance(int id, ClassKey key, int visibilityBit, float drawDistance, Transform transform,
                        Bounds bounds, List<Integer> lightArgb) {
            this(id, key, visibilityBit, drawDistance, transform, bounds, lightArgb, -1);
        }
    }

    public enum WaterMotion { STATIC, RAPIDS_BOB, DARK_POOL_BOB, FLAT_RIPPLE }

    public enum WaterCoverage {
        AUTHORED_STRIPS, MASKED_RIPPLE_SURFACES, MASKED_RIPPLE_COVERAGE_ONLY,
        AUTHORED_LIQUID_GRID, UNSUPPORTED_LIQUID_GRID
    }

    /** Coverage by original controller class; availability of live graphics also requires verified media. */
    public Map<Integer, WaterCoverage> waterCoverage() {
        return Rac1LevelWater.coverage(level, rilgarSea.isPresent() || aridiaMud.flatMap(AridiaLiquidMedia.Mud::image).isPresent());
    }

    public record WaterVertex(float x, float y, float z0, float z1, float u, float v) {}

    /** Ordered original FX layers. FIX is in native GS units (128 is full source contribution). */
    public record WaterLayer(TextureKey texture, int fix, float speed, float directionS, float directionT) {}

    /**
     * One authored water surface in source level units and triangle strip order. ID is the
     * original strip or patch index. Vertex RGB is GS-modulation data; use the layer's FIX for blend.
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
