package com.github.giannigr.racmc.gameplay.race;

import static com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT;

import com.github.giannigr.racmc.games.rac1.asset.level.RilgarRacerMedia.Path;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarRacerMedia.Routes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * L05 class 717 path following at three source steps per server tick. Behavior reference:
 * ReRAC ae1e343, units/rilgar_racer.rs (waypoint, steering, and jump), and R43's retail route survey.
 */
final class OriginalRivalMotion {
    static final int STEPS = 3;
    private static final double GRAVITY = 21 * BLOCKS_PER_SOURCE_UNIT / (60 * 60);
    private static final double JUMP_ACCELERATION = 110 * BLOCKS_PER_SOURCE_UNIT / (60 * 60);
    private static final double PROBE = .5 * BLOCKS_PER_SOURCE_UNIT;
    private static final double GROUND_DROP = .2 * BLOCKS_PER_SOURCE_UNIT;
    private static final double CURB_RISE = .35;
    private static final double LANDING_REACH = .08;
    private static final double SKIN = 1e-4;
    private static final double CONTACT_EPSILON = 1e-7;
    private static final double FLOOR_NORMAL_Y = .5;
    private static final double MAX_TURN = 400.0 / 60;

    private final Routes routes;
    private final TriangleMesh mesh;
    private final IntSupplier branchRoll;
    private final @Nullable Predicate<AABB> liveClear;
    private Path path;
    private int waypoint;
    private int landing = -1;
    private int jumpSteps;
    private boolean usedTakeoff;
    private boolean airborne;
    private double verticalSpeed;
    private double yaw;
    private double yawSpeed;
    private Vec3 feet;
    private double stepDownTravel;

    private record SupportedStep(Vec3 end, @Nullable Vec3 seam) {}

    OriginalRivalMotion(Routes routes, int number, TriangleMesh mesh, Vec3 start, IntSupplier branchRoll,
                        @Nullable Predicate<AABB> liveClear) {
        this.routes = routes;
        this.mesh = mesh;
        this.branchRoll = branchRoll;
        this.liveClear = liveClear;
        path = routes.lanes().get(number);
        feet = start;
        yaw = heading(path.points().get(1).position().subtract(path.points().getFirst().position()));
    }

    static @Nullable Vec3 launchFeet(Path lane, TriangleMesh mesh) {
        Vec3 start = lane.points().getFirst().position();
        return floor(mesh, start, start.y + PROBE, start.y - PROBE);
    }

    Vec3 feet() { return feet; }
    float yaw() { return (float) yaw; }
    boolean airborne() { return airborne; }

    /** Returns the accepted seam when the step follows two distinct support faces. */
    @Nullable Vec3 step(double speed) {
        chooseTarget();
        var target = path.points().get(waypoint).position();
        var offset = target.subtract(feet);
        if (offset.horizontalDistanceSqr() > 0) {
            double targetYaw = heading(offset);
            double turn = Mth.wrapDegrees(targetYaw - yaw);
            double limit = Math.min(MAX_TURN, Math.abs(turn));
            yawSpeed = Mth.clamp(.7 * yawSpeed + .035 * turn, -limit, limit);
            yaw = Mth.wrapDegrees(yaw + yawSpeed);
            if (Math.abs(Mth.wrapDegrees(targetYaw - yaw)) < .01 * MAX_TURN) {
                yaw = targetYaw;
                yawSpeed = 0;
            }
        }
        guideJump(speed);
        Vec3 forward = forward();
        Vec3 next = feet.add(forward.scale(speed));
        if (!airborne && landing < 0) {
            return followGround(next);
        }
        verticalSpeed -= GRAVITY;
        Vec3 end = next.add(0, verticalSpeed, 0);
        if (stepDownTravel > 0) {
            // An authored launch can interrupt the descent. Its first flight segment still has
            // to leave the footprint-supported pose without crossing anything.
            var body = bodyAt(feet);
            if (measuredSupport(body, 0) == null || !clearBodyPath(body, end.subtract(feet))) {
                if (verticalSpeed <= 0) {
                    verticalSpeed = 0;
                    landing = -1;
                }
                return null;
            }
            airborne = true;
            stepDownTravel = 0;
            feet = end;
            return null;
        }
        var hit = clipStep(end);
        if (!airborne && verticalSpeed > 0 && hit != null && hit.normal().y >= FLOOR_NORMAL_Y) {
            var supported = supportedTakeoff(next, end.y, hit);
            if (supported != null) {
                feet = supported.end();
                return supported.seam();
            }
        }
        if (hit != null && Math.abs(hit.normal().y) < FLOOR_NORMAL_Y
                && verticalSpeed <= 0 && verticalSpeed >= -LANDING_REACH) {
            var support = floorHit(mesh, next, feet.y + CURB_RISE, feet.y);
            var stepped = stepOntoCurb(support, LANDING_REACH);
            if (stepped != null) {
                airborne = false;
                verticalSpeed = 0;
                landing = -1;
                return stepped;
            }
        }
        airborne = true;
        if (hit == null) {
            feet = end;
        } else if (hit.normal().y >= FLOOR_NORMAL_Y && verticalSpeed <= 0) {
            feet = hit.point();
            airborne = false;
            verticalSpeed = 0;
            landing = -1;
        } else {
            // A face in the way cannot be crossed by reprojecting to a spline elevation.
            feet = feet.lerp(end, Math.max(0, hit.fraction() - SKIN));
            if (hit.normal().y < -FLOOR_NORMAL_Y) verticalSpeed = Math.min(0, verticalSpeed);
        }
        return null;
    }

