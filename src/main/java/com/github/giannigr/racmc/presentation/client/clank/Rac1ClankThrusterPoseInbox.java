package com.github.giannigr.racmc.presentation.client.clank;

import com.github.giannigr.racmc.gameplay.clank.Rac1ClankCapability.Action;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankEquipment.Module;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankSession;
import com.github.giannigr.racmc.gameplay.clank.Rac1ClankThrusterPoseFrame;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Match the authoritative action and interpolate received poses only, never past the latest key. */
final class Rac1ClankThrusterPoseInbox {
    private static final int MAX_ACTORS=256;
    private static final int FRESH_TICKS=2;
    record Sample(float key,float blend) {}
    private record State(Rac1ClankThrusterPoseFrame latest,Rac1ClankThrusterPoseFrame previous,long receipt) {}
    private final Map<UUID,State> states=new HashMap<>();

    boolean accept(Rac1ClankThrusterPoseFrame next,Rac1ClankSession.Snapshot action,long localTick) {
        if(!matches(next,action)||localTick<0||next.tick()!=action.serverTick()
                ||next.sourceStep()+1!=action.phaseSourceSteps())return false;
        var old=states.get(next.actor());
        if(old==null&&states.size()>=MAX_ACTORS)return false;
        Rac1ClankThrusterPoseFrame previous=null;
        if(old!=null) {
            var latest=old.latest();
            if(localTick<old.receipt()||next.epoch()<latest.epoch()||next.tick()<latest.tick()
                    ||(next.epoch()==latest.epoch()&&next.actionSerial()<latest.actionSerial()))return false;
            if(next.epoch()==latest.epoch()&&next.actionSerial()==latest.actionSerial()) {
                // A terminal checkpoint wins a tie and cannot be followed by active data for that action.
                if(!latest.active()||next.sourceStep()<latest.sourceStep()
                        ||(next.active()&&(next.sourceStep()==latest.sourceStep()
                        ||next.key()<latest.key()||next.blend()<latest.blend())))return false;
                if(next.active()&&next.tick()==latest.tick()+1)previous=latest;
            }
        }
        states.put(next.actor(),new State(next,previous,localTick));
        return true;
    }

    Sample sample(Rac1ClankSession.Snapshot action,long tick,float partial) {
        if(action==null)return null;
        var state=states.get(action.player());
        if(state==null||!state.latest().active()||!matches(state.latest(),action)
                ||tick<state.receipt()||tick-state.receipt()>FRESH_TICKS
                ||action.serverTick()!=state.latest().tick())return null;
        var latest=state.latest();
        var previous=state.previous();
        if(previous==null)return new Sample(latest.key(),latest.blend());
        float alpha=Math.clamp(tick-state.receipt()+partial,0,1);
        return new Sample(previous.key()+(latest.key()-previous.key())*alpha,
                previous.blend()+(latest.blend()-previous.blend())*alpha);
    }

    private static boolean matches(Rac1ClankThrusterPoseFrame frame,Rac1ClankSession.Snapshot action) {
        return action!=null&&frame.actor().equals(action.player())&&frame.epoch()==action.epoch()
                &&frame.actionSerial()==action.actionSerial()&&action.equipment().worn()
                &&action.equipment().selected()==Module.THRUSTER&&action.action()==Action.LONG_JUMP;
    }

    void forget(UUID actor){states.remove(actor);}
    void expire(long tick){states.values().removeIf(state->tick-state.receipt()>FRESH_TICKS);}
    void clear(){states.clear();}
}
