package com.github.giannigr.racmc.games.rac1.asset.storyscene;

import static com.github.giannigr.racmc.games.rac1.asset.storyscene.StorySceneChunkReader.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Skeleton;
import com.github.giannigr.racmc.games.rac1.asset.Rac1SkinnedMesh;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.Rac1TextureReader;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureKey;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureTable;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelTextures;
import com.github.giannigr.racmc.games.rac1.asset.storyscene.StoryScene.*;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.audio.PsAdpcm;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;

/** Synchronous importer for an asset thread. It neither owns the caller's lease nor persists media. */
public final class StorySceneImporter {
    private static final int SECTOR_BYTES = 2048;
    private static final int VAG_HEADER = 48;

    private StorySceneImporter() {}

    /** Scene-start snapshot. Follow Minecraft is resolved to the current locale before loading. */
    public record TrackSelection(boolean subtitlesEnabled, StorySceneLanguage subtitleLanguage,
                                 boolean dialogueEnabled, StorySceneLanguage voiceLanguage) {
        public TrackSelection {
            Objects.requireNonNull(subtitleLanguage);
            Objects.requireNonNull(voiceLanguage);
        }
    }

    public static StoryScene load(Rac1MediaLease lease, StorySceneDescriptor descriptor, StorySceneLanguage language)
            throws IOException {
        return load(lease, descriptor, new TrackSelection(true, language, true, language));
    }

    public static StoryScene load(Rac1MediaLease lease, StorySceneDescriptor descriptor, TrackSelection selection)
            throws IOException {
        Objects.requireNonNull(selection);
        try {
            return read(lease, descriptor, selection);
        } catch (DiscFormatException | WadFormatException failure) {
            throw new IOException("Invalid story scene disc data", failure);
        }
    }

    private static StoryScene read(Rac1MediaLease lease, StorySceneDescriptor descriptor, TrackSelection selection)
            throws IOException, DiscFormatException, WadFormatException {
        lease.checkValid();
        require(lease.revision() == descriptor.revision(), "disc revision");
        long sector = Rac1DiscTables.read(lease).levelSector(descriptor.level());
        require(sector > 0 && sector <= lease.imageSizeBytes() / SECTOR_BYTES - 5, "level header range");
        byte[] header = lease.readSectors(sector, 5);
        require(Rac1LevelHeader.of(header).id() == descriptor.level(), "level header identity");
        List<StorySceneDescriptor.SpeechRange> speechRanges = directory(header, descriptor, lease.imageSizeBytes());

        var assets = Rac1LevelAssets.load(lease, descriptor.level());
        var rigs = new ArrayList<Rig>(descriptor.actorClasses().size());
        var decodedRigs = new HashMap<Integer, Rig>();
        for (int id : descriptor.actorClasses()) {
            if (!decodedRigs.containsKey(id)) decodedRigs.put(id, rig(assets, id));
            rigs.add(decodedRigs.get(id));
        }
        var chunks = new ArrayList<Chunk>(descriptor.chunks().size());
        for (int i = 0; i < descriptor.chunks().size(); i++) {
            var range = descriptor.chunks().get(i);
            byte[] wad = lease.readSectors(range.sector(), range.sectors());
            byte[] decoded = WadDecoder.decode(wad, range.decodedBytes());
            chunks.add(new StorySceneChunkReader(decoded).read(descriptor, i, rigs));
        }
        StoryScene result = assemble(descriptor, lease.generation(), rigs, chunks, selection, speechRanges,
                lease::readBytes);
        lease.checkValid();
        return result;
    }

    static List<StorySceneDescriptor.SpeechRange> directory(byte[] header, StorySceneDescriptor descriptor,
                                                           long imageSize) throws IOException {
        require(header.length >= Rac1LevelHeader.HEADER_SIZE, "short level directory");
        var in = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        int scene = 0x184 + 0x250 * descriptor.scene();
        int directory = scene + descriptor.chunkDirectoryOffset();
        for (int i = 0; i < descriptor.chunks().size(); i++) {
            var chunk = descriptor.chunks().get(i);
            require(in.getInt(directory + i * 4) == chunk.sector(), "chunk sector");
            imageRange(chunk.sector(), chunk.sectors(), imageSize);
        }
        require(in.getInt(directory + descriptor.chunks().size() * 4) == descriptor.sentinelSector(),
                "chunk sentinel");
        imageRange(descriptor.sentinelSector(), 1, imageSize);
        var available = new ArrayList<StorySceneDescriptor.SpeechRange>(5);
        for (var language : StorySceneLanguage.values()) {
            int sector = in.getInt(scene + language.speechSlot() * 4);
            var expected = descriptor.speech().get(language.ordinal());
            if (sector == 0) {
                available.add(new StorySceneDescriptor.SpeechRange(0, 0));
            } else {
                require(sector == expected.sector(), "speech sector");
                imageRange(sector, expected.sectors(), imageSize);
                available.add(expected);
            }
        }
        return List.copyOf(available);
    }

    private static void imageRange(int sector, int sectors, long imageSize) throws IOException {
        require(sector > 0 && sectors > 0 && ((long) sector + sectors) * SECTOR_BYTES <= imageSize, "image extent");
    }