    private @Nullable SupportedStep supportedTakeoff(Vec3 next, double jumpY, TriangleMesh.RayHit hit) {
        // The airborne proposal met the upper surface of the ramp while the racer still had
        // footing. Continue on that ramp only; once airborne this path cannot be used again.
        var start = floorHit(mesh, feet, feet.y + SKIN, feet.y - SKIN);
        var end = floorHit(mesh, next, feet.y + PROBE, jumpY);
        if (start == null || end == null || Math.abs(start.point().y - feet.y) >= SKIN
                || end.point().y <= jumpY
                || (hit.triangleId() != start.triangleId() && hit.triangleId() != end.triangleId())) return null;
        if (start.triangleId() == end.triangleId()) {
            return clipStep(end.point()) == null ? new SupportedStep(end.point(), null) : null;
        }
        var seam = clearFloorSeam(start, end);
        if (seam == null || seam.y < feet.y || seam.y > end.point().y) return null;
        return new SupportedStep(end.point(), seam);
    }

    /** After a fall, recover only onto a real surface near the current waypoint's height. */
    boolean recoverBelowRoute() {
        var target = path.points().get(waypoint).position();
        if (feet.y >= target.y - 5 * BLOCKS_PER_SOURCE_UNIT) return false;
        var supported = floor(mesh, feet, target.y + PROBE, target.y - PROBE);
        if (supported == null) return false;
        // This is a discontinuity; the caller must never sweep it through a gate or rider.
        feet = supported;
        verticalSpeed = 0;
        airborne = false;
        landing = -1;
        stepDownTravel = 0;
        return true;
    }

    private @Nullable Vec3 followGround(Vec3 next) {
        // Stay in a narrow band around the current deck. When there is no support, step off
        // horizontally before applying gravity so the down-sweep cannot catch on the old edge.
        double top = feet.y + PROBE;
        double bottom = feet.y - GROUND_DROP;
        var support = floorHit(mesh, next, top, bottom);
        if (stepDownTravel > 0) {
            var accepted = supportedStepDown(next, support);
            if (accepted == null) return null;
            feet = accepted.end();
            return accepted.seam();
        }
        Vec3 end = support != null ? support.point() : next;
        var hit = clipStep(end);
        if (hit == null) {
            feet = end;
            airborne = support == null;
        } else if (hit.normal().y >= FLOOR_NORMAL_Y) {
            var start = floorHit(mesh, feet, feet.y + SKIN, feet.y - SKIN);
            if (start != null && support != null && Math.abs(start.point().y - feet.y) < SKIN) {
                var seam = clearFloorSeam(start, support);
                if (seam != null) {
                    feet = end;
                    return seam;
                }
                if (liveClear != null && hit.triangleId() == start.triangleId()
                        && start.normal().y >= 1 - CONTACT_EPSILON && end.y < feet.y - SKIN) {
                    var accepted = supportedStepDown(next, support);
                    if (accepted != null) {
                        feet = accepted.end();
                        return accepted.seam();
                    }
                }
            }
            feet = hit.point();
        } else {
            var stepped = stepOntoCurb(support, SKIN);
            if (stepped != null) return stepped;
            var beforeWall = feet.lerp(end, Math.max(0, hit.fraction() - SKIN));
            var approach = floor(mesh, beforeWall, top, bottom);
            if (approach != null && clipStep(approach) == null) feet = approach;
        }
        return null;
    }

