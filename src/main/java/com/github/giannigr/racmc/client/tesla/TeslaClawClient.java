package com.github.giannigr.racmc.client.tesla;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.asset.tesla.TeslaClawArt;
import com.github.giannigr.racmc.item.TeslaClawItem;
import com.github.giannigr.racmc.item.weapon.tesla.TeslaClawNetwork.Frame;
import com.github.giannigr.racmc.item.weapon.tesla.TeslaClawNetwork.Kind;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Current visual state only; an expired snapshot cannot keep audio or lighting alive. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class TeslaClawClient {
    private static final int TIMEOUT_TICKS = 3;
    private static final int BEAM_LIMIT = 48;
    private static final int LOOP_LIMIT = 8;
    private static final Map<UUID, Beam> BEAMS = new LinkedHashMap<>();
    private static final ArrayList<OneShot> CUES = new ArrayList<>();
    private static Level world;
    private static TeslaClawArt.Media media;
    private static long tick;
    private static long drawStarted = Long.MIN_VALUE;

    private record OneShot(TeslaClawSound sound, long started) {}

    private static final class Beam {
        Frame frame;
        long updated;
        long started;
        long loopAttempt = -20;
        TeslaClawSound loop;
    }

    private TeslaClawClient() {}

    public static void accept(Level level, Frame frame) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.level != level || !level.dimension().location().equals(frame.dimension())) return;
        refresh(mc);
        if (frame.kind() == Kind.STOP) {
            stop(BEAMS.remove(frame.owner()));
            return;
        }
        Player player = actor(frame);
        if (player == null) return;
        if (frame.kind().active()) {
            if (!BEAMS.containsKey(frame.owner()) && BEAMS.size() >= BEAM_LIMIT) return;
            var beam = BEAMS.computeIfAbsent(frame.owner(), id -> {
                var state = new Beam();
                state.started = tick;
                return state;
            });
            beam.updated = tick;
            beam.frame = frame;
            if (frame.kind() == Kind.LOCK) playCue(1, frame.start());
            return;
        }
        if (player != mc.player) return;
        if (frame.kind() == Kind.DRAW_START) {
            drawStarted = tick;
            return;
        }
        int slot = switch (frame.kind()) {
            case DRY -> 0;
            case DRAW_FIRST_SOUND -> 2;
            case DRAW_FINISH -> 3;
            default -> throw new IllegalStateException("Unexpected Tesla cue");
        };
        playCue(slot, player.getEyePosition());
    }

    static float drawAge() {
        return drawStarted == Long.MIN_VALUE ? Float.POSITIVE_INFINITY
                : (tick - drawStarted + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false)) / 20f;
    }

    private static Player actor(Frame frame) {
        if (world == null || !(world.getEntity(frame.entityId()) instanceof Player player)
                || !player.getUUID().equals(frame.owner()) || !player.isAlive() || player.isSpectator()
                || !(player.getMainHandItem().getItem() instanceof TeslaClawItem)) return null;
        return player;
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        tick++;
        if (mc.level == null && world == null) return;
        refresh(mc);
        var soundManager = mc.getSoundManager();
        CUES.removeIf(cue -> {
            if (tick - cue.started() < 5 || soundManager.isActive(cue.sound())) return false;
            cue.sound().close();
            return true;
        });
        int voices = (int) BEAMS.values().stream().filter(beam -> beam.loop != null).count();
        for (Iterator<Beam> iterator = BEAMS.values().iterator(); iterator.hasNext();) {
            Beam beam = iterator.next();
            if (tick - beam.updated >= TIMEOUT_TICKS || actor(beam.frame) == null) {
                if (beam.loop != null) voices--;
                stop(beam);
                iterator.remove();
                continue;
            }
            if (beam.loop != null && tick - beam.loopAttempt >= 5 && !soundManager.isActive(beam.loop)) {
                stop(beam);
                voices--;
            }
            if (media != null && beam.loop == null && voices < LOOP_LIMIT && tick - beam.loopAttempt >= 12) {
                beam.loop = new TeslaClawSound(media.sounds().get(4), beam.frame.start());
                beam.loopAttempt = tick;
                soundManager.play(beam.loop);
                voices++;
            }
            if (beam.loop != null) beam.loop.move(beam.frame.start());
        }
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || BEAMS.isEmpty()) return;
        var mc = Minecraft.getInstance();
        if (world != mc.level || media == null || TeslaClawResources.get() != media) return;
        for (Beam beam : BEAMS.values()) {
            if (actor(beam.frame) != null) TeslaClawRendering.drawBeam(event, media, beam.frame, tick - beam.started);
        }
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
        world = null;
        media = null;
        TeslaClawResources.invalidate();
    }

    private static void refresh(Minecraft mc) {
        if (world != mc.level) {
            clear();
            world = mc.level;
        }
        var current = world == null ? null : TeslaClawResources.get();
        if (current != media) {
            // Fresh active snapshots may start again after a media change; old one-shots are never replayed.
            BEAMS.values().forEach(TeslaClawClient::stop);
            closeCues();
            TeslaClawRendering.clearTextures();
            media = current;
        }
    }

    private static void playCue(int slot, Vec3 position) {
        if (media == null || CUES.size() >= 12) return;
        var sound = new TeslaClawSound(media.sounds().get(slot), position);
        CUES.add(new OneShot(sound, tick));
        Minecraft.getInstance().getSoundManager().play(sound);
    }

    private static void stop(Beam beam) {
        if (beam == null || beam.loop == null) return;
        Minecraft.getInstance().getSoundManager().stop(beam.loop);
        beam.loop.close();
        beam.loop = null;
    }

    private static void closeCues() {
        var manager = Minecraft.getInstance().getSoundManager();
        for (OneShot cue : CUES) {
            manager.stop(cue.sound());
            cue.sound().close();
        }
        CUES.clear();
    }

    private static void clear() {
        BEAMS.values().forEach(TeslaClawClient::stop);
        BEAMS.clear();
        closeCues();
        drawStarted = Long.MIN_VALUE;
        TeslaClawRendering.clearTextures();
    }
}
