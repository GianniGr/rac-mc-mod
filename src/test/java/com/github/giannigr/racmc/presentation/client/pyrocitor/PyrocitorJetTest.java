package com.github.giannigr.racmc.presentation.client.pyrocitor;

import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import static org.junit.jupiter.api.Assertions.*;

class PyrocitorJetTest {
    private static final Vec3 ORIGIN = Vec3.ZERO;
    private static final Vec3 END = new Vec3(0, 0, 6);

    @Test void freshFlowFillsTheAcceptedSpanAndMovesWithoutLengtheningIt() {
        var span = PyrocitorJet.fit(ORIGIN, END, null, (from, to) -> null);
        assertNotNull(span);
        var first = span.cells(0, 0, 0);
        assertEquals(21, first.size());
        for (double time : new double[]{0, .45, 1.99, 3.01, 6.99}) {
            var cells = span.cells(time, time, 0);
            assertEquals(0, cells.getFirst().begin());
            assertEquals(6, cells.getLast().end());
            for (int i = 1; i < cells.size(); i++) assertTrue(cells.get(i).begin() < cells.get(i - 1).end());
        }
        assertTrue(span.width(6) > span.width(0));
        assertNotEquals(first, span.cells(.45, 0, 0));
        assertEquals(.5, span.cells(0, 3.5, 0).getFirst().fade());
        assertTrue(span.cells(7, 7, 0).isEmpty());
    }

    @Test void everyFractionalCellRunsStraightFromTheRenderedLipToThePaidTip() {
        var lip = new Vec3(.22, -.18, .19);
        var bore = new Vec3(-.12, .09, 1).normalize();
        var jet = PyrocitorJet.fit(ORIGIN, END, new PyrocitorJet.Socket(lip, bore), (from, to) -> null);
        assertNotNull(jet);
        assertEquals(lip, jet.at(0));
        Vec3 line = END.subtract(lip);
        for (var cell : jet.cells(20.37, 3.37, 1)) {
            var begin = jet.at(cell.begin());
            var end = jet.at(cell.end());
            assertEquals(0, begin.subtract(lip).cross(line).length(), 1e-10);
            assertEquals(0, end.subtract(lip).cross(line).length(), 1e-10);
            assertTrue(begin.z >= lip.z && end.z <= END.z);
        }
        assertTrue(jet.at(jet.length()).distanceTo(END) < 1e-10);
    }

    @Test void aShorterWallOrRejectedSocketCanOnlyReduceCoverage() {
        var wall = new Vec3(0, 0, 1.74);
        var span = PyrocitorJet.fit(ORIGIN, END, null, (from, to) -> to.equals(END) ? wall : null);
        assertNotNull(span);
        assertEquals(1.69, span.length(), 1e-6);
        assertEquals(span.length(), span.cells(1, 0, 0).getLast().end());
        var beyondHit = new PyrocitorJet.Socket(new Vec3(.28, 0, 1.2), new Vec3(0, 0, 1));
        var shortEnd = END.scale(.1);
        var shortSpan = PyrocitorJet.fit(ORIGIN, shortEnd, beyondHit, (from, to) -> null);
        assertNotNull(shortSpan);
        assertEquals(ORIGIN, shortSpan.at(0));
        assertEquals(shortEnd, shortSpan.at(shortSpan.length()));
        var behind = new PyrocitorJet.Socket(new Vec3(.22, 0, -.01), new Vec3(0, 0, 1));
        var bounded = PyrocitorJet.fit(ORIGIN, END, behind, (from, to) -> null);
        assertNotNull(bounded);
        assertEquals(ORIGIN, bounded.at(0));
        var lip = new Vec3(.2, 0, 0);
        var socket = new PyrocitorJet.Socket(lip, new Vec3(0, 0, 1));
        for (Vec3 barrierStart : List.of(ORIGIN, lip)) {
            var safe = PyrocitorJet.fit(ORIGIN, END, socket,
                    (from, to) -> from.equals(barrierStart) && (from.equals(lip) || to.equals(lip))
                            ? from.lerp(to, .5) : null);
            assertNotNull(safe);
            assertEquals(ORIGIN, safe.at(0));
        }
        var shortButOpen = PyrocitorJet.fit(ORIGIN, shortEnd, socket, (from, to) -> null);
        assertEquals(ORIGIN, shortButOpen.at(0)); // Sideways emergence from the bore is unsuitable.
        var clippedJoin = PyrocitorJet.fit(ORIGIN, END, socket,
                (from, to) -> from.equals(ORIGIN) && to.equals(END) ? wall : null);
        assertEquals(lip, clippedJoin.at(0));
        assertEquals(1.69, clippedJoin.at(clippedJoin.length()).z, 1e-6);
        assertNull(PyrocitorJet.fit(ORIGIN, END, null, (from, to) -> ORIGIN));
        assertNull(PyrocitorJet.fit(ORIGIN, ORIGIN, null, (from, to) -> null));
    }

    @Test void angledCardRejectsAnInteriorSolidButKeepsAnOpenCornerAndNeverExtendsPastItsEnd() {
        var card = List.of(new Vec3(-.1, 0, 5.5), new Vec3(.1, 0, 5.5),
                new Vec3(.4, 0, 6), new Vec3(0, 0, 6));
        assertTrue(PyrocitorJet.intersectsCard(card, new AABB(.10, -.01, 5.73, .13, .01, 5.76)));
        assertFalse(PyrocitorJet.intersectsCard(card, new AABB(.34, -.01, 5.73, .37, .01, 5.76)));
        assertFalse(PyrocitorJet.intersectsCard(card, new AABB(.10, -.01, 6.01, .13, .01, 6.04)));
        assertFalse(PyrocitorJet.intersectsCard(card, new AABB(.10, .01, 5.73, .13, .04, 5.76)));
    }

    @Test void handProjectionLiftsTheSameNozzleAndBoreAtAcceptedDepth() {
        var hand = new Matrix4f().perspective((float) Math.toRadians(58), 16f / 9, .05f, 160);
        var world = new Matrix4f().perspective((float) Math.toRadians(84), 16f / 9, .05f, 160);
        var bob = new Matrix4f().rotateX(.037f).rotateY(-.026f).rotateZ(.029f);
        var viewForward = new Vec3(0, 0, -1);
        var accepted = new Vec3(.23, -.32, -.65);
        for (int side : new int[]{-1, 1}) {
            var lip = bob.transformPosition(new Vector3f(side * .38f, -.34f, -2.35f));
            var bore = bob.transformDirection(new Vector3f(0, 0, -1));
            var result = PyrocitorView.lift(hand, new Matrix4f(world).invert(), lip, bore,
                    ORIGIN, viewForward, accepted);
            assertNotNull(result);
            var expected = hand.transformProject(new Vector3f(lip));
            var actual = world.transformProject(new Vector3f((float) result.lip().x,
                    (float) result.lip().y, (float) result.lip().z));
            assertEquals(expected.x, actual.x, 1e-5);
            assertEquals(expected.y, actual.y, 1e-5);
            assertEquals(-.651, result.lip().z, 1e-6);
            assertTrue(result.bore().dot(viewForward) > .99);
        }
    }
}
