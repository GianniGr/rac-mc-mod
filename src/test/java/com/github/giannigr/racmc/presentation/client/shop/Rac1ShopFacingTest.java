package com.github.giannigr.racmc.presentation.client.shop;

import com.github.giannigr.racmc.gameplay.shop.Rac1ShopMotion;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopMotion.Phase.*;
import static org.junit.jupiter.api.Assertions.*;

class Rac1ShopFacingTest {
    @Test void actualPoseStackAimsCanonicalFrontAtEverySideAndDiagonalAroundGroundedCenter() {
        var eye=Rac1ShopProjection.originalLocalEye();
        var front=new Vector3f(eye.x(),0,eye.z()).normalize();
        for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++) {
            if (x==0 && z==0) continue;
            var facing=Rac1ShopFacing.toward(-8,10,-7.5+x,10.5+z);
            var pose=new PoseStack();
            Rac1ShopFacing.rotateAtAnchor(pose,facing.radians());
            var matrix=pose.last().pose();
            var anchor=matrix.transformPosition(new Vector3f(.5f,1.25f,.5f));
            assertEquals(.5f,anchor.x(),1e-6);
            assertEquals(1.25f,anchor.y(),1e-6);
            assertEquals(.5f,anchor.z(),1e-6);
            var tip=matrix.transformPosition(new Vector3f(front).add(.5f,1.25f,.5f)).sub(anchor);
            var expected=new Vector3f(x,0,z).normalize();
            assertEquals(expected.x(),tip.x(),1e-6,"X for side "+x+","+z);
            assertEquals(expected.z(),tip.z(),1e-6,"Z for side "+x+","+z);
            assertEquals(1,tip.length(),1e-6);
        }
        assertEquals(0,Rac1ShopFacing.toward(-8,10,-7.5,10.5).radians());
        assertEquals(0,Rac1ShopFacing.toward(-8,10,-7.5000001,10.5).radians());
        assertEquals(0,Rac1ShopFacing.toward(-8,10,Double.NaN,10.5).radians());
    }

    @Test void yawIsContinuousAtOpenCutAndReturnsToRestAtEndOfFold() {
        var facing=Rac1ShopFacing.toward(0,0,.5,2.5);
        float full=facing.radians();
        assertEquals(0,facing.yaw(new Rac1ShopMotion.Frame(UNFOLD,0,0)),1e-6);
        assertEquals(full/2,facing.yaw(new Rac1ShopMotion.Frame(UNFOLD,4/60f,0)),1e-6);
        assertEquals(full,facing.yaw(new Rac1ShopMotion.Frame(UNFOLD,40/60f,0)));
        assertEquals(full,facing.yaw(new Rac1ShopMotion.Frame(OPEN,0,1)));
        assertEquals(full,facing.yaw(new Rac1ShopMotion.Frame(POWER_OFF,0,1)));
        assertEquals(full,facing.yaw(new Rac1ShopMotion.Frame(FOLD,0,0)));
        assertEquals(full/2,facing.yaw(new Rac1ShopMotion.Frame(FOLD,36/60f,0)),1e-6);
        assertEquals(0f,facing.yaw(new Rac1ShopMotion.Frame(FOLD,40/60f,0)),1e-6);
    }

    @Test void replacementAdmissionKeepsOldFacingThroughFoldAndOnlyItsOwnNewOpenTakesOver() {
        var motion=new Rac1ShopLocalMotion();
        var north=Rac1ShopFacing.toward(0,0,.5,-2);
        var south=Rac1ShopFacing.toward(0,0,.5,3);
        for (int i=0;i<=14;i++) motion.tick(north);
        assertTrue(motion.openedFor(north));
        assertFalse(motion.openedFor(south));
        assertEquals(POWER_OFF,motion.tick(south).phase(),"Replacement can arrive before a closed tick");
        assertEquals(north.radians(),motion.yaw(motion.display(0)));
        motion.tick(south);
        motion.tick(south);
        assertEquals(FOLD,motion.tick(south).phase());
        assertEquals(north.radians(),motion.yaw(motion.display(0)));
        for (int tick=0;tick<30 && !motion.openedFor(south);tick++) motion.tick(south);
        assertTrue(motion.openedFor(south));
        assertFalse(motion.openedFor(north));
        assertEquals(south.radians(),motion.yaw(motion.display(0)));
    }
}
