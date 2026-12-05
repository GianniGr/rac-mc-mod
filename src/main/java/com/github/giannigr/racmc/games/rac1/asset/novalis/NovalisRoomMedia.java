package com.github.giannigr.racmc.games.rac1.asset.novalis;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelMedia;
import com.github.giannigr.racmc.games.rac1.disc.DiscFormatException;
import com.github.giannigr.racmc.games.rac1.disc.Rac1CoreIndex;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;
import com.github.giannigr.racmc.games.rac1.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Level 01 source for the isolated Gold room presentation. */
record NovalisRoomMedia(Rac1LevelMedia source) {
    static NovalisRoomMedia read(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        return new NovalisRoomMedia(Rac1LevelMedia.readNovalisRoom(lease));
    }

    ByteBuffer index() { return source.index(); }
    Rac1CoreIndex coreIndex() { return source.coreIndex(); }
    byte[] coreBytes() { return source.coreBytes(); }
    ByteBuffer gameplay() { return source.gameplay(); }
    ByteBuffer mapping() { return source.mapping(); }
    ByteBuffer normalTable() { return source.normalTable(); }

    static ByteBuffer view(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    static ByteBuffer slice(ByteBuffer bytes, int start, int length) throws AssetFormatException {
        require(fits(bytes, start, length), "Section extends outside its container");
        return bytes.slice(start, length).order(ByteOrder.LITTLE_ENDIAN);
    }

    static boolean fits(ByteBuffer bytes, long start, long length) {
        return start >= 0 && length >= 0 && start <= bytes.limit() - length;
    }

    static int u16(ByteBuffer bytes, int at) {
        return Short.toUnsignedInt(bytes.getShort(at));
    }

    static int u8(ByteBuffer bytes, int at) {
        return Byte.toUnsignedInt(bytes.get(at));
    }

    static void require(boolean valid, String why) throws AssetFormatException {
        if (!valid) throw new AssetFormatException("Novalis room: " + why + ".");
    }
}
