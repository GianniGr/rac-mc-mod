package com.github.giannigr.racmc.client.doom;

import com.github.giannigr.racmc.asset.doom.DoomMedia;
import com.github.giannigr.racmc.client.Rac1ImportedItemPose;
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
                assertEquals(.45f * DoomGloveView.PALM_SCALE, fingers.y - wrist.y, .00001f);
                assertEquals(wrist.x, fingers.x, .00001f);
                assertEquals(wrist.z, fingers.z, .00001f);
                var dorsal = nativeJoint.transformPosition(new Vector3f(0, .1f, 0));
                assertTrue(dorsal.z > wrist.z);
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
                    }
                }
            }
        }
    }
}
