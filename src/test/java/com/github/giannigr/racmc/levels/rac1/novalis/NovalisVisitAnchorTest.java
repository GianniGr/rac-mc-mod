package com.github.giannigr.racmc.levels.rac1.novalis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisVisitAnchor.Phase;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

final class NovalisVisitAnchorTest {
    private static final NovalisReturnAnchor BERTH = new NovalisReturnAnchor(new Vec3(21.5, 65, -38.5), 65, 0, true);

    @Test
    void aridiaPersistsOnlyItsTypedVisitAndExactBerth() {
        var visit = new NovalisVisitAnchor(BERTH, Phase.ARIDIA);
        var saved = visit.save();
        assertEquals(3, saved.getInt("version"));
        assertEquals("aridia_landing", saved.getString("route"));
        assertEquals(java.util.Set.of("version", "route", "overworld"), saved.getAllKeys());
        assertEquals(AridiaLevel.KEY, visit.phase().level);
        assertTrue(visit.phase().preparesBerthOnDemand());
        assertEquals(visit, NovalisVisitAnchor.read(saved));
        saved.put("overworld", new NovalisReturnAnchor(BERTH.feet(), BERTH.yaw(), BERTH.pitch()).save());
        assertNull(NovalisVisitAnchor.read(saved));
    }

    @Test
    void betaFormatsRemainDirectRoomReturnsEvenForShipBerths() {
        var operator = new NovalisReturnAnchor(new Vec3(-0.5, 70, 31.5), 180, 10);
        for (var anchor : new NovalisReturnAnchor[]{operator, BERTH}) {
            var stored = anchor.save();
            var visit = NovalisVisitAnchor.read(stored);
            assertEquals(Phase.LEGACY_ROOM, visit.phase());
            assertEquals(NovalisGoldRoom.LEVEL, visit.phase().level);
            assertEquals(anchor, visit.overworld());
            assertEquals(stored, visit.save());
        }
    }

    @Test
    void newPhasesRetainAnIdenticalBerthWithNoExteriorCoordinates() {
        var landing = new NovalisVisitAnchor(BERTH, Phase.EXTERIOR);
        var linked = new NovalisVisitAnchor(BERTH, Phase.LINKED_ROOM);
        var kerwan = new NovalisVisitAnchor(BERTH, Phase.KERWAN);
        assertEquals(3, landing.save().getInt("version"));
        assertEquals(NovalisLevel.LEVEL, landing.phase().level);
        assertEquals(NovalisGoldRoom.LEVEL, linked.phase().level);
        assertEquals(landing, NovalisVisitAnchor.read(landing.save()));
        assertEquals(linked, NovalisVisitAnchor.read(linked.save()));
        assertEquals(kerwan, NovalisVisitAnchor.read(kerwan.save()));
        assertEquals(KerwanLevel.LEVEL, kerwan.phase().level);
        assertEquals("kerwan_landing", kerwan.save().getString("route"));
        assertEquals(landing.save().getCompound("overworld"), linked.save().getCompound("overworld"));
        assertEquals(java.util.Set.of("version", "route", "overworld"), linked.save().getAllKeys());
    }

    @Test
    void kerwanUsesTheMeasuredHeroStandAndDistinctShipPlacement() {
        assertEquals("racmc:kerwan", KerwanLevel.LEVEL.location().toString());
        assertEquals(new Vec3(.5, 65, .5), KerwanLevel.sourceToWorld(263.9819641113281, 102.09247589111328, 54.5));
        assertEquals(new Vec3(3, 5, -4), KerwanLevel.sourceToWorldDirection(3, 4, 5));
        assertEquals(180, KerwanLevel.ARRIVAL_YAW, .0001);
        var ship = KerwanLevel.sourceToWorld(248.46194458007812, 98.92123413085938, 55.5);
        assertEquals(-11.140015, ship.x, .00001);
        assertEquals(65.75, ship.y);
        assertEquals(2.878431, ship.z, .00001);
        assertEquals(-50.337, KerwanLevel.sourceToWorldYaw(-.6922565698623657), .001);
    }

