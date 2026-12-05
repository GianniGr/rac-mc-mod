package com.github.giannigr.racmc.games.rac1.asset.helga;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.MobyClassReader;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Animation;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AssetExtractor;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelAssets;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaLease;

/** Level 03 class 890 world model, idle and head look from the verified local disc. */
public record HelgaArt(Rac1AnimatedAsset actor, Rac1Animation idle) {
    public static final int LEVEL = 3;
    public static final int CLASS_ID = 890;
    private static final int HEAD_JOINT = 43;
    private static final int BODY_JOINT = 4;
    private static final int AUTHORED_KEYS = 49;
    private static final float DURATION = AUTHORED_KEYS / 30f;

    public static HelgaArt read(Rac1MediaLease lease) throws Exception {
        lease.checkValid();
        var level = Rac1LevelAssets.load(lease, LEVEL);
        var row = level.coreIndex().mobyClass(CLASS_ID);
        require(row != null && row.offset() > 0 && row.textureCount() == 2, "class row");
        require(Byte.toUnsignedInt(row.textureSlots()[0]) == 140
                && Byte.toUnsignedInt(row.textureSlots()[1]) == 141, "material binding");
        var lists = MobyClassReader.of(level.classBlob(row.offset())).readJointLists();
        require(lists.size() == 2 && target(lists.get(0)) == HEAD_JOINT
                && target(lists.get(1)) == BODY_JOINT, "look-at joints");

        var actor = Rac1AssetExtractor.readAnimatedAsset(level, CLASS_ID);
        var mesh = actor.mesh();
        require(actor.skeleton().jointCount() == 92 && mesh.vertexCount() == 2590
                && mesh.triangleCount() == 3030, "geometry and rig");
        for (int material : mesh.materials()) require(material == 0 || material == 1, "triangle material");
        for (int slot = 0; slot < 2; slot++) {
            var texture = actor.textures()[slot];
            require(texture != null && texture.width() == 128 && texture.height() == 128, "texture size");
        }
        require(actor.animations().length == 1, "world sequences");
        var idle = actor.animations()[0];
        require(idle.name().equals("sequence_0") && idle.loop() && idle.keyCount() == AUTHORED_KEYS + 1
                && idle.sourceTiming().headerTimes16().length == AUTHORED_KEYS
                && Math.abs(idle.times()[AUTHORED_KEYS] - DURATION) < 1e-5f, "idle timing");
        lease.checkValid();
        return new HelgaArt(actor, idle);
    }

    private static int target(MobyClassReader.JointList list) throws AssetFormatException {
        var targets = list.target();
        require(targets.length > 0, "missing joint-list target");
        return Byte.toUnsignedInt(targets[0]);
    }

    private static void require(boolean valid, String part) throws AssetFormatException {
        if (!valid) throw new AssetFormatException("Unexpected original Kerwan class 890 " + part);
    }

    public float[] skin(float seconds, float yaw, float pitch) {
        if (yaw == 0 && pitch == 0) return Rac1AnimationEvaluator.evaluate(actor.skeleton(), idle, seconds, 1);
        // The imported actor faces +X. Look modifies list 0 only, with half yaw and full pitch.
        double turn = Math.toRadians(-yaw * .5);
        float c = (float) Math.cos(turn);
        float s = (float) Math.sin(turn);
        float[] yawMatrix = {c, 0, -s, 0, 0, 1, 0, 0, s, 0, c, 0, 0, 0, 0, 1};
        double tilt = Math.toRadians(-pitch);
        float cp = (float) Math.cos(tilt);
        float sp = (float) Math.sin(tilt);
        float[] pitchMatrix = {cp, sp, 0, 0, -sp, cp, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};
        var head = Rac1AnimationEvaluator.multiply(yawMatrix, pitchMatrix);
        return Rac1AnimationEvaluator.evaluate(actor.skeleton(), idle, seconds, 1,
                joint -> joint == HEAD_JOINT ? head : null);
    }
}
