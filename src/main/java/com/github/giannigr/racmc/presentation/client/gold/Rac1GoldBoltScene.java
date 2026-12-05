package com.github.giannigr.racmc.presentation.client.gold;

import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltArt;
import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltHeroRig;
import com.github.giannigr.racmc.gameplay.gold.Rac1AuthoredGoldBoltSites;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/** The fixed local frame of an accepted detached scene. It does not own the source block. */
record Rac1GoldBoltScene(BlockPos site, UUID placementId, boolean authored, Vec3 feet, Vec3 pickup, float yaw,
                         Rac1GoldBoltArt art, Rac1GoldBoltHeroRig rig, Rac1GoldBoltHeroRig.Frame first) {
    static Rac1GoldBoltScene at(ResourceLocation dimension, BlockPos site, UUID placementId, Vec3 feet, float playerYaw,
                               long levelTick, Rac1GoldBoltArt art, Rac1GoldBoltHeroRig rig) {
        var authoredSite = Rac1AuthoredGoldBoltSites.matchingSite(dimension, site, placementId);
        // Match the visible idle location at the pickup tick in either packet order.
        Vec3 pickup = sourcePoint(site, placementId, levelTick, authoredSite);
        float yaw = facing(pickup, feet, playerYaw);
        return new Rac1GoldBoltScene(site, placementId, authoredSite != null, feet, pickup, yaw, art, rig, rig.sample(0));
    }

    static Vec3 sourcePoint(BlockPos site, UUID placementId, long levelTick,
                            @Nullable Rac1AuthoredGoldBoltSites.Site authoredSite) {
        return authoredSite == null
                ? Vec3.atLowerCornerOf(site).add(.5, idleHeight(site, placementId, levelTick, 0), .5)
                : authoredSite.idlePoint(idleSeconds(levelTick, 0));
    }

    static float facing(Vec3 pickup, Vec3 feet, float playerYaw) {
        Vec3 heading = pickup.subtract(feet);
        return heading.horizontalDistanceSqr() > 0.0001
                ? (float) Math.atan2(-heading.z, heading.x) : (-playerYaw - 90) * Mth.DEG_TO_RAD;
    }

    static double idleHeight(BlockPos site, UUID id, long levelTick, float partial) {
        double phase = Math.floorMod(id != null ? id.hashCode() : Long.hashCode(site.asLong()), 360);
        return .5 + .30 * Math.sin(Math.toRadians(phase + 90 * idleSeconds(levelTick, partial)));
    }

    static double idleSeconds(long levelTick, float partial) {
        return (Math.floorMod(levelTick, 3600) + partial) / 20.0;
    }

    float bodyYaw() {
        return -yaw * Mth.RAD_TO_DEG - 90;
    }

    Sample sample(float seconds, boolean slim) {
        var frame = rig.sample(seconds);
        return new Sample(seconds, Rac1GoldBoltPose.weight(seconds, rig.endSeconds()), frame,
                Rac1GoldBoltPose.fit(first, frame, slim));
    }

    BoltFrame bolt(Sample sample, float playerScale) {
        float[] joint = art.joint(sample.seconds);
        var source = new Vector3f(joint[0], joint[1], joint[2]);
        var pickupOffset = pickup.subtract(feet).yRot(-yaw);
        var free = new Vector3f(source).sub(art.firstX(), art.firstY(), art.firstZ())
                .add((float) pickupOffset.x, (float) pickupOffset.y, (float) pickupOffset.z);
        var centered = Rac1GoldBoltPose.guide(free, source, sample.frame, sample.pose, sample.seconds, playerScale);
        Vec3 center = feet.add(new Vec3(centered.x, centered.y, centered.z).yRot(yaw));
        return new BoltFrame(center, center.subtract(new Vec3(joint[0], joint[1], joint[2]).yRot(yaw)));
    }

    record BoltFrame(Vec3 center, Vec3 origin) {}
    record Sample(float seconds, float weight, Rac1GoldBoltHeroRig.Frame frame, Rac1GoldBoltPose.Pose pose) {}
}
