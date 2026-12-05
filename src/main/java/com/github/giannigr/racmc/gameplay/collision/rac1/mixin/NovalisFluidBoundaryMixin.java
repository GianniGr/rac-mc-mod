package com.github.giannigr.racmc.gameplay.collision.rac1.mixin;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(FlowingFluid.class)
abstract class NovalisFluidBoundaryMixin {
    @Inject(method = "canSpreadTo", at = @At("HEAD"), cancellable = true)
    private void racmc$keepNativeWaterInBasin(BlockGetter getter, BlockPos from, BlockState fromState,
                                            Direction direction, BlockPos to, BlockState toState,
                                            FluidState toFluid, Fluid fluid, CallbackInfoReturnable<Boolean> callback) {
        if (getter instanceof ServerLevel level && level.dimension().equals(NovalisLevel.LEVEL)
                && fluid.is(FluidTags.WATER) && NovalisCollisionWorld.identity(level.getServer()).original()
                && level.getChunkSource().getGenerator() instanceof NovalisTerrainGenerator terrain
                && terrain.plannedWater(from) && !terrain.plannedWater(to)) {
            callback.setReturnValue(false);
        }
    }
}
