package com.github.giannigr.racmc.gameplay.swingshot;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Snapshot of one native Versa-Target. Resolve its identity again before using it on a later tick. */
public record SwingshotTarget(Identity identity, Kind kind, Vec3 anchor) {
    public record Identity(ResourceKey<Level> dimension, BlockPos pos, UUID placement) {
        public Identity {
            pos = pos.immutable();
        }
    }

    public enum Kind implements StringRepresentable {
        PULL(758, "pull"),
        SWING(803, "swing");

        private final int classId;
        private final String name;

        Kind(int classId, String name) {
            this.classId = classId;
            this.name = name;
        }

        public int classId() {
            return classId;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }
}
