package com.github.giannigr.racmc.gameplay.worldgen.mixin;

import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltStart;
import com.github.giannigr.racmc.gameplay.worldgen.NaturalGoldBoltStart.Search;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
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
    @Unique private static final String RACMC_GOLD_SEARCH = "racmc:natural_gold_bolt_search";
    @Unique private volatile Search racmc$goldBoltSearch;

    @Override
    public Search racmc$goldBoltSearch() {
        return racmc$goldBoltSearch;
    }

    @Override
    public void racmc$setGoldBoltSearch(Search search) {
        racmc$goldBoltSearch = search;
    }

    @Inject(method = "createTag", at = @At("RETURN"))
    private void racmc$saveGoldSearch(StructurePieceSerializationContext context, ChunkPos pos,
                                          CallbackInfoReturnable<CompoundTag> callback) {
        Search search = racmc$goldBoltSearch;
        if (search != null) Search.CODEC.encodeStart(NbtOps.INSTANCE, search).result()
                .ifPresent(tag -> callback.getReturnValue().put(RACMC_GOLD_SEARCH, tag));
    }

    @Inject(method = "loadStaticStart", at = @At("RETURN"))
    private static void racmc$loadGoldSearch(StructurePieceSerializationContext context, CompoundTag tag,
                                                 long seed, CallbackInfoReturnable<StructureStart> callback) {
        StructureStart start = callback.getReturnValue();
        if (start != null && start.isValid() && tag.contains(RACMC_GOLD_SEARCH)) {
            Search.CODEC.parse(NbtOps.INSTANCE, tag.get(RACMC_GOLD_SEARCH)).result()
                    .ifPresent(((NaturalGoldBoltStart) (Object) start)::racmc$setGoldBoltSearch);
        }
    }
}
