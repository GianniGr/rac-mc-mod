package com.github.giannigr.racmc.gameplay.clank;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class Rac1ClankGearBridgeTest {
    @Test void deathClearsPreviewAndRespawnProjectsOnlyPermanentBack() {
        var physical = new Rac1ClankEquipment(true, true, false, true, Rac1ClankEquipment.Module.HELI);
        for (var back : java.util.List.of(Rac1ClankEquipment.EMPTY, physical)) {
            var session = new Rac1ClankSession(UUID.randomUUID(), 1, back);
            for (int life = 0; life < 2; life++) {
                session.testEquipment(Rac1ClankEquipment.Module.THRUSTER);
                assertTrue(session.testHydro());

                session.gearEquipment(Rac1ClankEquipment.EMPTY);
                session.invalidate();
                var death = session.snapshot(30);
                assertEquals(Rac1ClankEquipment.EMPTY, death.equipment());

                session.gearEquipment(back);
                session.invalidate();
                var replacement = session.snapshot(30);
                assertTrue(replacement.epoch() > death.epoch());
                assertEquals(back, replacement.equipment());
                assertEquals(Rac1ClankEquipment.Module.NONE, session.fixture());
                assertFalse(session.hydroAvailable(false));
                assertEquals(back.worn(), session.hydroAvailable(true));
            }
        }
    }

    @Test void identicalHeliGearAndHeliFixtureKeepSeparateHydroAccess() {
        var id = UUID.randomUUID();
        var heliBack = new Rac1ClankEquipment(true, true, false, true, Rac1ClankEquipment.Module.HELI);
        var session = new Rac1ClankSession(id, 1, heliBack);
        assertFalse(session.testHydro());
        session.testEquipment(Rac1ClankEquipment.Module.HELI);
        assertEquals(heliBack, session.equipment());
        assertTrue(session.testHydro());
        session.invalidate(); // Native dimension changes retain an active temporary session.
        assertTrue(session.testHydro());
        session.testEquipment(Rac1ClankEquipment.Module.THRUSTER);
        assertTrue(session.equipment().thrusterOwned());
        assertTrue(session.testHydro());
        session.gearEquipment(heliBack); // Gear projection after an explicit change or respawn.
        assertEquals(heliBack, session.equipment());
        assertFalse(session.testHydro());
        session.testEquipment(Rac1ClankEquipment.Module.NONE);
        assertEquals(Rac1ClankEquipment.EMPTY, session.equipment());
        assertFalse(session.testHydro());
    }

    @Test void creativePhysicalBackAdmitsHydroWithoutChangingSurvivalOrTheDurableProjection() {
        var back = new Rac1ClankEquipment(true, true, false, true, Rac1ClankEquipment.Module.HELI);
        var session = new Rac1ClankSession(UUID.randomUUID(), 1, back);
        assertFalse(session.testHydro(), "The released fixture-only gate rejected this worn Creative Back");
        assertFalse(session.hydroAvailable(false));
        assertTrue(session.hydroAvailable(true));
        assertEquals(Rac1ClankEquipment.Module.NONE, session.fixture());
        session.testEquipment(Rac1ClankEquipment.Module.THRUSTER);
        assertEquals(Rac1ClankEquipment.Module.THRUSTER, session.fixture());
        assertTrue(session.hydroAvailable(false), "Existing explicit test sessions still work");
        session.gearEquipment(back);
        assertEquals(back, session.equipment(), "Dismissing an overlay restores the same physical Back");
        assertEquals(Rac1ClankEquipment.Module.NONE, session.fixture());
        assertFalse(session.hydroAvailable(false));
        session.gearEquipment(new Rac1ClankEquipment(true, true, false, false, Rac1ClankEquipment.Module.HELI));
        assertFalse(session.hydroAvailable(true));
    }
}
