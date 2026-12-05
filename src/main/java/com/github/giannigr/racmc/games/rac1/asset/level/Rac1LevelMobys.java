package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.*;
import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelDecode.*;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.MobySequenceReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Skeleton;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SkinnedMesh;
import com.github.giannigr.racmc.games.rac1.asset.SwingshotMedia;
import com.github.giannigr.racmc.games.rac1.disc.Rac1ClassEntry;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Draw meshes from the gameplay placement table. World behavior is admitted separately. */
final class Rac1LevelMobys {
    static final int STRIDE = 0x78;
    private Rac1LevelMobys() {}

    static ByteBuffer read(Rac1LevelMedia source, Rac1MediaLease lease, ByteBuffer mapping, Rac1LevelScenery scenery)
            throws AssetFormatException, IOException {
        var profile = source.profile();
        var placements = Rac1MobyPlacement.table(source);
        var versaTargets = AuthoredVersaTargets.forArt(profile.level());
        var bits = new HashMap<Integer, Integer>();
        for (int at = (profile.terrain() + profile.ties()) * 8;
             at < mapping.limit(); at += 8) {
            bits.putIfAbsent(mapping.getInt(at + 4), mapping.getInt(at));
        }
        for (int id = 0; id < profile.mobys(); id++) {
            int at = id * STRIDE;
            int clazz = Rac1MobyPlacement.classId(placements, id);
            var target = versaTargets == null ? null : versaTargets.entryAt(id);
            boolean tower = profile.level() == Rac1ArtLevel.KERWAN && KerwanTowerMedia.matchesArt(id, clazz);
            if (target == null && !tower && !profile.staticMobys().contains(clazz)) continue;
            checkpoint(lease);
            try {
                var key = new ClassKey(SceneryKind.MOBY, clazz);
                var placement = Rac1MobyPlacement.decode(profile.level(), placements, id);
                if (target != null) {
                    validateTargetPlacement(target, placement, placements.getInt(at + 0x0c));
                }
                var mesh = scenery.meshes().get(key);
                if (mesh == null) {
                    var entry = source.coreIndex().mobyClass(clazz);
                    var blob = scenery.blob(entry);
                    var tint = tint(placements, at);
                    if (target != null) {
                        mesh = targetMesh(blob, entry, scenery, tint, target.kind());
                    } else {
                        mesh = profile.level() == Rac1ArtLevel.NOVALIS && NovalisDryMotion.includes(clazz)
                                ? NovalisDryMotion.read(blob, entry, scenery, tint) : mesh(blob, entry, scenery, tint, -1);
                    }
                    scenery.meshes().put(key, mesh);
                }
                float distance = placements.getInt(at + 0x20);
                require(distance >= 0 && distance <= 4096, "invalid moby draw distance");
                int bit = placements.getInt(at + 0x5c) == 0
                        ? bits.getOrDefault(placements.getInt(at + 0x0c), Rac1LevelVisibility.ALWAYS_VISIBLE)
                        : Rac1LevelVisibility.ALWAYS_VISIBLE;
                if (tower) {
                    scenery.addInstance(id, key, Rac1LevelVisibility.ALWAYS_VISIBLE, distance,
                            KerwanTowerMedia.artPose(id, placements, source.gameplay()), mesh, List.of());
                } else {
                    scenery.addInstance(placement.row(), key, bit, distance, placement.sourcePose(), mesh, List.of());
                }
            } catch (AssetFormatException malformed) {
                if (tower) {
                    LogUtils.getLogger().warn("Kerwan preview platform art at row {} unavailable", id, malformed);
                    continue;
                }
                if (target != null) {
                    LogUtils.getLogger().debug("Original {} Versa-Target art at row {} unavailable",
                            profile.level(), id, malformed);
                    continue;
                }
                throw new AssetFormatException("Moby " + id + " (class " + clazz + "): "
                        + malformed.getMessage(), malformed);
            }
        }
        checkpoint(lease);
        return placements;
    }

