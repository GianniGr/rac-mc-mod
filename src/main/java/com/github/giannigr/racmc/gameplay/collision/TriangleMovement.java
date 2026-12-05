package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.gameplay.mechanism.MechanismBox;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import com.github.giannigr.racmc.levels.rac1.novalis.waterworks.WaterworksStones;
import java.util.List;
import net.minecraft.core.Direction.Axis;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Collision for a static mesh composed with the actual vanilla Y/major/minor axis path. */
public final class TriangleMovement {
    private static final double CONTACT_DEPTH = 1e-4;
    private static final double MIN_SUPPORT_NORMAL_Y = 1e-7;
    private static final double MIN_WALKABLE_NORMAL_Y = Math.sqrt(0.5) - 1e-7;
    private static final double POSITION_EPSILON = 2e-6;

    private TriangleMovement() {}

    /** The initial vertical segment is also the starting point for vanilla step candidates. */
    public record Path(Vec3 displacement, double initialY) {}

    public static boolean hasVolume(AABB box) {
        return box.getXsize() > 2e-7 && box.getYsize() > 2e-7 && box.getZsize() > 2e-7;
    }

    public static boolean near(TriangleMesh mesh, AABB bounds) {
        return hasVolume(bounds) && !mesh.nearby(bounds.inflate(CONTACT_DEPTH)).triangleIds().isEmpty();
    }

    public static boolean supported(TriangleMesh mesh, AABB box, double depth) {
        return hasVolume(box) && depth > 0
                && mesh.sweep(box, new Vec3(0, -depth, 0)).contact()
                        .filter(hit -> hit.normal().y > MIN_SUPPORT_NORMAL_Y).isPresent();
    }

    public static boolean supported(TriangleMesh mesh, AABB box) {
        return supported(mesh, box, CONTACT_DEPTH);
    }

    /**
     * Shortens the native floor distance only for an upward mesh contact. Starting overlap
     * produces no contact; support inside the caller's grounding tolerance counts as zero.
     */
    public static double floorDistance(TriangleMesh mesh, AABB box, double limit, double contactDepth) {
        if (!hasVolume(box) || limit <= 0 || limit < contactDepth) return limit;
        if (supported(mesh, box, contactDepth)) return 0;
        return mesh.sweep(box, new Vec3(0, -limit, 0)).contact()
                .filter(hit -> hit.normal().y > MIN_SUPPORT_NORMAL_Y)
                .map(hit -> limit * hit.fraction()).orElse(limit);
    }

    /** An embedded body or a collision along this exact sweep blocks the proposed clearance. */
    public static boolean blocksSweep(TriangleMesh mesh, AABB box, Vec3 displacement) {
        if (!hasVolume(box)) return false;
        var sweep = mesh.sweep(box, displacement);
        return sweep.embedded() || sweep.contact().isPresent();
    }

    public static boolean supportedByReceiver(Entity entity, AABB box) {
        return supportedByReceiver(entity, box, CONTACT_DEPTH);
    }

    public static boolean supportedByReceiver(Entity entity, AABB box, double depth) {
        if (!hasVolume(box) || !(depth > 0)) return false;
        Vec3 down = new Vec3(0, -depth, 0);
        AABB area = box.expandTowards(down);
        return supportedByTops(WaterworksStones.nativeTops(entity.level(), area), box, down)
                || NovalisMechanismCollision.pieces(entity.level(), area).stream()
                .anyMatch(piece -> !piece.overlaps(box) && piece.sweep(box, down) < 1);
    }

    static boolean supportedByTops(List<TriangleMesh.Placed> tops, AABB box, Vec3 down) {
        return tops.stream().anyMatch(top -> top.sweep(box, down).contact()
                .filter(hit -> hit.normal().y > 1e-7).isPresent() || legacySoleContact(top, box));
    }

    // The old cap was exactly at the pivot. A pre-existing foot pose can penetrate the newly decoded top
    // by a few millimetres. Recognize that existing sole contact and permit only a clear upward exit.
    private static boolean legacySoleContact(TriangleMesh.Placed top, AABB body) {
        return Math.abs(body.minY - top.origin().y) <= CONTACT_DEPTH
                && top.bounds().maxY <= body.minY + .02 && top.overlaps(body);
    }

    public static boolean hasMovingReceivers(Level level, AABB area) {
        return !NovalisMechanismCollision.pieces(level, area).isEmpty()
                || !WaterworksStones.nativeTops(level, area).isEmpty();
    }

