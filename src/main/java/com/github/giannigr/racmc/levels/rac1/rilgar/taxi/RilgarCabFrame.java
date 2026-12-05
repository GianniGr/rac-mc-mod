package com.github.giannigr.racmc.levels.rac1.rilgar.taxi;

import com.github.giannigr.racmc.gameplay.taxi.TaxiRoute.Pose;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/** The exact pose applied by both render and collision readers for one tracked cab. */
record RilgarCabFrame(int placement, long incarnation, long revision, Pose pose, boolean docked) {
    RilgarCabFrame {
        if ((placement != RilgarTaxiCollision.WATERFRONT_CAB && placement != RilgarTaxiCollision.PLAZA_CAB)
                || incarnation <= 0 || revision < 0) throw new IllegalArgumentException("Invalid standing cab frame");
    }

    CompoundTag packed() {
        var tag = new CompoundTag();
        tag.putInt("Cab", placement);
        tag.putLong("Incarnation", incarnation);
        tag.putLong("Revision", revision);
        tag.putDouble("X", pose.pivot().x);
        tag.putDouble("Y", pose.pivot().y);
        tag.putDouble("Z", pose.pivot().z);
        tag.putFloat("Yaw", pose.yaw());
        tag.putBoolean("Docked", docked);
        return tag;
    }

    static RilgarCabFrame unpack(CompoundTag tag) {
        return new RilgarCabFrame(tag.getInt("Cab"), tag.getLong("Incarnation"), tag.getLong("Revision"),
                new Pose(new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z")), tag.getFloat("Yaw")),
                tag.getBoolean("Docked"));
    }

    void write(FriendlyByteBuf buf) {
        buf.writeVarInt(placement);
        buf.writeVarLong(incarnation);
        buf.writeVarLong(revision);
        buf.writeVec3(pose.pivot());
        buf.writeFloat(pose.yaw());
        buf.writeBoolean(docked);
    }

    static RilgarCabFrame read(FriendlyByteBuf buf) {
        return new RilgarCabFrame(buf.readVarInt(), buf.readVarLong(), buf.readVarLong(),
                new Pose(buf.readVec3(), buf.readFloat()), buf.readBoolean());
    }
}
