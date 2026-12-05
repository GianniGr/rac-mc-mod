package com.github.giannigr.racmc.content.bigal;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

/** A placement item with a spawn egg model. It has no vanilla dispenser or spawner behavior. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class BigAlSpawnEgg extends Item {
    public BigAlSpawnEgg(Properties properties) { super(properties); }

    @SubscribeEvent public static void addToSpawnEggs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CreativeModeTabs.SPAWN_EGGS)) {
            event.accept(RacMcItems.BIG_AL_SPAWN_EGG.get());
        }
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

        var actor = new BigAl(RacMcEntities.BIG_AL.get(), level);
        actor.placeAt(Vec3.atBottomCenterOf(support.above()), placer.getYRot());
        var box = actor.getBoundingBox();
        var min = BlockPos.containing(box.minX, box.minY, box.minZ);
        var max = BlockPos.containing(Math.nextDown(box.maxX), Math.nextDown(box.maxY), Math.nextDown(box.maxZ));
        if (level.isOutsideBuildHeight(min) || level.isOutsideBuildHeight(max)
                || !level.getWorldBorder().isWithinBounds(box) || !level.hasChunksAt(min, max)) {
            return InteractionResult.FAIL;
        }
        for (var pos : BlockPos.betweenClosed(min, max)) {
            if (!level.mayInteract(placer, pos)) return InteractionResult.FAIL;
        }
        if (!level.noCollision(actor, box) || level.containsAnyLiquid(box)
                || !level.getEntities(actor, box, Entity::isPickable).isEmpty()) {
            return InteractionResult.FAIL;
        }
        return level.addFreshEntity(actor) ? InteractionResult.CONSUME : InteractionResult.FAIL;
    }
}
