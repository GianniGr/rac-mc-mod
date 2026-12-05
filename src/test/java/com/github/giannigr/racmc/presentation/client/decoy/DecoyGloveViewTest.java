package com.github.giannigr.racmc.presentation.client.decoy;

import com.github.giannigr.racmc.games.rac1.asset.decoy.DecoyGloveArt;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.presentation.client.glove.GloveCuffContactEvidence;
import com.github.giannigr.racmc.gameplay.weapons.bomb.BombGlovePose;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class DecoyGloveViewTest {
    @Test void castCrossesReleaseExactlyOnceAndRecovers() {
        assertEquals(0, DecoyGloveView.cast(0).release());
        assertEquals(1, DecoyGloveView.cast(2.7f).draw(), .005f);
        assertTrue(DecoyGloveView.cast(4.9f).release() < 1);
        assertEquals(1, DecoyGloveView.cast(BombGlovePose.WINDUP_TICKS - 1).release());
        assertTrue(DecoyGloveView.cast(8).follow() > .99f);
        assertEquals(0, DecoyGloveView.cast(20).release());
    }

    public static void verify(DecoyGloveArt.Media media) {
        var glove = DecoyGloveView.sample(media.glove(), 1, 0, true);
        var decoy = DecoyGloveView.sample(media.decoy(), 0, 0, false);
        var open = DecoyGloveView.sample(media.decoy(), 2, 0, false);
        var bounds = Rac1ImportedItemPose.bounds(glove.vertices());
        assertTrue(glove.seat().isFinite());
        assertEquals(.536f, bounds[5] - bounds[2], .001f);
        assertEquals(.01877f, glove.seat().x, .0001f);
        assertEquals(-.1661f, glove.seat().y, .0001f);
        assertEquals(.3135f, glove.seat().z, .0001f);
        float[] deployedBounds = Rac1ImportedItemPose.bounds(open.vertices());
        float sourceStature = deployedBounds[4] - deployedBounds[1];
        assertEquals(1.56843f, sourceStature, .0001f);
        assertEquals(1.11379, sourceStature / 1.408196092, .0001);
        assertEquals(.64f, DecoyRenderer.deployedHeight(DecoyRenderer.WORLD_SCALE, 0), .00001);
        float heightScale = DecoyRenderer.deployedHeight(DecoyRenderer.WORLD_SCALE, 1);
        assertEquals(1.16064f, heightScale * sourceStature, .0001);
        float sole = DecoyRenderer.sole(open.vertices());
        var deployed = new Matrix4f().translate(0, -sole * heightScale, 0)
                .scale(DecoyRenderer.WORLD_SCALE, heightScale, DecoyRenderer.WORLD_SCALE);
        assertEquals(0, deployed.transformPosition(new Vector3f(0, sole, 0)).y, .00001);
        assertEquals(.64f, deployed.transformDirection(new Vector3f(1, 0, 0)).x, .00001);
        assertEquals(.64f, deployed.transformDirection(new Vector3f(0, 0, 1)).z, .00001);
        for (boolean left : new boolean[]{false, true}) {
            int side = left ? -1 : 1;
            for (boolean slim : new boolean[]{false, true}) {
                var palm = DecoyGloveView.palm(glove, left, slim);
                var seat = palm.transformPosition(new Vector3f(glove.seat()));
                assertEquals(side * (slim ? .018 : .024), seat.x, .00001);
                assertEquals(.02, seat.y, .00001);
                assertEquals(.02, seat.z, .00001);
                var nativeArm = new Matrix4f().rotateX((float) -Math.PI / 2).rotateY((float) Math.PI).mul(palm);
                assertEquals(1, nativeArm.transformDirection(new Vector3f(0, 0, 1)).normalize().y, .00001);
                assertEquals(1, nativeArm.transformDirection(new Vector3f(0, 1, 0)).normalize().z, .00001);
                assertEquals(slim ? DecoyGloveView.SLIM_PALM_SCALE : DecoyGloveView.PALM_SCALE,
                        palm.getScale(new Vector3f()).z, .00001);
                for (float age : new float[]{0, 2.7f, 4.8f, 8}) {
                    var cast = DecoyGloveView.cast(age);
                    var tilted = new Matrix4f(palm).translate(glove.seat()).rotateX(DecoyGloveRendering.palmPitch(cast))
                            .translate(-glove.seat().x, -glove.seat().y, -glove.seat().z);
                    assertEquals(0, tilted.transformPosition(new Vector3f(glove.seat())).distance(seat), .00001);
                    GloveCuffContactEvidence.verify(glove.vertices(), media.glove().mesh().indices(), tilted,
                            DecoyGloveRendering.cuffProfile(slim, cast), left, slim, "Decoy Glove age " + age);
                }
            }
            for (int fov : new int[]{60, 70, 90}) {
                for (float aspect : new float[]{4f / 3, 16f / 9, 21f / 9}) {
                    var projection = new Matrix4f().perspective((float) Math.toRadians(fov), aspect, .05f, 64);
                    for (float age : new float[]{0, 2.7f, 4.8f, 8}) {
                        var fit = DecoyGloveView.firstPerson(projection, left, glove, DecoyGloveView.cast(age));
                        assertNotNull(fit);
                        var clip = new Matrix4f(projection).mul(fit);
                        float minX = 1, maxX = -1, minY = 1, maxY = -1;
                        var v = new Vector3f();
                        for (int i = 0; i < glove.vertices().length; i += 3) {
                            v.set(glove.vertices()[i], glove.vertices()[i + 1], glove.vertices()[i + 2]);
                            clip.transformProject(v);
                            assertTrue(v.isFinite() && v.z > -1 && v.z < 1);
                            assertTrue(side * v.x >= .129f && side * v.x <= 1.031f && v.y <= -.079f
                                    && v.y >= -1.081f, "Glove leaves the low outer lane");
                            minX = Math.min(minX, v.x);
                            maxX = Math.max(maxX, v.x);
                            minY = Math.min(minY, v.y);
                            maxY = Math.max(maxY, v.y);
                        }
                        assertTrue((maxX - minX) * (maxY - minY) > .05f, "Glove became unreadably small");
                        if (age <= 4.8f) {
                            var seat = fit.transformPosition(new Vector3f(glove.seat()));
                            if (age == 0) {
                                assertEquals(.54f * side, projection.transformProject(new Vector3f(seat)).x, .00001);
                            }
                            for (int i = 0; i < decoy.vertices().length; i += 3) {
                                v.set(decoy.vertices()[i], decoy.vertices()[i + 1], decoy.vertices()[i + 2])
                                        .mul(DecoyGloveView.HELD_SCALE).add(seat);
                                projection.transformProject(v);
                                assertTrue(v.isFinite() && side * v.x > .13f, "Loaded decoy obscures the aim center");
                            }
                        }
                    }
                    var release = DecoyGloveView.cast(BombGlovePose.WINDUP_TICKS - 1);
                    var releaseFit = DecoyGloveView.firstPerson(projection, left, glove, release);
                    assertEquals(.85f, releaseFit.getScale(new Vector3f()).x, .00001,
                            "Keep the original close-range shell size at the world-palm join");
                }
            }
        }
    }
}
