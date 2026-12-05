package com.github.giannigr.racmc.presentation.audio.level;

import com.github.giannigr.racmc.games.rac1.audio.PsAdpcm;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Music VAGp extent and end checks before the common mono PS-ADPCM decoder. */
final class NovalisVag {
    static final int HEADER_BYTES = 48;
    static final int RATE = 44_100;
    private static final int MAX_BODY_BYTES = 4 * 1024 * 1024;
    private static final int FRAME_BYTES = 16;
    private static final int MAGIC = 0x56414770;

    private NovalisVag() {}

    static int bodyBytes(byte[] bytes) throws IOException {
        return bodyBytes(bytes, MAX_BODY_BYTES);
    }

    static int bodyBytes(byte[] bytes, int maxBodyBytes) throws IOException {
        if (bytes.length < HEADER_BYTES) throw invalid();
        ByteBuffer header = ByteBuffer.wrap(bytes);
        int bodyBytes = header.getInt(12);
        if (header.getInt(0) != MAGIC || header.getInt(4) != 0x20 || header.getInt(8) != 0
                || header.getInt(16) != RATE || header.getLong(20) != 0 || header.getInt(28) != 0
                || bodyBytes < 3 * FRAME_BYTES || bodyBytes > maxBodyBytes || bodyBytes % FRAME_BYTES != 0) {
            throw invalid();
        }
        return bodyBytes;
    }

    static byte[] decode(byte[] track) throws IOException {
        return decode(track, MAX_BODY_BYTES);
    }

    static byte[] decode(byte[] track, int maxBodyBytes) throws IOException {
        if (bodyBytes(track, maxBodyBytes) != track.length - HEADER_BYTES) throw invalid();
        for (int i = HEADER_BYTES; i < HEADER_BYTES + FRAME_BYTES; i++) {
            if (track[i] != 0) throw invalid();
        }
        int pad = track.length - FRAME_BYTES;
        if (track[pad + 1] != 7 || track[pad - FRAME_BYTES + 1] != 1) throw invalid();
        for (int frame = HEADER_BYTES; frame < pad - FRAME_BYTES; frame += FRAME_BYTES) {
            if (track[frame + 1] != 0) throw invalid();
        }
        return PsAdpcm.decode(track, HEADER_BYTES, pad, maxBodyBytes / FRAME_BYTES).pcm();
    }

    private static IOException invalid() {
        return new IOException("Unexpected original music VAG format");
    }
}
