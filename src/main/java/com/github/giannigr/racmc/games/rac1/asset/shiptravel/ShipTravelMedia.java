package com.github.giannigr.racmc.games.rac1.asset.shiptravel;

import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Mesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Skeleton;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SkinnedMesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Detached CPU assets for the ordinary retail planet flight. All sample positions and directions
 * use RAC's Z-up scene axes. The renderer can rotate them once as {@code (x,y,z) -> (x,z,-y)}.
 */
public final class ShipTravelMedia {
    public static final int APPROACH = 4;
    public static final int GREEN_CLASS = 531;
    public static final int CHUNK_TICKS = 96;

    private final long generation;
    private final int ticksPerSecond;
    private final List<Variant> variants;
    private final List<Rig> rigs;
    private final List<SkyShell> sky;
    private final Map<Rac1ArtLevel, ArrivalArtwork> arrivals;
    private final Rac1Texture trailTexture;
    private final Rac1Texture canopyTexture;
    private final List<CanopyGeometry> canopies;

    ShipTravelMedia(long generation, int ticksPerSecond, List<Variant> variants, List<Rig> rigs,
                    List<SkyShell> sky, Map<Rac1ArtLevel, ArrivalArtwork> arrivals,
                    Rac1Texture trailTexture, Rac1Texture canopyTexture, List<CanopyGeometry> canopies) {
        this.generation = generation;
        this.ticksPerSecond = ticksPerSecond;
        this.variants = List.copyOf(variants);
        this.rigs = List.copyOf(rigs);
        this.sky = List.copyOf(sky);
        this.arrivals = Map.copyOf(arrivals);
        this.trailTexture = trailTexture;
        this.canopyTexture = canopyTexture;
        this.canopies = List.copyOf(canopies);
    }

    /**
     * Synchronous, off-thread decode using a caller-owned lease. The caller closes the lease and
     * guards publication against its captured generation. Retail language 0 or 1 selects the
     * default slot; 2 through 6 select the other five slots.
     */
    public static ShipTravelMedia load(Rac1MediaLease lease, int gameLanguage) throws IOException {
        if (gameLanguage < 0 || gameLanguage > 6) {
            throw new IllegalArgumentException("Retail flight language must be between 0 and 6");
        }
        lease.checkValid();
        int ticksPerSecond = lease.revision() == Rac1DiscRevision.PAL_V2_00 ? 50 : 60;
        byte[] decoded = TransitionArchive.read(lease);
        List<CanopyGeometry> canopies;
        try {
            canopies = CanopySource.read(lease);
        } catch (IOException glassUnavailable) {
            // Canopy tables are an optional pass; an expired lease must still fail closed.
            lease.checkValid();
            canopies = List.of();
        }
        ShipTravelMedia result = TransitionArchive.decode(decoded, lease.generation(), ticksPerSecond, gameLanguage,
                canopies);
        lease.checkValid();
        return result;
    }

    public long generation() { return generation; }
    public int ticksPerSecond() { return ticksPerSecond; }
    public Variant variant(int id) { return variants.get(id); }
    public Rig rig(int classId) { return rigs.get(classIndex(classId)); }
    public List<SkyShell> sky() { return sky; }
    public ArrivalArtwork arrival(Rac1ArtLevel destination) { return arrivals.get(destination); }
    public Rac1Texture trailTexture() { return copy(trailTexture); }
    public Rac1Texture canopyTexture() { return copy(canopyTexture); }

    /** Original flight canopy data, independently optional from the scene. */
    public Optional<CanopyGeometry> canopyGeometry(int classId) {
        int index = classIndex(classId);
        return canopies.isEmpty() ? Optional.empty() : Optional.of(canopies.get(index));
    }

    private static int classIndex(int classId) {
        if (classId < GREEN_CLASS || classId > GREEN_CLASS + 2) {
            throw new IllegalArgumentException("Unknown flight class: " + classId);
        }
        return classId - GREEN_CLASS;
    }

    public static final class Variant {
        private final int id;
        private final int endTickExclusive;
        private final List<Chunk> chunks;
        private final Cue cue;
        private final List<List<Actor>> actors;
        private final List<Scenery> scenery;

        Variant(int id, int endTickExclusive, List<Chunk> chunks, Cue cue,
                List<List<Actor>> actors, List<Scenery> scenery) {
            this.id = id;
            this.endTickExclusive = endTickExclusive;
            this.chunks = List.copyOf(chunks);
            this.cue = cue;
            this.actors = List.copyOf(actors);
            this.scenery = List.copyOf(scenery);
        }

