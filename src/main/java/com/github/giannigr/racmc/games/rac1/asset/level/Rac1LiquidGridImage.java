package com.github.giannigr.racmc.games.rac1.asset.level;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;

/** Source RGB24 for an original liquid grid; this stage does not assign GPU blend or depth state. */
public final class Rac1LiquidGridImage {
    public static final int SIDE = 64;
    public static final int RGB_BYTES = SIDE * SIDE * 3;
    private static final int PIXELS = SIDE * SIDE;

    static final class Frame {
        private final byte[] indices;
        private final byte[] clut;

        Frame(byte[] stored, int indices, int clut) {
            if (indices < 0 || indices > stored.length - PIXELS || clut < 0 || clut > stored.length - 1024) {
                throw new IllegalArgumentException("Invalid stored FX frame extent");
            }
            this.indices = Arrays.copyOfRange(stored, indices, indices + PIXELS);
            this.clut = Arrays.copyOfRange(stored, clut, clut + 1024);
        }

        void updateStoredDigest(MessageDigest digest) {
            digest.update(indices);
            digest.update(clut);
        }
    }

    private final int ticksPerFrame;
    private final List<Frame> frames;

    Rac1LiquidGridImage(int ticksPerFrame, List<Frame> frames) {
        if (ticksPerFrame <= 0 || frames.isEmpty()) throw new IllegalArgumentException("Empty liquid grid animation");
        this.ticksPerFrame = ticksPerFrame;
        this.frames = List.copyOf(frames);
    }

    /**
     * Source tick counter, not an interpolated Minecraft render tick. Uses the stored palette
     * directly, with no CSM1 permutation or alpha conversion. See ReRAC ae1e343, sea_render.rs.
     */
    public void writeRgb24(long sourceTick, byte[] rgb) {
        if (sourceTick < 0 || rgb.length != RGB_BYTES) throw new IllegalArgumentException("Invalid liquid image output");
        long whole = sourceTick / ticksPerFrame;
        int first = (int) (whole % frames.size());
        var a = frames.get(first);
        var b = frames.get((first + 1) % frames.size());
        float weight = (float) sourceTick / ticksPerFrame - (float) whole;
        if (!(weight >= 0 && weight <= 1)) throw new IllegalArgumentException("Unsupported liquid image counter");
        float rest = 1 - weight;
        for (int pixel = 0; pixel < PIXELS; pixel++) {
            int pa = 4 * Byte.toUnsignedInt(a.indices[pixel]);
            int pb = 4 * Byte.toUnsignedInt(b.indices[pixel]);
            for (int channel = 0; channel < 3; channel++) {
                int ca = Byte.toUnsignedInt(a.clut[pa + channel]);
                int cb = Byte.toUnsignedInt(b.clut[pb + channel]);
                rgb[3 * pixel + channel] = (byte) (int) (ca * rest + cb * weight);
            }
        }
    }
}
