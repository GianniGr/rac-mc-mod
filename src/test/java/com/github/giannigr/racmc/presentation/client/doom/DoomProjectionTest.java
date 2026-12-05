package com.github.giannigr.racmc.presentation.client.doom;

import com.github.giannigr.racmc.games.rac1.asset.doom.DoomMedia;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.presentation.client.glove.GloveCuffContactEvidence;
import java.util.List;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class DoomProjectionTest {
    @Test void castMeetsItsReleasePoseAndReturnsToNativeCarry() {
        var windup = DoomGloveView.motion(2, -1);
        assertTrue(windup.back() > .5f);
        assertEquals(0, windup.cast());
        assertEquals(DoomGloveView.motion(5, -1), DoomGloveView.motion(-1, 0));
        assertTrue(DoomGloveView.motion(-1, 3).follow() > .9f);
        assertEquals(DoomGloveView.motion(-1, -1), DoomGloveView.motion(-1, 6));
    }

    @Test void physicalPalmsHaveTheirOwnCentersButKeepTheSameProportionalScale() {
        for (boolean left : new boolean[]{false, true}) {
            int side = left ? -1 : 1;
            for (boolean slim : new boolean[]{false, true}) {
                var nativeJoint = DoomGloveView.vanillaHand(left, slim).mul(DoomGloveView.inPalm(left, slim));
                var wrist = nativeJoint.transformPosition(new Vector3f());
                var fingers = nativeJoint.transformPosition(new Vector3f(0, 0, .45f));
                assertEquals(-side * (slim ? 1f / 32 : 1f / 16) + side * .025f, wrist.x, .00001f);
                assertEquals(.215f, wrist.y, .00001f);
                assertEquals(.45f * DoomGloveView.palmScale(slim), fingers.y - wrist.y, .00001f);
                assertEquals(wrist.x, fingers.x, .00001f);
                assertEquals(wrist.z, fingers.z, .00001f);
                var dorsal = nativeJoint.transformPosition(new Vector3f(0, .1f, 0));
                assertTrue(dorsal.z > wrist.z);
                assertEquals(.5f * .94f, nativeJoint.getScale(new Vector3f()).y
                        * DoomGloveView.carriedCanisterScale(false, slim), .00001);
            }
        }
    }

    public static void checkRetailFit(DoomMedia media) {
        var art = media.glove();
        var vertices = Rac1ImportedItemPose.sample(art, 1, 0).positions();
        var socket = DoomGloveView.socket(art, 1, 0);
        assertEquals(.0287738f, socket.x, .0001f);
        assertEquals(-.093042f, socket.y, .0001f);
        assertEquals(.285871f, socket.z, .0001f);
        for (boolean left : new boolean[]{true, false}) for (boolean slim : new boolean[]{true, false}) {
            GloveCuffContactEvidence.verify(vertices, art.mesh().indices(), DoomGloveView.inPalm(left, slim),
                    DoomItemDrawing.cuffProfile(slim), left, slim, "Glove of Doom");
        }
        var rig = media.bot().skeleton();
        // The paired toe chains point forward. The centered tail chain points back.
        assertTrue(rig.restTranslations()[3 * 26] > 0 && rig.restTranslations()[3 * 33] > 0);
        assertTrue(rig.restTranslations()[3 * 12] < 0);
        for (int seq : new int[]{0, 2, 3, 4, 6, 7}) {
            assertTrue(Rac1ImportedItemPose.sample(media.bot(), seq, 0).positions().length > 0);
        }
        var motions = List.of(DoomGloveView.motion(-1, -1), DoomGloveView.motion(2, -1),
                DoomGloveView.motion(5, -1), DoomGloveView.motion(-1, 2));
        for (float degrees : new float[]{60, 70, 90}) {
            for (float aspect : new float[]{4f / 3, 16f / 9, 21f / 9}) {
                var projection = new Matrix4f().perspective((float) Math.toRadians(degrees), aspect, .05f, 256);
                for (boolean left : new boolean[]{false, true}) {
                    for (var motion : motions) {
                        var transform = new Matrix4f(projection)
                                .mul(DoomGloveView.firstPerson(projection, left, motion, 0));
                        var palm = transform.transform(new Vector4f(socket, 1));
                        assertTrue(palm.w > .2f);
                        assertTrue(Math.abs(palm.x / palm.w) < .96f && Math.abs(palm.y / palm.w) < .96f,
                                "Loaded and release landmarks remain visible");
                        float inward = 1;
                        int screenPoints = 0;
                        for (int i = 0; i < vertices.length; i += 3) {
                            var point = transform.transform(new Vector4f(vertices[i], vertices[i + 1], vertices[i + 2], 1));
                            assertTrue(point.w > .08f, "a held vertex crossed the hand camera near plane");
                            float x = point.x / point.w, y = point.y / point.w;
                            inward = Math.min(inward, (left ? -1 : 1) * x);
                            if (Math.abs(x) < 1 && Math.abs(y) < 1) screenPoints++;
                        }
                        assertTrue(inward > .1f, "whole mesh must leave the reticle lane clear");
                        assertTrue(screenPoints > vertices.length / 5, "a usable amount of the glove stays on screen");
                        var equip = DoomGloveView.firstPerson(projection, left, motion, .35f);
                        var times = art.animations()[0].times();
                        var equipSocket = DoomGloveView.socket(art, 0, times[times.length - 1] * .65f);
                        var carried = new Matrix4f(equip).translate(equipSocket)
                                .scale(DoomGloveView.carriedCanisterScale(true, false));
                        assertEquals(.5f * .92f, carried.getScale(new Vector3f()).y, .00001);
                        var capture = new Matrix4f(projection).mul(carried).transformProject(new Vector3f());
                        var grip = new Matrix4f(projection).mul(equip).transformProject(new Vector3f(equipSocket));
                        assertEquals(0, capture.distance(grip), .00001, "Canister scale must not shift the captured palm");
                        assertTrue(grip.isFinite() && grip.z < 1 && grip.z > -1);
                    }
                }
            }
        }
    }

    @Test void agentForwardTracksTravelAndFallsBackToSteeringDuringStationaryTurns() {
        for (int yaw : new int[]{0, 45, 90, 135, 180, 225, 270, 315}) {
            float radians = (float) Math.toRadians(yaw);
            var travel = new Vector3f(-(float) Math.sin(radians), 0, (float) Math.cos(radians));
            var old = new Matrix4f().rotateY((float) Math.toRadians(180 - yaw)).transformDirection(new Vector3f(1, 0, 0));
            assertEquals(0, old.dot(travel), .00001, "Pinned renderer reproduces a 90° stride mismatch");
            var facing = new Matrix4f().rotateY((float) Math.toRadians(
                    DoomEntityDrawing.Bot.travelRotation(.08 * travel.x, .08 * travel.z, yaw + 80)));
            assertTrue(facing.transformDirection(new Vector3f(1, 0, 0)).dot(travel) > .99999f);
            assertEquals(-90 - yaw, DoomEntityDrawing.Bot.travelRotation(0, 0, yaw));
        }
    }
}
