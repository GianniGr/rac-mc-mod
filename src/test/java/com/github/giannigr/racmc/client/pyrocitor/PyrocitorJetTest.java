package com.github.giannigr.racmc.client.pyrocitor;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import static org.junit.jupiter.api.Assertions.*;

class PyrocitorJetTest {
    private static final Vec3 ORIGIN = Vec3.ZERO;
    private static final Vec3 END = new Vec3(0, 0, 4);

    @Test void freshFlowFillsTheAcceptedSpanAndMovesWithoutLengtheningIt() {
        var span = PyrocitorJet.fit(ORIGIN, END, null, (from, to) -> null);
        assertNotNull(span);
        var first = span.cells(0, 0, 0);
        assertEquals(14, first.size());
        assertEquals(0, first.getFirst().begin());
        assertEquals(4, first.getLast().end());
        for (int i = 1; i < first.size(); i++) assertTrue(first.get(i).begin() < first.get(i - 1).end());
        assertTrue(span.width(4) > span.width(0));
        assertNotEquals(first, span.cells(.45, 0, 0));
        assertEquals(.5, span.cells(0, 3.5, 0).getFirst().fade());
        assertTrue(span.cells(7, 7, 0).isEmpty());
    }

    @Test void renderedLipAndBoreJoinTheOriginalSpanWithoutMovingTheTip() {
        var lip = new Vec3(.22, -.18, .19);
        var bore = new Vec3(-.12, .09, 1).normalize();
        var jet = PyrocitorJet.fit(ORIGIN, END, new PyrocitorJet.Socket(lip, bore), (from, to) -> null);
        assertNotNull(jet);
        assertEquals(lip, jet.at(jet.start()));
        assertTrue(jet.at(jet.start() + 1e-4).subtract(lip).normalize().dot(bore) > .99999);
        assertEquals(new Vec3(0, 0, jet.join()), jet.at(jet.join()));
        assertEquals(END, jet.at(jet.length()));
        var cells = jet.cells(20, 0, 0);
        assertEquals(lip, jet.at(cells.getFirst().begin()));
        assertEquals(END, jet.at(cells.getLast().end()));
    }

    @Test void aShorterWallOrRejectedSocketCanOnlyReduceCoverage() {
        var wall = new Vec3(0, 0, 1.74);
        var span = PyrocitorJet.fit(ORIGIN, END, null, (from, to) -> to.equals(END) ? wall : null);
        assertNotNull(span);
        assertEquals(1.69, span.length(), 1e-6);
        assertEquals(span.length(), span.cells(1, 0, 0).getLast().end());
        var beyondHit = new PyrocitorJet.Socket(new Vec3(.28, 0, 1.2), new Vec3(0, 0, 1));
        var shortEnd = END.scale(.2);
        var shortSpan = PyrocitorJet.fit(ORIGIN, shortEnd, beyondHit, (from, to) -> null);
        assertNotNull(shortSpan);
        assertEquals(ORIGIN, shortSpan.at(shortSpan.start()));
        assertEquals(shortEnd, shortSpan.at(shortSpan.length()));
        var behind = new PyrocitorJet.Socket(new Vec3(.22, 0, -.01), new Vec3(0, 0, 1));
        var bounded = PyrocitorJet.fit(ORIGIN, END, behind, (from, to) -> null);
        assertNotNull(bounded);
        assertEquals(ORIGIN, bounded.at(bounded.start()));
        var lip = new Vec3(.2, 0, 0);
        var curved = PyrocitorJet.fit(ORIGIN, END, new PyrocitorJet.Socket(lip, new Vec3(0, 0, 1)),
                (from, to) -> from.equals(lip) ? from.lerp(to, .5) : null);
        assertNotNull(curved);
        assertEquals(ORIGIN, curved.at(curved.start()));
        assertNull(PyrocitorJet.fit(ORIGIN, END, null, (from, to) -> ORIGIN));
        assertNull(PyrocitorJet.fit(ORIGIN, ORIGIN, null, (from, to) -> null));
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
