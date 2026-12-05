package com.github.giannigr.racmc.gameplay.collision;

import static com.github.giannigr.racmc.gameplay.collision.MagneticSurfaceProbe.Status.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.github.giannigr.racmc.gameplay.collision.MagneticSurfaceProbe.Admission;
import com.github.giannigr.racmc.gameplay.collision.MagneticSurfaceProbe.Scene;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision.Census;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision.Result;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class MagneticSurfaceProbeTest {
    private static final Vec3 FROM = new Vec3(0, 2, 0);
    private static final Vec3 TO = new Vec3(0, -1, 0);

    @Test
    void preservesFullByteOnlyForBakedFrontFaces() {
        var admission = admission(List.of(floor(0)), List.of(0xe2), 1);
        var hit = MagneticSurfaceProbe.clip(scene(admission), FROM, TO).contact().orElseThrow();
        assertEquals(0xe2, hit.rawSurfaceByte());
        assertEquals(Vec3.ZERO, hit.hit().point());
        assertEquals(BLOCKED, MagneticSurfaceProbe.clip(scene(admission), TO, FROM).status());
        assertEquals(BLOCKED, down(admission(List.of(floor(0)), List.of(0x102), 1)));
        assertEquals(BLOCKED, down(admission(List.of(floor(0)), List.of(2), 0)));
    }

    @Test
    void closestBakedOrdinaryBackFaceOrAppendedFaceOccludesMagneticFloor() {
        var high = floor(1);
        var reversed = new Triangle(high.a(), high.c(), high.b());
        assertEquals(BLOCKED, down(admission(List.of(floor(0), high), List.of(2, 7), 2)));
        assertEquals(BLOCKED, down(admission(List.of(floor(0), reversed), List.of(2, 2), 2)));
        assertEquals(BLOCKED, down(admission(List.of(floor(0), high), List.of(2, 2), 1)));
        assertEquals(CONTACT, down(admission(List.of(high, floor(0)), List.of(0x62, 7), 1)));
    }

    @Test
    void equivalentCoplanarSplitResolvesButConflictingOrOverlappingTiesDoNot() {
        var a = new Vec3(-2, 0, -2);
        var b = new Vec3(-2, 0, 2);
        var c = new Vec3(2, 0, 2);
        var split = List.of(new Triangle(a, b, c), new Triangle(a, c, new Vec3(2, 0, -2)));
        assertEquals(CONTACT, down(admission(split, List.of(0x62, 0x62), 2)));
        assertEquals(AMBIGUOUS, down(admission(split, List.of(0x62, 0x42), 2)));
        assertEquals(AMBIGUOUS, down(admission(split, List.of(2, 7), 2)));
        assertEquals(AMBIGUOUS, down(admission(split, List.of(2, 2), 1)));
        var tilted = new Triangle(new Vec3(-2, -1, -2), new Vec3(0, 0, 2), new Vec3(2, 1, -2));
        assertEquals(AMBIGUOUS, down(admission(List.of(floor(0), tilted), List.of(2, 2), 2)));
        assertEquals(AMBIGUOUS, down(admission(List.of(floor(0), floor(0)), List.of(2, 2), 2)));
    }

    @Test
    void foreignMeshesAndOccupiedVolumesCanOccludeButNeverSupport() {
        var ground = admission(List.of(floor(0)), List.of(2), 1);
        var empty = admission(List.of(), List.of(), 0);
        var placed = new TriangleMesh.Placed(new TriangleMesh(List.of(floor(0))), new Vec3(0, .5, 0),
                new AABB(-2, .5, -2, 2, .5, 2));
        var tiedBox = new AABB(-.1, -.2, -.1, .1, 0, .1);
        var containingStart = new AABB(-.1, .5, -.1, .1, 2.5, .1);
        var behindGround = tiedBox.move(0, -.2, 0);
        assertEquals(BLOCKED, MagneticSurfaceProbe.clip(
                new Scene(ground, area -> true, List.of(placed), List.of()), FROM, TO).status());
        assertEquals(BLOCKED, MagneticSurfaceProbe.clip(
                new Scene(empty, area -> true, List.of(placed), List.of()), FROM, TO).status());
        for (var blocker : List.of(tiedBox, containingStart)) {
            assertEquals(BLOCKED, MagneticSurfaceProbe.clip(
                    new Scene(ground, area -> true, List.of(), List.of(blocker)), FROM, TO).status());
        }
        assertEquals(CONTACT, MagneticSurfaceProbe.clip(
                new Scene(ground, area -> true, List.of(), List.of(behindGround)), FROM, TO).status());
        assertEquals(MISSING, down(empty));
    }

    @Test
    void rayLyingAlongARealFaceIsAmbiguousBeforeADeeperMagneticHit() {
        var alongRay = new Triangle(new Vec3(0, .5, -1), new Vec3(0, 1.5, 0), new Vec3(0, .5, 1));
        var offRay = new Triangle(new Vec3(0, .5, 1), new Vec3(0, 2, 1), new Vec3(0, 2, 2));
        assertEquals(AMBIGUOUS, down(admission(List.of(floor(0), alongRay), List.of(2, 7), 2)));
        assertEquals(CONTACT, down(admission(List.of(floor(0), offRay), List.of(2, 7), 2)));
    }

    @Test
    void absentOrUnloadedAdmissionIsNotAir() {
        assertEquals(UNAVAILABLE, down(null));
        var ground = admission(List.of(floor(0)), List.of(2), 1);
        assertEquals(UNAVAILABLE, MagneticSurfaceProbe.clip(
                new Scene(ground, area -> false, List.of(), List.of()), FROM, TO).status());
    }

    private static MagneticSurfaceProbe.Status down(Admission admission) {
        return MagneticSurfaceProbe.clip(scene(admission), FROM, TO).status();
    }

    static Triangle floor(double y) {
        return new Triangle(new Vec3(-2, y, -2), new Vec3(0, y, 2), new Vec3(2, y, -2));
    }

    static Scene scene(Admission admission) {
        return new Scene(admission, area -> true, List.of(), List.of());
    }

    static Admission admission(List<Triangle> triangles, List<Integer> raw, int bakedCount) {
        return new Admission(new Result(new TriangleMesh(triangles), raw, List.of(), List.of(), Optional.empty(),
                "synthetic", new Census(0, 0, 0, 0, 0, 0, Map.of()), bakedCount, 1));
    }
}
