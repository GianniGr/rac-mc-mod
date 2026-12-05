package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.SwingshotMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisCaveWallMedia;
import com.github.giannigr.racmc.games.rac1.asset.level.NovalisCrankArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Material;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Mesh;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.SceneryKind;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureKey;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Vertex;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelFog;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelVisibility;
import com.github.giannigr.racmc.presentation.level.NovalisLevelWaterRender.Surface;
import com.github.giannigr.racmc.presentation.client.swingshot.SwingshotTargetGlint;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisWaterVolume;
import com.github.giannigr.racmc.games.rac1.audio.NovalisCrankAudio;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3d;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Vector3d;

/** CPU-side packing. Each material can draw its visible ranges without resubmitting vertices. */
record NovalisLevelScene(Matrix4dc worldToSource, Vec3 origin, double blocksPerUnit, Rac1LevelVisibility visibility,
                         Rac1LevelFog fog, List<Part> parts, List<Page> pages, List<Texture> textures,
                         List<Surface> waterSurfaces, List<NovalisLevelLiquidGridRender.Input> liquidGrids,
                         double sourceFramesPerTick, AABB originalPadBounds,
                         Map<Integer, NovalisPlatformRenderPose.Anchor> movingAnchors,
                         Map<Integer, Integer> staticCranks, Map<Integer, NovalisCrankRenderPose.Binding> crankParts,
                         NovalisCrankArt crankArt, NovalisCrankAudio crankAudio,
                           Map<Integer, NovalisDryMotionDraw.Binding> dryMotion,
                           Map<Integer, SwingshotTargetGlint.Anchor> swingGlints,
                           Map<Integer, AuthoredSwingTargetPose.Binding> swingTargets, int caveWallPart,
                           Map<Integer, ChairmanBridgeRenderPose.Binding> bridgeParts) {
    static final int VERTEX_BYTES = 28;
    static final int MAX_VERTICES_PER_PAGE = 32760;
    static final int MAX_INDICES_PER_PAGE = 65532;
    static final int PAGE_BYTES = MAX_VERTICES_PER_PAGE * VERTEX_BYTES + MAX_INDICES_PER_PAGE * Short.BYTES;
    private static final int GEOMETRY_LIMIT = 128 * 1024 * 1024;
    private static final int TEXTURE_LIMIT = 64 * 1024 * 1024;
    private static final int PART_LIMIT = 8192;
    private static final Comparator<TextureKey> TEXTURE_ORDER = Comparator.nullsFirst(
            Comparator.comparing(TextureKey::table).thenComparingInt(TextureKey::id));
    private static final Comparator<Material> MATERIAL_ORDER = Comparator.comparing(Material::alpha)
            .thenComparing(Material::texture, TEXTURE_ORDER).thenComparing(Material::clampS)
            .thenComparing(Material::clampT).thenComparingInt(Material::mipBias).thenComparing(Material::chrome);

    record Part(int ordinal, AABB bounds, int visibilityBit, double drawDistance,
                @Nullable SwingshotTarget versaTarget) {
        Part(int ordinal, AABB bounds, int visibilityBit, double drawDistance) {
            this(ordinal, bounds, visibilityBit, drawDistance, null);
        }
    }
    record Span(Part part, int first, int count, int dryFrame) {
        Span(Part part, int first, int count) { this(part, first, count, 0); }
    }
    record Page(Material material, byte[] vertices, byte[] indices, List<Span> spans) {
        int bytes() { return vertices.length + indices.length; }
    }
    record Texture(TextureKey key, List<Rac1Texture> chain, int bytes) {}

    static NovalisLevelScene prepare(Rac1LevelArt art, Matrix4dc sourceToWorld, double blocksPerUnit)
            throws InterruptedException {
        return prepare(art, sourceToWorld, blocksPerUnit, NovalisLevelDisplay.PRESENTATION.hooks());
    }

    static NovalisLevelScene prepare(Rac1LevelArt art, Matrix4dc sourceToWorld, double blocksPerUnit,
                                     Rac1LevelPresentation.Hooks hooks) throws InterruptedException {
        return prepare(art, sourceToWorld, blocksPerUnit, hooks, null, null);
    }

    static NovalisLevelScene prepare(Rac1LevelArt art, Matrix4dc sourceToWorld, double blocksPerUnit,
            Rac1LevelPresentation.Hooks hooks, NovalisCrankArt crankArt, NovalisCrankAudio crankAudio)
            throws InterruptedException {
        return prepare(art, sourceToWorld, blocksPerUnit, hooks, crankArt, crankAudio, null);
    }

    static NovalisLevelScene prepare(Rac1LevelArt art, Matrix4dc sourceToWorld, double blocksPerUnit,
            Rac1LevelPresentation.Hooks hooks, NovalisCrankArt crankArt, NovalisCrankAudio crankAudio,
            @Nullable NovalisWaterVolume liquid) throws InterruptedException {
        var translation = sourceToWorld.getTranslation(new Vector3d());
        var origin = new Vec3(translation.x, translation.y, translation.z);
        var parts = new ArrayList<Part>();
        var packing = new HashMap<Material, PageBuilder>();
        var movingAnchors = new HashMap<Integer, NovalisPlatformRenderPose.Anchor>();
        var staticCranks = new HashMap<Integer, Integer>();
        var crankParts = new HashMap<Integer, NovalisCrankRenderPose.Binding>();
        var dryMotion = new HashMap<Integer, NovalisDryMotionDraw.Binding>();
        var swingGlints = new HashMap<Integer, SwingshotTargetGlint.Anchor>();
        var swingTargets = new HashMap<Integer, AuthoredSwingTargetPose.Binding>();
        var bridgeParts = new HashMap<Integer, ChairmanBridgeRenderPose.Binding>();
        long bytes = 0;
        int caveWallPart = -1;
        AABB originalPadBounds = null;
        var terrain = art.terrain().stream().sorted(Comparator.comparingInt(Rac1LevelArt.Fragment::id)).toList();
        for (var fragment : terrain) {
            Part part = addPart(parts, fragment.mesh().bounds(), sourceToWorld, fragment.visibilityBit(), 0, null);
            bytes = append(fragment.mesh(), sourceToWorld, origin, List.of(), part, bytes, packing);
        }
        var targetPlacements = AuthoredVersaTargets.forArt(art.level());
        for (var instance : exteriorInstances(art, hooks)) {
            Mesh mesh = art.scenery().get(instance.key());
            if (mesh == null) {
                throw new IllegalArgumentException("Unresolved level scenery mesh.");
            }
            Part part = addPart(parts, instance.bounds(), sourceToWorld, instance.visibilityBit(),
                    instance.drawDistance() * blocksPerUnit,
                    targetPlacements == null ? null : targetPlacements.forInstance(instance));
            if (art.level() == Rac1ArtLevel.NOVALIS && instance.key().kind() == SceneryKind.MOBY
                    && instance.id() == NovalisCaveWallMedia.PLACEMENT
                    && instance.key().id() == NovalisCaveWallMedia.MOBY_CLASS) {
                caveWallPart = part.ordinal();
            }
            if (art.level() == Rac1ArtLevel.NOVALIS
                    && instance.key().id() == 280 && NovalisCrankArt.matches(instance)) {
                staticCranks.put(part.ordinal(), instance.id());
            }
            if (hooks.isArrivalPad(instance)
                    && mesh.faces().stream().anyMatch(face -> face.material().alpha() != Rac1LevelArt.Alpha.BLEND)) {
                originalPadBounds = part.bounds();
            }
            var m = instance.transform();
            int movingPlacement = hooks.movingPlacement(instance);
            if (movingPlacement >= 0) {
                var pivot = sourceToWorld.transformPosition(new Vector3d(m.x(), m.y(), m.z()));
                movingAnchors.put(part.ordinal(),
                        new NovalisPlatformRenderPose.Anchor(movingPlacement,
                                hooks.movingAnchor(new Vec3(pivot.x, pivot.y, pivot.z)), hooks.showUntrackedSupport()));
            }
            var localToWorld = instanceMatrix(sourceToWorld, m);
            if (hooks.isAcceptedRigidPart(instance)) {
                crankParts.put(part.ordinal(), NovalisCrankRenderPose.Binding.accepted(instance.id(), mesh.bounds(), localToWorld));
            }
            if (instance.key().kind() == SceneryKind.MOBY && instance.key().id() == SwingshotMedia.SWING_TARGET) {
                var center = localToWorld.getTranslation(new Vector3d());
                var across = localToWorld.transformDirection(new Vector3d(0, 1, 0));
                swingGlints.put(part.ordinal(), new SwingshotTargetGlint.Anchor(
                        new Vec3(center.x, center.y, center.z), new Vec3(across.x, across.y, across.z).normalize()));
                if (part.versaTarget() != null) {
                    swingTargets.put(part.ordinal(), AuthoredSwingTargetPose.Binding.from(mesh.bounds(), sourceToWorld, m));
                }
            }
            if (art.level() == Rac1ArtLevel.NOVALIS && ChairmanBridgeRenderPose.matches(instance)) {
                bridgeParts.put(part.ordinal(), new ChairmanBridgeRenderPose.Binding(instance.id(), mesh.bounds(), localToWorld));
            }
            bytes = append(mesh, localToWorld, origin, instance.lightArgb(), part, bytes, packing);
            if (mesh.dryMotion() != null) {
                var motion = mesh.dryMotion();
                var pivot = sourceToWorld.transformPosition(new Vector3d(m.x(), m.y(), m.z()));
                dryMotion.put(part.ordinal(), NovalisDryMotionDraw.Binding.from(new Vec3(pivot.x, pivot.y, pivot.z), motion));
                for (int i = 0; i < motion.poses().size(); i++) {
                    bytes = append(motion.poses().get(i).mesh(), localToWorld, origin, instance.lightArgb(),
                            part, i + 1, bytes, packing);
                }
            }
        }
        if (crankArt != null) {
            for (var instance : crankArt.instances()) {
                Mesh mesh = crankArt.meshes().get(instance.key());
                var binding = NovalisCrankRenderPose.Binding.from(instance.id(), mesh.bounds(),
                        instanceMatrix(sourceToWorld, instance.transform()));
                var part = addPart(parts, mesh.bounds(), binding.rest(),
                        Rac1LevelVisibility.ALWAYS_VISIBLE, instance.drawDistance() * blocksPerUnit, null);
                crankParts.put(part.ordinal(), binding);
                bytes = append(mesh, binding.rest(), origin, instance.lightArgb(), part, bytes, packing);
            }
        }
        var water = new ArrayList<Surface>();
        if (liquid != null) {
            water.addAll(NovalisWaterSurfaceFallback.prepare(liquid, art.waters(), sourceToWorld, origin, blocksPerUnit));
        }
        water.addAll(NovalisLevelWaterRender.prepare(art.waters(), sourceToWorld, origin, blocksPerUnit));
        var pages = new ArrayList<Page>();
        var usedTextures = new TreeSet<>(TEXTURE_ORDER);
        for (Material material : packing.keySet().stream().sorted(MATERIAL_ORDER).toList()) {
            pages.addAll(packing.get(material).finish());
            usedTextures.add(material.texture());
        }
        for (Surface surface : water) {
            for (var layer : surface.layers()) {
                usedTextures.add(layer.source().texture());
            }
        }
        if (pages.isEmpty()) {
            throw new IllegalArgumentException("No drawable level geometry.");
        }
        var textures = new ArrayList<Texture>(usedTextures.size());
        long textureBytes = 0;
        for (TextureKey key : usedTextures) {
            var chain = key == null ? List.of(new Rac1Texture(1, 1, new byte[] {-1, -1, -1, -1}))
                    : art.textures().get(key);
            if (chain == null && crankArt != null) chain = crankArt.textures().get(key);
            if (chain == null) {
                throw new IllegalArgumentException("Unresolved level material texture.");
            }
            int size = NovalisLevelTexture.byteSize(chain);
            textureBytes += size;
            if (textureBytes > TEXTURE_LIMIT) {
                throw new IllegalArgumentException("Level textures exceed the visit limit.");
            }
            textures.add(new Texture(key, chain, size));
        }
        double framesPerTick = art.revision() == Rac1DiscRevision.PAL_V2_00 ? 2.5 : 3;
        return new NovalisLevelScene(new Matrix4d(sourceToWorld).invert(), origin, blocksPerUnit, art.visibility(), art.fog(),
                List.copyOf(parts), List.copyOf(pages), List.copyOf(textures), List.copyOf(water),
                List.copyOf(hooks.liquidGrids(art)), framesPerTick, originalPadBounds,
                Map.copyOf(movingAnchors), Map.copyOf(staticCranks), Map.copyOf(crankParts), crankArt, crankAudio,
                Map.copyOf(dryMotion), Map.copyOf(swingGlints), Map.copyOf(swingTargets), caveWallPart,
                Map.copyOf(bridgeParts));
    }

    static Matrix4d instanceMatrix(Matrix4dc sourceToWorld, Rac1LevelArt.Transform m) {
        return new Matrix4d(sourceToWorld).mul(new Matrix4d(
                m.xx(), m.yx(), m.zx(), 0, m.xy(), m.yy(), m.zy(), 0, m.xz(), m.yz(), m.zz(), 0,
                m.x(), m.y(), m.z(), 1));
    }

    static List<Instance> exteriorInstances(Rac1LevelArt art) {
        return exteriorInstances(art, NovalisLevelDisplay.PRESENTATION.hooks());
    }

    static List<Instance> exteriorInstances(Rac1LevelArt art, Rac1LevelPresentation.Hooks hooks) {
        return art.instances().stream()
                .filter(hooks::includes)
                .sorted(Comparator.comparing((Instance i) -> i.key().kind()).thenComparingInt(Instance::id)).toList();
    }

    private static Part addPart(List<Part> parts, Bounds source, Matrix4dc sourceToWorld,
                                int visibilityBit, double drawDistance, @Nullable SwingshotTarget versaTarget) {
        if (parts.size() >= PART_LIMIT) {
            throw new IllegalArgumentException("Too many level draw bounds.");
        }
        var part = new Part(parts.size(), worldBounds(source, sourceToWorld), visibilityBit, drawDistance, versaTarget);
        parts.add(part);
        return part;
    }

    static AABB worldBounds(Bounds source, Matrix4dc sourceToWorld) {
        var min = new Vector3d();
        var max = new Vector3d();
        sourceToWorld.transformAab(source.minX(), source.minY(), source.minZ(),
                source.maxX(), source.maxY(), source.maxZ(), min, max);
        return new AABB(min.x, min.y, min.z, max.x, max.y, max.z).inflate(0.001);
    }

    private static long append(Mesh mesh, Matrix4dc localToWorld, Vec3 origin, List<Integer> palette,
                               Part part, long bytes, Map<Material, PageBuilder> packing) throws InterruptedException {
        return append(mesh, localToWorld, origin, palette, part, 0, bytes, packing);
    }

    private static long append(Mesh mesh, Matrix4dc localToWorld, Vec3 origin, List<Integer> palette,
                               Part part, int dryFrame, long bytes, Map<Material, PageBuilder> packing)
            throws InterruptedException {
        var linear = new Matrix3d(localToWorld);
        if (linear.determinant() == 0) {
            throw new IllegalArgumentException("Noninvertible level scenery placement.");
        }
        var normalMatrix = linear.invert().transpose();
        var point = new Vector3d();
        var normal = new Vector3d();
        int faces = 0;
        for (var face : mesh.faces()) {
            if ((faces++ & 255) == 0 && Thread.interrupted()) {
                throw new InterruptedException("Level preparation cancelled.");
            }
            var target = packing.computeIfAbsent(face.material(), PageBuilder::new);
            target.beginFace(part, mesh.vertices().size(), dryFrame);
            int before = target.bytes();
            target.index(face.a(), mesh, localToWorld, normalMatrix, origin, palette, point, normal);
            target.index(face.b(), mesh, localToWorld, normalMatrix, origin, palette, point, normal);
            target.index(face.c(), mesh, localToWorld, normalMatrix, origin, palette, point, normal);
            bytes += target.bytes() - before;
            if (bytes > GEOMETRY_LIMIT) {
                throw new IllegalArgumentException("Novalis vertices exceed the visit limit.");
            }
        }
        return bytes;
    }

    private static void put(ByteBuffer bytes, Vertex v, Matrix4dc xform, Matrix3d normals, Vec3 origin,
                            List<Integer> palette, Vector3d point, Vector3d normal) {
        xform.transformPosition(point.set(v.x(), v.y(), v.z()));
        normals.transform(normal.set(v.nx(), v.ny(), v.nz()));
        if (normal.lengthSquared() > 0) {
            normal.normalize();
        }
        int argb = v.lightSlot() < 0 ? v.argb() : palette.get(v.lightSlot());
        bytes.putFloat((float) (point.x - origin.x)).putFloat((float) (point.y - origin.y))
                .putFloat((float) (point.z - origin.z));
        bytes.putFloat(v.u()).putFloat(v.v());
        bytes.put((byte) (argb >>> 16)).put((byte) (argb >>> 8)).put((byte) argb).put((byte) (argb >>> 24));
        bytes.put((byte) Math.round(normal.x * 127)).put((byte) Math.round(normal.y * 127))
                .put((byte) Math.round(normal.z * 127)).put((byte) 0);
    }

    private static final class PageBuilder {
        private final Material material;
        private final List<Page> pages = new ArrayList<>();
        private final List<Span> spans = new ArrayList<>();
        private ByteBuffer vertices = buffer(4096);
        private ByteBuffer indices = buffer(1024);
        private int[] remap = new int[0];
        private Part current;
        private int frame;
        private int start;

        PageBuilder(Material material) {
            this.material = material;
        }

        int bytes() {
            return vertices.position() + indices.position();
        }

        void beginFace(Part part, int vertexCount, int dryFrame) {
            int vertexLimit = MAX_VERTICES_PER_PAGE * VERTEX_BYTES;
            int indexLimit = MAX_INDICES_PER_PAGE * Short.BYTES;
            if (vertices.position() + 3 * VERTEX_BYTES > vertexLimit
                    || indices.position() + 3 * Short.BYTES > indexLimit) {
                seal();
            }
            if (part != current || frame != dryFrame) {
                finishSpan();
                current = part;
                frame = dryFrame;
                start = indices.position() / Short.BYTES;
                if (remap.length < vertexCount) {
                    remap = new int[vertexCount];
                }
                Arrays.fill(remap, 0, vertexCount, -1);
            }
            vertices = reserve(vertices, 3 * VERTEX_BYTES, vertexLimit);
            indices = reserve(indices, 3 * Short.BYTES, indexLimit);
        }

        void index(int sourceIndex, Mesh mesh, Matrix4dc xform, Matrix3d normals, Vec3 origin,
                   List<Integer> palette, Vector3d point, Vector3d normal) {
            int resident = remap[sourceIndex];
            if (resident < 0) {
                resident = vertices.position() / VERTEX_BYTES;
                remap[sourceIndex] = resident;
                put(vertices, mesh.vertices().get(sourceIndex), xform, normals, origin, palette, point, normal);
            }
            indices.putShort((short) resident);
        }

        List<Page> finish() {
            if (vertices.position() != 0) {
                seal();
            }
            return pages;
        }

        private void finishSpan() {
            if (current != null) {
                spans.add(new Span(current, start, indices.position() / Short.BYTES - start, frame));
            }
        }

        private void seal() {
            finishSpan();
            pages.add(new Page(material, Arrays.copyOf(vertices.array(), vertices.position()),
                    Arrays.copyOf(indices.array(), indices.position()), List.copyOf(spans)));
            spans.clear();
            vertices = buffer(4096);
            indices = buffer(1024);
            current = null;
        }

        private static ByteBuffer reserve(ByteBuffer bytes, int extra, int limit) {
            if (bytes.remaining() >= extra) {
                return bytes;
            }
            return buffer(Math.min(limit, bytes.capacity() * 2)).put(bytes.flip());
        }

        private static ByteBuffer buffer(int capacity) {
            return ByteBuffer.allocate(capacity).order(ByteOrder.nativeOrder());
        }
    }
}
