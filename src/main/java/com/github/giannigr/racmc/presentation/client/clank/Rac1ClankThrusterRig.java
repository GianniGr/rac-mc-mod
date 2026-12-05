package com.github.giannigr.racmc.presentation.client.clank;

import com.github.giannigr.racmc.gameplay.actions.SteveWrenchPose;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import java.util.Arrays;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Class-0 0x26 projected onto rigid native parts. Root displacement stays entirely native. */
final class Rac1ClankThrusterRig {
    private static final int ROOT=0,TORSO=6,HIP_RIGHT=92,FOOT_RIGHT=94,HIP_LEFT=98,FOOT_LEFT=100;
    private static final int SHOULDER_RIGHT=52,HAND_RIGHT=56,SHOULDER_LEFT=72,HAND_LEFT=76;
    // Cache axes +X forward, +Y up, +Z right; native player-model axes -Z forward, -Y up, -X right.
    private static final Matrix4f BASIS_MATRIX=new Matrix4f(
            0,0,-1,0, 0,-1,0,0, -1,0,0,0, 0,0,0,1);
    private static final Quaternionf BASIS=BASIS_MATRIX.getNormalizedRotation(new Quaternionf());
    private static final int[] TIMES={160,192,224,256,288,320,352,384,416,448,464,480,496,528};

    record Pose(Quaternionf body,Quaternionf rightLeg,Quaternionf leftLeg,
                Quaternionf rightArm,Quaternionf leftArm) {}
    private final Rac1AnimatedAsset hero;
    private final Rac1Animation clip;
    private final Matrix4f[] bind;

    private Rac1ClankThrusterRig(Rac1AnimatedAsset hero,Rac1Animation clip) {
        this.hero=hero;this.clip=clip;
        bind=new Matrix4f[hero.skeleton().jointCount()];
        var inverseBind=hero.skeleton().inverseBind();
        var inverseRoot=matrix(inverseBind,ROOT);
        for(int joint=0;joint<bind.length;joint++)
            bind[joint]=new Matrix4f(inverseRoot).mul(matrix(inverseBind,joint).invert());
        if(!(bind[FOOT_RIGHT].m32()>bind[FOOT_LEFT].m32())
                ||!(bind[SHOULDER_RIGHT].m32()>bind[SHOULDER_LEFT].m32()))
            throw new IllegalArgumentException("Unexpected class-0 side basis");
    }

    static Rac1ClankThrusterRig from(Rac1AnimatedAsset asset) {
        if(asset.classNumber()!=0||asset.skeleton().jointCount()!=111
                ||!isChain(asset,9,ROOT)||!isChain(asset,11,0,1,2,3,4,5,TORSO)
                ||!isChain(asset,22,0,1,HIP_LEFT,99,FOOT_LEFT)
                ||!isChain(asset,23,0,1,HIP_RIGHT,93,FOOT_RIGHT)
                ||!isChain(asset,12,0,1,2,3,4,5,6,SHOULDER_RIGHT)
                ||!isChain(asset,13,0,1,2,3,4,5,6,SHOULDER_LEFT)
                ||!isChain(asset,0,0,1,2,3,4,5,6,52,53,54,55,HAND_RIGHT)
                ||!isChain(asset,14,0,1,2,3,4,5,6,72,73,74,75,HAND_LEFT))return null;
        for(var clip:asset.animations()) {
            if(!clip.name().equals("ratchet_sequence_38")||!verifiedKeys(clip))continue;
            try{return new Rac1ClankThrusterRig(asset,clip);}
            catch(IllegalArgumentException mismatch){return null;}
        }
        return null;
    }

    private static boolean isChain(Rac1AnimatedAsset asset,int list,int... joints) {
        return Arrays.equals(asset.attachmentChain(list),joints);
    }

    static boolean verifiedKeys(Rac1Animation clip) {
        var clock=clip.sourceTiming();
        if(!Arrays.equals(TIMES,clock.headerTimes16())||clock.sequenceRateBits()!=0)return false;
        var rates=clock.keyRateBits();
        var mapping=clock.sampledSourceKeys();
        if(mapping.length!=15||mapping[14]!=-1||clip.keyCount()!=15)return false;
        for(int i=0;i<14;i++)
            if(mapping[i]!=i||rates[i]!=Float.floatToIntBits(i>=9&&i<=11?.5f:.25f))return false;
        return true;
    }

    Pose sample(float key) {
        if(!Float.isFinite(key)||key<0||key>=14)throw new IllegalArgumentException("Uncertified Thruster key");
        int a=(int)key;
        var times=clip.times();
        float seconds=times[a]+(times[a+1]-times[a])*(key-a);
        // Pre-wrap fractions may blend toward the endpoint, but never restart the sequence.
        var palette=Rac1AnimationEvaluator.evaluateChain(hero.skeleton(),clip,seconds);
        var inverseRoot=matrix(palette,ROOT).invert();
        var chest=local(palette,inverseRoot,TORSO);
        var body=SteveWrenchPose.rotation(rotation(chest),rotation(bind[TORSO]),BASIS,new Quaternionf());
        return new Pose(body,limb(palette,inverseRoot,HIP_RIGHT,FOOT_RIGHT),
                limb(palette,inverseRoot,HIP_LEFT,FOOT_LEFT),
                limb(palette,inverseRoot,SHOULDER_RIGHT,HAND_RIGHT),
                limb(palette,inverseRoot,SHOULDER_LEFT,HAND_LEFT));
    }

    private Quaternionf limb(float[] palette,Matrix4f inverseRoot,int proximal,int distal) {
        var base=local(palette,inverseRoot,proximal);
        var end=local(palette,inverseRoot,distal);
        var rest=BASIS.transform(direction(bind[proximal],bind[distal]));
        var posed=BASIS.transform(direction(base,end));
        return new Quaternionf().rotationTo(rest,posed).normalize();
    }

    private static Vector3f direction(Matrix4f from,Matrix4f to) {
        var delta=to.getTranslation(new Vector3f()).sub(from.getTranslation(new Vector3f()));
        if(!delta.isFinite()||delta.lengthSquared()<1e-8)throw new IllegalArgumentException("Invalid original limb");
        return delta.normalize();
    }

    private static Quaternionf rotation(Matrix4f matrix) {
        var result=matrix.getUnnormalizedRotation(new Quaternionf()).normalize();
        if(!result.isFinite())throw new IllegalArgumentException("Invalid original rotation");
        return result;
    }

    private static Matrix4f local(float[] palette,Matrix4f inverseRoot,int joint) {
        return new Matrix4f(inverseRoot).mul(matrix(palette,joint));
    }
    private static Matrix4f matrix(float[] palette,int joint) {
        return new Matrix4f().set(Arrays.copyOfRange(palette,joint*16,(joint+1)*16));
    }
}
