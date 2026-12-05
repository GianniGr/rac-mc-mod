package com.github.giannigr.racmc.presentation.audio.level;

import com.github.giannigr.racmc.presentation.client.sound.NovalisAmbientVoice;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

/** Owns positional voices for one verified Novalis visit. Client thread only. */
final class NovalisDryAmbiencePlayback {
    private static final long NANOS_PER_GRAIN_TICK = 1_000_000_000L / 240;

    private static final class Site {
        final NovalisDryAmbience.Emitter emitter;
        NovalisAmbientVoice voice;
        long startAt;

        Site(NovalisDryAmbience.Emitter emitter) {
            this.emitter = emitter;
        }

        void stop() {
            if (voice != null) {
                voice.close();
                voice = null;
            }
            startAt = 0;
        }
    }

    private final List<Site> sites;
    private final RandomSource random = RandomSource.create();

    NovalisDryAmbiencePlayback(List<NovalisDryAmbience.Emitter> emitters) {
        sites = new ArrayList<>(emitters.size());
        for (var emitter : emitters) sites.add(new Site(emitter));
    }

    void tick(SoundManager sounds, Vec3 listener, long now) {
        for (var site : sites) {
            var emitter = site.emitter;
            var program = emitter.program();
            if (!emitter.admits(listener, site.voice != null)) {
                site.stop();
            } else if (site.voice != null && site.voice.finished()) {
                site.stop();
            } else if (site.startAt == 0) {
                site.startAt = now + (program.initialDelay() + random.nextInt(program.randomDelay())) * NANOS_PER_GRAIN_TICK;
            } else if (site.voice == null && now >= site.startAt) {
                var clip = program.calls().get(random.nextInt(program.calls().size()));
                site.voice = new NovalisAmbientVoice(sounds, emitter.point(), emitter.range(), clip, random.nextLong());
            }
        }
    }

    void suspend() {
        sites.forEach(Site::stop);
    }
}
