package com.github.giannigr.racmc.novalis;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/** Per-player test return context, always in the server's Overworld. */
record NovalisReturnAnchor(Vec3 feet, float yaw, float pitch) {
    private static final int VERSION = 1;
    private static final double MAX_HORIZONTAL = 30_000_000;

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", VERSION);
        tag.putDouble("x", feet.x);
        tag.putDouble("y", feet.y);
        tag.putDouble("z", feet.z);
        tag.putFloat("yaw", yaw);
        tag.putFloat("pitch", pitch);
        return tag;
    }

    static NovalisReturnAnchor read(CompoundTag tag) {
        if (!tag.contains("version", CompoundTag.TAG_INT) || tag.getInt("version") != VERSION
                || !tag.contains("x", CompoundTag.TAG_DOUBLE)
                || !tag.contains("y", CompoundTag.TAG_DOUBLE) || !tag.contains("z", CompoundTag.TAG_DOUBLE)
                || !tag.contains("yaw", CompoundTag.TAG_FLOAT) || !tag.contains("pitch", CompoundTag.TAG_FLOAT)) {
            return null;
        }
        var anchor = new NovalisReturnAnchor(new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z")),
                tag.getFloat("yaw"), tag.getFloat("pitch"));
        return anchor.isValid() ? anchor : null;
    }

    boolean isValid() {
        return Math.abs(feet.x) < MAX_HORIZONTAL && Math.abs(feet.z) < MAX_HORIZONTAL
                && Math.abs(feet.y) < MAX_HORIZONTAL && Float.isFinite(yaw) && Math.abs(pitch) <= 90;
    }
}
