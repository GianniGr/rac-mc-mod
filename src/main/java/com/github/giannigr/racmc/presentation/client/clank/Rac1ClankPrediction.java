package com.github.giannigr.racmc.presentation.client.clank;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.clank.*;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankCapability.Action;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankMotion.Vector;
import com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpClient;
import com.github.giannigr.racmc.presentation.client.gold.Rac1GoldBoltClient;
import com.github.giannigr.racmc.presentation.collision.Rac1LedgeMirror;
import java.util.ArrayDeque;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Native-remapped intent collection and <=8-frame collision-checked local prediction/replay. */
@EventBusSubscriber(modid=RacMcConstants.MOD_ID,value=Dist.CLIENT)
public final class Rac1ClankPrediction {
    // Replay the original tick's admission decision; never advance the hold counter on replay.
    private record Pending(long serial,Rac1ClankInput frame,boolean glideReady,boolean traversalPriority) {}
    private static final ArrayDeque<Pending> PENDING=new ArrayDeque<>();
    private static final Rac1ClankInput.GlideHold GLIDE_HOLD=new Rac1ClankInput.GlideHold();
    private static Rac1ClankMotion motion=new Rac1ClankMotion(Rac1ClankClock.Profile.ORIGINAL_60);
    private static long epoch=-1,serial,lastServerTick=-1,lastAcknowledged=-1;
    private static int travelTick=-1,controlledTick=-1;
    private static int sampledTick=-1;
    private static boolean releasedBetweenSamples;
    private static Rac1ClankInput frame=Rac1ClankInput.RELEASED;
    private static Vector initial=Vector.ZERO;
    private static Object world;
    private Rac1ClankPrediction() {}
    public static void install() {
        Rac1ClankTravel.prediction(Rac1ClankPrediction::travel);
        Rac1ClankNetwork.movementReceiver(Rac1ClankPrediction::correct);
    }

    public static boolean movedThisTick(LocalPlayer player) {
        return player == Minecraft.getInstance().player && world == player.level() && controlledTick == player.tickCount;
    }

