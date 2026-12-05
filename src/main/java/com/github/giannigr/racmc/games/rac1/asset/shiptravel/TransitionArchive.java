package com.github.giannigr.racmc.games.rac1.asset.shiptravel;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Texture;
import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudBankDecoder;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.audio.Rac1SoundBank;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;

/** Global TOC 0x13b8, transition header and its original shared-flight sections. */
final class TransitionArchive {
    static final int VARIANTS = 5;
    private static final int TOC_TRANSITION = 0x13b8;
    private static final int DECODED_BYTES = 2_863_552;
    private static final int PICTURE_COUNT = Rac1DiscTables.LEVEL_COUNT * 7;
    // Retail flight approach quad scales for the existing flight destinations.
    private static final List<Destination> DESTINATIONS = List.of(
            new Destination(Rac1ArtLevel.NOVALIS, 1f),
            new Destination(Rac1ArtLevel.ARIDIA, .9f),
            new Destination(Rac1ArtLevel.KERWAN, 1.4f),
            new Destination(Rac1ArtLevel.RILGAR_RACE_COURSE, 1.1f));

    private record Destination(Rac1ArtLevel level, float scale) {}

    private TransitionArchive() {}

    static byte[] read(Rac1MediaLease lease) throws IOException {
        try {
            var toc = new Data(Rac1DiscTables.read(lease).bytes());
            int sector = toc.i32(TOC_TRANSITION);
            int count = toc.i32(TOC_TRANSITION + 4);
            require(sector >= Rac1DiscTables.TOC_SECTOR + 6 && count > 0 && count <= 520
                    && (sector + (long) count) * Rac1DiscTables.SECTOR_SIZE <= lease.imageSizeBytes(),
                    "TOC extent");
            return wad(lease.readSectors(sector, count), DECODED_BYTES, DECODED_BYTES);
        } catch (DiscFormatException ex) {
            throw new IOException("Invalid transition disc table", ex);
        }
    }

    static ShipTravelMedia decode(byte[] archive, long generation, int rate, int language,
                                  List<ShipTravelMedia.CanopyGeometry> canopies) throws IOException {
        require(archive.length <= DECODED_BYTES, "archive length");
        var header = new Data(archive);
        int gsStart = header.word(0);
        int base = header.word(1);
        require(gsStart >= 26 * 4 && gsStart < base, "archive data bases");
        Data gs = header.slice(gsStart, base);
        Data data = header.slice(base, archive.length);
        int classTable = header.word(5);
        int textureTable = header.word(7);
        require(header.word(4) == 3 && header.word(6) == 3 && header.word(10) == 4, "asset counts");
        var classRows = header.slice(classTable, gsStart);
        var textureRows = header.slice(textureTable, gsStart);

        int skyStart = header.word(18);
        int picturesStart = header.word(19);
        var fx = data.slice(header.word(14), skyStart);
        var fxRows = header.slice(header.word(11), gsStart);
        Rac1Texture trail = effect(fxRows, fx, 0, 32);
        Rac1Texture canopy = effect(fxRows, fx, 1, 64);
        var sky = TransitionSky.decode(data.slice(skyStart, picturesStart));
        var arrivals = arrivals(data.slice(picturesStart, header.word(20)), language);

        var rigs = new ArrayList<FlightRig>(3);
        var pixels = data.slice(0, header.word(13));
        int bankStart = header.word(25);
        int firstClass = classRows.i32(0);
        int classStart = firstClass;
        require(classStart > bankStart, "bank/class ordering");
        for (int index = 0; index < 3; index++) {
            int row = index * 32;
            int id = classRows.i32(row + 4);
            int slot = classRows.u8(row + 16);
            require(id == ShipTravelMedia.GREEN_CLASS + index && slot == index, "flight class/texture slot");
            int end = index < 2 ? classRows.i32(row + 32) : data.size();
            require(end > classStart && (long) end - classStart <= 512 * 1024, "flight class extent");
            int tt = slot * 16;
            int pixelOffset = textureRows.i32(tt);
            int palette = textureRows.u16(tt + 10) * 256;
            require(textureRows.u16(tt + 4) == 256 && textureRows.u16(tt + 6) == 256
                    && textureRows.u16(tt + 8) == 4, "flight hull texture descriptor");
            Rac1Texture texture = indexed(pixels, pixelOffset, gs, palette, 256, 256);
            rigs.add(FlightRig.decode(id, data.slice(classStart, end), texture));
            classStart = end;
        }
        var cues = cues(data.slice(bankStart, firstClass));
        var variants = new ArrayList<ShipTravelMedia.Variant>(VARIANTS);
        for (int id = 0; id < VARIANTS; id++) {
            variants.add(FlightTracks.decode(id, data.slice(header.word(20 + id), header.word(21 + id)),
                    rigs, cues.get(id), rate));
        }
        return new ShipTravelMedia(generation, rate, variants, rigs.stream().map(FlightRig::publicRig).toList(),
                sky, arrivals, trail, canopy, canopies);
    }

