package com.github.giannigr.racmc.gameplay.collision.mixin;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.MovingTriangleViews;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import net.minecraft.client.Camera;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
abstract class CameraTriangleRaysMixin {
    @Shadow private BlockGetter level;
    @Shadow private Entity entity;
    @Shadow private Vec3 position;
    @Shadow @Final private Vector3f forwards;

    @Inject(method = "getMaxZoom", at = @At("HEAD"), cancellable = true)
    private void racmc$zoomAgainstTerrain(float maxZoom, CallbackInfoReturnable<Float> callback) {
        if (!(level instanceof Level world) || LevelTriangleMeshes.get(world).isEmpty()) return;

        // Keep the native eight visual probes, corner offsets, and distance from the camera center.
        Vec3 backwards = new Vec3(forwards).reverse();
        for (int corner = 0; corner < 8; corner++) {
            Vec3 from = position.add(((corner & 1) * 2 - 1) * .1F,
                    ((corner >> 1 & 1) * 2 - 1) * .1F, ((corner >> 2 & 1) * 2 - 1) * .1F);
            var ray = new ClipContext(from, from.add(backwards.scale(maxZoom)),
                    ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, entity);
            var affected = !MovingTriangleViews.candidates(world, new AABB(ray.getFrom(), ray.getTo()).inflate(1e-4)).isEmpty();
            var hit = affected ? TriangleRays.clipAccepted(world, ray).orElse(null) : TriangleRays.clip(world, ray);
            if (hit == null) {
                callback.setReturnValue(0f);
                return;
            }
            if (!TriangleRays.misses(hit)) {
                float distance = (float) hit.getLocation().distanceToSqr(position);
                if (distance < Mth.square(maxZoom)) maxZoom = Mth.sqrt(distance);
            }
        }
        callback.setReturnValue(maxZoom);
    }
}