    static StoryScene assemble(StorySceneDescriptor descriptor, long generation, List<Rig> rigs, List<Chunk> chunks,
                               TrackSelection selection, List<StorySceneDescriptor.SpeechRange> speechRanges,
                               ReadRange read) throws IOException {
        require(chunks.size() == descriptor.chunks().size(), "incomplete chunk list");
        for (int i = 1; i < chunks.size(); i++) {
            Chunk previous = chunks.get(i - 1), current = chunks.get(i);
            require(previous.cameras().getLast().equals(current.cameras().getFirst()), "camera seam");
            require(previous.audioTick() == current.audioTick(), "speech timing seam");
        }
        var subtitleLanguages = EnumSet.noneOf(StorySceneLanguage.class);
        var speechLanguages = EnumSet.noneOf(StorySceneLanguage.class);
        for (var language : StorySceneLanguage.values()) {
            if (chunks.stream().flatMap(chunk -> chunk.subtitles().stream())
                    .anyMatch(row -> !row.text().get(language.ordinal()).isBlank())) {
                subtitleLanguages.add(language);
            }
            if (speechRanges.get(language.ordinal()).sector() != 0) speechLanguages.add(language);
        }
        var subtitle = selection.subtitlesEnabled() ? selection.subtitleLanguage().availableOrEnglish(subtitleLanguages)
                : null;
        var voice = selection.dialogueEnabled() ? selection.voiceLanguage().availableOrEnglish(speechLanguages) : null;
        var speech = voice == null ? null : speech(speechRanges.get(voice.ordinal()), voice, descriptor.speechRate(), read);
        return new StoryScene(descriptor, generation, rigs, chunks, subtitleLanguages, speechLanguages, subtitle, speech);
    }

    @FunctionalInterface
    interface ReadRange {
        byte[] read(long offset, int bytes) throws IOException;
    }

    private static Speech speech(StorySceneDescriptor.SpeechRange range, StorySceneLanguage language, int rate,
                                 ReadRange read) throws IOException {
        long start = (long) range.sector() * SECTOR_BYTES;
        byte[] header = read.read(start, VAG_HEADER);
        require(header.length == VAG_HEADER, "short VAG header");
        var vag = ByteBuffer.wrap(header);
        int bytes = vag.getInt(12);
        require(vag.getInt(0) == 0x56414770 && vag.getInt(4) == 0x20 && vag.getInt(16) == rate
                && bytes > 0 && bytes % 16 == 0 && bytes <= range.sectors() * SECTOR_BYTES - VAG_HEADER,
                "VAG header or length");
        byte[] waveform = read.read(start + VAG_HEADER, bytes);
        require(waveform.length == bytes, "short VAG body");
        var decoded = PsAdpcm.decode(waveform, 0, bytes);
        require(!decoded.repeat(), "looping dialogue");
        return new Speech(language, rate, decoded.pcm());
    }

    private static Rig rig(Rac1LevelAssets assets, int id) throws IOException, DiscFormatException {
        var index = assets.coreIndex();
        var entry = index.mobyClass(id);
        require(entry != null, "missing actor class " + id);
        try {
            var reader = MobyClassReader.of(assets.classBlob(entry.offset()));
            float scale = reader.scale();
            require(Float.isFinite(scale) && scale > 0 && reader.jointCount() > 0, "actor rig header");
            var sourceSkeleton = reader.readSkeleton();
            var skeleton = new Rac1Skeleton(sourceSkeleton.inverseBind(), sourceSkeleton.parents(),
                    sourceSkeleton.restTranslations());
            var model = reader.readMesh();
            var mesh = new Rac1SkinnedMesh(model.positions(), model.normals(), model.uvs(), model.indices(),
                    model.materials(), model.joints(), model.weights());
            require(mesh.triangleCount() > 0, "empty actor mesh");
            var materials = new HashMap<Integer, Material>();
            byte[] slots = entry.textureSlots();
            for (int selector : mesh.materials()) {
                if (selector < 0 || materials.containsKey(selector)) continue;
                require(selector < slots.length, "actor texture slot");
                int texture = Byte.toUnsignedInt(slots[selector]);
                // Keep invalid actor bindings on the scene-format IOException path.
                require(texture < index.mobyTextures().size(), "actor texture index");
                var pixels = Rac1LevelTextures.classTexture(assets, new TextureKey(TextureTable.MOBY, texture));
                materials.put(selector, new Material(texture, pixels));
            }
            var metal = reader.readMetalPackets();
            Rac1Texture chrome = null;
            if (!metal.isEmpty()) {
                var data = ByteBuffer.wrap(index.bytes()).order(ByteOrder.LITTLE_ENDIAN);
                chrome = Rac1TextureReader.readIndexed(assets.gsRam(), data.getInt(0x90), 128, 128,
                        assets.gsRam(), data.getInt(0x94));
            }
            return new Rig(id, scale, skeleton, mesh, materials, metal, chrome, metal.isEmpty() ? null : reader);
        } catch (AssetFormatException | IndexOutOfBoundsException | IllegalArgumentException failure) {
            throw new IOException("Invalid story scene rig " + id, failure);
        }
    }
}
