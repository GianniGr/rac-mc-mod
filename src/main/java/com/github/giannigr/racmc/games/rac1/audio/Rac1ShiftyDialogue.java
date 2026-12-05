package com.github.giannigr.racmc.games.rac1.audio;

import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;

/** R37's two Rilgar cinematic dialogue streams. These are full scenes with multiple speakers. */
public final class Rac1ShiftyDialogue {
    private static final int RILGAR = 5;
    private static final int SCENE_TABLE = 0x184;
    private static final int SCENE_BYTES = 0x250;
    private static final int VAG_HEADER_BYTES = 48;
    private static final int VAG_MAGIC = 0x56414770;
    private static final int SAMPLE_RATE = 44056;

    public enum Scene {
        OFFER(7, 886288, 55389,
                "99654bf4e64f07597138dc02c4e58ba0b0e3a0cb40a4aea86baa54c5b891d9af",
                "c811b416233467542707fbc79b3163e13d017e743ec91556cf8e3191e05ad849"),
        PURCHASE(8, 567088, 35439,
                "f9321fbca7485a20b2af7df1bea11c3e399db3afcee4969bb2dc234b3e342ece",
                "c86678da9dead9b3c3899dcf7ca432304db21b14cb3f06f7f10ce8f338e77272");

        private final int id;
        private final int bytes;
        private final int frames;
        private final String ntscRecordHash;
        private final String palRecordHash;

        Scene(int id, int bytes, int frames, String ntscRecordHash, String palRecordHash) {
            this.id = id;
            this.bytes = bytes;
            this.frames = frames;
            this.ntscRecordHash = ntscRecordHash;
            this.palRecordHash = palRecordHash;
        }

        public int id() { return id; }
    }

    public enum Language {
        EN(0, "22c110574c5894ebca63e1046381b5b617b00fc16f5618d1e4dd4926fe06c4b7",
                "8da4c346e242624ae2c6f9b59a616f650d5d7a3ca54c15da4f576c52093b20cb"),
        FR(2, "b5e16d533457337844b4fce894dd09b81959e03a31023d052891c55495f86f62",
                "873bde50fc3b18cbb316ce5103f4fd9cbe4c725b4826c1eef6e718ab81aad4b2"),
        DE(3, "6e77ad5002efd7689e76e9cfb4c4d16b182ec92f2bb80723b0265b000372e406",
                "62fbddb0fa8f97cefb092342c0991c14b16c8ae37222aa0b2d2a91039893cc1a"),
        ES(4, "ed9d4e9f2c92a321613956e530d2949ef4c8649f361063b2b11d91d67bc7af2b",
                "5b723444828d912f67a12636bed66826e34ad613f6a56bb68174cae226229e6a"),
        IT(5, "af5a366eee1ace8ca3dab77b7d1c16ab6f124bf89c1e150eda28b167bad836ea",
                "5df660420572e381e9af53401818a8b718a61ac7bd302597f4dd9eea5d6808f6");

        private final int sceneSlot;
        private final String offerHash;
        private final String purchaseHash;

        Language(int sceneSlot, String offerHash, String purchaseHash) {
            this.sceneSlot = sceneSlot;
            this.offerHash = offerHash;
            this.purchaseHash = purchaseHash;
        }
    }

    public record Clip(Scene scene, byte[] pcm) {
        public Clip { pcm = pcm.clone(); }
        @Override public byte[] pcm() { return pcm.clone(); }
        public int sampleCount() { return pcm.length / 2; }
        public int sampleRate() { return SAMPLE_RATE; }
    }

    private Rac1ShiftyDialogue() {}

    public static Clip read(Rac1MediaLease lease, Scene scene, Language language)
            throws IOException, DiscFormatException {
        long levelSector = Rac1DiscTables.read(lease).levelSector(RILGAR);
        if (levelSector <= 0) throw new IOException("Missing Rilgar level");
        byte[] header = lease.readSectors(levelSector, 5);
        if (Rac1LevelHeader.of(header).id() != RILGAR) throw new IOException("Wrong Shifty level");
        int start = SCENE_TABLE + scene.id * SCENE_BYTES;
        byte[] record = Arrays.copyOfRange(header, start, start + SCENE_BYTES);
        String recordHash = lease.revision() == Rac1DiscRevision.PAL_V2_00
                ? scene.palRecordHash : scene.ntscRecordHash;
        if (!recordHash.equals(SoundBytes.hash(record))) throw new IOException("Unverified Shifty scene record");
        int sector = SoundBytes.view(record).getInt(language.sceneSlot * Integer.BYTES);
        if (sector <= 0) throw new IOException("Missing Shifty scene dialogue");
        byte[] vag = lease.readBytes((long) sector * Rac1DiscTables.SECTOR_SIZE, scene.bytes);
        String audioHash = scene == Scene.OFFER ? language.offerHash : language.purchaseHash;
        if (!audioHash.equals(SoundBytes.hash(vag))) throw new IOException("Unverified Shifty dialogue stream");

        ByteBuffer format = ByteBuffer.wrap(vag);
        if (format.getInt(0) != VAG_MAGIC || format.getInt(4) != 32
                || format.getInt(12) != scene.bytes - VAG_HEADER_BYTES
                || format.getInt(16) != SAMPLE_RATE || format.get(30) != 0) {
            throw new IOException("Unsupported Shifty dialogue stream format");
        }
        var decoded = PsAdpcm.decode(vag, VAG_HEADER_BYTES, vag.length);
        if (decoded.repeat() || decoded.frames() != scene.frames) {
            throw new IOException("Unexpected Shifty dialogue extent or loop");
        }
        lease.checkValid();
        return new Clip(scene, decoded.pcm());
    }
}
