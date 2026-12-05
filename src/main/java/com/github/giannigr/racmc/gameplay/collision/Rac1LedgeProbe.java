package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.gameplay.clank.Rac1ClankNativeCollision;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Original Ratchet on-foot probe B. Geometry and predicted feet are in Minecraft block coordinates. */
public final class Rac1LedgeProbe {
    static final double SOURCE_RATE = 60;
    private static final double MIN_TOP_NORMAL = Math.cos(Math.toRadians(20));
    private static final double MIN_FACING = Math.cos(Math.toRadians(65));
    private static final double MIN_HANG_FACING = Math.cos(Math.toRadians(30));
    private static final double EDGE_STEP = .03;
    private static final double RECHECK_STEP = .07;
    private static final double HIT_TIE = 1e-6;

    private Rac1LedgeProbe() {}

    public enum Airborne { INELIGIBLE, JUMPING, FALLING }
    public enum Status { CONTACT, HIT, MISS, UNAVAILABLE, OBSTRUCTED, REJECTED }
    public enum Phase { ADMISSION, GROUND, TOP, TOP_LINE, WALL, EDGE, HANG_SPACE }

    public sealed interface Ground permits Floor, MissingFloor {}

    /** Independent current floor observation beneath the feet, obtained during the sampled step. */
    public record Floor(long sourceStep, long gameTime, Vec3 point, Vec3 normal) implements Ground {}

    public enum MissingFloor implements Ground { LOADED_MISS, UNAVAILABLE }

    /**
     * Source callers supply one actually resolved 60 Hz step with its game tick and facing.
     * The native adapter instead supplies a single observed 20 Hz endpoint displacement and zero
     * gravity to the non-extrapolating probe. It does not divide the move into source observations.
     */
    public record Sample(long sourceStep, long gameTime, Vec3 feet, Vec3 resolvedStep, Vec3 facing,
                         Ground ground, double radius, double gravityStep, Airborne airborne) {
        Pose pose() { return new Pose(sourceStep, gameTime, feet, radius); }
    }

    record Pose(long sourceStep, long gameTime, Vec3 feet, double radius) {}

    public record Surface(TriangleMesh.RayHit hit, int surfaceType) {}

    /** The edge lies between the last physically supported column and the first loaded free column. */
    public record Geometry(Surface top, Surface wall, Vec3 outward, Vec3 lastSupported,
                           Vec3 firstFree, Vec3 hangFeet) {}

    public record Result(Phase phase, Status status, @Nullable Contact contact) {}

    public static final class Contact {
        private final Sample sample;
        private final double scale;
        private final Geometry local;
        private final @Nullable Binding binding;
        private final @Nullable Rac1MovingLedge.Snapshot mover;

        private Contact(Sample sample, double scale, Geometry geometry, @Nullable Binding binding,
                        @Nullable Rac1MovingLedge.Snapshot mover) {
            this(sample, scale, binding, mover,
                    mover == null ? geometry : translated(geometry, mover.stamp().pivot().reverse()));
        }

        private Contact(Sample sample, double scale, @Nullable Binding binding,
                        @Nullable Rac1MovingLedge.Snapshot mover, Geometry local) {
            this.sample = sample;
            this.scale = scale;
            this.local = local;
            this.binding = binding;
            this.mover = mover;
        }

        public Geometry geometry() { return mover == null ? local : translated(local, mover.stamp().pivot()); }
        public double blocksPerUnit() { return scale; }

        @Nullable Rac1MovingLedge.Snapshot mover() { return mover; }

        Contact at(Rac1MovingLedge.Snapshot pose) {
            return new Contact(sample, scale, binding, pose, local);
        }

        private static Geometry translated(Geometry original, Vec3 offset) {
            return new Geometry(translated(original.top(), offset), translated(original.wall(), offset),
                    original.outward(), original.lastSupported().add(offset), original.firstFree().add(offset),
                    original.hangFeet().add(offset));
        }

        private static Surface translated(Surface surface, Vec3 offset) {
            var hit = surface.hit();
            return new Surface(new TriangleMesh.RayHit(hit.triangleId(), hit.fraction(), hit.point().add(offset),
                    hit.normal()), surface.surfaceType());
        }

        boolean matches(Sample current) {
            return sample == current;
        }

        boolean isCurrent(Pose current) {
            return binding == null || binding.isCurrent(current);
        }
    }

    private record Binding(ServerPlayer player, ServerLevel level, NovalisCollisionMedia.Prepared original) {
        boolean isCurrent(Pose pose) {
            return level.getServer().isSameThread() && !player.isRemoved() && player.level() == level
                    && observedNow(player, pose)
                    && NovalisCollisionWorld.activeOriginal(level).orElse(null) == original;
        }
    }

    enum RayMode { CANDIDATE, PHYSICAL }

