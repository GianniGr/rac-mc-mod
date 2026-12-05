package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh.Triangle;
import com.github.giannigr.racmc.gameplay.water.SubmergedPassage;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class NovalisWaterVolumeTest {
    @Test
    void markerFillsOnlyAboveTheNearestWitnessedBedAndWithinItsShore() {
        var volume = new NovalisWaterVolume(new TriangleMesh(List.of(plane(2), plane(-1))),
                List.of(plane(5)));
        assertTrue(volume.contains(new Vec3(.5, 4, .5)));
        assertFalse(volume.contains(new Vec3(.5, 5, .5)));
        assertFalse(volume.contains(new Vec3(.5, 1, .5)), "dry space below the basin bed");
        assertFalse(volume.contains(new Vec3(3.1, 4, 3.1)), "off the marker footprint");
        assertEquals(1, volume.contact(new AABB(.25, 4, .25, .75, 6, .75)).depth(), 1e-9);
    }

    @Test
    void dryVoidAndWaterfallDoNotBecomeDeepSwimmingColumns() {
        var fall = new Triangle(new Vec3(1, 1, 1), new Vec3(1, 10, 1), new Vec3(1, 1, 2));
        var volume = new NovalisWaterVolume(new TriangleMesh(List.of(plane(0))), List.of(plane(9), fall));
        assertFalse(volume.contains(new Vec3(1, 8, 1)));
        assertFalse(volume.contains(new Vec3(1, 1.5, 1.5)));
    }

    @Test
    void aWadingBodyCanTouchAtTheShoreWhileItsEyeStaysDry() {
        var volume = new NovalisWaterVolume(new TriangleMesh(List.of(plane(2))), List.of(plane(5)));
        var body = new AABB(-.4, 4.5, .25, .1, 6.3, .75);
        assertEquals(.5, volume.contact(body).depth(), 1e-9);
        assertFalse(volume.contains(new Vec3(-.15, 6.12, .5)));
        assertNull(volume.contact(body.move(-.2, 0, 0)));
        assertNull(volume.contact(body.move(0, -4.4, 0)));
    }

    @Test
    void slopedCeilingProducesBoundedDownhillCurrent() {
        var slope = new Triangle(new Vec3(0, 3, 0), new Vec3(4, 4, 0), new Vec3(0, 3, 4));
        var volume = new NovalisWaterVolume(new TriangleMesh(List.of(plane(1))), List.of(slope));
        var contact = volume.contact(new AABB(.4, 2, .4, .6, 3.5, .6));
        assertNotNull(contact);
        assertTrue(contact.current().x < 0 && contact.current().length() < .014);
        assertEquals(0, contact.current().y);
    }

    @Test
    void onlyConnectedSpaceBetweenTaggedPoolsFillsBelowTheRoof() {
        var entry = strip(-1, 1, 3);
        var exit = strip(5, 7, 3);
        var markers = new ArrayList<Triangle>(entry);
        markers.addAll(exit);
        var triangles = new ArrayList<Triangle>(strip(-3, 9, 0));
        triangles.addAll(strip(1, 5, 2));
        var solids = new TriangleMesh(triangles);
        var basin = new NovalisWaterVolume(solids, markers);
        var passage = SubmergedPassage.trace(solids, basin, entry.getFirst(), exit);
        assertEquals(1, passage.depth(3, 1, 1, 1), 1e-8);
        assertEquals(0, passage.depth(3, 1, 2.2, 2.2));
        assertEquals(0, passage.depth(3, -1, 1, 1));

        var low = new Vec3(3, -1, 0);
        var high = new Vec3(3, 3, 4);
        var side = new Vec3(3, -1, 4);
        var top = new Vec3(3, 3, 0);
        triangles.add(new Triangle(low, side, high));
        triangles.add(new Triangle(low, high, top));
        var closed = new TriangleMesh(triangles);
        var closedBasin = new NovalisWaterVolume(closed, markers);
        assertEquals(0, SubmergedPassage.trace(closed, closedBasin, entry.getFirst(), exit)
                .depth(2, 1, 1, 1));
    }

    private static List<Triangle> strip(double minX, double maxX, double y) {
        var a = new Vec3(minX, y, 0);
        var b = new Vec3(minX, y, 4);
        var c = new Vec3(maxX, y, 4);
        var d = new Vec3(maxX, y, 0);
        return List.of(new Triangle(a, b, d), new Triangle(b, c, d));
    }

    private static Triangle plane(double y) {
        return new Triangle(new Vec3(0, y, 0), new Vec3(4, y, 0), new Vec3(0, y, 4));
    }
}