    @Test
    void invalidRouteAndInvalidBerthCannotProduceLinkedReturn() {
        var linked = new NovalisVisitAnchor(BERTH, Phase.LINKED_ROOM);
        var tag = linked.save();
        tag.putString("route", "forged_partner");
        assertNull(NovalisVisitAnchor.read(tag));
        tag = linked.save();
        tag.putInt("version", 4);
        assertNull(NovalisVisitAnchor.read(tag));
        tag = linked.save();
        tag.getCompound("overworld").putInt("version", 1);
        assertNull(NovalisVisitAnchor.read(tag));
        tag = linked.save();
        tag.getCompound("overworld").putDouble("y", Double.POSITIVE_INFINITY);
        assertNull(NovalisVisitAnchor.read(tag));
        assertThrows(IllegalArgumentException.class, () -> new NovalisVisitAnchor(
                new NovalisReturnAnchor(Vec3.ZERO, 0, 0), Phase.KERWAN));
    }

    @Test
    void operatorPhasesKeepTheOnFootPoseAndRejectShipOnlyRoutes() {
        var origin = new NovalisReturnAnchor(new Vec3(2.75, 65, -5.25), 27, -16);
        for (var phase : new Phase[]{Phase.EXTERIOR, Phase.LINKED_ROOM}) {
            var visit = new NovalisVisitAnchor(origin, phase);
            assertEquals(4, visit.save().getInt("version"));
            assertEquals(visit, NovalisVisitAnchor.read(visit.save()));
        }
        var tag = new NovalisVisitAnchor(origin, Phase.EXTERIOR).save();
        tag.putString("route", "rilgar_landing");
        assertNull(NovalisVisitAnchor.read(tag));
    }

    @Test
    void recoveryAndKnownCheckpointSurviveRestartWithoutStoringClientCoordinates() {
        var visit = new NovalisVisitAnchor(BERTH, Phase.LINKED_ROOM, true, PlanetCheckpoint.NOVALIS_CRATER);
        var tag = visit.save();
        assertEquals(visit, NovalisVisitAnchor.read(tag));
        assertEquals("novalis/crater", tag.getString("checkpoint"));
        assertEquals(BERTH.save(), tag.getCompound("overworld"));
        tag.putString("route", "aridia_landing");
        assertNull(NovalisVisitAnchor.read(tag).checkpoint());
        tag.putString("route", "novalis_gold_link");
        tag.putString("checkpoint", "novalis/unverified");
        assertNull(NovalisVisitAnchor.read(tag).checkpoint());
    }

    @Test
    void exteriorAndGoldRoomUseSeparateVerifiedTransforms() {
        assertEquals("racmc:novalis", NovalisLevel.LEVEL.location().toString());
        Vec3 origin = NovalisLevel.SOURCE_ORIGIN;
        assertEquals(NovalisLevel.WORLD_ORIGIN, NovalisLevel.sourceToWorld(origin.x, origin.y, origin.z));
        Vec3 pad = NovalisLevel.sourceToWorld(158.973312, 139.313293, 60);
        assertEquals(-2.16775525, pad.x, 1.0e-8);
        assertEquals(65, pad.y);
        assertEquals(-1.68986125, pad.z, 1.0e-8);
        assertEquals(new Vec3(3, 5, -4), NovalisLevel.sourceToWorldDirection(3, 4, 5));
        assertEquals(-90, NovalisLevel.sourceToWorldYaw(0));
        assertEquals(156.13667, NovalisLevel.sourceToWorldYaw(1.987290), .00001);
        assertEquals(164.65, NovalisGoldRoom.PAD_YAW, .01);
        for (double yaw : new double[]{0, 1.987290, 1.838649, Math.PI / 2, -Math.PI / 2, Math.PI}) {
            Vec3 expected = NovalisLevel.sourceToWorldDirection(Math.cos(yaw), Math.sin(yaw), 0);
            Vec3 facing = Vec3.directionFromRotation(0, NovalisLevel.sourceToWorldYaw(yaw));
            assertTrue(expected.distanceToSqr(facing) < 1.0e-8, "forward axis " + yaw);
        }
        assertEquals(new Vec3(8.5, 65, 8.5), NovalisGoldRoom.PAD_POSITION);
    }
}