    static EnumMap<Rac1ArtLevel, ShipTravelMedia.ArrivalArtwork> arrivals(Data pictures, int language)
            throws IOException {
        var arrivals = new EnumMap<Rac1ArtLevel, ShipTravelMedia.ArrivalArtwork>(Rac1ArtLevel.class);
        for (var flight : DESTINATIONS) {
            var destination = flight.level();
            int planetEntry = destination.number();
            int captionEntry = Rac1DiscTables.LEVEL_COUNT * Math.max(language, 1) + planetEntry;
            var caption = pictureData(pictures, captionEntry, 256, 32);
            var replacement = ShipTravelMedia.CaptionText.NONE;
            // Both German slots and NTSC Spanish duplicate the English raster on the same disc.
            if (destination == Rac1ArtLevel.ARIDIA && (language == 3 || language == 4)
                    && caption.sameBytes(pictureData(pictures, Rac1DiscTables.LEVEL_COUNT + planetEntry, 256, 32))) {
                replacement = language == 3 ? ShipTravelMedia.CaptionText.ARIDIA_GERMAN
                        : ShipTravelMedia.CaptionText.ARIDIA_SPANISH;
            }
            arrivals.put(destination, new ShipTravelMedia.ArrivalArtwork(picture(pictures, planetEntry, 128, 128),
                    indexed(caption, 0x420, caption, 0x20, 256, 32), captionEntry, replacement, flight.scale()));
        }
        return arrivals;
    }

    private static Rac1Texture effect(Data rows, Data data, int slot, int size) throws IOException {
        int row = slot * 16;
        require(rows.i32(row + 8) == size && rows.i32(row + 12) == size, "flight FX dimensions");
        return indexed(data, rows.i32(row + 4), data, rows.i32(row), size, size);
    }

    private static Rac1Texture picture(Data pictures, int entry, int width, int height) throws IOException {
        Data pif = pictureData(pictures, entry, width, height);
        return indexed(pif, 0x420, pif, 0x20, width, height);
    }

    private static Data pictureData(Data pictures, int entry, int width, int height) throws IOException {
        require(pictures.i32(0) == PICTURE_COUNT, "picture count");
        int tableEnd = 4 + PICTURE_COUNT * 4;
        int offset = pictures.i32(4 + entry * 4);
        int next = pictures.i32(8 + entry * 4);
        require(offset >= tableEnd, "picture offset");
        Data pif = pictures.slice(offset, next);
        require(pif.i32(0) == 0x50494632 && pif.i32(16) == 0x13
                && pif.i32(8) == width && pif.i32(12) == height, "flight PIF format");
        return pif;
    }

    static Rac1Texture indexed(Data pixels, int pixelOffset, Data palette, int paletteOffset,
                               int width, int height) throws IOException {
        require(width > 0 && width <= 256 && height > 0 && height <= 256, "indexed texture dimensions");
        int px = pixels.range(pixelOffset, width * height);
        int clut = palette.range(paletteOffset, 1024);
        try {
            return Rac1HudBankDecoder.indexed(pixels.bytes, px, width, height, palette.bytes, clut);
        } catch (AssetFormatException ex) {
            throw new IOException("Invalid transition indexed texture", ex);
        }
    }

    static List<ShipTravelMedia.Cue> cues(Data bank) throws IOException {
        int metadata = bank.i32(8);
        int samples = bank.i32(16);
        int size = bank.i32(20);
        bank.range(samples, size);
        require(samples + size <= 256 * 1024 && metadata >= 24
                && bank.u16(bank.relative(metadata, 0x16, 4)) == VARIANTS
                && bank.u16(metadata + 0x18) == VARIANTS, "flight audio extent/count");
        var original = new Rac1SoundBank(bank.slice(0, samples + size).copy());
        var cues = new ArrayList<ShipTravelMedia.Cue>(VARIANTS);
        for (int id = 0; id < VARIANTS; id++) {
            var tone = original.tone(id);
            var audio = tone.decoded();
            require(tone.grain() == id && tone.sampleRate() == 22050
                    && !audio.repeat() && audio.loopStart() == -1, "flight cue format");
            short[] pcm = new short[audio.samples()];
            ByteBuffer.wrap(audio.pcm()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcm);
            cues.add(new ShipTravelMedia.Cue(id, 22050, pcm));
        }
        return List.copyOf(cues);
    }

