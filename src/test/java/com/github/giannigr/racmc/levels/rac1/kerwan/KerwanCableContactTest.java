package com.github.giannigr.racmc.levels.rac1.kerwan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class KerwanCableContactTest {
    // Row 0 endpoints and first supported stance from the retained Original v2 survey.
    private static final Vec3 START = new Vec3(-48.98290252685547, 83.62665557861328, -34.18106269836426);
    private static final Vec3 END = new Vec3(-87.34663391113281, 63.56800651550293, -43.14724540710449);
    private static final Vec3 ENTRY = new Vec3(-49.848510294505814, 81.11328125, -34.38336829062055);
    private static final Vec3 DIRECTION = END.subtract(START).normalize();
    private static final Vec3 DOWNHILL = new Vec3(DIRECTION.x, 0, DIRECTION.z).normalize();
    private static final Vec3 TRANSVERSE = new Vec3(-DOWNHILL.z, 0, DOWNHILL.x);
    // The test isolates contact geometry from the retail sphere and live full-body/landing checks.
    private static final KerwanCableLayout.Route ROUTE = route(START, 16);

    @Test
    void centeredProbeFindsFirstRisingSampleWhenUphillHandMisses() {
        var feet = ENTRY.add(0, .42, 0);
        assertEquals(-1, facing(feet, DOWNHILL.scale(-1)));
        assertTrue(facing(feet, DOWNHILL) >= 0);
        double progress = KerwanCableLayout.contactBelowEntry(ROUTE, feet, false);
        assertTrue(progress >= 0 && progress <= KerwanCableLayout.ENTRY_PROGRESS);
        assertEquals(0, ROUTE.railFeet(progress).add(ROUTE.handOffset())
                .distanceTo(START.add(DIRECTION.scale(progress))), 1e-12);
    }

    @Test
    void centeredProbeStillRequiresEntryFootprintSphereAndOriginalVerticalBand() {
        assertEquals(-1, KerwanCableLayout.contactBelowEntry(ROUTE, ENTRY, false));
        assertTrue(KerwanCableLayout.contactBelowEntry(ROUTE, ENTRY, true) >= 0);

        var feet = ENTRY.add(0, .42, 0);
        assertEquals(-1, KerwanCableLayout.contactBelowEntry(ROUTE, feet.add(TRANSVERSE.scale(.226)), true));
        assertEquals(-1, KerwanCableLayout.contactBelowEntry(ROUTE, feet.add(DOWNHILL.scale(4)), true));
        assertEquals(-1, KerwanCableLayout.contactBelowEntry(route(END, 16), feet, true));
    }

    @Test
    void originalFacingProbeStillFindsSideContactOutsideTheCenteredFootprint() {
        var feet = ENTRY.add(0, .7532, 0).add(TRANSVERSE.scale(.5));
        double progress = facing(feet, TRANSVERSE.scale(-1));
        assertTrue(progress >= 0 && progress <= KerwanCableLayout.ENTRY_PROGRESS);
        assertEquals(-1, KerwanCableLayout.contactBelowEntry(ROUTE, feet, false));
    }

    private static double facing(Vec3 feet, Vec3 forward) {
        return KerwanCableLayout.contact(ROUTE, feet.add(KerwanCableLayout.handOffset(forward)), false);
    }

    private static KerwanCableLayout.Route route(Vec3 sphere, double radiusSquared) {
        return new KerwanCableLayout.Route(0, START, END, DIRECTION, KerwanCableLayout.handOffset(DOWNHILL),
                sphere, radiusSquared, ENTRY, List.of(), Vec3.ZERO);
    }
}
