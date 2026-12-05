package com.github.giannigr.racmc.presentation.client.crank;

import com.github.giannigr.racmc.presentation.level.Rac1LevelDisplay;
import com.github.giannigr.racmc.presentation.client.sound.CrankSound;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismTracks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

/** The newest live edge can start a voice; tracking/rejoining or media publication cannot. */
final class CrankPlayback {
    private record Travel(NovalisMechanismTracks.Receiver receiver, CrankSound voice) {}
    private static final Map<Integer, Travel> TRAVEL = new HashMap<>();
    private static final ArrayList<CrankSound> SHOTS = new ArrayList<>();
    private static Object media;

    private CrankPlayback() {}

    static void accept(ClientLevel level, CrankFrames.Seen seen, boolean retiredLocalLatch) {
        var mc = Minecraft.getInstance();
        refresh(mc);
        var audio = Rac1LevelDisplay.crankAudio(level);
        var cues = seen.cues();
        var frame = seen.frame();
        for (var receiver : NovalisMechanismTracks.RECEIVERS) {
            if (receiver.sourceClass() != 665
                    || !NovalisCranks.id(receiver.crankPlacement()).equals(frame.placement())) continue;
            Vec3 point = receiver.track().sample(frame.progress()).pivot();
            if (cues.stopTravel() || retiredLocalLatch) stop(receiver.placement());
            if (retiredLocalLatch) continue;
            if (!audible(mc, point)) continue;
            if (audio != null && cues.startTravel()) {
                stop(receiver.placement());
                TRAVEL.put(receiver.placement(), new Travel(receiver,
                        new CrankSound(mc.getSoundManager(), audio.travel(), point, true)));
            }
            if (cues.arrive()) {
                if (audio != null) SHOTS.add(new CrankSound(mc.getSoundManager(), audio.arrival(), point, false));
                else level.playLocalSound(point.x, point.y, point.z,
                        frame.progress() == 1 ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.IRON_DOOR_CLOSE,
                        SoundSource.BLOCKS, .4f, .8f, false);
            }
        }
        if (cues.complete()) {
            for (var placement : NovalisCranks.PLACEMENTS) {
                Vec3 point = placement.anchor();
                if (!placement.id().equals(frame.placement()) || !audible(mc, point)) continue;
                if (audio != null) SHOTS.add(new CrankSound(mc.getSoundManager(), audio.completion(), point, false));
                else level.playLocalSound(point.x, point.y, point.z, SoundEvents.IRON_TRAPDOOR_CLOSE,
                        SoundSource.BLOCKS, .65f, .9f, false);
            }
        }
    }

    static void tick(Minecraft mc) {
        refresh(mc);
        SHOTS.removeIf(voice -> {
            if (!voice.finished()) return false;
            voice.close();
            return true;
        });
        for (var iterator = TRAVEL.values().iterator(); iterator.hasNext();) {
            var travel = iterator.next();
            var receiver = travel.receiver();
            var frame = CrankClient.frame(mc.level, receiver.crankPlacement());
            Vec3 point = frame == null ? null : receiver.track().sample(frame.progress()).pivot();
            if (point == null || !audible(mc, point)
                    || mc.level.getGameTime() - frame.tick() > CrankFrames.TIMEOUT
                    || frame.progress() == frame.previousProgress() || travel.voice().finished()) {
                travel.voice().close();
                iterator.remove();
            } else {
                travel.voice().position(point);
            }
        }
    }

    private static boolean audible(Minecraft mc, Vec3 point) {
        return mc.level != null && mc.player != null && mc.level.hasChunkAt(BlockPos.containing(point))
                && mc.player.distanceToSqr(point) <= 64 * 64;
    }

    private static void refresh(Minecraft mc) {
        Object current = Rac1LevelDisplay.crankAudio(mc.level);
        if (current != media) {
            clear();
            media = current;
        }
    }

    private static void stop(int placement) {
        var voice = TRAVEL.remove(placement);
        if (voice != null) voice.voice().close();
    }

    static void clear() {
        TRAVEL.values().forEach(travel -> travel.voice().close());
        SHOTS.forEach(CrankSound::close);
        TRAVEL.clear();
        SHOTS.clear();
        media = null;
    }
}