    @SubscribeEvent public static void input(MovementInputUpdateEvent event) {
        var minecraft=Minecraft.getInstance();
        if(!(event.getEntity() instanceof LocalPlayer player)||player!=minecraft.player)return;
        if(Rac1GoldBoltClient.movementLocked(player)){discardPrediction();return;}
        var view=Rac1ClankClient.VIEWS.get(player.getUUID());
        if(view==null||!view.equipment().worn()){clear();return;}
        if(epoch!=view.epoch()||world!=player.level())reset(view.epoch(),player.level());
        if(player.getAbilities().flying){discardPrediction();return;}
        boolean normalTick=player.level().tickRateManager().runsNormally();
        if(!normalTick)GLIDE_HOLD.clear();
        if(sampledTick==player.tickCount)return;
        sampledTick=player.tickCount;
        var nativeInput=event.getInput();
        var sample=minecraft.screen==null&&minecraft.isWindowActive()?Rac1ClankInput.digital(
                minecraft.options.keyJump.isDown(),nativeInput.jumping,nativeInput.shiftKeyDown,
                nativeInput.left,nativeInput.right,nativeInput.up,nativeInput.down,player.getYRot())
                :Rac1ClankInput.RELEASED;
        if (releasedBetweenSamples && frame.jumpHeld() && sample.jumpHeld()) {
            // Report the coalesced release using the existing semantic stream, before the held sample.
            send(new Rac1ClankInput(false,false,sample.crouch(),sample.left(),sample.forward(),sample.yawDegrees()));
        }
        frame=sample;
        initial=Rac1ClankNativeCollision.sourceVelocity(player.getDeltaMovement());
        var observation=Rac1ClankNativeCollision.observe(player,initial);
        boolean heli=view.equipment().selected()==Rac1ClankEquipment.Module.HELI;
        boolean priority=heli&&(frame.jumpHeld()||motion.action()==Action.GLIDE)&&traversalPriority(player);
        boolean glideReady=GLIDE_HOLD.sample(player.tickCount,normalTick&&heli&&!priority&&frame.jumpHeld()
                &&motion.eligibleGlideHold(view.equipment(),observation),releasedBetweenSamples);
        releasedBetweenSamples=false;
        motion.input(frame,glideReady);
        PENDING.addLast(new Pending(send(frame),frame,glideReady,priority));
        while(PENDING.size()>8)PENDING.removeFirst();
        // Probe a detached clock only: no extra movement/physics steps or published source time.
        var preview=motion.copy();
        boolean admitted=false;
        if(observation.compatible()&&(!priority||packJump(motion.action()))) {
            for(int i=0;i<3;i++)if(preview.step(view.equipment(),observation).controlled()){
                admitted=true;break;
            }
        }
        resolveJumpInput(nativeInput,admitted,player.isCreative()&&player.mayFly());
        // Denied/waiting/ordinary jumps retain native input and native travel.
    }
    @SubscribeEvent public static void keyReleased(InputEvent.Key event) {
        if(event.getAction()==GLFW.GLFW_RELEASE
                &&Minecraft.getInstance().options.keyJump.matches(event.getKey(),event.getScanCode()))
            releasedBetweenSamples=true;
    }
    @SubscribeEvent public static void mouseReleased(InputEvent.MouseButton.Post event) {
        if(event.getAction()==GLFW.GLFW_RELEASE
                &&Minecraft.getInstance().options.keyJump.matchesMouse(event.getButton()))
            releasedBetweenSamples=true;
    }
    private static long send(Rac1ClankInput sample) {
        long next=serial++;
        PacketDistributor.sendToServer(new Rac1ClankNetwork.HeldInput(
                new Rac1ClankMovementWire.Input(epoch,next,sample)));
        return next;
    }
    private static boolean traversalPriority(LocalPlayer player) {
        return Rac1LedgeMirror.hasGlidePriority(player)||WallJumpClient.hasGlidePriority(player);
    }
    private static boolean packJump(Action action) {
        return action==Action.HIGH_JUMP||action==Action.LONG_JUMP;
    }
    static void resolveJumpInput(Input nativeInput,boolean admitted,boolean creativeFlightAccess) {
        // LocalPlayer checks its native rising edge *after* this event. Let vanilla see
        // both taps; a single held Jump can still admit glide while flight remains off.
        if(admitted&&!creativeFlightAccess)nativeInput.jumping=false;
    }
    private static boolean travel(Player entity) {
        var player=Minecraft.getInstance().player;
        if(entity!=player||player==null)return false;
        if(Rac1GoldBoltClient.movementLocked(player))return false;
        if(Rac1HydroClient.travel(player))return true;
        if(player.getAbilities().flying){discardPrediction();return false;}
        var view=Rac1ClankClient.VIEWS.get(player.getUUID());
        if(view==null||!view.equipment().worn()||epoch!=view.epoch()
                ||world!=player.level()||!Rac1ClankNativeCollision.compatible(player)){
            motion.cancel();return false;
        }
        if(travelTick==player.tickCount)return controlledTick==player.tickCount;
        travelTick=player.tickCount;
        if(view.equipment().selected()==Rac1ClankEquipment.Module.HELI) {
            if((frame.jumpHeld()||motion.action()==Action.GLIDE)&&traversalPriority(player)) {
                if(motion.action()==Action.GLIDE)motion.cancel();
                motion.input(frame,false);
                if(motion.action()==Action.IDLE)return false;
            }
            if(sampledTick!=player.tickCount)motion.input(frame,false);
        }
        boolean moved=simulate(player,view.equipment());
        if(moved)controlledTick=player.tickCount;
        return moved;
    }
    private static boolean simulate(LocalPlayer player,Rac1ClankEquipment equipment) {
        boolean controlled=false;
        for(int i=0;i<3;i++) {
            var observation=Rac1ClankNativeCollision.observe(player,
                    motion.action()==Action.IDLE?initial:motion.velocity());
            var step=motion.step(equipment,observation);
            if(!step.controlled())continue;
            if(step.displacement().length()>.43+1e-6){motion.cancel();break;}
            controlled=true;
            var before=player.position();
            player.move(MoverType.SELF,new Vec3(step.displacement().x(),
                    step.displacement().y(),step.displacement().z()));
            var actual=player.position().subtract(before);
            if(motion.resolved(new Vector(actual.x,actual.y,actual.z),player.onGround()))break;
        }
        if(controlled)player.setDeltaMovement(Rac1ClankNativeCollision.minecraftDelta(motion.velocity()));
        return controlled;
    }
    private static void correct(Rac1ClankMovementWire.Correction update) {
        var player=Minecraft.getInstance().player;
        if(player==null||!player.getUUID().equals(update.player()))return;
        if(Rac1GoldBoltClient.movementLocked(player))return;
        var view=Rac1ClankClient.VIEWS.get(player.getUUID());
        if(view==null||update.epoch()!=view.epoch()||update.epoch()<epoch)return;
        if(epoch!=update.epoch()||world!=player.level())reset(update.epoch(),player.level());
        if(player.getAbilities().flying){discardPrediction();return;}
        if(update.serverTick()<=lastServerTick||update.acknowledged()<lastAcknowledged
                ||update.acknowledged()>=serial)return;
        lastServerTick=update.serverTick();
        lastAcknowledged=update.acknowledged();
        while(!PENDING.isEmpty()&&PENDING.peekFirst().serial()<=update.acknowledged())PENDING.removeFirst();
        if(view.equipment().selected()==Rac1ClankEquipment.Module.HELI&&!packJump(update.state().action())
                &&(update.state().action()==Action.GLIDE||motion.action()==Action.GLIDE||frame.jumpHeld())
                &&traversalPriority(player)) {
            if(motion.action()==Action.GLIDE)motion.cancel();
            return;
        }
        boolean correcting=motion.action()!=Action.IDLE||update.state().action()!=Action.IDLE
                ||controlledTick>=player.tickCount-2;
        motion.restore(update.state());
        if(correcting&&Rac1ClankNativeCollision.compatible(player)) {
            player.setPos(update.position().x(),update.position().y(),update.position().z());
            player.setDeltaMovement(Rac1ClankNativeCollision.minecraftDelta(motion.velocity()));
            for(var pending:PENDING) {
                if(pending.traversalPriority())break;
                motion.input(pending.frame(),pending.glideReady());
                initial=Rac1ClankNativeCollision.sourceVelocity(player.getDeltaMovement());
                simulate(player,view.equipment());
            }
        }
        // Ordinary inactive vanilla movement is never replayed or repositioned by Clank.
    }
    private static void discardPrediction() {
        motion.cancel();motion.discardBufferedInput();PENDING.clear();
        GLIDE_HOLD.clear();releasedBetweenSamples=false;
        travelTick=controlledTick=sampledTick=-1;
    }
    private static void reset(long nextEpoch,Object nextWorld) {
        epoch=nextEpoch;world=nextWorld;serial=0;lastServerTick=lastAcknowledged=-1;
        travelTick=controlledTick=sampledTick=-1;PENDING.clear();
        GLIDE_HOLD.clear();releasedBetweenSamples=false;frame=Rac1ClankInput.RELEASED;
        motion=new Rac1ClankMotion(Rac1ClankClock.Profile.ORIGINAL_60);
    }
    public static void clear(){reset(-1,null);}
}
