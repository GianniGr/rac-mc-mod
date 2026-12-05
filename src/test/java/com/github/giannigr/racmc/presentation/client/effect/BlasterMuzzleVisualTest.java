package com.github.giannigr.racmc.presentation.client.effect;

import com.github.giannigr.racmc.games.rac1.asset.effect.EffectAssetRef;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.effect.EffectRuntime;
import com.github.giannigr.racmc.gameplay.effect.EffectSignal.Point;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BlasterMuzzleVisualTest {
    @Test void worldReprojectionMatchesTheHandPixelAtNativeLaunchDepth() {
        for (float fov : new float[] {60, 70, 100}) {
            var projection = new Matrix4f().perspective((float) Math.toRadians(fov), 16 / 9f, .05f, 128);
            var view = new Matrix4f().rotateX(.31f).rotateY(-1.7f);
            var forward = view.invert(new Matrix4f()).transformDirection(new Vector3f(0, 0, -1));
            var clip = projection.translate(.03f, -.1f, 0).rotateZ(.045f).mul(view);
            for (float side : new float[] {-.64f, .64f}) {
                var muzzle = new Vector3f(side, -.27f, 0);
                var direction = new Vec3(forward.x, forward.y, forward.z);
                var point = BlasterMuzzleVisual.atDepth(clip.invert(new Matrix4f()), muzzle, direction, .8);
                assertNotNull(point);
                assertEquals(.8, point.dot(direction), 1e-6);
                var screen = clip.transformProject(new Vector3f((float) point.x, (float) point.y, (float) point.z));
                assertEquals(muzzle.x, screen.x, 1e-6);
                assertEquals(muzzle.y, screen.y, 1e-6);
            }
        }
    }

    @Test void headAndTrailStartAtTheBarrelAndReturnToTheOriginalDraws() {
        var launch = new Vec3(.25, 0, -.8);
        var muzzle = new Vec3(.55, -.4, -.8);
        var draw = new EffectRuntime.Draw(23, new EffectAssetRef("0".repeat(40), 1, EffectAssetRef.Bank.PARTICLE, 32),
                EffectRuntime.Geometry.BILLBOARD, new Point(0, 0, -2),
                200000, new Point(0, 0, 0), 0xffffff70, EffectMaterial.ADDITIVE);
        var head = BlasterMuzzleVisual.place(draw, 0, launch, launch, muzzle, .8);
        assertEquals(muzzle, BlasterMuzzleVisual.vec(head.position()));
        assertEquals(draw.handle(), head.handle());
        assertEquals(0, BlasterMuzzleVisual.place(draw, 17, launch, launch, muzzle, .8).rgba() & 255);
        var atEnd = launch.add(0, 0, -BlasterMuzzleVisual.JOIN_DISTANCE);
        assertSame(draw, BlasterMuzzleVisual.place(draw, 0, atEnd, launch, muzzle, 4.8));
        assertSame(draw, BlasterMuzzleVisual.place(draw, 17, atEnd, launch, muzzle, 4.8));
        assertTrue(BlasterMuzzleVisual.displayedHead(atEnd.add(0, 0, .001), launch, muzzle)
                .distanceTo(atEnd.add(0, 0, .001)) < 1e-6);
    }

    @Test void projectedGlowIsAlreadyAtItsCappedSizeWhenTheShotLeavesTheBarrel() {
        var launch = new Vec3(.25, 0, -.8);
        var muzzle = new Vec3(.55, -.4, -.8);
        var draw = new EffectRuntime.Draw(23, new EffectAssetRef("0".repeat(40), 1, EffectAssetRef.Bank.PARTICLE, 32),
                EffectRuntime.Geometry.BILLBOARD, new Point(0, 0, -2),
                200000, new Point(0, 0, 0), 0xffffff70, EffectMaterial.ADDITIVE);
        var spawn = BlasterMuzzleVisual.place(draw, 0, launch, launch, muzzle, .8);
        var mid = BlasterMuzzleVisual.place(draw, 0, launch.add(0, 0, -1), launch, muzzle, 1.8);
        var beyondCap = BlasterMuzzleVisual.place(draw, 0, launch.add(0, 0, -2.2), launch, muzzle, 3);
        assertTrue(spawn.size() > draw.size() * .36, "The moving glow should be visible at the muzzle");
        assertEquals(beyondCap.size() / 3.5, spawn.size() / 1.3, .01);
        assertEquals(beyondCap.size() / 3.5, mid.size() / 2.3, .01);
        assertEquals(draw.rgba(), spawn.rgba());
        assertEquals(draw.size(), beyondCap.size());
    }
}