    static void validateTargetPlacement(AuthoredVersaTargets.Entry target, Rac1MobyPlacement placement, int uid)
            throws AssetFormatException {
        require(placement.row() == target.row() && placement.classId() == target.kind().classId()
                && target.matches(placement.sourcePose())
                && (target.uid().isEmpty() || target.uid().getAsInt() == uid),
                "mismatched authored Versa-Target placement");
    }

    static void validateTargetMesh(SwingshotTarget.Kind kind, Mesh mesh) throws AssetFormatException {
        int triangles = kind == SwingshotTarget.Kind.PULL
                ? SwingshotMedia.PULL_TARGET_TRIANGLES : SwingshotMedia.SWING_TARGET_TRIANGLES;
        require(mesh.faces().size() == triangles
                        && mesh.faces().stream().allMatch(face -> face.material().texture() != null),
                "incomplete authored Versa-Target mesh");
    }

    private static Mesh targetMesh(ByteBuffer blob, Rac1ClassEntry entry, Rac1LevelScenery scenery, Tint tint,
                                   SwingshotTarget.Kind kind) throws AssetFormatException {
        var reader = reader(blob);
        var geometry = reader.readMesh();
        // Both retail classes set their ambient to 0xc0 when activated. Keep the placed light set.
        var activeTint = new Tint(0xc0, 0xc0, 0xc0, tint.set());
        var base = mesh(reader, geometry, entry, scenery, activeTint, geometry.positions(), geometry.normals(), true);
        validateTargetMesh(kind, base);
        if (kind != SwingshotTarget.Kind.PULL) return base;

        try {
            return animatePullTarget(reader, geometry, entry, scenery, activeTint, base);
        } catch (AssetFormatException malformed) {
            LogUtils.getLogger().debug("Original Pull Versa-Target animation unavailable", malformed);
            return base;
        }
    }

    private static Mesh animatePullTarget(MobyClassReader reader, MobyClassReader.Mesh geometry, Rac1ClassEntry entry,
            Rac1LevelScenery scenery, Tint tint, Mesh base) throws AssetFormatException {
        int sequence = reader.sequenceOffset(0);
        require(reader.jointCount() == 1 && sequence > 0, "missing Pull Versa-Target rig or sequence zero");
        var keys = reader.readSequence(sequence);
        float duration = keys.times()[keys.times().length - 1];
        int rate = MobySequenceReader.TICKS_PER_SECOND;
        require(keys.sourceTiming().headerTimes16().length == SwingshotMedia.PULL_TARGET_KEYS
                        && keys.loop() && Math.abs(duration * rate - SwingshotMedia.PULL_TARGET_LOOP_FRAMES) < .001,
                "unexpected Pull Versa-Target sequence zero");
        var samples = new float[SwingshotMedia.PULL_TARGET_LOOP_FRAMES];
        for (int i = 0; i < samples.length; i++) {
            samples[i] = (float) i / rate;
        }
        return animatedMesh(reader, geometry, entry, scenery, tint, base, keys, samples, duration, false);
    }

    static Mesh animatedMesh(MobyClassReader reader, MobyClassReader.Mesh geometry, Rac1ClassEntry entry,
            Rac1LevelScenery scenery, Tint tint, Mesh base, MobySequenceReader.Keys keys, float[] samples,
            float duration, boolean reactive) throws AssetFormatException {
        var skeleton = skeleton(reader);
        var skin = skin(geometry);
        var animation = animation(keys);
        var bounds = base.bounds();
        var poses = new ArrayList<DryPose>(samples.length);
        boolean entityCutout = base.faces().getFirst().material().alpha() == Alpha.ENTITY_CUTOUT;
        for (float seconds : samples) {
            var matrices = Rac1AnimationEvaluator.evaluate(skeleton, animation, seconds, reader.scale());
            float[] positions = new float[geometry.positions().length];
            float[] normals = new float[geometry.normals().length];
            Rac1AnimationEvaluator.pose(skin, matrices, positions, normals);
            var sampled = mesh(reader, geometry, entry, scenery, tint, positions, normals, entityCutout);
            poses.add(new DryPose(seconds, sampled));
            bounds = bounds.union(sampled.bounds());
        }
        return new Mesh(base.vertices(), base.faces(), bounds, new DryMotion(reactive, poses, duration));
    }