    public static boolean supportedByVanilla(Entity entity, AABB box) {
        Vec3 down = new Vec3(0, -CONTACT_DEPTH, 0);
        var entities = entity.level().getEntityCollisions(entity, box.expandTowards(down));
        return Entity.collideBoundingBox(entity, down, box, entity.level(), entities).y > down.y;
    }

    public static boolean reaches(Vec3 actual, Vec3 requested) {
        return actual.distanceToSqr(requested) <= POSITION_EPSILON * POSITION_EPSILON;
    }

    public static boolean usesMeshGround(Entity entity) {
        AABB body = entity.getBoundingBox();
        TriangleMesh mesh = MovingTriangleViews.movement(entity.level(), body.inflate(CONTACT_DEPTH)).mesh();
        return mesh != null && entity.onGround() && (supported(mesh, body)
                || supportedByTops(WaterworksStones.nativeTops(entity.level(), body.expandTowards(0, -CONTACT_DEPTH, 0)),
                        body, new Vec3(0, -CONTACT_DEPTH, 0))) && !supportedByVanilla(entity, body);
    }

    /** Static triangles have ordinary ground physics and do not impersonate a block below them. */
    public static BlockState groundState(Entity entity, BlockState vanilla) {
        return !vanilla.isAir() && usesMeshGround(entity) ? Blocks.AIR.defaultBlockState() : vanilla;
    }

    /** Movement bookkeeping that a rejected native packet trial must not leave behind. */
    public record PacketTrial(Vec3 velocity, float fallDistance, boolean ground, boolean vertical,
                              boolean below, boolean horizontal, boolean minorHorizontal) {
        public PacketTrial(Entity entity) {
            this(entity.getDeltaMovement(), entity.fallDistance, entity.onGround(), entity.verticalCollision,
                    entity.verticalCollisionBelow, entity.horizontalCollision, entity.minorHorizontalCollision);
        }

        public void restore(Entity entity) {
            entity.setDeltaMovement(velocity);
            entity.fallDistance = fallDistance;
            entity.setOnGround(ground);
            entity.verticalCollision = vertical;
            entity.verticalCollisionBelow = below;
            entity.horizontalCollision = horizontal;
            entity.minorHorizontalCollision = minorHorizontal;
        }
    }

    /**
     * Vanilla may snap to a packet endpoint even after collision shortened its trial move.
     * For routes near the mesh require the composed move to have reached a clear destination.
     */
    public static boolean rejectsEndpoint(Entity entity, AABB start, Vec3 target) {
        if (entity.noPhysics || !hasVolume(start)) {
            return false;
        }
        Vec3 error = target.subtract(entity.position());
        AABB destination = entity.getBoundingBox().move(error);
        AABB route = start.minmax(destination).minmax(entity.getBoundingBox()).inflate(0, entity.maxUpStep(), 0);
        var collision = MovingTriangleViews.movement(entity.level(), route.inflate(CONTACT_DEPTH), start);
        if (!collision.ready()) return true;
        TriangleMesh mesh = collision.mesh();
        if (mesh != null && near(mesh, route) && (!reaches(error, Vec3.ZERO) || mesh.overlaps(destination))) {
            return true;
        }
        if (rejectsMovingEndpoint(WaterworksStones.nativeTops(entity.level(), route), start, destination, error)) return true;
        var pieces = NovalisMechanismCollision.pieces(entity.level(), route);
        return !pieces.isEmpty() && (!reaches(error, Vec3.ZERO) || pieces.stream().anyMatch(piece ->
                piece.overlaps(destination) && (!piece.overlaps(start)
                        || !piece.retreats(start, destination.getCenter().subtract(start.getCenter())))));
    }

    static boolean rejectsMovingEndpoint(List<TriangleMesh.Placed> tops, AABB start, AABB destination, Vec3 error) {
        return !tops.isEmpty() && (!reaches(error, Vec3.ZERO) || tops.stream().anyMatch(top -> top.overlaps(destination)
                && !(start.equals(destination) && legacySoleContact(top, start))));
    }

    public static Path resolve(TriangleMesh mesh, AABB start, Vec3 requested, List<VoxelShape> shapes,
                               boolean grounded, double maxRise) {
        return resolve(mesh, List.of(), start, requested, shapes, grounded, maxRise);
    }

    /** Race preview: trim only the baked lateral probe, keeping the full native body and vertical sweep. */
    public static Vec3 resolveWithRaisedBakedSole(TriangleMesh mesh, AABB start, Vec3 requested,
                                                List<VoxelShape> shapes, double rise) {
        double y = clip(mesh, List.of(), List.of(), start, shapes, Axis.Y, requested.y).distance;
        AABB body = start.move(0, y, 0);
        boolean zFirst = Math.abs(requested.x) < Math.abs(requested.z);
        Axis first = zFirst ? Axis.Z : Axis.X;
        Axis second = zFirst ? Axis.X : Axis.Z;
        var major = raisedBakedAxis(mesh, body, shapes, first, requested.get(first), rise);
        var minor = raisedBakedAxis(mesh, body.move(major), shapes, second, requested.get(second), rise);
        return major.add(minor).add(0, y, 0);
    }