        public int id() { return id; }
        public int endTickExclusive() { return endTickExclusive; }
        public List<Chunk> chunks() { return chunks; }
        public Cue cue() { return cue; }

        public Camera camera(int rawTick) {
            Objects.checkIndex(rawTick, endTickExclusive);
            Chunk chunk = chunks.get(rawTick / CHUNK_TICKS);
            return chunk.cameras().get(rawTick - chunk.startTick());
        }

        public Actor actor(int rawTick, int classId) {
            return actors.get(classIndex(classId)).get(rawTick);
        }

        public Scenery scenery(int rawTick) {
            return scenery.get(rawTick);
        }
    }

    /** Cameras include the terminal seam record. Actor keys include interpolation lookahead. */
    public record Chunk(int startTick, List<Camera> cameras, List<ActorKey> keys) {
        public Chunk {
            cameras = List.copyOf(cameras);
            keys = List.copyOf(keys);
        }
    }

    public record Vec3(float x, float y, float z) {
        Vec3 multiply(float scale) { return new Vec3(x * scale, y * scale, z * scale); }
        Vec3 add(Vec3 other) { return new Vec3(x + other.x, y + other.y, z + other.z); }
    }

    public record Vec4(float x, float y, float z, float w) {}
    public record Quaternion(float x, float y, float z, float w) {}

    public record ActorKey(Vec3 position, List<Quaternion> quaternions) {
        public ActorKey { quaternions = List.copyOf(quaternions); }
    }

    /** Euler angles are original radians. A cut belongs to the arriving record. */
    public record Camera(Vec3 eye, Vec3 euler, Vec3 forward, Vec3 up, float storedHorizontalHalfTangent,
                         float horizontalHalfTangent, float skyHorizontalHalfTangent, boolean cut) {}

    /** Axes are matrix columns. The origin is a distinct translation. */
    public record Transform(Vec3 origin, Vec3 xAxis, Vec3 yAxis, Vec3 zAxis) {}
    public record TrailPair(Vec3 left, Vec3 right) {}
    public record Quad(Vec3 topLeft, Vec3 topRight, Vec3 bottomLeft, Vec3 bottomRight) {}

    public record CanopyQuad(int a, int b, int c, int d) {}

    /**
     * Homogeneous canopy points and normals in list-0 joint-local scene units. The retail effect
     * includes the stored {@code w} when transforming normals. Packed GS RGBA has red in the low
     * byte and alpha in the high byte.
     */
    public record CanopyGeometry(List<Vec4> points, List<Vec4> normals, List<CanopyQuad> quads, int packedGsRgba) {
        public CanopyGeometry {
            points = List.copyOf(points);
            normals = List.copyOf(normals);
            quads = List.copyOf(quads);
        }
    }

    /**
     * Visible hull and canopy are from the second half-update. Skin matrices take rig-local
     * vertices to rig-local posed vertices, in the existing evaluator's 16-float column-major
     * layout. Multiply the result by {@code scale}, then add {@code position}. Socket transforms
     * and trail points already include actor translation and the scaled joint position. The
     * canopy's basis preserves the native joint axes; its local points are already scene units.
     */
    public record Actor(Vec3 position, float scale, float[] skinMatrices, Transform canopy,
                        TrailPair trailFirst, TrailPair trailSecond) {
        public Actor { skinMatrices = skinMatrices.clone(); }
        @Override public float[] skinMatrices() { return skinMatrices.clone(); }
    }

    public static final class Rig {
        private final int classId;
        private final float classScale;
        private final Rac1SkinnedMesh mesh;
        private final Rac1Texture texture;
        private final Rac1Skeleton skeleton;
        private final Rac1Animation closedPose;
        private final List<MobyClassReader.JointList> jointLists;

        Rig(int classId, float classScale, Rac1SkinnedMesh mesh, Rac1Texture texture,
            Rac1Skeleton skeleton, Rac1Animation closedPose, List<MobyClassReader.JointList> jointLists) {
            this.classId = classId;
            this.classScale = classScale;
            this.mesh = mesh;
            this.texture = texture;
            this.skeleton = skeleton;
            this.closedPose = closedPose;
            this.jointLists = List.copyOf(jointLists);
        }

