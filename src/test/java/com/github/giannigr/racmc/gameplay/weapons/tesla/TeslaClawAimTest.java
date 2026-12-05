package com.github.giannigr.racmc.gameplay.weapons.tesla;

import com.github.giannigr.racmc.gameplay.weapons.tesla.TeslaClawAim.Aim;
import com.github.giannigr.racmc.gameplay.weapons.tesla.TeslaClawAim.Candidate;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TeslaClawAimTest {
    private static final Vec3 EYE = new Vec3(0, 1.62, 0);
    private static final Vec3 MUZZLE = new Vec3(-.26, 1.36, .46);
    private static final Vec3 FORWARD = new Vec3(0, 0, 1);

    @Test void nearerVillagerWinsBeforeCenterScoreOrAssistedLock() {
        var near = villager("near", 9, 0, 3);
        var far = villager("far", 2, 0, 5);
        var assist = villager("assist", 1, .5, 2);
        var aim = TeslaClawAim.choose(List.of(far, assist, near), EYE, MUZZLE, FORWARD,
                () -> fail("A direct hit must take precedence over a retained lock"),
                (target, point) -> true);
        assertEquals("near", aim.target());
        assertEquals(new Vec3(0, EYE.y, 2.7), aim.point());
    }

    @Test void actualBoxEntryAndStableIdDecideDirectTiesRegardlessOfQueryOrder() {
        var nearCenter = villager("near center", 1, 0, 3);
        var earlierEntry = new Candidate<>("wide", 7, new AABB(-.3, 0, 2, .3, 2, 10), true);
        var tiedEntry = new Candidate<>("tie winner", 4, earlierEntry.bounds(), true);
        for (var order : List.of(List.of(nearCenter, earlierEntry, tiedEntry),
                List.of(tiedEntry, earlierEntry, nearCenter))) {
            var aim = TeslaClawAim.choose(order, EYE, MUZZLE, FORWARD, () -> null, (target, point) -> true);
            assertEquals("tie winner", aim.target());
            assertEquals(2, aim.point().z);
        }
    }

    @Test void coveredAndInvalidDirectCandidatesCannotHideAnAdmissibleHit() {
        var invalid = villager("invalid", 70, 0, 2);
        var covered = villager("covered", 80, 0, 3);
        var visible = villager("visible", 90, 0, 5);
        var aim = TeslaClawAim.choose(List.of(invalid, covered, visible), EYE, MUZZLE, FORWARD,
                () -> null, (target, point) -> !target.equals("invalid") && point.z > 3);
        assertEquals("visible", aim.target());

        assertNull(TeslaClawAim.choose(List.of(covered), EYE, MUZZLE, FORWARD,
                () -> null, (target, point) -> point.equals(covered.bounds().getCenter())));
    }

    @Test void validLockThenConeScoreRemainFallbacksWhenDirectPathIsEmpty() {
        var wide = villager("close but wide", 1, 1.3, 3);
        var aligned = villager("aligned", 2, .45, 5);
        var beyondRange = villager("out of range", 3, 0, 16);
        var offRay = new Candidate<>("direct only", 4, villager("", 0, .35, 3).bounds(), false);
        var candidates = List.of(wide, aligned, beyondRange, offRay);
        var retained = new Aim<>("old lock", new Vec3(2, 1, 4));
        assertSame(retained, TeslaClawAim.choose(candidates, EYE, MUZZLE, FORWARD,
                () -> retained, (target, point) -> true));
        assertEquals("aligned", TeslaClawAim.choose(candidates, EYE, MUZZLE, FORWARD,
                () -> null, (target, point) -> true).target());
    }

    private static Candidate<String> villager(String name, int id, double x, double z) {
        return new Candidate<>(name, id, new AABB(x - .3, 0, z - .3, x + .3, 1.95, z + .3), true);
    }
}
