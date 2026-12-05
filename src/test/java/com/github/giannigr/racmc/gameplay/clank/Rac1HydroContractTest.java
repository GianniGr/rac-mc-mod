package com.github.giannigr.racmc.gameplay.clank;

import static org.junit.jupiter.api.Assertions.*;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankMotion.Vector;
import java.io.IOException;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class Rac1HydroContractTest {
    @Test void clientUsesConfiguredHeldKeysNotNativeSprintToggleOrHardcodedControl() throws Exception {
        var path=java.nio.file.Path.of(System.getProperty("racmc.projectDir"),
                "src/main/java/com/github/giannigr/racmc/presentation/client/clank/Rac1HydroClient.java");
        String code=java.nio.file.Files.readString(path);
        assertTrue(code.contains("SPRINT.sample(minecraft.options.keySprint,"));
        assertTrue(code.contains("Rac1HydroHeldKeys.down(minecraft.options.keyJump,active)"));
        assertTrue(code.contains("Rac1HydroHeldKeys.down(minecraft.options.keyShift,active)"));
        assertTrue(code.contains("minecraft.isWindowActive()"));
        assertFalse(code.contains("keySprint.isDown()"));assertFalse(code.contains("keyShift.isDown()"));
        assertFalse(code.contains("isSprinting()"));assertFalse(code.contains("GLFW_KEY"));
    }
    private static Rac1HydroMotion.Input input(boolean thrust,boolean rise,boolean dive,double left,double forward,double yaw) {
        return new Rac1HydroMotion.Input(thrust,rise,dive,left,forward,yaw);
    }
    private static void step(Rac1HydroMotion motion,Rac1HydroMotion.Input input) {
        var step=motion.step(input,Vector.ZERO,false,false);
        if(step.controlled())motion.resolved(step.displacement());
    }
    @Test void recognizedSurfaceDoesNotRequireSprintAndWadingIsNotSwimming() {
        assertEquals(Rac1HydroWater.Mode.DRY,Rac1HydroWater.classify(false,false,false,false,0,4));
        assertEquals(Rac1HydroWater.Mode.WADING,Rac1HydroWater.classify(true,false,false,true,1,0));
        assertEquals(Rac1HydroWater.Mode.WADING,Rac1HydroWater.classify(true,false,false,false,.3,4));
        assertEquals(Rac1HydroWater.Mode.SURFACE,Rac1HydroWater.classify(true,false,false,false,.9,4));
        assertEquals(Rac1HydroWater.Mode.SURFACE,Rac1HydroWater.classify(true,false,true,false,.3,4));
        assertEquals(Rac1HydroWater.Mode.WADING,Rac1HydroWater.classify(true,false,true,true,.3,0));
        assertEquals(Rac1HydroWater.Mode.WADING,Rac1HydroWater.classify(true,false,true,false,.3,.5));
        assertEquals(Rac1HydroWater.Mode.SUBMERGED,Rac1HydroWater.classify(true,true,false,true,2,0));
    }
    @Test void armedForwardRampsAndWReleaseBrakesToZeroInThreeTicks() {
        var m=new Rac1HydroMotion();
        var thrust=Rac1HydroBoost.ARMED_UP.drive(keys(false,1));
        var idle=Rac1HydroBoost.ARMED_UP.drive(keys(false,0));
        assertFalse(m.step(idle,Vector.ZERO,false,false).controlled(),"Armed idle must stay native");
        for(int i=0;i<33;i++)step(m,thrust);
        assertEquals(7,m.velocity().z(),1e-9);assertEquals(0,m.velocity().y(),1e-9);
        step(m,idle);
        assertEquals(Rac1HydroMotion.Stage.DRIFT,m.state().stage());
        assertEquals(6.2,m.velocity().length(),1e-9);
        double travel=m.velocity().length()/60;
        for(int i=1;i<9;i++){step(m,idle);travel+=m.velocity().length()/60;}
        assertEquals(0,m.velocity().length(),1e-9);
        assertTrue(travel<.5);
        step(m,idle);
        assertFalse(m.controlled());
        step(m,thrust);
        assertEquals(Rac1HydroMotion.Stage.THRUST,m.state().stage());
    }
    @Test void freshToggleAcceptsWWhileAlreadyMovingNatively() {
        var m=new Rac1HydroMotion();var swim=input(true,false,false,0,1,0);
        var admitted=m.step(swim,new Vector(0,0,1),false,false);
        assertTrue(admitted.controlled());m.resolved(admitted.displacement());
    }
    @Test void aBlockedPoweredMoveStopsPublishingThrustEvenWithFreshHeldInput() {
        var motion=new Rac1HydroMotion();
        var thrust=Rac1HydroBoost.ARMED_DOWN.drive(keys(true,1));
        for(int i=0;i<33;i++)step(motion,thrust);
        assertEquals(Rac1HydroMotion.Stage.THRUST,motion.state().stage());

        var intoWall=motion.step(thrust,Vector.ZERO,false,false);
        assertTrue(intoWall.displacement().z()>0);
        assertTrue(motion.resolved(Vector.ZERO));
        assertEquals(Rac1HydroMotion.Stage.NATIVE,motion.state().stage(),
                "A fresh input cannot advertise thrust when the native move made no progress");
        assertEquals(Vector.ZERO,motion.velocity());
    }
    @Test void glancingCollisionAndAReleasedBrakeDoNotCountAsPoweredStalls() {
        var motion=new Rac1HydroMotion();
        var thrust=Rac1HydroBoost.ARMED_DOWN.drive(keys(true,1));
        motion.step(thrust,Vector.ZERO,false,false);
        assertFalse(motion.resolved(new Vector(.001,0,0)));
        assertEquals(Rac1HydroMotion.Stage.THRUST,motion.state().stage());

        var opposite=Rac1HydroBoost.ARMED_DOWN.drive(keys(true,-1));
        assertFalse(opposite.thrust());
        var brake=motion.step(opposite,Vector.ZERO,false,false);
        assertEquals(Vector.ZERO,brake.displacement());
        assertFalse(motion.resolved(Vector.ZERO));
        assertEquals(Rac1HydroMotion.Stage.DRIFT,motion.state().stage());
    }
    @Test void stalledLatchNeedsAFreshPressInTheSameEligibleWater() {
        var motion=new Rac1HydroMotion();
        var held=keys(true,1);
        var boost=Rac1HydroBoost.READY.sample(held,true);
        step(motion,boost.drive(held));
        motion.step(boost.drive(held),Vector.ZERO,false,false);
        assertTrue(motion.resolved(Vector.ZERO));
        boost=Rac1HydroBoost.BLOCKED.sample(held,true);

        for(int tick=0;tick<60;tick++) {
            boost=boost.sample(held,true);
            assertFalse(motion.step(boost.drive(held),Vector.ZERO,false,false).controlled());
        }
        var backingAway=keys(true,-1);
        boost=boost.sample(backingAway,true);
        assertFalse(motion.step(boost.drive(backingAway),new Vector(0,0,-2),false,false).controlled());
        assertEquals(Rac1HydroBoost.BLOCKED,boost);

        boost=boost.sample(keys(false,0),true);
        assertEquals(Rac1HydroBoost.READY,boost);
        var freshPress=keys(true,0);
        boost=boost.sample(freshPress,true);
        assertTrue(boost.armed());
        assertFalse(motion.step(boost.drive(freshPress),Vector.ZERO,false,false).controlled());
        boost=boost.sample(keys(false,1),true);
        step(motion,boost.drive(keys(false,1)));
        assertEquals(Rac1HydroMotion.Stage.THRUST,motion.state().stage());
        assertEquals(1,motion.state().phase(),"The retry starts a new thrust phase");
    }
    @Test void noWJumpOrSneakWhileBrakingNeverAddsNewHorizontalDrive() {
        for(boolean rise:new boolean[]{true,false}) {
            var m=new Rac1HydroMotion();
            for(int i=0;i<33;i++)step(m,input(true,false,false,0,1,30));
            var vertical=Rac1HydroBoost.ARMED_UP.drive(new Rac1HydroBoost.Controls(true,false,rise,!rise,1,0,0));
            for(int i=0;i<45;i++)step(m,vertical);
            assertEquals(Rac1HydroMotion.Stage.DRIFT,m.state().stage());
            assertEquals(0,Math.hypot(m.velocity().x(),m.velocity().z()),1e-9);
            assertTrue((rise?1:-1)*m.velocity().y()>1);
        }
    }
    @Test void riseWinsDiveAndSteeringTurnsRatherThanReverses() {
        var m=new Rac1HydroMotion();
        for(int i=0;i<60;i++)step(m,input(true,true,true,0,0,0));
        assertTrue(m.velocity().y()>6);assertTrue(m.state().pitch()<0);
        for(int i=0;i<33;i++)step(m,input(true,false,false,0,-1,0));
        assertTrue(Math.abs(m.state().yawRate())<=Math.toRadians(5)+1e-9);
        assertTrue(m.state().speed()>=0);
    }
    @Test void collisionResolvedMomentumDriftsAndPendingCollisionCannotSerialize() {
        var m=new Rac1HydroMotion();
        assertTrue(m.step(input(true,false,false,0,0,0),Vector.ZERO,false,false).controlled());
        assertThrows(IllegalStateException.class,m::state);
        m.resolved(new Vector(.001,0,0));
        step(m,Rac1HydroMotion.Input.RELEASED);
        assertEquals(Vector.ZERO,m.velocity()); // The final zero move clears the published native velocity.
        step(m,Rac1HydroMotion.Input.RELEASED);
        assertFalse(m.controlled()); // .06 units/s brakes below zero, no requested forward residue.
        assertEquals(0,m.velocity().z(),1e-9);
    }
    @Test void freshSerialOnlyAndRateLimitedReplayCannotStartThrust() {
        var stream=new Rac1HydroWire.Stream(9);var held=keys(true,1);var up=keys(false,1);
        assertFalse(stream.offer(new Rac1HydroWire.Input(8,0,held),1));
        assertTrue(stream.offer(new Rac1HydroWire.Input(9,0,held),1));
        assertEquals(java.util.List.of(held),stream.consume(2));assertEquals(java.util.List.of(held),stream.consume(2));
        assertTrue(stream.consume(3).isEmpty());
        assertFalse(stream.offer(new Rac1HydroWire.Input(9,0,held),3));
        assertTrue(stream.offer(new Rac1HydroWire.Input(9,1,up),3));
        assertTrue(stream.offer(new Rac1HydroWire.Input(9,2,held),3));
        assertFalse(stream.offer(new Rac1HydroWire.Input(9,3,held),3));
        assertFalse(stream.offer(new Rac1HydroWire.Input(9,3,held),4));
        var boost=Rac1HydroBoost.BLOCKED;
        for(var keys:stream.consume(4))boost=boost.sample(keys,true);
        assertEquals(Rac1HydroBoost.ARMED_DOWN,boost,"Both coalesced physical edges must arrive");
        assertTrue(stream.live(7));assertFalse(stream.live(8));
    }
    private static Rac1HydroBoost.Controls keys(boolean down,double forward) {
        return new Rac1HydroBoost.Controls(true,down,false,false,0,forward,0);
    }
    @Test void visualLifecycleIsIndependentFromThrustAndRestoresAfterFoldGap() {
        var v=new Rac1HydroVisual();v.target(true);
        assertEquals(Rac1HydroVisual.Phase.PUT_AWAY,v.phase());
        v.step();v.step();assertEquals(Rac1HydroVisual.Phase.GAP,v.phase());
        v.step();assertEquals(Rac1HydroVisual.Phase.UNFOLD,v.phase());
        for(int i=0;i<14;i++)v.step();
        assertEquals(Rac1HydroVisual.Phase.WET,v.phase());
        v.target(false);for(int i=0;i<6;i++)v.step();
        assertEquals(Rac1HydroVisual.Phase.RESTORE_GAP,v.phase());
        v.step();assertEquals(Rac1HydroVisual.Phase.DRY,v.phase());
    }
    @Test void boundedSemanticWireRoundTripsWithoutAssetsOrEntitlementCodec() throws Exception {
        var m=new Rac1HydroMotion();step(m,input(true,false,true,0,0,0));
        var s=new Rac1HydroWire.Snapshot(UUID.randomUUID(),1,2,3,0,true,true,true,
                Rac1ClankEquipment.Module.THRUSTER,Rac1HydroWater.Mode.SUBMERGED,
                Rac1HydroVisual.Phase.UNFOLD,2,new Vector(1,2,3),m.state(),Rac1HydroBoost.ARMED_UP);
        assertEquals(s,Rac1HydroWire.snapshot(Rac1HydroWire.encode(s)));
        var i=new Rac1HydroWire.Input(1,2,new Rac1HydroBoost.Controls(true,true,true,false,1,1,360));
        assertEquals(i,Rac1HydroWire.input(Rac1HydroWire.encode(i)));
        assertThrows(IOException.class,()->Rac1HydroWire.input(new byte[42]));
        assertThrows(IOException.class,()->Rac1HydroWire.snapshot(new byte[257]));
        assertThrows(IllegalArgumentException.class,()->input(true,false,false,Double.NaN,0,0));
        assertEquals(3,Rac1ClankEquipment.Module.values().length,"Hydro is not durable/selectable equipment");
    }
}