    private static Vec3 raisedBakedAxis(TriangleMesh mesh, AABB body, List<VoxelShape> shapes, Axis axis,
                                       double wanted, double rise) {
        double nativeLimit = Shapes.collide(axis, body, shapes, wanted);
        AABB probe = new AABB(body.minX, body.minY + rise, body.minZ, body.maxX, body.maxY, body.maxZ);
        return vector(axis, clip(mesh, List.of(), List.of(), probe, List.of(), axis, nativeLimit).distance);
    }

    public static Path resolve(TriangleMesh mesh, List<MechanismBox> pieces, AABB start, Vec3 requested,
                               List<VoxelShape> shapes, boolean grounded, double maxRise) {
        return resolve(mesh, pieces, List.of(), start, requested, shapes, grounded, maxRise);
    }

    public static Path resolve(TriangleMesh mesh, List<MechanismBox> pieces, List<TriangleMesh.Placed> moving,
                               AABB start, Vec3 requested, List<VoxelShape> shapes, boolean grounded, double maxRise) {
        if (mesh != null && mesh.overlaps(start)
                || moving.stream().anyMatch(top -> top.overlaps(start)
                        && !(requested.y > 0 && legacySoleContact(top, start)))) {
            // Inside a surface, hold position. Entrances and recovery need validated anchors.
            return new Path(Vec3.ZERO, 0);
        }
        Segment vertical = clip(mesh, pieces, moving, start, shapes, Axis.Y, requested.y);
        AABB box = start.move(0, vertical.distance, 0);
        boolean follow = maxRise > 0 && requested.y <= 0
                && (grounded || vertical.distance > requested.y || mesh != null && supported(mesh, start)
                        || supportedByTops(moving, start, new Vec3(0, -CONTACT_DEPTH, 0)));
        double riseBudget = follow ? maxRise : 0;
        boolean zFirst = Math.abs(requested.x) < Math.abs(requested.z);
        Axis first = zFirst ? Axis.Z : Axis.X;
        Axis second = zFirst ? Axis.X : Axis.Z;
        AABB stepStart = box;

        Horizontal major = horizontal(mesh, pieces, moving, box, shapes, first, requested.get(first), riseBudget);
        box = box.move(vector(first, major.distance)).move(0, major.rise, 0);
        Horizontal minor = horizontal(mesh, pieces, moving, box, shapes, second, requested.get(second), riseBudget - major.rise);
        box = box.move(vector(second, minor.distance)).move(0, minor.rise, 0);

        double x = zFirst ? minor.distance : major.distance;
        double z = zFirst ? major.distance : minor.distance;
        double rise = major.rise + minor.rise;
        double y = vertical.distance + rise;
        if (follow && (x != 0 || z != 0)) {
            // Follow an adjacent descent within the same 45-degree / step-height budget.
            // Do not turn a drop off a ledge into a full-height step down.
            double drop = Math.min(maxRise, Math.max(rise, Math.hypot(x, z)));
            Segment down = clip(mesh, pieces, moving, box, shapes, Axis.Y, -drop);
            if (down.contact != null && walkable(down.contact)) {
                y += down.distance;
            }
        }
        var movement = new Vec3(x, y, z);
        if (mesh != null && follow && movement.horizontalDistanceSqr() + 1e-10 < requested.horizontalDistanceSqr()) {
            var step = meshStep(mesh, pieces, moving, shapes, stepStart, requested, first, second, maxRise);
            if (step.horizontalDistanceSqr() > movement.horizontalDistanceSqr() + 1e-10) {
                movement = step.add(0, vertical.distance, 0);
            }
        }
        return new Path(movement, vertical.distance);
    }