    /**
     * The shared WAD reader has no output ceiling while decoding. Walk the packet lengths first
     * so a malformed nested WAD cannot allocate an unbounded output or run past its input.
     */
    static byte[] wad(byte[] packed, int ceiling, int expectedSize) throws IOException {
        try {
            int end = WadDecoder.compressedSize(packed);
            Data source = new Data(packed).slice(0, end);
            WadShape shape = walkWad(source, ceiling, null);
            require(expectedSize < 0 || shape.size == expectedSize, "WAD decoded extent");
            if (shape.literalGrowth) {
                // The shared decoder's literal append doesn't retain a replacement output array.
                // A fixed-size destination preserves those literals without changing other importers.
                byte[] result = new byte[shape.size];
                walkWad(source, ceiling, result);
                return result;
            }
            return WadDecoder.decode(packed, shape.size);
        } catch (WadFormatException | IndexOutOfBoundsException ex) {
            throw new IOException("Invalid transition WAD", ex);
        }
    }

    private record WadShape(int size, boolean literalGrowth) {}

    private static WadShape walkWad(Data source, int ceiling, byte[] output) throws IOException {
        int end = source.size();
        int at = WadDecoder.HEADER_SIZE;
        int size = 0;
        int sharedCapacity = Math.max(end * 2, 64);
        boolean literalGrowth = false;
        while (at < end) {
            int flag = source.u8(at++);
            int literal;
            int match = 0;
            int distance = 0;
            if (flag < 16) {
                literal = flag == 0 ? 18 + source.u8(at++) : flag + 3;
                source.range(at, literal);
                require(at + literal == end || source.u8(at + literal) >= 16, "consecutive WAD literals");
            } else if (flag < 64) {
                boolean far = flag < 32;
                int mask = far ? 7 : 31;
                int length = flag & mask;
                if (length == 0) length = mask + source.u8(at++);
                int low = source.u8(at++);
                int offset = (low >>> 2) + (source.u8(at++) << 6);
                if (far && offset == 0 && (flag & 8) == 0) {
                    if (length != 1) {
                        at = 16 + ((at - 16 + 4095) & ~4095);
                        continue;
                    }
                } else {
                    distance = offset + (far ? 0x4000 * (1 + ((flag >>> 3) & 1)) : 1);
                    match = length + 2;
                }
                literal = low & 3;
            } else {
                distance = 1 + ((flag >>> 2) & 7) + (source.u8(at++) << 3);
                match = (flag >>> 5) + 1;
                literal = flag & 3;
            }
            require(distance <= size, "WAD match offset");
            require((long) size + match + literal <= ceiling, "WAD output limit");
            int input = source.range(at, literal);
            while (size + match > sharedCapacity) sharedCapacity *= 2;
            literalGrowth |= size + match + literal > sharedCapacity;
            if (output != null) {
                for (int i = 0; i < match; i++) output[size + i] = output[size + i - distance];
                System.arraycopy(source.bytes, input, output, size + match, literal);
            }
            at += literal;
            size += match + literal;
        }
        return new WadShape(size, literalGrowth);
    }

    static void require(boolean condition, String field) throws IOException {
        if (!condition) throw new IOException("Invalid transition " + field);
    }

    /** Checked little-endian window. All externally supplied offsets stay relative to their section. */
    static final class Data {
        private final byte[] bytes;
        private final ByteBuffer view;
        private final int start;
        private final int size;

        Data(byte[] bytes) {
            this(bytes, ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN), 0, bytes.length);
        }

        private Data(byte[] bytes, ByteBuffer view, int start, int size) {
            this.bytes = bytes;
            this.view = view;
            this.start = start;
            this.size = size;
        }

        int size() { return size; }

        int range(long offset, int length) throws IOException {
            require(offset >= 0 && length >= 0 && offset <= (long) size - length, "section range");
            return start + (int) offset;
        }

        int relative(int base, int offset, int length) throws IOException {
            require(base >= 0 && offset >= 0, "relative offset");
            return range((long) base + offset, length) - start;
        }

        Data span(long offset, int length) throws IOException {
            return new Data(bytes, view, range(offset, length), length);
        }

        Data slice(int from, int to) throws IOException {
            require(from >= 0 && to >= from, "section boundaries");
            return span(from, to - from);
        }

        int word(int index) throws IOException { return i32(index * 4); }
        int i32(int offset) throws IOException { return view.getInt(range(offset, 4)); }
        int i16(int offset) throws IOException { return view.getShort(range(offset, 2)); }
        int u16(int offset) throws IOException { return i16(offset) & 0xffff; }
        int u8(int offset) throws IOException { return bytes[range(offset, 1)] & 0xff; }
        float f32(int offset) throws IOException {
            float value = view.getFloat(range(offset, 4));
            require(Float.isFinite(value), "non-finite sample");
            return value;
        }
        ShipTravelMedia.Vec3 vec3(int offset) throws IOException {
            range(offset, 12);
            return new ShipTravelMedia.Vec3(f32(offset), f32(offset + 4), f32(offset + 8));
        }
        byte[] copy() { return Arrays.copyOfRange(bytes, start, start + size); }

        boolean sameBytes(Data other) {
            return Arrays.equals(bytes, start, start + size, other.bytes, other.start, other.start + other.size);
        }
    }
}
