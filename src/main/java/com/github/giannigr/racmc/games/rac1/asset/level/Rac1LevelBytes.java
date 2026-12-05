package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class Rac1LevelBytes {
    private Rac1LevelBytes() {}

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
        if (!valid) throw new AssetFormatException("RaC1 level: " + why + ".");
    }
}