    private @Nullable SupportedStep supportedStepDown(Vec3 next, @Nullable TriangleMesh.RayHit support) {
        var clearance = liveClear;
        if (clearance == null || support == null || support.normal().y < 1 - CONTACT_EPSILON) return null;
        var end = support.point();
        double drop = feet.y - end.y;
        if (drop < -CONTACT_EPSILON || drop > GROUND_DROP + CONTACT_EPSILON) return null;
        var across = new Vec3(next.x, feet.y, next.z);
        var stride = across.subtract(feet);
        if (stride.horizontalDistanceSqr() == 0) return null;
        var body = bodyAt(feet);
        var startSupport = measuredSupport(body, 0);
        if (startSupport == null || !clearBodyPath(body, stride)) return null;

        var acrossBody = body.move(stride);
        var upper = measuredSupport(acrossBody, 0);
        if (upper != null) {
            // Contact on the same flat face at both ends proves support along the segment:
            // the footprint and triangle are convex. Re-measure it on every substep.
            if (upper.triangleId() != startSupport.triangleId()) return null;
            double travel = stepDownTravel + stride.horizontalDistance();
            if (drop > SKIN && travel >= Math.hypot(body.getXsize(), body.getZsize())) return null;
            stepDownTravel = drop > SKIN ? travel : 0;
            return new SupportedStep(across, null);
        }
        if (drop <= SKIN || measuredSupport(acrossBody, drop) == null) return null;
        var down = end.subtract(across);
        if (mesh.overlaps(acrossBody.move(down)) || !clearance.test(acrossBody.expandTowards(down))) return null;
        stepDownTravel = 0;
        return new SupportedStep(end, across);
    }

    private @Nullable TriangleMesh.Contact measuredSupport(AABB body, double depth) {
        var sweep = mesh.sweep(body, new Vec3(0, -depth - SKIN, 0));
        if (sweep.embedded()) return null;
        return sweep.contact().filter(hit -> hit.normal().y >= 1 - CONTACT_EPSILON
                && Math.abs(hit.fraction() * (depth + SKIN) - depth) <= CONTACT_EPSILON).orElse(null);
    }

    private boolean clearBodyPath(AABB body, Vec3 step) {
        if (liveClear == null) return false;
        var sweep = mesh.sweep(body, step);
        return !sweep.embedded() && sweep.contact().isEmpty() && liveClear.test(body.expandTowards(step));
    }

    private static AABB bodyAt(Vec3 feet) {
        // Rivals use the same board pose as players. Enclose the standard board and upright
        // rider above its deck in a yaw-independent gameplay footprint.
        var rider = EntityType.PLAYER.getDimensions();
        double half = Math.max(Rac1Hoverboard.BOARD_WIDTH, rider.width()) / 2.0;
        double height = Math.max(Rac1Hoverboard.BOARD_HEIGHT, Rac1Hoverboard.DECK_HEIGHT + rider.height());
        return new AABB(feet.x - half, feet.y, feet.z - half, feet.x + half, feet.y + height, feet.z + half);
    }

    private @Nullable Vec3 stepOntoCurb(@Nullable TriangleMesh.RayHit support, double floorReach) {
        if (support == null || floorHit(mesh, feet, feet.y + SKIN, feet.y - floorReach) == null) return null;
        var top = support.point();
        double rise = top.y - feet.y;
        if (rise <= SKIN || rise > CURB_RISE) return null;
        // Sweep up and across the actual curb top. A wall above that top still blocks.
        var raised = new Vec3(feet.x, top.y, feet.z);
        if (clipStep(raised) != null || clipStep(raised, top) != null) return null;
        feet = top;
        return raised;
    }

    private @Nullable Vec3 clearFloorSeam(TriangleMesh.RayHit start, TriangleMesh.RayHit end) {
        var seam = mesh.floorSeam(start, end).orElse(null);
        return seam != null && clipStep(seam) == null && clipStep(seam, end.point()) == null ? seam : null;
    }

    private @Nullable TriangleMesh.RayHit clipStep(Vec3 end) {
        return clipStep(feet, end);
    }

    private @Nullable TriangleMesh.RayHit clipStep(Vec3 from, Vec3 end) {
        // Lift the ground-following segment just enough to ignore its resting contact.
        return clipLateral(mesh, from.add(0, SKIN, 0), end.add(0, SKIN, 0), RaceProbePreview.RISE);
    }

