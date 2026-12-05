package com.github.giannigr.racmc.gameplay.swingshot;

import com.github.giannigr.racmc.content.block.RacMcBlockEntities;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Native chunk storage for one placement identity; the registered block supplies the kind. */
public final class SwingshotTargetBlockEntity extends BlockEntity {
    private static final String PLACEMENT = "Placement";
    private UUID placement = UUID.randomUUID();

    public SwingshotTargetBlockEntity(BlockPos pos, BlockState state) {
        super(RacMcBlockEntities.SWINGSHOT_TARGET.get(), pos, state);
    }

    public SwingshotTarget.Kind kind() {
        return ((SwingshotTargetBlock) getBlockState().getBlock()).kind();
    }

    /** The shared world-space attachment and render origin. */
    public Vec3 anchor() {
        return anchorAt(worldPosition);
    }

    static Vec3 anchorAt(BlockPos pos) {
        return Vec3.atCenterOf(pos);
    }

    UUID placement() {
        return placement;
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        // Native chunk deserialization loads before setLevel. Live NBT edits, clone and
        // placement-item data must not replace the identity of an attached block entity.
        if (level == null && tag.hasUUID(PLACEMENT)) {
            placement = tag.getUUID(PLACEMENT);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putUUID(PLACEMENT, placement);
    }

    @Override
    @SuppressWarnings("deprecation") // Native Ctrl-pick uses this hook.
    public void removeComponentsFromTag(CompoundTag tag) {
        super.removeComponentsFromTag(tag);
        tag.remove(PLACEMENT);
    }
}
