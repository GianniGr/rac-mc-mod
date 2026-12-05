package com.github.giannigr.racmc.levels.rac1.novalis;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/** Per-player return context, always in the server's Overworld. */
record NovalisReturnAnchor(Vec3 feet, float yaw, float pitch, boolean shipBerth) {
    private static final int TEST_VERSION = 1;
    private static final int SHIP_VERSION = 2;
    private static final double MAX_HORIZONTAL = 30_000_000;

    NovalisReturnAnchor(Vec3 feet, float yaw, float pitch) {
        this(feet, yaw, pitch, false);
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", shipBerth ? SHIP_VERSION : TEST_VERSION);
        tag.putDouble("x", feet.x);
        tag.putDouble("y", feet.y);
        tag.putDouble("z", feet.z);
        tag.putFloat("yaw", yaw);
        tag.putFloat("pitch", pitch);
        return tag;
    }

    static NovalisReturnAnchor read(CompoundTag tag) {
        int version = tag.getInt("version");
        if (!tag.contains("version", CompoundTag.TAG_INT) || (version != TEST_VERSION && version != SHIP_VERSION)
                || !tag.contains("x", CompoundTag.TAG_DOUBLE)
                || !tag.contains("y", CompoundTag.TAG_DOUBLE) || !tag.contains("z", CompoundTag.TAG_DOUBLE)
                || !tag.contains("yaw", CompoundTag.TAG_FLOAT) || !tag.contains("pitch", CompoundTag.TAG_FLOAT)) {
            return null;
        }
        var anchor = new NovalisReturnAnchor(new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z")),
                tag.getFloat("yaw"), tag.getFloat("pitch"), version == SHIP_VERSION);
        return anchor.isValid() ? anchor : null;
    }

    boolean isValid() {
        return Math.abs(feet.x) < MAX_HORIZONTAL && Math.abs(feet.z) < MAX_HORIZONTAL
                && Math.abs(feet.y) < MAX_HORIZONTAL && Float.isFinite(yaw) && Math.abs(pitch) <= 90;
    }
}