    static Mesh mesh(ByteBuffer blob, Rac1ClassEntry entry, Rac1LevelScenery scenery,
                     Tint tint, int poseSequence) throws AssetFormatException {
        var reader = reader(blob);
        var geometry = reader.readMesh();
        float[] positions = geometry.positions();
        float[] normals = geometry.normals();
        if (poseSequence >= 0) {
            positions = new float[positions.length];
            normals = new float[normals.length];
            pose(reader, geometry, poseSequence, positions, normals);
        }
        return mesh(reader, geometry, entry, scenery, tint, positions, normals);
    }

    static MobyClassReader reader(ByteBuffer blob) throws AssetFormatException {
        require(fits(blob, 0, MobyClassReader.HEADER_SIZE), "missing moby class header");
        byte[] raw = new byte[blob.limit()];
        blob.get(0, raw);
        return MobyClassReader.of(raw);
    }

    static Mesh mesh(MobyClassReader reader, MobyClassReader.Mesh geometry, Rac1ClassEntry entry,
            Rac1LevelScenery scenery, Tint tint, float[] positions, float[] normals) throws AssetFormatException {
        return mesh(reader, geometry, entry, scenery, tint, positions, normals, false);
    }

    private static Mesh mesh(MobyClassReader reader, MobyClassReader.Mesh geometry, Rac1ClassEntry entry,
            Rac1LevelScenery scenery, Tint tint, float[] positions, float[] normals, boolean entityCutout)
            throws AssetFormatException {
        var metadata = reader.readMaterialMetadata();
        require(geometry.vertexCount() > 0 && geometry.triangleCount() > 0, "missing moby draw mesh");
        var vertices = new ArrayList<Vertex>(geometry.vertexCount());
        var materials = new HashMap<Integer, Material>();
        require(((tint.r() | tint.g() | tint.b()) & ~255) == 0 && tint.set() <= 15,
                "invalid moby ambient or light set");
        var faces = new ArrayList<Face>(geometry.triangleCount());
        int triangle = 0;
        for (var packet : metadata.packets()) {
            if (packet.metal()) continue;
            for (var state : packet.materials()) {
                int selector = state.textureSelector();
                require(selector >= -1 && selector < entry.textureSlots().length, "invalid moby texture selector");
                var texture = selector < 0 ? null
                        : new TextureKey(TextureTable.MOBY, Byte.toUnsignedInt(entry.textureSlots()[selector]));
                int s = (int) state.clamp();
                int t = (int) (state.clamp() >>> 32);
                require((s == 0 || s == 1) && (t == 0 || t == 1), "unsupported moby sampler");
                var material = entityCutout && texture != null
                        ? scenery.textures().entityCutout(texture)
                        : scenery.textures().material(texture, s == 1, t == 1, (short) state.tex1(), false);
                materials.put(selector, material);
            }
            byte[] factors = packet.normalMultipliers();
            int end = vertices.size() + packet.vertexCount();
            require(end <= geometry.vertexCount(), "moby multiplier stream exceeds vertices");
            for (int i = 0; i < packet.vertexCount(); i++) {
                int v = vertices.size();
                float nx = normals[3 * v], ny = normals[3 * v + 1], nz = normals[3 * v + 2];
                int lit = scenery.lights().scenery(tint.set(), tint.r(), tint.g(), tint.b(), 255,
                        new float[] {nx, ny, nz});
                int color = multiply(lit, factors, i * 4);
                // Match the placed target renderer: texture coverage, with an opaque shaded shell.
                if (entityCutout) color |= 0xff000000;
                vertices.add(new Vertex(positions[3 * v], positions[3 * v + 1], positions[3 * v + 2],
                        geometry.uvs()[2 * v], geometry.uvs()[2 * v + 1],
                        color, nx, ny, nz, -1));
            }
            // MobyClassReader appends faces in packet order, including packets which carry GS state.
            while (triangle < geometry.triangleCount() && geometry.indices()[3 * triangle] < end
                    && geometry.indices()[3 * triangle + 1] < end && geometry.indices()[3 * triangle + 2] < end) {
                Material material = materials.get(geometry.materials()[triangle]);
                require(material != null, "missing moby packet material");
                faces.add(new Face(geometry.indices()[3 * triangle], geometry.indices()[3 * triangle + 1],
                        geometry.indices()[3 * triangle + 2], material));
                triangle++;
            }
        }
        require(vertices.size() == geometry.vertexCount() && faces.size() == geometry.triangleCount(),
                "moby mesh output totals disagree");
        return new Mesh(vertices, faces, bounds(vertices));
    }