        public int classId() { return classId; }
        public float classScale() { return classScale; }
        public Rac1SkinnedMesh mesh() {
            return new Rac1SkinnedMesh(mesh.positions().clone(), mesh.normals().clone(), mesh.uvs().clone(),
                    mesh.indices().clone(), mesh.materials().clone(), mesh.joints().clone(), mesh.weights().clone());
        }
        public Rac1Texture texture() { return copy(texture); }
        public Rac1Skeleton skeleton() {
            return new Rac1Skeleton(skeleton.inverseBind().clone(), skeleton.parents().clone(),
                    skeleton.restTranslations().clone());
        }
        public Rac1Animation closedPose() {
            return new Rac1Animation(closedPose.name(), closedPose.times().clone(), false, closedPose.rotations().clone(),
                    closedPose.translationKeys().clone(), closedPose.translationJoints().clone(),
                    closedPose.translationValues().clone(), closedPose.scaleKeys().clone(),
                    closedPose.scaleJoints().clone(), closedPose.scaleValues().clone(), closedPose.scaleInherited().clone());
        }
        /** The attachment lists in source order: canopy, first engine, second engine. */
        public List<MobyClassReader.JointList> jointLists() {
            return jointLists.stream()
                    .map(list -> new MobyClassReader.JointList(list.chain().clone(), list.target().clone())).toList();
        }
    }

    public static final class SkyShell {
        private final Rac1Mesh mesh;
        private final int[] vertexArgb;
        private final Rac1Texture texture;

        SkyShell(Rac1Mesh mesh, int[] vertexArgb, Rac1Texture texture) {
            this.mesh = mesh;
            this.vertexArgb = vertexArgb;
            this.texture = texture;
        }

        /** Indexed triangles in source order, no back-face culling. Source sky has no normals. */
        public Rac1Mesh mesh() {
            return new Rac1Mesh(mesh.positions().clone(), mesh.normals().clone(), mesh.uvs().clone(),
                    mesh.indices().clone(), mesh.materials().clone());
        }
        public int[] vertexArgb() { return vertexArgb.clone(); }
        public Optional<Rac1Texture> texture() { return Optional.ofNullable(texture).map(ShipTravelMedia::copy); }
    }

    public record Scenery(List<Transform> skyTransforms, Optional<Quad> planetQuad,
                          float captionAlpha, float trailAlpha) {
        public Scenery { skyTransforms = List.copyOf(skyTransforms); }
    }

    public enum CaptionText { NONE, ARIDIA_GERMAN, ARIDIA_SPANISH }

    public static final class ArrivalArtwork {
        private final Rac1Texture planet;
        private final Rac1Texture caption;
        private final int captionEntry;
        private final CaptionText captionText;
        private final float planetScale;

        ArrivalArtwork(Rac1Texture planet, Rac1Texture caption, int captionEntry, CaptionText captionText,
                       float planetScale) {
            this.planet = planet;
            this.caption = caption;
            this.captionEntry = captionEntry;
            this.captionText = captionText;
            this.planetScale = planetScale;
        }

        public Rac1Texture planet() { return copy(planet); }
        public Rac1Texture caption() { return copy(caption); }
        public int captionEntry() { return captionEntry; }
        public CaptionText captionText() { return captionText; }

        /** The approach track supplies a shared, unit-scale quad and a moving center. */
        public Quad approachQuad(Quad quad) {
            if (planetScale == 1) return quad;
            Vec3 offset = quad.topLeft().add(quad.bottomRight()).multiply((1 - planetScale) * .5f);
            return new Quad(quad.topLeft().multiply(planetScale).add(offset),
                    quad.topRight().multiply(planetScale).add(offset),
                    quad.bottomLeft().multiply(planetScale).add(offset),
                    quad.bottomRight().multiply(planetScale).add(offset));
        }
    }

    public static final class Cue {
        private final int id;
        private final int sampleRate;
        private final short[] pcm;

        Cue(int id, int sampleRate, short[] pcm) {
            this.id = id;
            this.sampleRate = sampleRate;
            this.pcm = pcm;
        }

        public int id() { return id; }
        public int rawTick() { return 1; }
        public int sampleRate() { return sampleRate; }
        public short[] pcm() { return pcm.clone(); }
    }

    private static Rac1Texture copy(Rac1Texture texture) {
        return new Rac1Texture(texture.width(), texture.height(), texture.pixels().clone());
    }
}