    record Ray(Status status, @Nullable TriangleMesh.RayHit hit, @Nullable Rac1MovingLedge.Snapshot mover) {
        Ray(Status status, @Nullable TriangleMesh.RayHit hit) {
            this(status, hit, null);
        }

        int type(IntUnaryOperator baked) {
            return mover == null ? baked.applyAsInt(hit.triangleId()) : mover.hull().types().get(hit.triangleId());
        }
        static final Ray MISS = new Ray(Status.MISS, null);
        static final Ray UNAVAILABLE = new Ray(Status.UNAVAILABLE, null);
        static final Ray BLOCKED = new Ray(Status.OBSTRUCTED, null);
    }

    @FunctionalInterface
    interface Lines {
        Ray clip(Vec3 from, Vec3 to, RayMode mode);

        default Lines afterTop(Ray top) {
            return this;
        }
    }

    private record LiveLines(ServerPlayer player, int bakedCount, boolean selectMovingTop,
                             @Nullable Rac1MovingLedge.Snapshot required) implements Lines {
        @Override public Ray clip(Vec3 from, Vec3 to, RayMode mode) {
            return clipLoaded(player, bakedCount, from, to, mode, selectMovingTop, required);
        }

        @Override public Lines afterTop(Ray top) {
            return new LiveLines(player, bakedCount, false, top.mover());
        }
    }

    private record Edge(Status status, @Nullable Vec3 lastSupported, @Nullable Vec3 firstFree) {}

    /** Read-only server candidate. Uses the existing admission and registered level mesh on the game thread. */
    public static Result findBaked(ServerPlayer player, Sample sample) {
        return findLive(player, sample, false, false);
    }

    /** One accepted native move. Probe the actual feet without source-clock extrapolation. */
    static Result findNative(ServerPlayer player, Sample sample, boolean allowMoving) {
        return findLive(player, sample, true, allowMoving);
    }

    private static Result findLive(ServerPlayer player, Sample sample, boolean nativeMove, boolean allowMoving) {
        var level = player.serverLevel();
        if (!level.getServer().isSameThread()) return failure(Phase.ADMISSION, Status.UNAVAILABLE);
        var original = NovalisCollisionWorld.activeOriginal(level).orElse(null);
        if (original == null) return failure(Phase.ADMISSION, Status.UNAVAILABLE);
        var collision = original.collision();
        var body = player.getBoundingBox();
        if (collision.bakedSolidCount() == 0 || !observedNow(player, sample.pose())
                || player.onGround() || player.noPhysics || player.hurtTime > 0) {
            return failure(Phase.ADMISSION, Status.REJECTED);
        }
        // Vanilla's block collision iterator examines adjacent cells for shapes that cross cell bounds.
        if (!loaded(level, body.inflate(1))) return failure(Phase.ADMISSION, Status.UNAVAILABLE);
        var physical = MovingTriangleViews.movement(level, body.inflate(1e-4));
        if (!physical.ready() || physical.mesh() == null) return failure(Phase.ADMISSION, Status.UNAVAILABLE);
        if (!Rac1ClankNativeCollision.compatible(player)
                || TriangleMovement.supported(physical.mesh(), body) || TriangleMovement.supportedByVanilla(player, body)
                || TriangleMovement.supportedByReceiver(player, body)) {
            return failure(Phase.ADMISSION, Status.REJECTED);
        }
        var result = find(sample, collision.blocksPerSourceUnit(), collision.solidSurfaceTypes()::get,
                new LiveLines(player, collision.bakedSolidCount(), allowMoving, null),
                new Binding(player, level, original), nativeMove);
        if (result.contact() == null) return result;
        var hang = body.move(result.contact().geometry().hangFeet().subtract(sample.feet()));
        var space = result.contact().mover() == null ? space(player, hang)
                : Rac1MovingLedge.clearTravel(player, hang, Vec3.ZERO) ? Status.HIT : Status.OBSTRUCTED;
        return space == Status.HIT ? result : failure(Phase.HANG_SPACE, space);
    }

    /** Read actual centre-line ground beneath the sampled feet. An edit or receiver cannot supply original footing. */
    static Ground ground(ServerPlayer player, NovalisCollisionMedia.Prepared original, Vec3 feet, long sourceStep) {
        var collision = original.collision();
        var from = feet.add(0, HIT_TIE, 0);
        var to = feet.add(0, -4 * collision.blocksPerSourceUnit(), 0);
        var floor = clipLoaded(player, collision.bakedSolidCount(), from, to, RayMode.CANDIDATE);
        if (floor.status() == Status.UNAVAILABLE) return MissingFloor.UNAVAILABLE;
        if (floor.status() != Status.HIT || floor.hit().normal().y <= 0
                || !drySurface(collision.solidSurfaceTypes().get(floor.hit().triangleId()))) {
            return MissingFloor.LOADED_MISS;
        }
        return new Floor(sourceStep, player.level().getGameTime(), floor.hit().point(), floor.hit().normal());
    }

