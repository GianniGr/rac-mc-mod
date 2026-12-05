package com.github.giannigr.racmc.gameplay.clank;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMovement;
import com.github.giannigr.racmc.gameplay.water.AuthoredWater;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** MC adapter, not a claim that a fluid tag equals an original RaC swim group. */
public final class Rac1HydroWater {
    public enum Mode { DRY, WADING, SURFACE, SUBMERGED }
    public record Sample(Mode mode,boolean compatible,boolean propulsion,boolean lowAir) {}
    private Rac1HydroWater() {}
    public static Mode classify(boolean water,boolean eyes,boolean nativeSwim,boolean grounded,
                                double immersion,double floorDistance) {
        if(!water)return Mode.DRY;
        if(eyes)return Mode.SUBMERGED;
        if(!grounded&&floorDistance>.6&&(immersion>=.8||nativeSwim&&immersion>.2))return Mode.SURFACE;
        return Mode.WADING;
    }
    public static Sample observe(Player player) {
        return observe(player, AuthoredWater.volume(player));
    }
    static Sample observeForOwnership(Player player) {
        // Slide suppression asks who already controls travel. Use the underlying water for that
        // decision so Hydro can yield on lost contact without asking the slide to arbitrate again.
        return observe(player, AuthoredWater.volume(player.level()));
    }
    private static Sample observe(Player player, @Nullable AuthoredWater.Volume volume) {
        var level=player.level();var box=player.getBoundingBox().deflate(1e-4);
        boolean water=false,lava=false,nativeFlow=false,bubbles=false;double top=box.minY;
        for(var pos:BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY,box.minZ),
                BlockPos.containing(box.maxX,box.maxY,box.maxZ))) {
            var fluid=level.getFluidState(pos);
            double surface=pos.getY()+fluid.getHeight(level,pos);
            if(surface<=box.minY)continue;
            if(fluid.is(FluidTags.LAVA))lava=true;
            if(!fluid.is(FluidTags.WATER))continue;
            water=true;top=Math.max(top,surface);
            nativeFlow|=fluid.getFlow(level,pos).lengthSqr()>1e-8;
            bubbles|=level.getBlockState(pos).is(Blocks.BUBBLE_COLUMN);
        }
        var eye=player.getEyePosition();var eyePos=BlockPos.containing(eye);
        var eyeFluid=level.getFluidState(eyePos);
        boolean nativeEye=!eyeFluid.isEmpty()&&eye.y<eyePos.getY()+eyeFluid.getHeight(level,eyePos);
        boolean eyes=nativeEye&&eyeFluid.is(FluidTags.WATER);
        var authored = volume == null ? null : volume.contact(box);
        if (authored != null) {
            water = true;
            // Edge or below-bed contact still wets the body for native physics, but cannot
            // establish an authored swim column at the player's feet.
            if (volume.containsFeet(player)) {
                top = Math.max(top, box.minY + authored.depth());
                if (!nativeEye) eyes = volume.contains(eye);
            }
        }
        var down=new Vec3(0,-32,0);
        double floor=-Entity.collideBoundingBox(player,down,box,level,
                 level.getEntityCollisions(player,box.expandTowards(down))).y;
        if (authored != null) {
            var mesh = LevelTriangleMeshes.get(level).orElse(null);
            if (mesh != null) {
                // Use the untrimmed collision box for the same grounding decision as Clank movement.
                floor = TriangleMovement.floorDistance(mesh, player.getBoundingBox(), floor, 1e-5);
            }
        }
        // Native low swim pose can outlive the Sprint-dependent swim flag on surfacing.
        // Pose alone never qualifies: actual immersion and unsupported deep water are still required.
        boolean swimBody=player.isSwimming()||player.getPose()==net.minecraft.world.entity.Pose.SWIMMING;
        var mode=classify(water,eyes,swimBody,floor<1e-4,top-box.minY,floor);
        boolean compatible=player.isAlive()&&!player.isRemoved()&&!player.isSpectator()&&!player.isPassenger()
                &&!player.getAbilities().flying&&!player.isFallFlying()&&!player.isSleeping()
                &&!player.isAutoSpinAttack()&&!player.onClimbable()&&!lava
                &&!player.hasEffect(MobEffects.LEVITATION);
        // A bounded river current on verified Original water is swimmable under power.
        // Yield to Minecraft fluid flows and bubble columns, which own native travel.
        boolean propulsion=compatible&&mode==Mode.SUBMERGED&&player.hurtTime==0&&!nativeFlow&&!bubbles
                &&!player.hasEffect(MobEffects.DOLPHINS_GRACE)
                &&player.getAttributeValue(Attributes.WATER_MOVEMENT_EFFICIENCY)==0;
        return new Sample(mode,compatible,propulsion,player.getAirSupply()<player.getMaxAirSupply()*.15);
    }
}
