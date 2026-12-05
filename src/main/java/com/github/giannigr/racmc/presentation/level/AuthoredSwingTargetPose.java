package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Bounds;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Transform;
import com.github.giannigr.racmc.presentation.client.swingshot.SwingshotTargetFacing;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Matrix4dc;
import org.joml.Vector3d;

/** Class 803's visual yaw about the imported Moby root, independent of the accepted hook point. */
final class AuthoredSwingTargetPose {
    record Binding(Bounds bounds, Matrix4dc pivotToWorld, Matrix4dc model, float restYaw) {
        static Binding from(Bounds bounds, Matrix4dc sourceToWorld, Transform authored) {
            var pivot = new Matrix4d(sourceToWorld).translate(authored.x(), authored.y(), authored.z());
            var model = NovalisLevelScene.instanceMatrix(new Matrix4d(), authored).setTranslation(0, 0, 0);
            float yaw = (float) Math.toDegrees(Math.atan2(authored.yx(), authored.xx()));
            return new Binding(bounds, pivot, model, yaw);
        }

        Matrix4d pose(float yaw) {
            return new Matrix4d(pivotToWorld).rotateZ(Math.toRadians(yaw - restYaw)).mul(model);
        }
    }

    private final Binding binding;
    private final Matrix4dc rest;
    private final SwingshotTargetFacing facing;

    AuthoredSwingTargetPose(Binding binding) {
        this.binding = binding;
        rest = binding.pose(binding.restYaw());
        facing = new SwingshotTargetFacing(binding.restYaw());
    }

    NovalisCrankRenderPose.Draw sample(NovalisLevelScene.Part part, Vec3 player, Matrix4dc worldToSource,
                                       Vec3 origin, long tick, float partial) {
        var direction = new Vector3d();
        if (player != null) {
            var pivot = rest.getTranslation(new Vector3d());
            direction.set(player.x - pivot.x, player.y - pivot.y, player.z - pivot.z);
            worldToSource.transformDirection(direction);
        }
        float yaw = facing.yaw(direction.x, direction.y, tick, partial);
        return NovalisCrankRenderPose.transform(part, binding.bounds(), rest, binding.pose(yaw), origin);
    }
}