    /** Probe C from live hang feet, or from the pinned hang pose after a committed climb has left the wall. */
    static Status recheck(ServerPlayer player, NovalisCollisionMedia.Prepared original, Contact anchor,
                          Pose current, Vec3 feet, Ground floor) {
        if (!anchor.isCurrent(current)) return Status.UNAVAILABLE;
        var collision = original.collision();
        if (floor instanceof Floor hit && (hit.gameTime() != current.gameTime() || hit.sourceStep() != current.sourceStep())) {
            return Status.REJECTED;
        }
        var result = recheck(anchor, feet, current.radius(), floor, collision.solidSurfaceTypes()::get,
                 lines(player, collision.bakedSolidCount(), anchor));
        if (result != Status.HIT) return result;
        var hang = player.getBoundingBox().move(anchor.geometry().hangFeet().subtract(current.feet()));
        if (anchor.mover() != null) {
            return Rac1MovingLedge.clearTravel(player, hang, Vec3.ZERO) ? Status.HIT : Status.OBSTRUCTED;
        }
        return space(player, hang);
    }

    static Status recheck(Contact anchor, Vec3 feet, double radius, Ground ground,
                          IntUnaryOperator surfaceType, Lines lines) {
        Floor floor = ground instanceof Floor hit ? hit : null;
        if (anchor.mover() == null) {
            if (floor == null) return ground == MissingFloor.UNAVAILABLE ? Status.UNAVAILABLE : Status.MISS;
            if (!underfoot(floor, feet)) return Status.REJECTED;
        }
        double scale = anchor.blocksPerUnit();
        var geometry = anchor.geometry();
        // The hang controller faces the wall; looking around does not transfer the held edge.
        var facing = geometry.outward().reverse();
        var top = topAhead(lines, feet, facing, radius, scale, surfaceType);
        if (top.status() != Status.HIT) return top.status();
        var point = top.hit().point();
        if (point.y - feet.y > 1.65 * scale || anchor.mover() == null && point.y - floor.point().y < 1.8 * scale
                || Math.abs(point.y - geometry.top().hit().point().y) > RECHECK_STEP * scale) return Status.REJECTED;
        var above = point.add(0, .05 * scale, 0);
        var clearance = lines.clip(atHeight(feet, above.y), above, RayMode.PHYSICAL);
        if (clearance.status() != Status.MISS) return obstruction(clearance);
        var wall = wallBelow(lines, feet, point, radius, scale);
        if (wall.status() != Status.HIT) return wall.status();
        if (!drySurface(wall.type(surfaceType))) return Status.REJECTED;
        var outward = horizontal(wall.hit().normal());
        var wallOffset = wall.hit().point().subtract(geometry.wall().hit().point());
        if (outward.dot(geometry.outward()) < MIN_HANG_FACING
                || Math.abs(wallOffset.dot(geometry.outward())) > RECHECK_STEP * scale) return Status.REJECTED;
        var edge = scanEdge(lines, point, outward, scale, RECHECK_STEP, top.mover(), surfaceType);
        if (edge.status() != Status.HIT) return edge.status();
        var offset = edge.firstFree().subtract(geometry.firstFree());
        if (Math.abs(offset.dot(geometry.outward())) > (RECHECK_STEP + EDGE_STEP) * scale
                || offset.horizontalDistance() > radius) return Status.REJECTED;
        // The coarser C scan can step over a live edit exactly in the original bracket.
        var supported = edgeColumn(lines, geometry.lastSupported(), scale);
        if (supported.status() != Status.HIT) return supported.status();
        if (!sameMover(anchor.mover(), supported.mover()) || anchor.mover() != null && !eligibleTop(supported, surfaceType)) {
            return Status.OBSTRUCTED;
        }
        var free = edgeColumn(lines, geometry.firstFree(), scale);
        return free.status() == Status.MISS ? Status.HIT : obstruction(free);
    }

    /**
     * Read-only B-style check along an already verified grip. The lookahead is broken into edge
     * samples to require connected top, wall and lip; the body must also clear the whole sweep.
     */
    static @Nullable Contact reprobeLateral(ServerPlayer player, NovalisCollisionMedia.Prepared original, Contact anchor,
                                           Pose current, Vec3 offset) {
        if (!anchor.isCurrent(current) || !TriangleMovement.reaches(current.feet(), anchor.geometry().hangFeet())
                || !lateralSegment(anchor, offset, Rac1LedgeShimmy.LOOK_AHEAD)) return null;
        var collision = original.collision();
        var mover = anchor.mover();
        var mesh = mover == null ? collision.mesh() : mover.hull().mesh();
        if (!(mover == null ? clearTravel(player, player.getBoundingBox(), offset)
                : Rac1MovingLedge.clearTravel(player, player.getBoundingBox(), offset))) return null;
        int samples = Math.max(1, (int) Math.ceil(offset.length() / (EDGE_STEP * anchor.blocksPerUnit())));
        Vec3 step = offset.scale(1.0 / samples);
        Contact renewed = anchor;
        for (int i = 0; i < samples; i++) {
            var feet = renewed.geometry().hangFeet().add(step);
            var ground = mover == null ? ground(player, original, feet, current.sourceStep()) : MissingFloor.LOADED_MISS;
            var floor = ground instanceof Floor hit ? hit : null;
            if (mover == null && (floor == null || floor.sourceStep() != current.sourceStep()
                    || floor.gameTime() != current.gameTime())) return null;
            renewed = reprobeLateral(renewed, step, current.radius(), floor, mesh, collision.solidSurfaceTypes()::get,
                    lines(player, collision.bakedSolidCount(), anchor));
            if (renewed == null) return null;
        }
        return renewed;
    }