    private static void pose(MobyClassReader reader, MobyClassReader.Mesh geometry, int poseSequence,
                             float[] positions, float[] normals) throws AssetFormatException {
        int sequence = reader.sequenceOffset(poseSequence);
        require(sequence > 0, "missing scenery pose");
        var keys = reader.readSequence(sequence);
        require(keys.times().length == 1, "scenery pose must have one key");
        var animation = animation(keys);
        float[] matrices = Rac1AnimationEvaluator.evaluate(skeleton(reader), animation, 0, reader.scale());
        Rac1AnimationEvaluator.pose(skin(geometry), matrices, positions, normals);
    }

    static Rac1Skeleton skeleton(MobyClassReader reader) throws AssetFormatException {
        var rig = reader.readSkeleton();
        return new Rac1Skeleton(rig.inverseBind(), rig.parents(), rig.restTranslations());
    }

    static Rac1Animation animation(MobySequenceReader.Keys keys) {
        return new Rac1Animation("scenery_pose", keys.times(), keys.loop(), keys.rotations(),
                keys.translationKeys(), keys.translationJoints(), keys.translationValues(),
                keys.scaleKeys(), keys.scaleJoints(), keys.scaleValues(), keys.scaleInherited());
    }

    static Rac1SkinnedMesh skin(MobyClassReader.Mesh geometry) {
        return new Rac1SkinnedMesh(geometry.positions(), geometry.normals(), geometry.uvs(), geometry.indices(),
                geometry.materials(), geometry.joints(), geometry.weights());
    }

    private static int multiply(int color, byte[] factors, int at) {
        int result = Math.min(255, (color >>> 24) * Byte.toUnsignedInt(factors[at + 3]) / 128) << 24;
        for (int c = 0; c < 3; c++) {
            int shift = 16 - 8 * c;
            result |= Math.min(255, (color >>> shift & 255) * Byte.toUnsignedInt(factors[at + c]) / 128) << shift;
        }
        return result;
    }

    static Tint tint(ByteBuffer placements, int at) {
        return new Tint(placements.getInt(at + 0x64), placements.getInt(at + 0x68),
                placements.getInt(at + 0x6c), u8(placements, at + 0x70));
    }

    static Transform transform(ByteBuffer data, int at) throws AssetFormatException {
        double scale = data.getFloat(at + 0x1c);
        double x = data.getFloat(at + 0x30), y = data.getFloat(at + 0x34), z = data.getFloat(at + 0x38);
        double ax = data.getFloat(at + 0x3c), ay = data.getFloat(at + 0x40), az = data.getFloat(at + 0x44);
        int flags = data.getInt(at + 0x60);
        require(scale > 0 && scale <= 16 && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Double.isFinite(ax) && Double.isFinite(ay) && Double.isFinite(az) && (flags & 0x100) == 0,
                "unsupported moby placement transform");
        double rowY = (flags & 0x8000) == 0 ? scale : -scale;
        return affine(x, y, z, ax, ay, az, scale, rowY);
    }

    static Transform affine(double x, double y, double z, double ax, double ay, double az,
                            double scale, double rowY) {
        double cx = Math.cos(ax), sx = Math.sin(ax), cy = Math.cos(ay), sy = Math.sin(ay);
        double cz = Math.cos(az), sz = Math.sin(az);
        return new Transform(scale * cz * cy, scale * (cz * sy * sx - sz * cx),
                scale * (cz * sy * cx + sz * sx), x, rowY * sz * cy, rowY * (sz * sy * sx + cz * cx),
                rowY * (sz * sy * cx - cz * sx), y, -scale * sy, scale * cy * sx, scale * cy * cx, z);
    }

    record Tint(int r, int g, int b, int set) {}
}
