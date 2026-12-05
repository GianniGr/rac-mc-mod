package com.github.giannigr.racmc.gameplay.gold;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Persistent placement identity, bound to its original dimension and block position. */
record Rac1GoldBoltPlacement(UUID id, ResourceLocation dimension, BlockPos pos) {
    static final double REACH = 1.5;
    static final long PLACER_GATE_TICKS = 100;

    static Vec3 anchor(BlockPos pos) {
        return Vec3.atBottomCenterOf(pos).add(0, 0.5, 0);
    }

    static boolean inRange(Vec3 anchor, Vec3 feet) {
        double x = feet.x - anchor.x;
        double z = feet.z - anchor.z;
        return x * x + z * z <= REACH * REACH && Math.abs(feet.y - anchor.y) <= REACH;
    }

    static boolean eligible(boolean alive, boolean spectator, boolean gated, Vec3 anchor, Vec3 feet) {
        return alive && !spectator && !gated && inRange(anchor, feet);
    }

    static boolean gateContinues(long now, long end, Vec3 anchor, Vec3 placerFeet) {
        return placerFeet != null && now < end && end - now <= PLACER_GATE_TICKS && inRange(anchor, placerFeet);
    }

    static boolean clearPath(BlockGetter blocks, Vec3 eyes, Vec3 anchor, CollisionContext context) {
        var ray = new ClipContext(eyes, anchor, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, context);
        return blocks.clip(ray).getType() == HitResult.Type.MISS;
    }

    Rac1GoldBoltPlacement hereOrFresh(ResourceLocation dimension, BlockPos pos) {
        return at(dimension, pos) ? this : fresh(dimension, pos);
    }

    static Rac1GoldBoltPlacement fresh(ResourceLocation dimension, BlockPos pos) {
        return new Rac1GoldBoltPlacement(UUID.randomUUID(), dimension, pos.immutable());
    }

    boolean at(ResourceLocation dimension, BlockPos pos) {
        return this.dimension.equals(dimension) && this.pos.equals(pos);
    }

    static Rac1GoldBoltPlacement read(CompoundTag tag) {
        if (!tag.hasUUID("Id") || !tag.contains("Dimension", Tag.TAG_STRING)
                || !tag.contains("Position", Tag.TAG_LONG)) return null;
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("Dimension"));
        UUID id = tag.getUUID("Id");
        if (dimension == null || id.version() != 4 || id.variant() != 2) return null;
        return new Rac1GoldBoltPlacement(id, dimension, BlockPos.of(tag.getLong("Position")));
    }

    CompoundTag write() {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", id);
        tag.putString("Dimension", dimension.toString());
        tag.putLong("Position", pos.asLong());
        return tag;
    }
}
