package com.github.giannigr.racmc.presentation.client.clank;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.actions.WrenchActionPresentation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankNetwork;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankThrusterPoseFrame;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.actions.WrenchActionClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** One scoped native skin/layer pose; weapons with their own arm/aim poses keep those parts. */
@EventBusSubscriber(modid=RacMcConstants.MOD_ID,value=Dist.CLIENT)
public final class Rac1ClankThrusterRender {
    private static final ThreadLocal<Scope> ACTIVE=new ThreadLocal<>();
    private static final Rac1ClankThrusterPoseInbox INBOX=new Rac1ClankThrusterPoseInbox();
    private static Object world;
    private static Rac1AnimatedAsset asset;
    private static Rac1ClankThrusterRig rig;

    private Rac1ClankThrusterRender(){}

    static void install(){Rac1ClankNetwork.thrusterPoseReceiver(Rac1ClankThrusterRender::accept);}

    private static void accept(Rac1ClankThrusterPoseFrame frame) {
        var minecraft=Minecraft.getInstance();
        sync(minecraft);
        if(world==null||minecraft.level.getPlayerByUUID(frame.actor())==null||rig==null)return;
        INBOX.accept(frame,Rac1ClankClient.view(frame.actor()),minecraft.level.getGameTime());
    }

    private static void sync(Minecraft minecraft) {
        if(minecraft.level!=world) {
            world=minecraft.level;
            INBOX.clear();
        }
        var current=RacMcClient.allowsWorldEntry()&&!RacMcClient.media().isChecking()
                ?RacMcClient.animatedAsset().orElse(null):null;
        if(current!=asset) {
            asset=current;
            rig=current==null?null:Rac1ClankThrusterRig.from(current);
            INBOX.clear();
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var minecraft=Minecraft.getInstance();
        sync(minecraft);
        if(world==null||!minecraft.isWindowActive()||minecraft.screen!=null)INBOX.clear();
        else INBOX.expire(minecraft.level.getGameTime());
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        world=null;clear();
    }

    static void clear(){asset=null;rig=null;INBOX.clear();}

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if(event.getLevel().isClientSide())INBOX.forget(event.getEntity().getUUID());
    }

    public static void renderScope(LivingEntity actor,Object model,Runnable vanilla) {
        var previous=ACTIVE.get();
        var scope=actor instanceof AbstractClientPlayer player&&model instanceof PlayerModel<?> steve
                ?new Scope(player,steve):null;
        ACTIVE.set(scope);
        try{vanilla.run();}
        finally{
            if(scope!=null)scope.restore();
            if(previous==null)ACTIVE.remove();else ACTIVE.set(previous);
        }
    }

    /** Runs after all native setupAnim calls, before the skin, hand/armor and Clank layers. */
    public static void afterSetup(LivingEntity actor,Object model,float partial) {
        var scope=ACTIVE.get();
        if(scope==null||scope.actor!=actor||scope.model!=model||scope.parts!=null)return;
        var player=scope.actor;
        var minecraft=Minecraft.getInstance();
        if(player.level()!=minecraft.level||!minecraft.isWindowActive()||minecraft.screen!=null
                ||!player.isAlive()||player.isSpectator()||player.isPassenger()||player.isInvisible()
                ||player.isInWaterOrBubble()||player.isInLava()||player.getAbilities().flying
                ||player.isFallFlying()||player.isSleeping()
                ||com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltPlayerRendering.takesPose(player,partial)
                ||WrenchActionClient.presentation(player).phase()!=WrenchActionPresentation.Phase.IDLE)return;
        var view=Rac1ClankClient.view(player.getUUID());
        if(view==null||player.onGround()&&view.phaseSourceSteps()>6)return;
        sync(minecraft);
        var sample=INBOX.sample(view,player.level().getGameTime(),partial);
        if(rig==null||sample==null||sample.blend()==0)return;
        Rac1ClankThrusterRig.Pose pose;
        try{pose=rig.sample(sample.key());}
        catch(IllegalArgumentException invalid){return;}
        scope.apply(pose,sample.blend(),player.getMainHandItem().isEmpty()&&player.getOffhandItem().isEmpty());
    }

    static final class Scope {
        final AbstractClientPlayer actor;
        final PlayerModel<?> model;
        private ModelPart[] parts;
        private PartPose[] nativePose;

        Scope(AbstractClientPlayer actor,PlayerModel<?> model){this.actor=actor;this.model=model;}

        void apply(Rac1ClankThrusterRig.Pose pose,float weight,boolean freeArms) {
            parts=freeArms?new ModelPart[]{model.body,model.jacket,model.rightLeg,model.rightPants,
                    model.leftLeg,model.leftPants,model.rightArm,model.rightSleeve,model.leftArm,model.leftSleeve}
                    :new ModelPart[]{model.body,model.jacket,model.rightLeg,model.rightPants,model.leftLeg,model.leftPants};
            nativePose=new PartPose[parts.length];
            for(int i=0;i<parts.length;i++)nativePose[i]=parts[i].storePose();
            apply(model.body,model.jacket,pose.body(),weight);
            apply(model.rightLeg,model.rightPants,pose.rightLeg(),weight);
            apply(model.leftLeg,model.leftPants,pose.leftLeg(),weight);
            if(freeArms) {
                apply(model.rightArm,model.rightSleeve,pose.rightArm(),weight);
                apply(model.leftArm,model.leftSleeve,pose.leftArm(),weight);
            }
        }

        private static void apply(ModelPart part,ModelPart layer,Quaternionf target,float weight) {
            var euler=new Quaternionf().rotationZYX(part.zRot,part.yRot,part.xRot)
                    .slerp(target,weight).getEulerAnglesZYX(new Vector3f());
            part.setRotation(euler.x,euler.y,euler.z);
            layer.setRotation(euler.x,euler.y,euler.z);
        }

        void restore() {
            if(parts!=null)for(int i=0;i<parts.length;i++)parts[i].loadPose(nativePose[i]);
        }
    }
}
