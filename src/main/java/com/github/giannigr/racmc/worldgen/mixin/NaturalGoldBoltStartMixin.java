package com.github.giannigr.racmc.worldgen.mixin;

import com.github.giannigr.racmc.worldgen.NaturalGoldBoltStart;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(StructureStart.class)
abstract class NaturalGoldBoltStartMixin implements NaturalGoldBoltStart {
    @Unique private static final String RACMC_GOLD_DESTINATION = "racmc:natural_gold_bolt_destination";
    @Unique private volatile ChunkPos racmc$goldBoltDestination;

    @Override
    public ChunkPos racmc$goldBoltDestination() {
        return racmc$goldBoltDestination;
    }

    @Override
    public void racmc$setGoldBoltDestination(ChunkPos destination) {
        racmc$goldBoltDestination = destination;
    }

    @Inject(method = "createTag", at = @At("RETURN"))
    private void racmc$saveGoldDestination(StructurePieceSerializationContext context, ChunkPos pos,
                                          CallbackInfoReturnable<CompoundTag> callback) {
        ChunkPos destination = racmc$goldBoltDestination;
        if (destination != null) callback.getReturnValue().putLong(RACMC_GOLD_DESTINATION, destination.toLong());
    }

    @Inject(method = "loadStaticStart", at = @At("RETURN"))
    private static void racmc$loadGoldDestination(StructurePieceSerializationContext context, CompoundTag tag,
                                                 long seed, CallbackInfoReturnable<StructureStart> callback) {
        StructureStart start = callback.getReturnValue();
        if (start != null && start.isValid() && tag.contains(RACMC_GOLD_DESTINATION, Tag.TAG_LONG)) {
            ((NaturalGoldBoltStart) (Object) start).racmc$setGoldBoltDestination(
                    new ChunkPos(tag.getLong(RACMC_GOLD_DESTINATION)));
        }
    }
}