    static @Nullable Contact reprobeLateral(Contact anchor, Vec3 offset, double radius, @Nullable Floor floor,
                                           TriangleMesh mesh, IntUnaryOperator surfaceType, Lines lines) {
        if (!lateralSegment(anchor, offset, EDGE_STEP)) return null;
        var geometry = anchor.geometry();
        double scale = anchor.blocksPerUnit();
        var feet = geometry.hangFeet().add(offset);
        if (floor == null ? anchor.mover() == null : !underfoot(floor, feet)) return null;
        var expectedTop = geometry.top().hit().point().add(offset);
        var top = lines.clip(expectedTop.add(0, RECHECK_STEP * scale, 0), expectedTop.add(0, -RECHECK_STEP * scale, 0),
                RayMode.CANDIDATE);
        if (top.status() != Status.HIT || !TriangleMovement.reaches(top.hit().point(), expectedTop)
                 || !eligibleTop(top, surfaceType) || !followsSurface(mesh, geometry.top().hit(), top.hit(), anchor.mover())
                || floor != null && expectedTop.y - floor.point().y < 1.8 * scale) return null;
        var above = expectedTop.add(0, .05 * scale, 0);
        if (lines.clip(atHeight(feet, above.y), above, RayMode.PHYSICAL).status() != Status.MISS) return null;

        var wall = wallBelow(lines, feet, expectedTop, radius, scale);
        if (wall.status() != Status.HIT || !followsSurface(mesh, geometry.wall().hit(), wall.hit(), anchor.mover())
                || !drySurface(wall.type(surfaceType))
                || horizontal(wall.hit().normal()).dot(geometry.outward()) < MIN_HANG_FACING) return null;
        var wallDrift = wall.hit().point().subtract(geometry.wall().hit().point().add(offset));
        // The approach ray may have struck obliquely. Rebase at the held feet on the same wall
        // before requiring the wall contact to translate with each subsequent lateral step.
        if (offset.equals(Vec3.ZERO)) {
            if (Math.abs(wallDrift.dot(geometry.outward())) > HIT_TIE || Math.abs(wallDrift.y) > HIT_TIE
                    || wallDrift.horizontalDistance() > radius) return null;
        } else if (!TriangleMovement.reaches(wallDrift, Vec3.ZERO)) {
            return null;
        }
        var supported = geometry.lastSupported().add(offset);
        var free = geometry.firstFree().add(offset);
        var oldLip = edgeColumn(lines, geometry.lastSupported(), scale);
        var lip = edgeColumn(lines, supported, scale);
        if (oldLip.status() != Status.HIT || lip.status() != Status.HIT || lip.hit().point().y < expectedTop.y - HIT_TIE
                || !(anchor.mover() == null ? drySurface(lip.type(surfaceType)) : eligibleTop(lip, surfaceType))
                || !followsSurface(mesh, oldLip.hit(), lip.hit(), anchor.mover())
                || !TriangleMovement.reaches(lip.hit().point(), oldLip.hit().point().add(offset))
                || edgeColumn(lines, free, scale).status() != Status.MISS) return null;
        return new Contact(anchor.sample, scale, new Geometry(
                new Surface(top.hit(), top.type(surfaceType)), new Surface(wall.hit(), wall.type(surfaceType)),
                geometry.outward(), supported, free, feet), anchor.binding, anchor.mover());
    }

    private static boolean followsSurface(TriangleMesh mesh, TriangleMesh.RayHit from, TriangleMesh.RayHit to,
                                          @Nullable Rac1MovingLedge.Snapshot mover) {
        if (mover == null) return mesh.followsSurface(from, to);
        var offset = mover.stamp().pivot().reverse();
        return mesh.followsSurface(new TriangleMesh.RayHit(from.triangleId(), from.fraction(), from.point().add(offset), from.normal()),
                new TriangleMesh.RayHit(to.triangleId(), to.fraction(), to.point().add(offset), to.normal()));
    }

    private static boolean lateralSegment(Contact anchor, Vec3 offset, double limit) {
        double length = offset.length();
        return length <= limit * anchor.blocksPerUnit() + HIT_TIE
                && Math.abs(offset.y) <= HIT_TIE && Math.abs(offset.dot(anchor.geometry().outward())) <= HIT_TIE;
    }