    private static Vec3 meshStep(TriangleMesh mesh, List<MechanismBox> pieces, List<TriangleMesh.Placed> moving,
            List<VoxelShape> shapes, AABB start, Vec3 wanted, Axis first, Axis second, double maxRise) {
        double rise = clip(mesh, pieces, moving, start, shapes, Axis.Y, maxRise).distance;
        if (rise <= 0) return Vec3.ZERO;
        var raised = start.move(0, rise, 0);
        var major = vector(first, clip(mesh, pieces, moving, raised, shapes, first, wanted.get(first)).distance);
        var minor = vector(second, clip(mesh, pieces, moving, raised.move(major), shapes, second, wanted.get(second)).distance);
        var horizontal = major.add(minor);
        // A riser is only a step if the swept, raised path settles on a higher walkable triangle.
        var land = clip(mesh, pieces, moving, raised.move(horizontal), shapes, Axis.Y, -rise - CONTACT_DEPTH);
        if (land.contact == null || !walkable(land.contact) || rise + land.distance <= POSITION_EPSILON) {
            return Vec3.ZERO;
        }
        return horizontal.add(0, rise + land.distance, 0);
    }

    private static Horizontal horizontal(TriangleMesh mesh, List<MechanismBox> pieces, List<TriangleMesh.Placed> moving,
                                         AABB box, List<VoxelShape> shapes, Axis axis, double requested, double riseBudget) {
        Segment base = clip(mesh, pieces, moving, box, shapes, axis, requested);
        if (riseBudget <= 0 || base.contact == null || base.contact.normal().y < 0) {
            return new Horizontal(base.distance, 0);
        }

        // At the toe of a ramp the SAT edge and face can enter at the same time.
        // Use the walkable face's slope even when rounding picked the horizontal edge normal.
        Vec3 face = base.source.faceNormal(base.contact.triangleId());
        Vec3 normal = face.y < 0 ? face.reverse() : face;
        if (normal.y < MIN_WALKABLE_NORMAL_Y || normal.dot(base.contact.normal()) <= 0) {
            return new Horizontal(base.distance, 0);
        }
        double rise = Math.min(riseBudget, -normal.get(axis) * (requested - base.distance) / normal.y);
        if (rise <= 0) {
            return new Horizontal(base.distance, 0);
        }
        // Check the rise in place and the elevated horizontal segment independently against
        // both sources. A straight or diagonal shortcut to their endpoint is not swept.
        AABB contactBox = box.move(vector(axis, base.distance));
        double allowedRise = clip(mesh, pieces, moving, contactBox, shapes, Axis.Y, rise).distance;
        AABB raised = contactBox.move(0, allowedRise, 0);
        double advance = clip(mesh, pieces, moving, raised, shapes, axis, requested - base.distance).distance;
        return advance == 0 ? new Horizontal(base.distance, 0) : new Horizontal(base.distance + advance, allowedRise);
    }

    private static Segment clip(TriangleMesh mesh, List<MechanismBox> pieces, List<TriangleMesh.Placed> moving,
                                AABB box, List<VoxelShape> shapes, Axis axis, double wanted) {
        if (wanted == 0) {
            return new Segment(0, null, null);
        }
        double vanilla = Shapes.collide(axis, box, shapes, wanted);
        Vec3 step = vector(axis, vanilla);
        double fraction = 1;
        for (MechanismBox piece : pieces) {
            if (!piece.overlaps(box) || !piece.retreats(box, step)) {
                fraction = Math.min(fraction, piece.sweep(box, step));
            }
        }
        double allowed = vanilla * fraction;
        Vec3 delta = vector(axis, allowed);
        TriangleMesh.Contact hit = null;
        TriangleMesh source = mesh;
        if (mesh != null) {
            var sweep = mesh.sweep(box, delta);
            if (sweep.embedded()) return new Segment(0, null, null);
            hit = sweep.contact().orElse(null);
        }
        boolean exiting = false;
        for (var top : moving) {
            var sweep = top.sweep(box, delta);
            if (sweep.embedded()) {
                if (axis != Axis.Y || allowed <= 0 || !legacySoleContact(top, box)) return new Segment(0, null, null);
                exiting = true;
                continue;
            }
            var candidate = sweep.contact().orElse(null);
            if (candidate != null && (hit == null || candidate.fraction() < hit.fraction())) {
                hit = candidate;
                source = top.mesh();
            }
        }
        double distance = hit == null ? allowed : allowed * hit.fraction();
        if (exiting && moving.stream().anyMatch(top -> top.overlaps(box.move(vector(axis, distance))))) {
            return new Segment(0, null, null);
        }
        return new Segment(distance, hit, hit == null ? null : source);
    }

    private static boolean walkable(TriangleMesh.Contact hit) {
        return hit.normal().y >= MIN_WALKABLE_NORMAL_Y;
    }

    private static Vec3 vector(Axis axis, double value) {
        return new Vec3(axis == Axis.X ? value : 0, axis == Axis.Y ? value : 0, axis == Axis.Z ? value : 0);
    }

    private record Segment(double distance, TriangleMesh.Contact contact, TriangleMesh source) {}

    private record Horizontal(double distance, double rise) {}
}
