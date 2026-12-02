package com.github.giannigr.racmc.asset.novalis;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.level.Rac1LevelMedia;
import com.github.giannigr.racmc.disc.DiscFormatException;
import com.github.giannigr.racmc.disc.Rac1CoreIndex;
import com.github.giannigr.racmc.iso.Rac1MediaLease;
import com.github.giannigr.racmc.wad.WadFormatException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Level 01 source for the isolated Gold room presentation. */
record NovalisRoomMedia(ByteBuffer index, Rac1CoreIndex coreIndex, byte[] coreBytes, byte[] gsBytes,
                        ByteBuffer gameplay, ByteBuffer mapping, ByteBuffer normalTable) {
    static NovalisRoomMedia read(Rac1MediaLease lease)
            throws AssetFormatException, DiscFormatException, WadFormatException, IOException {
        var source = Rac1LevelMedia.readNovalisRoom(lease);
        return new NovalisRoomMedia(source.index(), source.coreIndex(), source.coreBytes(), source.gsBytes(),
                source.gameplay(), source.mapping(), source.normalTable());
    }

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
