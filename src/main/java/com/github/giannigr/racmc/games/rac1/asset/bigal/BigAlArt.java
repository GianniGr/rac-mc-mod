package com.github.giannigr.racmc.games.rac1.asset.bigal;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;

/** Original Kerwan world actor. This art is held only in the local client. */
public record BigAlArt(Rac1AnimatedAsset actor, Rac1Animation idle) {
    public static final int LEVEL = 3;
    public static final int CLASS = 909;
    static final int BODY_JOINT = 6;
    static final int HEAD_JOINT = 10;

    public static BigAlArt read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var level = Rac1LevelAssets.load(lease, LEVEL);
        var entry = level.coreIndex().mobyClass(CLASS);
        if (entry == null || entry.textureCount() != 2
                || Byte.toUnsignedInt(entry.textureSlots()[0]) != 144
                || Byte.toUnsignedInt(entry.textureSlots()[1]) != 145) {
            throw new AssetFormatException("Missing original Big Al material slots");
        }
        var actor = Rac1AssetExtractor.readAnimatedAsset(level, CLASS);
        if (actor.skeleton().jointCount() != 96 || actor.mesh().vertexCount() != 3183
                || actor.mesh().indices().length != 3568 * 3
                || !endsAt(actor.attachmentChain(0), BODY_JOINT)
                || !endsAt(actor.attachmentChain(1), HEAD_JOINT)) {
            throw new AssetFormatException("Missing original Big Al rig");
        }
        for (var texture : actor.textures()) {
            if (texture.width() != 64 || texture.height() != 64) {
                throw new AssetFormatException("Unexpected original Big Al texture size");
            }
        }
        if (actor.animations().length == 0) {
            throw new AssetFormatException("Missing original Big Al idle sequence");
        }
        var idle = actor.animations()[0];
        if (!idle.name().equals("sequence_0") || !idle.loop() || idle.keyCount() != 16) {
            throw new AssetFormatException("Unexpected original Big Al idle sequence");
        }
        lease.checkValid();
        return new BigAlArt(actor, idle);
    }

    private static boolean endsAt(int[] chain, int joint) {
        return chain.length > 0 && chain[chain.length - 1] == joint;
    }

    public float[] skin(float seconds, float yaw, float pitch) {
        if (yaw == 0 && pitch == 0) {
            return Rac1AnimationEvaluator.evaluate(actor.skeleton(), idle, seconds, 1);
        }
        // Retail +0xc0/list 0 takes half yaw. +0x40/list 1 takes the other half and all pitch.
        // The inverse of its local q * pitch * yaw is yaw * pitch * the animated basis.
        // Retail Z maps to model +Y, retail Y maps to -Z; Minecraft yaw has the opposite sign.
        double halfYaw = Math.toRadians(-yaw * .5);
        float cos = (float) Math.cos(halfYaw);
        float sin = (float) Math.sin(halfYaw);
        float[] turn = {cos, 0, -sin, 0, 0, 1, 0, 0, sin, 0, cos, 0, 0, 0, 0, 1};
        double tilt = Math.toRadians(-pitch);
        float c = (float) Math.cos(tilt);
        float s = (float) Math.sin(tilt);
        float[] head = Rac1AnimationEvaluator.multiply(turn,
                new float[]{c, s, 0, 0, -s, c, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1});
        return Rac1AnimationEvaluator.evaluate(actor.skeleton(), idle, seconds, 1, joint -> switch (joint) {
            case BODY_JOINT -> turn;
            case HEAD_JOINT -> head;
            default -> null;
        });
    }
}
