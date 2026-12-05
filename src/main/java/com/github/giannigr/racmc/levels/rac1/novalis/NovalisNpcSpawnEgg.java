package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;

/** Creative placement for any of the stationary Novalis NPC roles. */
public final class NovalisNpcSpawnEgg extends Item {
    private final NovalisNpcSite site;

    public NovalisNpcSpawnEgg(Properties properties, NovalisNpcSite site) {
        super(properties);
        this.site = site;
    }

    @Override public InteractionResult useOn(UseOnContext context) {
        var player = context.getPlayer();
        if (player == null || !player.isCreative() || context.getClickedFace() != Direction.UP) {
            return InteractionResult.FAIL;
        }
        if (context.getLevel().isClientSide) return InteractionResult.SUCCESS;
        if (!(context.getLevel() instanceof ServerLevel level) || !(player instanceof ServerPlayer placer)) {
            return InteractionResult.FAIL;
        }
        var support = context.getClickedPos();
        if (!placer.canInteractWithBlock(support, 0) || !level.hasChunkAt(support)
                || !level.mayInteract(placer, support)
                || !level.getBlockState(support).isFaceSturdy(level, support, Direction.UP)) {
            return InteractionResult.FAIL;
        }

        var actor = NovalisNpc.createPlaced(level, site);
        var feet = Vec3.atBottomCenterOf(support.above());
        actor.moveTo(feet.x, feet.y, feet.z, placer.getYRot(), 0);
        var box = actor.getBoundingBox();
        if (!NovalisTerrainSupport.hasSafeSupport(level, actor, box)
                || !level.getEntities(actor, box, Entity::isPickable).isEmpty()) {
            return InteractionResult.FAIL;
        }
        var min = BlockPos.containing(box.minX, box.minY, box.minZ);
        var max = BlockPos.containing(Math.nextDown(box.maxX), Math.nextDown(box.maxY), Math.nextDown(box.maxZ));
        for (var pos : BlockPos.betweenClosed(min, max)) {
            if (!level.mayInteract(placer, pos)) return InteractionResult.FAIL;
        }
        return level.addFreshEntity(actor) ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }
}