    static @Nullable TriangleMesh.RayHit clipLateral(TriangleMesh mesh, Vec3 from, Vec3 end, double probeRise) {
        var low = mesh.clip(from, end).orElse(null);
        if (probeRise <= 0 || low == null || Math.abs(low.normal().y) >= FLOOR_NORMAL_Y
                || end.subtract(from).horizontalDistanceSqr() == 0
                || mesh.clip(from.add(0, probeRise, 0), end.add(0, probeRise, 0)).isPresent()) return low;
        // A low side hit can be disregarded only if the raised ray clears. Retain any floor or ceiling
        // behind it at the real height, including the actual hit point used when landing.
        return mesh.clip(from, end, normal -> Math.abs(normal.y) >= FLOOR_NORMAL_Y).orElse(null);
    }

    private static @Nullable Vec3 floor(TriangleMesh mesh, Vec3 column, double top, double bottom) {
        var hit = floorHit(mesh, column, top, bottom);
        return hit == null ? null : hit.point();
    }

    private static @Nullable TriangleMesh.RayHit floorHit(TriangleMesh mesh, Vec3 column, double top, double bottom) {
        return mesh.clip(new Vec3(column.x, top, column.z), new Vec3(column.x, bottom, column.z))
                .filter(hit -> hit.normal().y >= FLOOR_NORMAL_Y).orElse(null);
    }

    private void chooseTarget() {
        Vec3 forward = forward();
        // A bound also prevents a bad or stationary configuration from spinning around the whole line.
        for (int checked = 0; checked < routes.line().points().size(); checked++) {
            Vec3 offset = path.points().get(waypoint).position().subtract(feet);
            double reach = (offset.dot(forward) > 0 ? 2 : 4) * BLOCKS_PER_SOURCE_UNIT;
            if (offset.horizontalDistanceSqr() > reach * reach) return;
            waypoint = (waypoint + 1) % path.points().size();
            usedTakeoff = false;
            if (path != routes.line() && waypoint == path.points().size() - 1) {
                path = routes.line();
                waypoint = mergeTarget(path, feet);
                landing = -1; // Preserve vertical momentum, but the landing index belongs to the old path.
            } else if (path == routes.line()) {
                int branch = path.points().get(waypoint).marker();
                if (branch > 0 && branchRoll.getAsInt() > 0) {
                    path = routes.branches().get(branch - 1);
                    waypoint = 0;
                }
            }
        }
    }

    static int mergeTarget(Path line, Vec3 position) {
        int nearest = 0;
        double closest = Double.POSITIVE_INFINITY;
        for (int i = 0; i < line.points().size(); i++) {
            double distance = position.distanceToSqr(line.points().get(i).position());
            if (distance < closest) {
                closest = distance;
                nearest = i;
            }
        }
        return (nearest + 5) % line.points().size();
    }

    private void guideJump(double speed) {
        var points = path.points();
        // A W=1 target is the takeoff; the next W=2 target supplies the landing height and distance.
        if (path != routes.line() && points.get(waypoint).marker() == 1
                && !usedTakeoff && verticalSpeed <= 0 && speed > 0) {
            usedTakeoff = true;
            for (int i = waypoint + 1; i < points.size(); i++) {
                if (points.get(i).marker() == 2) {
                    landing = i;
                    jumpSteps = 1;
                    break;
                }
            }
        }
        if (landing <= waypoint || ++jumpSteps >= 17 || speed <= 0) return;
        // Once off the ramp, the racer can be behind or below its current target.
        // Guide the remaining flight from the accepted pose, keeping the authored landing.
        double distance = airborne ? points.get(waypoint).position().subtract(feet).horizontalDistance() : 0;
        for (int i = waypoint; i < landing; i++) {
            distance += points.get(i + 1).position().subtract(points.get(i).position()).horizontalDistance();
        }
        double duration = distance / speed;
        if (duration <= 0) return;
        double height = points.get(landing).position().y - (airborne ? feet.y : points.get(waypoint).position().y);
        double desired = height / duration + GRAVITY * duration / 2;
        verticalSpeed = Math.max(0, verticalSpeed);
        verticalSpeed += Mth.clamp(desired - verticalSpeed, -JUMP_ACCELERATION, JUMP_ACCELERATION);
    }

    private Vec3 forward() {
        double radians = Math.toRadians(yaw);
        return new Vec3(-Math.sin(radians), 0, Math.cos(radians));
    }

    private static double heading(Vec3 direction) {
        return Math.toDegrees(Math.atan2(-direction.x, direction.z));
    }
}
