package com.github.giannigr.racmc.gameplay.clank;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.audio.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Side-effect-free movement observer. Only emits optional presentation after accepted collision. */
@EventBusSubscriber(modid=RacMcConstants.MOD_ID)
final class Rac1ClankActionAudioServer {
    private static final class Owner {
        final Object world;
        final long epoch;
        final Rac1ClankActionClock clock=new Rac1ClankActionClock();
        Rac1ClankThrusterPoseFrame pendingPose;

        Owner(Object world,long epoch){this.world=world;this.epoch=epoch;}
    }
    private static final Map<UUID,Owner> OWNERS=new HashMap<>();
    private Rac1ClankActionAudioServer() {}
    static void accepted(ServerPlayer player,Rac1ClankSession session,Rac1ClankMotion.Step step,boolean landed) {
        var id=player.getUUID();
        // Native fall/hazard callbacks can invalidate eligibility during the just-resolved move.
        if(!player.isAlive()||player.hurtTime!=0||!session.equipment().worn()
                ||!Rac1ClankNativeCollision.compatible(player)){forget(id);return;}
        var owner=OWNERS.get(id);
        if(owner==null||owner.world!=player.level()||owner.epoch!=session.epoch()) {
            owner=new Owner(player.level(),session.epoch());OWNERS.put(id,owner);
        }
        var state=session.motion().state();long tick=player.serverLevel().getGameTime();
        var snapshot=session.snapshot(tick);
        // Glide has no jump gravity contract; its start/transition interrupts this clock.
        if(step.action()==Rac1ClankCapability.Action.GLIDE){owner.clock.abort();owner.pendingPose=null;return;}
        var previous=owner.clock.thrusterPose();
        var local=owner.clock.accepted(new Rac1ClankActionClock.Accepted(session.epoch(),
                snapshot.actionSerial(),session.equipment().selected(),step,
                state.velocity().y(),state.gravity(),landed));
        var pose=owner.clock.thrusterPose();
        if(pose!=null&&!pose.equals(previous)) {
            owner.pendingPose=new Rac1ClankThrusterPoseFrame(id,session.epoch(),snapshot.actionSerial(),
                    tick,pose.sourceStep(),pose.key(),pose.blend());
        }else if(previous!=null&&pose==null&&session.equipment().selected()==Rac1ClankEquipment.Module.THRUSTER
                &&step.action()==Rac1ClankCapability.Action.LONG_JUMP) {
            owner.pendingPose=new Rac1ClankThrusterPoseFrame(id,session.epoch(),snapshot.actionSerial(),
                    tick,step.sourceTime(),-1,0);
        }
        if(local.isPresent())PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new Rac1ClankActionAudioNetwork.Event(new Rac1ClankActionEvent(id,session.epoch(),
                        snapshot.actionSerial(),tick,step.sourceTime(),local.getAsInt())));
        if(landed)PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new Rac1ClankActionAudioNetwork.Event(new Rac1ClankActionEvent(id,session.epoch(),
                        snapshot.actionSerial(),tick,step.sourceTime(),0))); // Completion fact, NOT a landing cue.
    }
    /** Publish only the final accepted substep, after the normal action snapshot in PlayerTick.Pre. */
    @SubscribeEvent public static void sendThrusterPose(PlayerTickEvent.Post event) {
        if(!(event.getEntity() instanceof ServerPlayer actor))return;
        var owner=OWNERS.get(actor.getUUID());
        if(owner==null||owner.pendingPose==null)return;
        var pose=owner.pendingPose;
        owner.pendingPose=null;
        var level=actor.serverLevel();
        if(owner.world!=level||pose.tick()!=level.getGameTime())return;
        recipients(actor,level.getChunkSource().chunkMap.getPlayersWatching(actor),
                target->target.connection.isAcceptingMessages()
                        &&target.connection.hasChannel(Rac1ClankThrusterPoseFrame.TYPE),
                target->PacketDistributor.sendToPlayer(target,pose));
    }
    static <T> void recipients(T actor,Iterable<T> trackers,Predicate<T> hasChannel,Consumer<T> send) {
        if(hasChannel.test(actor))send.accept(actor);
        for(var tracker:trackers)if(tracker!=actor&&hasChannel.test(tracker))send.accept(tracker);
    }
    static void forget(UUID id){var owner=OWNERS.remove(id);if(owner!=null)owner.clock.abort();}
    static void clear(){OWNERS.clear();}
}
