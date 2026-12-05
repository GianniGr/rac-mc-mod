package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.jetbrains.annotations.Nullable;
import org.joml.Intersectiond;
import org.joml.Vector3d;

/** Server-side receiver for weapon adapters with an already accepted explosive impact or blast. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class Rac1ExplosiveHits {
    private static final Map<ServerLevel, List<Receiver>> RECEIVERS = new IdentityHashMap<>();

    private Rac1ExplosiveHits() {}

    public record Geometry(TriangleMesh baked, TriangleMesh intact, AABB bounds) {
        public static Geometry prepare(TriangleMesh baked, List<TriangleMesh.Triangle> faces) {
            Vec3 first = faces.getFirst().a();
            var bounds = new AABB(first, first);
            for (var face : faces) {
                for (Vec3 point : List.of(face.a(), face.b(), face.c())) {
                    bounds = bounds.minmax(new AABB(point, point));
                }
            }
            return new Geometry(baked, baked.withAdditionalTriangles(faces), bounds);
        }

        public boolean owns(TriangleMesh.RayHit hit) {
            return hit.triangleId() >= baked.size() && hit.triangleId() < intact.size();
        }

        /** The bounds only select candidate faces; the ordered ray has to reach an actual receiver face. */
        @Nullable Exposure exposed(Vec3 origin, Vec3 sightOrigin, double radius,
                                   Function<Vec3, TriangleMesh.RayHit> trace) {
            var area = new AABB(origin, origin).inflate(radius);
            if (!bounds.intersects(area.inflate(1e-6))) return null;
            var nearest = new Vector3d();
            for (int id : intact.nearby(area).triangleIds()) {
                if (id < baked.size()) continue;
                var face = intact.triangle(id);
                var a = face.a();
                var b = face.b();
                var c = face.c();
                Intersectiond.findClosestPointOnTriangle(a.x, a.y, a.z, b.x, b.y, b.z,
                        c.x, c.y, c.z, origin.x, origin.y, origin.z, nearest);
                var point = new Vec3(nearest.x, nearest.y, nearest.z);
                if (point.distanceToSqr(origin) > radius * radius) continue;
                var direction = point.subtract(sightOrigin).normalize();
                // Include endpoint hits even when the closest-point computation rounds onto an edge.
                var endpoint = point.add(direction.scale(1e-6));
                var hit = trace.apply(endpoint);
                if (hit != null && owns(hit) && hit.point().distanceToSqr(origin) <= radius * radius) {
                    return new Exposure(endpoint, hit);
                }
            }
            return null;
        }
    }

    record Exposure(Vec3 endpoint, TriangleMesh.RayHit hit) {
        boolean stillExposed(Function<Vec3, TriangleMesh.RayHit> ray) {
            return hit.equals(ray.apply(endpoint));
        }
    }

    private record Receiver(Geometry geometry, BooleanSupplier intact, Runnable retire) {
        boolean available(ServerLevel level) {
            return intact.getAsBoolean() && Rac1AuthoredObjects.loadedArea(level, geometry.bounds());
        }
    }

    private record Target(Receiver receiver, Exposure exposure) {}

    /**
     * Bind imported faces before play. The ordered level mesh must preserve their appended IDs;
     * intact/retire are the importer's own incarnation, persistence and presentation callbacks.
     */
    public static void bind(ServerLevel level, Geometry geometry, BooleanSupplier intact, Runnable retire) {
        var bound = new ArrayList<>(RECEIVERS.getOrDefault(level, List.of()));
        bound.add(new Receiver(geometry, intact, retire));
        RECEIVERS.put(level, List.copyOf(bound));
    }

    @SubscribeEvent
    private static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) RECEIVERS.remove(level);
    }

    /** A terminal explosive impact whose own weapon has already selected the ordered contact. */
    public static void impact(ServerLevel level, DamageSource source, Entity rayActor, Vec3 from, Vec3 to,
                              TriangleRays.MeshHit expected, BooleanSupplier current) {
        var owner = owner(level, source);
        if (owner == null || !current.getAsBoolean()) return;
        for (var receiver : RECEIVERS.getOrDefault(level, List.of())) {
            if (receiver.geometry().owns(expected.triangle()) && receiver.available(level)
                    && RangedCrateHits.sameHit(expected, trace(level, rayActor, from, to))) {
                retire(level, owner, receiver, expected.triangle(), current);
                return;
            }
        }
    }

    public static @Nullable BlastContact captureBlast(ServerLevel level, DamageSource source, Vec3 origin,
                                                       Vec3 sightOrigin, double radius) {
        return captureBlast(level, source, origin, sightOrigin, radius, point -> true);
    }

    /** Capture exposure before damage or crate callbacks; neither can retroactively expose a receiver. */
    public static @Nullable BlastContact captureBlast(ServerLevel level, DamageSource source, Vec3 origin,
                                                       Vec3 sightOrigin, double radius, Predicate<Vec3> clear) {
        if (owner(level, source) == null) return null;
        Function<Vec3, TriangleMesh.RayHit> ray = end -> {
            if (trace(level, source.getDirectEntity(), sightOrigin, end) instanceof TriangleRays.MeshHit mesh
                    && clear.test(mesh.getLocation())) return mesh.triangle();
            return null;
        };
        var targets = new ArrayList<Target>();
        for (var receiver : RECEIVERS.get(level)) {
            if (!receiver.available(level)) continue;
            var exposure = receiver.geometry().exposed(origin, sightOrigin, radius, ray);
            if (exposure != null) targets.add(new Target(receiver, exposure));
        }
        return targets.isEmpty() ? null : new BlastContact(level, source, targets, ray);
    }

    public static final class BlastContact {
        private final ServerLevel level;
        private final DamageSource source;
        private final List<Target> targets;
        private final Function<Vec3, TriangleMesh.RayHit> ray;

        private BlastContact(ServerLevel level, DamageSource source, List<Target> targets,
                             Function<Vec3, TriangleMesh.RayHit> ray) {
            this.level = level;
            this.source = source;
            this.targets = targets;
            this.ray = ray;
        }

        public void commit(BooleanSupplier current) {
            var owner = owner(level, source);
            if (owner == null || !current.getAsBoolean()) return;
            for (var target : targets) {
                if (target.receiver().available(level) && target.exposure().stillExposed(ray)) {
                    retire(level, owner, target.receiver(), target.exposure().hit(), current);
                }
            }
        }
    }

    private static @Nullable ServerPlayer owner(ServerLevel level, DamageSource source) {
        if (!level.getServer().isSameThread() || !RECEIVERS.containsKey(level) || !source.is(DamageTypeTags.IS_EXPLOSION)
                || !(source.getEntity() instanceof ServerPlayer player) || !RangedCrateHits.activeOwner(player, level)
                || source.getDirectEntity() == null || source.getDirectEntity().level() != level
                || source.getDirectEntity().isRemoved()) return null;
        return player;
    }

    private static @Nullable HitResult trace(ServerLevel level, Entity actor, Vec3 from, Vec3 to) {
        if (!Rac1AuthoredObjects.loadedArea(level, new AABB(from, to))) return null;
        return TriangleRays.clip(level, new ClipContext(from, to, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, actor));
    }

    private static void retire(ServerLevel level, ServerPlayer player, Receiver receiver, TriangleMesh.RayHit hit,
                               BooleanSupplier current) {
        var pos = BlockPos.containing(hit.point());
        if (RangedCrateHits.activeOwner(player, level, pos) && current.getAsBoolean()
                && RECEIVERS.getOrDefault(level, List.of()).contains(receiver) && receiver.available(level)) {
            receiver.retire().run();
        }
    }
}