    private static boolean drySurface(int type) {
        int surface = type & 31;
        return surface != 0 && surface != 3; // Water and original quicksand, including 0x83.
    }

    /** A local centre-foot landing on the same baked top, independently of the climb sweep. */
    static @Nullable Vec3 landing(ServerPlayer player, NovalisCollisionMedia.Prepared original, Contact anchor) {
        var collision = original.collision();
        var geometry = anchor.geometry();
        double scale = anchor.blocksPerUnit();
        var centre = geometry.lastSupported().subtract(geometry.outward().scale(.10 * scale));
        var ray = lines(player, collision.bakedSolidCount(), anchor).clip(
                centre.add(0, .07 * scale, 0), centre.add(0, -.07 * scale, 0), RayMode.CANDIDATE);
        if (ray.status() != Status.HIT || !eligibleTop(ray, collision.solidSurfaceTypes()::get)) return null;
        var floor = ray.hit().point();
        var body = player.getBoundingBox().move(floor.subtract(player.position()));
        var mover = anchor.mover();
        if (mover != null) {
            return followsSurface(mover.hull().mesh(), geometry.top().hit(), ray.hit(), mover)
                    && Rac1MovingLedge.clearTravel(player, body, Vec3.ZERO)
                    && !TriangleMovement.supported(collision.mesh(), body)
                    && !TriangleMovement.supportedByVanilla(player, body)
                    && !TriangleMovement.supportedByReceiver(player, body)
                    && Rac1MovingLedge.supported(mover, body) ? floor : null;
        }
        return space(player, body) == Status.HIT && TriangleMovement.supported(collision.mesh(), body)
                ? floor : null;
    }

    static Status space(ServerPlayer player, AABB bounds) {
        if (!loaded(player.serverLevel(), bounds.inflate(1))) return Status.UNAVAILABLE;
        var collision = MovingTriangleViews.movement(player.level(), bounds.inflate(1e-4));
        if (!collision.ready() || collision.mesh() == null) return Status.UNAVAILABLE;
        var moving = WaterworksStones.nativeTops(player.level(), bounds);
        return clearBody(player, collision.mesh(), moving, bounds) ? Status.HIT : Status.OBSTRUCTED;
    }

    private static boolean clearBody(Player player, TriangleMesh mesh, List<TriangleMesh.Placed> moving, AABB bounds) {
        return !mesh.overlaps(bounds) && player.level().noCollision(player, bounds)
                && !player.level().containsAnyLiquid(bounds.deflate(HIT_TIE))
                && moving.stream().noneMatch(top -> top.overlaps(bounds))
                && NovalisMechanismCollision.pieces(player.level(), bounds).stream().noneMatch(piece -> piece.overlaps(bounds));
    }

    /** Same live body/path gate for authoritative steps and playback of accepted endpoints. */
    public static boolean clearTravel(Player player, AABB start, Vec3 request) {
        var level = player.level();
        var route = start.expandTowards(request);
        if (!loaded(level, route.inflate(1, 1 + player.maxUpStep(), 1))
                || !level.getWorldBorder().isWithinBounds(route)) return false;
        var collision = MovingTriangleViews.movement(level, route.inflate(1e-4));
        var mesh = collision.mesh();
        if (!collision.ready() || mesh == null) return false;
        var moving = WaterworksStones.nativeTops(level, route);
        if (!clearBody(player, mesh, moving, start)) return false;
        if (request.equals(Vec3.ZERO)) return true;
        if (!clearBody(player, mesh, moving, start.move(request)) || level.containsAnyLiquid(route.deflate(HIT_TIE))) {
            return false;
        }
        var shapes = new ArrayList<>(level.getEntityCollisions(player, route));
        level.getBlockCollisions(player, route).forEach(shapes::add);
        var pieces = NovalisMechanismCollision.pieces(level, route);
        return TriangleMovement.reaches(TriangleMovement.resolve(mesh, pieces, moving, start, request, shapes, false, 0)
                .displacement(), request);
    }

    private static boolean observedNow(ServerPlayer player, Pose pose) {
        return pose.gameTime() == player.level().getGameTime() && player.position().equals(pose.feet());
    }

    private static Ray clipLoaded(ServerPlayer player, int bakedCount,
                                  Vec3 from, Vec3 to, RayMode mode) {
        return clipLoaded(player, bakedCount, from, to, mode, false, null);
    }

    private static Lines lines(ServerPlayer player, int bakedCount, Contact anchor) {
        return (from, to, mode) -> clipLoaded(player, bakedCount, from, to, mode, false, anchor.mover());
    }

