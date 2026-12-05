package com.github.giannigr.racmc.presentation.client.clank;

import static org.junit.jupiter.api.Assertions.*;
import com.github.giannigr.racmc.gameplay.clank.*;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankCapability.Action;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankEquipment.Module;
import java.util.UUID;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

class Rac1ClankThrusterRenderTest {
    private final UUID actor=UUID.randomUUID();
    private final Rac1ClankThrusterPoseInbox inbox=new Rac1ClankThrusterPoseInbox();

    @Test void lateObserverUsesCurrentPoseAndStopsOnTerminalWithoutRewinding() {
        var a=state(actor,2,3,10,9,Action.LONG_JUMP,Module.THRUSTER);
        var late=new Rac1ClankThrusterPoseFrame(actor,2,3,10,9,1.23f,1);
        assertNull(inbox.sample(a,100,.5f));
        assertTrue(inbox.accept(late,a,100));
        assertEquals(1.23f,inbox.sample(a,100,.5f).key());
        assertFalse(inbox.accept(late,a,100));
        assertFalse(inbox.accept(late,state(UUID.randomUUID(),2,3,10,9,Action.LONG_JUMP,Module.THRUSTER),100));
        assertFalse(inbox.accept(late,state(actor,3,3,10,9,Action.LONG_JUMP,Module.THRUSTER),100));
        assertFalse(inbox.accept(late,state(actor,2,3,10,9,Action.HIGH_JUMP,Module.THRUSTER),100));
        assertFalse(inbox.accept(late,state(actor,2,3,10,9,Action.LONG_JUMP,Module.HELI),100));
        assertNull(inbox.sample(a,103,0));

        var b=state(actor,2,3,11,12,Action.LONG_JUMP,Module.THRUSTER);
        var active=new Rac1ClankThrusterPoseFrame(actor,2,3,11,12,1.83f,1);
        assertTrue(inbox.accept(active,b,101));
        assertEquals(1.53f,inbox.sample(b,101,.5f).key(),1e-6);
        assertEquals(1.83f,inbox.sample(b,102,.5f).key(),1e-6,"Missing next packet cannot extrapolate");
        assertTrue(inbox.accept(new Rac1ClankThrusterPoseFrame(actor,2,3,11,12,-1,0),b,101));
        assertNull(inbox.sample(b,101,.5f));
        assertFalse(inbox.accept(active,b,101));
        assertFalse(inbox.accept(late,a,102));
        var future=state(actor,2,3,12,15,Action.LONG_JUMP,Module.THRUSTER);
        assertFalse(inbox.accept(new Rac1ClankThrusterPoseFrame(actor,2,3,12,15,2.5f,1),future,102));
        inbox.forget(actor);
        assertNull(inbox.sample(b,101,0));
    }

    @Test void appliedPosePreservesNativePivotsAndAimAndRestoresPartsInBothSkins() {
        for(boolean slim:new boolean[]{false,true}) {
            var root=LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE,slim),64,64).bakeRoot();
            var model=new PlayerModel<LivingEntity>(root,slim);
            model.rightArm.yRot=.57f;
            model.head.yRot=-.48f;
            float nativeShoulderX=model.rightArm.x;
            var torso=new Quaternionf().rotationX(.4f);
            var rightLeg=new Quaternionf().rotationX(-.8f);
            var leftLeg=new Quaternionf().rotationX(.2f);
            var rightArm=new Quaternionf().rotationY(.72f);
            var leftArm=new Quaternionf().rotationY(-.5f);
            var source=new Rac1ClankThrusterRig.Pose(torso,rightLeg,leftLeg,rightArm,leftArm);
            var scope=new Rac1ClankThrusterRender.Scope(null,model);
            scope.apply(source,1,false);
            try {
                assertEquals(.4f,model.body.xRot,1e-6);
                assertEquals(model.body.xRot,model.jacket.xRot,1e-6);
                assertEquals(-.8f,model.rightLeg.xRot,1e-6);
                assertEquals(.2f,model.leftLeg.xRot,1e-6);
                assertEquals(.57f,model.rightArm.yRot,1e-6);
                assertEquals(-.48f,model.head.yRot,1e-6);
            }finally{scope.restore();}
            assertEquals(0,model.body.xRot,1e-6);
            assertEquals(0,model.rightLeg.xRot,1e-6);

            scope=new Rac1ClankThrusterRender.Scope(null,model);
            scope.apply(source,1,true);
            try {
                assertEquals(.72f,model.rightSleeve.yRot,1e-6);
                assertEquals(-.5f,model.leftSleeve.yRot,1e-6);
                assertEquals(nativeShoulderX,model.rightArm.x,1e-6);
            }finally{scope.restore();}
            assertEquals(.57f,model.rightArm.yRot,1e-6);
        }
    }

    private static Rac1ClankSession.Snapshot state(UUID actor,long epoch,long serial,long tick,int sourceStep,
                                                   Action action,Module module) {
        return new Rac1ClankSession.Snapshot(actor,epoch,0,tick,
                new Rac1ClankEquipment(true,true,module==Module.THRUSTER,true,module),action,serial,0,sourceStep+1);
    }
}
