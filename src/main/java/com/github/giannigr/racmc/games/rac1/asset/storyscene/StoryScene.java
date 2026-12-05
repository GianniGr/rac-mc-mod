package com.github.giannigr.racmc.games.rac1.asset.storyscene;

import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader.MetalPacket;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Skeleton;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SkinnedMesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Detached, in-memory presentation. Positions and camera directions are in source Z-up axes. */
public final class StoryScene {
    public record Vector(float x, float y, float z) {
        Vector blend(Vector other, float t) {
            float keep = 1 - t;
            return new Vector(x * keep + other.x * t, y * keep + other.y * t, z * keep + other.z * t);
        }
    }

    public record Camera(Vector eye, Vector forward, Vector up, float horizontalHalfTangent, boolean cut) {
        public double verticalFov(double aspect) {
            if (!Double.isFinite(aspect) || aspect <= 0) throw new IllegalArgumentException("Invalid aspect ratio");
            return Math.toDegrees(2 * Math.atan(horizontalHalfTangent / aspect));
        }
    }

    /** A level texture table index is retained alongside the decoded pixels for future lookups. */
    public record Material(int textureIndex, Rac1Texture texture) {}

    public record Rig(int classId, float scale, Rac1Skeleton skeleton, Rac1SkinnedMesh mesh,
                      Map<Integer, Material> materials, List<MetalPacket> metal, Rac1Texture chrome,
                      MobyClassReader metalSource) {
        public Rig {
            materials = Map.copyOf(materials);
            metal = List.copyOf(metal);
        }
    }

    /** Skin palette translation uses source units; packed palette translation uses original VIF units. */
    public record Actor(Rig rig, Vector position, float[] skin, float[] packedSkin) {}

    public record Speech(StorySceneLanguage language, int sampleRate, byte[] pcm) {
        public Speech { pcm = pcm.clone(); }
        @Override public byte[] pcm() { return pcm.clone(); }
        public int samples() { return pcm.length / 2; }
    }

    record Subtitle(int start, int end, List<String> text) {}
    record Track(Rig rig, List<Vector> positions, Rac1Animation animation) {}
    record Chunk(List<Camera> cameras, List<Track> tracks, List<Subtitle> subtitles, int audioTick) {}

    private final StorySceneDescriptor descriptor;
    private final long generation;
    private final List<Rig> rigs;
    private final List<Chunk> chunks;
    private final Set<StorySceneLanguage> subtitleLanguages;
    private final Set<StorySceneLanguage> speechLanguages;
    private final StorySceneLanguage subtitleLanguage;
    private final Speech speech;

    StoryScene(StorySceneDescriptor descriptor, long generation, List<Rig> rigs, List<Chunk> chunks,
               Set<StorySceneLanguage> subtitleLanguages, Set<StorySceneLanguage> speechLanguages,
               StorySceneLanguage subtitleLanguage, Speech speech) {
        this.descriptor = descriptor;
        this.generation = generation;
        this.rigs = List.copyOf(rigs);
        this.chunks = List.copyOf(chunks);
        this.subtitleLanguages = Set.copyOf(subtitleLanguages);
        this.speechLanguages = Set.copyOf(speechLanguages);
        this.subtitleLanguage = subtitleLanguage;
        this.speech = speech;
    }

    public StorySceneDescriptor descriptor() { return descriptor; }
    public long generation() { return generation; }
    public List<Rig> rigs() { return rigs; }
    /** Source languages with at least one nonblank line, independent of subtitle visibility. */
    public Set<StorySceneLanguage> subtitleLanguages() { return subtitleLanguages; }
    /** Source languages with a verified directory entry, independent of dialogue playback. */
    public Set<StorySceneLanguage> speechLanguages() { return speechLanguages; }
    public Optional<StorySceneLanguage> subtitleLanguage() { return Optional.ofNullable(subtitleLanguage); }
    public Optional<Speech> speech() { return Optional.ofNullable(speech); }
    public int speechStartTick() { return chunks.getFirst().audioTick(); }
    public int speechSampleAt(int tick) {
        if (speech == null) return 0;
        long offset = ((long) tick - speechStartTick()) * speech.sampleRate() / descriptor.ticksPerSecond();
        return (int) Math.clamp(offset, 0, speech.samples());
    }

    public Camera camera(int tick) {
        return chunk(tick).cameras().get(tick % descriptor.stride());
    }

    public int actorKeyCount(int tick, int slot) {
        return chunk(tick).tracks().get(slot).positions().size();
    }

    public Actor actor(int tick, int slot) {
        Chunk chunk = chunk(tick);
        int local = tick % descriptor.stride();
        Track track = chunk.tracks().get(slot);
        int key = local / 2;
        float blend = (local & 1) == 0 ? 0 : chunk.cameras().get(local).cut() ? 1 : 0.5f;
        var first = track.positions().get(key);
        var next = track.positions().get(key + 1);
        var position = blend == 0 ? first : blend == 1 ? next : first.blend(next, blend);
        float[] times = track.animation().times();
        float time = blend == 1 ? times[key + 1] : times[key] + (times[key + 1] - times[key]) * blend;
        Rig rig = track.rig();
        float[] skin = Rac1AnimationEvaluator.evaluate(rig.skeleton(), track.animation(), time, rig.scale());
        float[] packed = rig.metal().isEmpty() ? new float[0] : skin.clone();
        for (int i = 12; i < packed.length; i += 16) {
            for (int axis = 0; axis < 3; axis++) packed[i + axis] *= 1024 / rig.scale();
        }
        return new Actor(rig, position, skin, packed);
    }

    public Optional<String> subtitle(int tick) {
        var subtitles = chunk(tick).subtitles();
        if (subtitleLanguage == null) return Optional.empty();
        for (Subtitle row : subtitles) {
            if (tick >= row.start() && tick <= row.end()) {
                String text = row.text().get(subtitleLanguage.ordinal());
                if (text.isBlank()) text = row.text().getFirst();
                return text.isBlank() ? Optional.empty() : Optional.of(text);
            }
        }
        return Optional.empty();
    }

    private Chunk chunk(int tick) {
        Objects.checkIndex(tick, descriptor.endTick());
        return chunks.get(tick / descriptor.stride());
    }
}