    private static Ray clipLoaded(ServerPlayer player, int bakedCount, Vec3 from, Vec3 to, RayMode mode,
                                  boolean allowMoving, @Nullable Rac1MovingLedge.Snapshot required) {
        var level = player.serverLevel();
        var bounds = new AABB(from, to);
        if (!loaded(level, bounds)) return Ray.UNAVAILABLE;
        var mesh = LevelTriangleMeshes.get(level).orElse(null);
        if (mesh == null) return Ray.UNAVAILABLE;
        var area = bounds.inflate(HIT_TIE);
        var ray = clipMesh(mesh, bakedCount, from, to, mode);
        // Negotiation only adds a candidate. If no mover wins, keep the exact baked ray and
        // its original obstruction order, including for unavailable or nonadmitted movers.
        if (allowMoving || required != null) {
            var selected = clipMoving(level, area, from, to, mode,
                    clipMesh(mesh, bakedCount, from, to, RayMode.PHYSICAL), required);
            if (required != null || selected.mover() != null) ray = selected;
        }
        boolean movingProbe = required != null || ray.mover() != null;
        if (movingProbe && !Rac1MovingLedge.covered(level, area)) return Ray.UNAVAILABLE;
        if (movingProbe && ray.status() != Status.HIT && ray.status() != Status.MISS) return ray;
        double length = from.distanceTo(to);
        double distance = ray.hit() == null ? length : ray.hit().fraction() * length;
        var nativeHit = TriangleRays.clipLoadedBlocks(level, new ClipContext(
                from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (!TriangleRays.misses(nativeHit) && from.distanceTo(nativeHit.getLocation()) <= distance + HIT_TIE) {
            return Ray.BLOCKED;
        }
        for (var receiver : NovalisMechanismCollision.pieces(level, area)) {
            if (receiver.clip(from, to) * length <= distance + HIT_TIE) return Ray.BLOCKED;
        }
        for (var top : WaterworksStones.nativeTops(level, area)) {
            var hit = top.mesh().clip(from.subtract(top.origin()), to.subtract(top.origin())).orElse(null);
            if (hit != null && hit.fraction() * length <= distance + HIT_TIE) return Ray.BLOCKED;
        }
        if (!movingProbe) {
            for (var surface : MovingTriangleViews.candidates(level, area)) {
                if (surface.mesh() == null) return Ray.UNAVAILABLE;
                var hit = surface.mesh().clip(from, to).orElse(null);
                if (hit != null && hit.fraction() * length <= distance + HIT_TIE) return Ray.BLOCKED;
            }
        }
        for (var shape : level.getEntityCollisions(player, area)) {
            var hit = shape.clip(from, to, BlockPos.ZERO);
            if (hit != null && from.distanceTo(hit.getLocation()) <= distance + HIT_TIE) return Ray.BLOCKED;
        }
        if (movingProbe) {
            for (var actor : level.getEntities(player, area, Rac1MovingLedge::occupies)) {
                var box = actor.getBoundingBox();
                if (box.contains(from) || box.clip(from, to)
                        .filter(hit -> from.distanceTo(hit) <= distance + HIT_TIE).isPresent()) return Ray.BLOCKED;
            }
        }
        return ray;
    }

    /** A two-sided world obstruction wins ties; only the selected hull can supply a typed face. */
    private static Ray clipMoving(ServerLevel level, AABB area, Vec3 from, Vec3 to, RayMode mode, Ray baked,
                                  @Nullable Rac1MovingLedge.Snapshot required) {
        double length = from.distanceTo(to);
        double obstruction = baked.hit() == null ? Double.POSITIVE_INFINITY : baked.hit().fraction();
        var ray = Ray.MISS;
        for (var surface : MovingTriangleViews.candidates(level, area)) {
            if (surface.mesh() == null) return Ray.UNAVAILABLE;
            var hit = surface.mesh().clip(from, to).orElse(null);
            if (hit == null) continue;
            var mover = surface.ledge();
            if (mover == null || !sameMover(mover, MovingTriangleViews.ledge(level, mover.stamp().key()))
                    || mover.postTick() != level.getGameTime() || required != null && !sameMover(required, mover)) {
                obstruction = Math.min(obstruction, hit.fraction());
                continue;
            }
            var pivot = mover.stamp().pivot();
            var local = mover.hull().mesh().clipFaces(from.subtract(pivot), to.subtract(pivot), 0,
                    mover.hull().mesh().size(), mode == RayMode.CANDIDATE).orElse(null);
            // Fractions are along the same ray; HIT_TIE is a distance in blocks.
            if (local == null || Math.abs(local.fraction() - hit.fraction()) * length > HIT_TIE) {
                obstruction = Math.min(obstruction, hit.fraction());
                continue;
            }
            if (ray.hit() != null && Math.abs(local.fraction() - ray.hit().fraction()) * length <= HIT_TIE) {
                obstruction = Math.min(obstruction, local.fraction());
            } else if (ray.hit() == null || local.fraction() < ray.hit().fraction()) {
                ray = new Ray(Status.HIT, new TriangleMesh.RayHit(local.triangleId(), local.fraction(),
                        local.point().add(pivot), local.normal()), mover);
            }
        }
        return obstruction < Double.POSITIVE_INFINITY
                && (ray.hit() == null || (obstruction - ray.hit().fraction()) * length <= HIT_TIE) ? Ray.BLOCKED : ray;
    }

    static Ray clipMesh(TriangleMesh mesh, int bakedCount, Vec3 from, Vec3 to, RayMode mode) {
        var baked = mesh.clipFaces(from, to, 0, bakedCount, mode == RayMode.CANDIDATE).orElse(null);
        if (bakedCount < mesh.size()) {
            var appended = mesh.clipFaces(from, to, bakedCount, mesh.size(), false).orElse(null);
            if (appended != null && (baked == null
                    || (appended.fraction() - baked.fraction()) * from.distanceTo(to) <= HIT_TIE)) {
                return new Ray(Status.OBSTRUCTED, appended);
            }
        }
        return baked == null ? Ray.MISS : new Ray(Status.HIT, baked);
    }

    static boolean loaded(Level level, AABB bounds) {
        var chunks = NovalisTerrainSupport.requiredChunks(bounds.inflate(HIT_TIE));
        return !chunks.isEmpty() && chunks.stream().allMatch(chunk -> level.getChunkForCollisions(chunk.x, chunk.z) != null);
    }

    static Result find(Sample sample, double scale, IntUnaryOperator surfaceType, Lines lines) {
        return find(sample, scale, surfaceType, lines, null, false);
    }

    static Result findNative(Sample sample, double scale, IntUnaryOperator surfaceType, Lines lines) {
        return find(sample, scale, surfaceType, lines, null, true);
    }

    /** Same vertical speed limit expressed per source step or per accepted Minecraft tick. */
    public static boolean slowEnoughToCatch(double rise, double scale, int sourceSteps) {
        return rise < 3.5 * scale * sourceSteps / SOURCE_RATE;
    }

    private static Result find(Sample sample, double scale, IntUnaryOperator surfaceType,
                                Lines lines, @Nullable Binding binding, boolean nativeMove) {
        if (!validMovement(sample) || sample.airborne() == null || sample.airborne() == Airborne.INELIGIBLE
                || nativeMove && sample.resolvedStep().equals(Vec3.ZERO)
                || !slowEnoughToCatch(sample.resolvedStep().y, scale, nativeMove ? 3 : 1)) {
            return failure(Phase.ADMISSION, Status.REJECTED);
        }
        if (!(sample.ground() instanceof Floor floor)) {
            return failure(Phase.GROUND, sample.ground() == MissingFloor.LOADED_MISS ? Status.MISS : Status.UNAVAILABLE);
        }
        if (floor.sourceStep() != sample.sourceStep() || floor.gameTime() != sample.gameTime()
                || !underfoot(floor, sample.feet())) {
            return failure(Phase.GROUND, Status.REJECTED);
        }
        Vec3 facing = horizontal(sample.facing());
        Vec3 feet = sample.feet();
        Vec3 predicted = nativeMove ? feet : feet.add(sample.resolvedStep().scale(2)).add(0, -3 * sample.gravityStep(), 0);
        var top = topAhead(lines, predicted, facing, sample.radius(), scale, surfaceType);
        if (top.status() != Status.HIT) return failure(Phase.TOP, top.status());
        lines = lines.afterTop(top);
        var topHit = top.hit();
        if (topHit.point().y - feet.y > 1.65 * scale || topHit.point().y - floor.point().y < 1.8 * scale) {
            return failure(Phase.GROUND, Status.REJECTED);
        }
        var above = topHit.point().add(0, .05 * scale, 0);
        var clear = lines.clip(atHeight(feet, above.y), above, RayMode.PHYSICAL);
        if (clear.status() != Status.MISS) return failure(Phase.TOP_LINE, obstruction(clear));

        var wall = wallBelow(lines, feet, topHit.point(), sample.radius(), scale);
        if (wall.status() != Status.HIT) return failure(Phase.WALL, wall.status());
        if (!sameMover(top.mover(), wall.mover())) return failure(Phase.WALL, Status.OBSTRUCTED);
        var wallHit = wall.hit();
        var outward = horizontal(wallHit.normal());
        if (-outward.dot(facing) <= MIN_FACING || !drySurface(wall.type(surfaceType))) {
            return failure(Phase.WALL, Status.REJECTED);
        }

        var edge = scanEdge(lines, topHit.point(), outward, scale, EDGE_STEP, top.mover(), surfaceType);
        if (edge.status() != Status.HIT) return failure(Phase.EDGE, edge.status());
        var hang = edge.firstFree().add(outward.scale((.45 - EDGE_STEP / 2) * scale)).add(0, -1.43 * scale, 0);
        var geometry = new Geometry(new Surface(topHit, top.type(surfaceType)),
                new Surface(wallHit, wall.type(surfaceType)),
                outward, edge.lastSupported(), edge.firstFree(), hang);
        return new Result(Phase.HANG_SPACE, Status.CONTACT, new Contact(sample, scale, geometry, binding, top.mover()));
    }

    private static boolean sameMover(@Nullable Rac1MovingLedge.Snapshot first, @Nullable Rac1MovingLedge.Snapshot second) {
        return first == null ? second == null : second != null && first.samePose(second);
    }

    private static Edge scanEdge(Lines lines, Vec3 top, Vec3 outward, double scale, double stride,
                                 @Nullable Rac1MovingLedge.Snapshot mover, IntUnaryOperator surfaceType) {
        Vec3 lastSupported = null;
        for (int step = 0; step * stride < 2.4; step++) {
            var edge = top.add(outward.scale(step * stride * scale));
            var surface = edgeColumn(lines, edge, scale);
            if (surface.status() == Status.MISS) {
                return lastSupported == null ? new Edge(Status.REJECTED, null, null)
                        : new Edge(Status.HIT, lastSupported, edge);
            }
            if (surface.status() != Status.HIT) return new Edge(surface.status(), null, null);
            if (!sameMover(mover, surface.mover()) || mover != null && !eligibleTop(surface, surfaceType)) {
                return new Edge(Status.OBSTRUCTED, null, null);
            }
            lastSupported = edge;
        }
        return new Edge(Status.REJECTED, null, null);
    }

    private static Ray edgeColumn(Lines lines, Vec3 edge, double scale) {
        return lines.clip(edge.add(0, .5 * scale, 0), edge.add(0, -.5 * scale, 0), RayMode.PHYSICAL);
    }

    private static Ray topAhead(Lines lines, Vec3 predicted, Vec3 facing, double radius, double scale,
                                 IntUnaryOperator surfaceType) {
        Ray rejected = Ray.MISS;
        for (int look = 1; look <= 4; look++) {
            var column = predicted.add(facing.scale(radius + look * .075 * scale));
            var ray = lines.clip(column.add(0, 1.75 * scale, 0), column.add(0, .95 * scale, 0), RayMode.CANDIDATE);
            if (ray.status() == Status.MISS) continue;
            if (ray.status() != Status.HIT) return ray;
            if (eligibleTop(ray, surfaceType)) return ray;
            if (ray.mover() != null) return new Ray(Status.REJECTED, ray.hit(), ray.mover());
            rejected = new Ray(Status.REJECTED, ray.hit());
        }
        return rejected;
    }

    private static boolean eligibleTop(Ray ray, IntUnaryOperator surfaceType) {
        int type = ray.type(surfaceType);
        int surface = type & 31;
        var normal = ray.mover() == null ? ray.hit().normal() : ray.mover().hull().mesh().faceNormal(ray.hit().triangleId());
        return drySurface(type) && surface != 9 && surface != 12 && normal.y > MIN_TOP_NORMAL;
    }

    private static Ray wallBelow(Lines lines, Vec3 from, Vec3 top, double radius, double scale) {
        var beyond = top.add(horizontal(top.subtract(from)).scale(2 * radius));
        for (int row = 0; row < 5; row++) {
            double y = top.y - (1 - row / 5.0) * .7 * scale;
            var ray = lines.clip(atHeight(from, y), atHeight(beyond, y), RayMode.CANDIDATE);
            if (ray.status() != Status.MISS) return ray;
        }
        return Ray.MISS;
    }

    private static Result failure(Phase phase, Status status) {
        return new Result(phase, status, null);
    }

    private static Status obstruction(Ray ray) {
        return ray.status() == Status.HIT ? Status.OBSTRUCTED : ray.status();
    }

    private static Vec3 atHeight(Vec3 point, double y) {
        return new Vec3(point.x, y, point.z);
    }

    private static Vec3 horizontal(Vec3 value) {
        return new Vec3(value.x, 0, value.z).normalize();
    }

    private static boolean validMovement(Sample sample) {
        return sample.sourceStep() >= 0
                && Double.isFinite(sample.feet().lengthSqr()) && Double.isFinite(sample.resolvedStep().lengthSqr())
                && sample.resolvedStep().lengthSqr() <= 4
                && Double.isFinite(sample.facing().lengthSqr()) && horizontal(sample.facing()).lengthSqr() > 0
                && sample.radius() > 0 && sample.radius() <= 4
                && sample.gravityStep() >= 0 && sample.gravityStep() <= 1;
    }

    private static boolean underfoot(Floor floor, Vec3 feet) {
        return Double.isFinite(floor.point().lengthSqr()) && Double.isFinite(floor.normal().lengthSqr())
                && Math.abs(floor.point().x - feet.x) <= HIT_TIE && Math.abs(floor.point().z - feet.z) <= HIT_TIE
                && floor.normal().y > 0 && floor.point().y <= feet.y;
    }
}
