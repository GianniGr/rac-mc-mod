package com.github.giannigr.racmc.gameplay.race;

import static com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCourseTransform.BLOCKS_PER_SOURCE_UNIT;

import com.github.giannigr.racmc.games.rac1.asset.level.RilgarRacerMedia.Path;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarRacerMedia.Routes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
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
    // Leave room for densely tiled soles while refusing ambiguous piles of overlapping faces.
    private static final int MAX_DECK_CANDIDATES = 4096;
    private static final int MAX_EDGE_CANDIDATES = 96;
    private static final int MAX_DECK_QUERY_WORK = 1_000_000;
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
    private @Nullable StepDownDeck stepDown;
    private boolean retryTakeoff;

    private record SupportedStep(Vec3 end, @Nullable Vec3 seam) {}
    private record JumpState(int landing, int steps, boolean usedTakeoff, double verticalSpeed) {}
    private record SupportSpan(Triangle face, double start, double end) {}
    private record StepDownDeck(List<Triangle> faces, double travel) {}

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
        if (retryTakeoff && speed <= 0) return null;
        if (!retryTakeoff) chooseTarget();
        double previousYaw = yaw;
        double previousYawSpeed = yawSpeed;
        steerToTarget();
        var departure = stepDown;
        var savedJump = departure != null ? new JumpState(landing, jumpSteps, usedTakeoff, verticalSpeed) : null;
        guideJump(speed);
        Vec3 forward = forward();
        Vec3 next = feet.add(forward.scale(speed));
        if (!airborne && landing < 0) {
            return followGround(next);
        }
        verticalSpeed -= GRAVITY;
        Vec3 end = next.add(0, verticalSpeed, 0);
        if (departure != null && savedJump != null) {
            // An authored launch can interrupt the descent. Its first flight segment still has
            // to leave the footprint-supported pose without crossing anything.
            var body = bodyAt(feet);
            if (!hasSupportFrom(body, departure.faces()) || !clearBodyPath(body, end.subtract(feet))) {
                landing = savedJump.landing();
                jumpSteps = savedJump.steps();
                usedTakeoff = savedJump.usedTakeoff();
                verticalSpeed = savedJump.verticalSpeed();
                yaw = previousYaw;
                yawSpeed = previousYawSpeed;
                // Retry the already selected target, including its branch roll, from the same
                // takeoff state until the first flight segment is actually accepted.
                retryTakeoff = true;
                return null;
            }
            retryTakeoff = false;
            airborne = true;
            stepDown = null;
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

    private void steerToTarget() {
        var offset = path.points().get(waypoint).position().subtract(feet);
        if (offset.horizontalDistanceSqr() == 0) return;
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
        stepDown = null;
        retryTakeoff = false;
        return true;
    }

    private @Nullable Vec3 followGround(Vec3 next) {
        // Stay in a narrow band around the current deck. When there is no support, step off
        // horizontally before applying gravity so the down-sweep cannot catch on the old edge.
        double top = feet.y + PROBE;
        double bottom = feet.y - GROUND_DROP;
        var support = floorHit(mesh, next, top, bottom);
        if (stepDown != null) {
            var accepted = supportedStepDown(next, support, stepDown.faces(), stepDown.travel());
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
                    var accepted = supportedStepDown(next, support, List.of(mesh.triangle(start.triangleId())), 0);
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

    private @Nullable SupportedStep supportedStepDown(Vec3 next, @Nullable TriangleMesh.RayHit support,
                                                       List<Triangle> departure, double carriedDistance) {
        var clearance = liveClear;
        if (clearance == null || support == null || support.normal().y < 1 - CONTACT_EPSILON) return null;
        var end = support.point();
        double drop = feet.y - end.y;
        if (drop < -CONTACT_EPSILON || drop > GROUND_DROP + CONTACT_EPSILON) return null;
        var across = new Vec3(next.x, feet.y, next.z);
        var stride = across.subtract(feet);
        if (stride.horizontalDistanceSqr() == 0) return null;
        var body = bodyAt(feet);
        if (!hasSupportFrom(body, departure) || !clearBodyPath(body, stride)) return null;

        var acrossBody = body.move(stride);
        if (hasFlatSupport(acrossBody)) {
            var connected = connectedDeckAtEnd(body, stride, departure);
            if (connected.isEmpty()) return null;
            double travel = carriedDistance + stride.horizontalDistance();
            if (drop > SKIN) {
                if (travel >= Math.hypot(body.getXsize(), body.getZsize())) return null;
                stepDown = new StepDownDeck(connected, travel);
            } else {
                if (!connected.contains(mesh.triangle(support.triangleId()))) return null;
                stepDown = null;
            }
            return new SupportedStep(across, null);
        }
        if (drop <= SKIN) return null;
        var down = end.subtract(across);
        var receivingBody = acrossBody.move(down);
        var sweep = mesh.sweep(acrossBody, down.add(0, -SKIN, 0));
        var hit = sweep.contact().orElse(null);
        if (sweep.embedded() || hit == null
                || Math.abs(hit.fraction() * (drop + SKIN) - drop) > CONTACT_EPSILON
                || !hasFlatSupport(receivingBody) || mesh.overlaps(receivingBody)
                || !clearance.test(acrossBody.expandTowards(down))) return null;
        stepDown = null;
        return new SupportedStep(end, across);
    }

    private boolean hasFlatSupport(AABB body) {
        return hasSupportFrom(body, deckFaces(body));
    }

    private static boolean hasSupportFrom(AABB body, List<Triangle> faces) {
        return faces.stream().anyMatch(face -> supportSpan(face, body, Vec3.ZERO) != null);
    }

    private List<Triangle> deckFaces(AABB area) {
        return mesh.triangles(soleBounds(area));
    }

    private static AABB soleBounds(AABB area) {
        return new AABB(area.minX, area.minY - CONTACT_EPSILON, area.minZ,
                area.maxX, area.minY + CONTACT_EPSILON, area.maxZ);
    }

    private List<Triangle> connectedDeckAtEnd(AABB body, Vec3 stride, List<Triangle> departure) {
        var area = soleBounds(body.expandTowards(stride));
        var local = mesh.nearby(area);
        if (local.triangleIds().size() > MAX_DECK_CANDIDATES) return List.of();
        long queryWork = (long) local.nodesVisited() + local.triangleBoundsTested();
        if (queryWork > MAX_DECK_QUERY_WORK) return List.of();
        var seeds = Set.copyOf(departure);
        var unreached = new HashMap<Integer, SupportSpan>();
        var reachable = new ArrayDeque<SupportSpan>();
        for (int id : local.triangleIds()) {
            var span = supportSpan(mesh.triangle(id), body, stride);
            if (span == null) continue;
            if (span.start() < 0 && seeds.contains(span.face())) reachable.addLast(span);
            else unreached.put(id, span);
        }
        // Join only time-overlapping spans connected to the departure deck. Query along each
        // reached edge inside the swept sole, so a long edge cannot search the entire course.
        // Each face is visited once, with at most three bounded neighborhood queries.
        var connected = new ArrayList<Triangle>();
        while (!reachable.isEmpty()) {
            var current = reachable.removeFirst();
            if (current.end() > 1) connected.add(current.face());
            var vertices = List.of(current.face().a(), current.face().b(), current.face().c());
            for (int edge = 0; edge < 3 && !unreached.isEmpty(); edge++) {
                var from = vertices.get(edge);
                var to = vertices.get((edge + 1) % 3);
                var bounds = localEdgeBounds(from, to, area);
                if (bounds == null) continue;
                var near = mesh.nearby(bounds);
                queryWork += (long) near.nodesVisited() + near.triangleBoundsTested();
                if (near.triangleIds().size() > MAX_EDGE_CANDIDATES || queryWork > MAX_DECK_QUERY_WORK) return List.of();
                for (int id : near.triangleIds()) {
                    var next = unreached.get(id);
                    if (next != null && current.start() < next.end() && next.start() < current.end()
                            && sharesDeckEdge(from, to, next.face())) {
                        unreached.remove(id);
                        reachable.addLast(next);
                    }
                }
            }
        }
        return connected;
    }

    private static @Nullable AABB localEdgeBounds(Vec3 from, Vec3 to, AABB area) {
        double minX = Math.max(area.minX, Math.min(from.x, to.x));
        double minZ = Math.max(area.minZ, Math.min(from.z, to.z));
        double maxX = Math.min(area.maxX, Math.max(from.x, to.x));
        double maxZ = Math.min(area.maxZ, Math.max(from.z, to.z));
        return minX <= maxX && minZ <= maxZ ? new AABB(minX, from.y, minZ, maxX, to.y, maxZ) : null;
    }

    /** Open time interval for positive-area overlap of the translating sole and a flat triangle. */
    private static @Nullable SupportSpan supportSpan(Triangle face, AABB body, Vec3 stride) {
        double y = face.a().y;
        double heightRounding = 8 * Math.ulp(Math.max(1, Math.abs(y)));
        if (face.b().y != y || face.c().y != y || Math.abs(y - body.minY) > heightRounding) return null;
        var ab = face.b().subtract(face.a());
        var ac = face.c().subtract(face.a());
        var center = body.getCenter().subtract(face.a());
        double start = Double.NEGATIVE_INFINITY;
        double end = Double.POSITIVE_INFINITY;
        for (var axis : List.of(new Vec3(1, 0, 0), new Vec3(0, 0, 1),
                planarNormal(ab), planarNormal(ac), planarNormal(ac.subtract(ab)))) {
            double b = ab.dot(axis);
            double c = ac.dot(axis);
            double radius = (body.getXsize() * Math.abs(axis.x) + body.getZsize() * Math.abs(axis.z)) / 2;
            double guard = CONTACT_EPSILON * axis.horizontalDistance();
            double low = Math.min(0, Math.min(b, c)) - radius - center.dot(axis) + guard;
            double high = Math.max(0, Math.max(b, c)) + radius - center.dot(axis) - guard;
            double rate = stride.dot(axis);
            if (rate == 0) {
                if (low >= 0 || high <= 0) return null;
            } else {
                start = Math.max(start, Math.min(low / rate, high / rate));
                end = Math.min(end, Math.max(low / rate, high / rate));
                if (start >= end || start >= 1 || end <= 0) return null;
            }
        }
        return new SupportSpan(face, start, end);
    }

    private static Vec3 planarNormal(Vec3 edge) {
        return new Vec3(edge.z, 0, -edge.x);
    }

    private static boolean sharesDeckEdge(Vec3 from, Vec3 to, Triangle other) {
        // Flat support spans already require all three vertices at the sole height. Do not
        // join distinct layers even if their heights are inside the collision tolerance.
        if (from.y != other.a().y) return false;
        var edge = to.subtract(from);
        double length = edge.horizontalDistance();
        if (length <= CONTACT_EPSILON) return false;
        var axis = edge.scale(1 / length);
        return overlapsEdge(from, axis, length, other.a(), other.b())
                || overlapsEdge(from, axis, length, other.b(), other.c())
                || overlapsEdge(from, axis, length, other.c(), other.a());
    }

    private static boolean overlapsEdge(Vec3 origin, Vec3 axis, double length, Vec3 from, Vec3 to) {
        double scale = Math.max(length, Math.max(planarMagnitude(origin),
                Math.max(planarMagnitude(from), planarMagnitude(to))));
        double rounding = 8 * Math.ulp(Math.max(1, scale));
        var first = from.subtract(origin);
        var second = to.subtract(origin);
        if (Math.abs(axis.x * first.z - axis.z * first.x) > rounding
                || Math.abs(axis.x * second.z - axis.z * second.x) > rounding) return false;
        double a = first.dot(axis);
        double b = second.dot(axis);
        return Math.min(length, Math.max(a, b)) - Math.max(0, Math.min(a, b)) > CONTACT_EPSILON;
    }

    private static double planarMagnitude(Vec3 point) {
        return Math.max(Math.abs(point.x), Math.abs(point.z));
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
