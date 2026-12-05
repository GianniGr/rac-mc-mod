package com.github.giannigr.racmc.presentation.client.hoverboard;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.hoverboard.HoverboardMedia;
import com.github.giannigr.racmc.games.rac1.asset.hoverboard.HoverboardMedia.Clip;
import com.github.giannigr.racmc.games.rac1.asset.hoverboard.HoverboardMedia.Cue;
import com.github.giannigr.racmc.presentation.client.sound.Rac1PcmStream;
import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.valueproviders.ConstantFloat;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Positional playback from tracked board state. Late observers get sustained audio but no old pickups. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
final class HoverboardAudio {
    private static final int VOICE_RANGE_SQUARED = 32 * 32;
    private static final int BOARD_BUDGET = 8;
    private static final Map<Rac1Hoverboard, Track> TRACKED = new IdentityHashMap<>();
    private static HoverboardMedia source;

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var client = Minecraft.getInstance();
        var view = HoverboardResources.get();
        var media = view == null ? null : view.media();
        if (media != source || client.level == null || client.player == null) {
            clear();
            source = media;
        }
        if (source == null || source.clips().isEmpty() || client.level == null || client.player == null) return;

        var nearest = new ArrayList<Rac1Hoverboard>();
        for (var entity : client.level.entitiesForRendering()) {
            if (entity instanceof Rac1Hoverboard board && !board.isRemoved() && board.isVehicle()
                    && board.isReleased() && board.distanceToSqr(client.player) <= VOICE_RANGE_SQUARED) nearest.add(board);
        }
        nearest.sort(Comparator.comparingDouble(board -> board.distanceToSqr(client.player)));
        var active = nearest.subList(0, Math.min(BOARD_BUDGET, nearest.size()));
        TRACKED.entrySet().removeIf(entry -> {
            if (active.contains(entry.getKey())) return false;
            entry.getValue().close();
            return true;
        });
        for (var board : active) TRACKED.computeIfAbsent(board, Track::new).update(board, source);
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { clear(); }

    private static void clear() {
        TRACKED.values().forEach(Track::close);
        TRACKED.clear();
        source = null;
    }

    private static final class Track {
        private final Map<Cue, BoardSound> voices = new EnumMap<>(Cue.class);
        private int pickup;

        Track(Rac1Hoverboard board) { pickup = board.pickupBeat(); }

        void update(Rac1Hoverboard board, HoverboardMedia media) {
            loop(board, Cue.HUM, media, board.isBoardGrounded());
            loop(board, Cue.BOOST, media, board.isBoosting());
            int current = board.pickupBeat();
            if (pickup != current) {
                pickup = current;
                stop(Cue.PICKUP);
                play(board, Cue.PICKUP, media.clips().get(Cue.PICKUP));
            }
        }

        private void loop(Rac1Hoverboard board, Cue cue, HoverboardMedia media, boolean active) {
            var client = Minecraft.getInstance();
            if (!active || client.options.getSoundSourceVolume(SoundSource.NEUTRAL) <= 0) {
                stop(cue);
                return;
            }
            var voice = voices.get(cue);
            if (voice != null && board.tickCount - voice.started > 8 && !client.getSoundManager().isActive(voice)) {
                stop(cue);
                voice = null;
            }
            if (voice == null) play(board, cue, media.clips().get(cue));
        }

        private void play(Rac1Hoverboard board, Cue cue, Clip clip) {
            if (clip == null) return;
            var sound = new BoardSound(board, cue, clip);
            voices.put(cue, sound);
            Minecraft.getInstance().getSoundManager().play(sound);
        }

        private void stop(Cue cue) {
            var sound = voices.remove(cue);
            if (sound == null) return;
            sound.close();
            Minecraft.getInstance().getSoundManager().stop(sound);
        }

        void close() {
            for (Cue cue : Cue.values()) stop(cue);
        }
    }

    private static final class BoardSound extends AbstractTickableSoundInstance {
        private final Rac1Hoverboard board;
        private final Clip clip;
        private final HoverboardMedia media = HoverboardAudio.source;
        private final int started;
        private Rac1PcmStream stream;
        private boolean closed;

        BoardSound(Rac1Hoverboard board, Cue cue, Clip clip) {
            super(SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID,
                    switch (cue) {
                        case HUM -> "hoverboard_hum";
                        case BOOST -> "hoverboard_boost";
                        case PICKUP -> "hoverboard_pickup";
                    })), SoundSource.NEUTRAL, SoundInstance.createUnseededRandom());
            this.board = board;
            this.clip = clip;
            started = board.tickCount;
            volume = cue == Cue.HUM ? 0.30F : 0.43F;
            tick();
        }

        @Override public WeighedSoundEvents resolve(SoundManager manager) {
            sound = new Sound(location, ConstantFloat.of(1), ConstantFloat.of(1), 1, Sound.Type.FILE,
                    true, false, 32);
            return new WeighedSoundEvents(location, null);
        }

        @Override public void tick() {
            if (board.isRemoved() || board.level() != Minecraft.getInstance().level || media != HoverboardAudio.source) {
                stop();
                return;
            }
            x = board.getX();
            y = board.getY();
            z = board.getZ();
        }

        @Override public synchronized CompletableFuture<AudioStream> getStream(
                SoundBufferLibrary library, Sound selected, boolean vanillaLoop) {
            if (closed) return CompletableFuture.completedFuture(new Rac1PcmStream(new byte[0], clip.rate()));
            stream = clip.loops() ? new Rac1PcmStream(clip.pcm(), clip.rate(), clip.loopStart(), clip.loopEnd())
                    : new Rac1PcmStream(clip.pcm(), clip.rate());
            return CompletableFuture.completedFuture(stream);
        }

        synchronized void close() {
            closed = true;
            if (stream != null) stream.close();
            stop();
        }
    }

    private HoverboardAudio() {}
}
