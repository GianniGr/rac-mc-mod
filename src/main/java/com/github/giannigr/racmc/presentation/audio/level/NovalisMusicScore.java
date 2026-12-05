package com.github.giannigr.racmc.presentation.audio.level;

import com.github.giannigr.racmc.presentation.client.sound.Rac1PcmStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import javax.sound.sampled.AudioFormat;
import net.minecraft.client.sounds.AudioStream;

/** One prepared edition and generation, with PCM owned by the active visit. */
record NovalisMusicScore(int openingTrack, List<NovalisMusicBox> boxes, Map<Integer, byte[]> pcm) {
    NovalisMusicScore {
        boxes = List.copyOf(boxes);
        pcm = Map.copyOf(pcm);
    }

    AudioStream main(int track, boolean playStart) {
        return new NovalisMusicLoop(playStart ? pcm.get(track) : null, pcm.get(track + 1));
    }

    int stingerSamples(int track) {
        return pcm.get(track).length / 2;
    }

    AudioStream stinger(int track) {
        var stream = new Rac1PcmStream(pcm.get(track), NovalisVag.RATE);
        return new AudioStream() {
            @Override public AudioFormat getFormat() { return stream.getFormat(); }
            @Override public void close() { stream.close(); }
            @Override public ByteBuffer read(int size) {
                var bytes = stream.read(size);
                return bytes.hasRemaining() ? bytes : null;
            }
        };
    }
}
