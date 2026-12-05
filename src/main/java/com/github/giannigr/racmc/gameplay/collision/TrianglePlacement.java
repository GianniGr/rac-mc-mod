package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;

/** Item placement checks shared by prediction and NeoForge's server-side placement transaction. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class TrianglePlacement {
    private TrianglePlacement() {}

    public static boolean allows(BlockPlaceContext context, BlockState state) {
        Level level = context.getLevel();
        TriangleMesh mesh = LevelTriangleMeshes.get(level).orElse(null);
        if (mesh == null && !NovalisMechanismCollision.active(level)) {
            return true;
        }
        CollisionContext collision = collisionContext(context.getPlayer());
        BlockPos pos = context.getClickedPos();
        BlockState applied = context.getItemInHand().getOrDefault(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY).apply(state);
        if (crosses(mesh, level, pos, state, collision) || (applied != state && crosses(mesh, level, pos, applied, collision))) {
            return false;
        }
        if (applied.getBlock() instanceof DoorBlock) {
            return !crosses(mesh, level, pos.above(), applied.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), collision);
        }
        if (applied.getBlock() instanceof BedBlock) {
            return !crosses(mesh, level, pos.relative(applied.getValue(BedBlock.FACING)),
                    applied.setValue(BedBlock.PART, BedPart.HEAD), collision);
        }
        return true;
    }

    // Validate the actual states written by the complete use-on transaction, including
    // secondary placements and custom items. NeoForge rolls back all snapshots on veto.
    @SubscribeEvent
    private static void onPlacement(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof Level level)) {
            return;
        }
        TriangleMesh mesh = LevelTriangleMeshes.get(level).orElse(null);
        if (mesh == null && !NovalisMechanismCollision.active(level)) {
            return;
        }
        CollisionContext collision = collisionContext(event.getEntity());
        List<BlockSnapshot> changes = event instanceof BlockEvent.EntityMultiPlaceEvent multi
                ? multi.getReplacedBlockSnapshots() : List.of(event.getBlockSnapshot());
        for (BlockSnapshot change : changes) {
            BlockState state = change.getCurrentState();
            if (state != change.getState() && crosses(mesh, level, change.getPos(), state, collision)) {
                event.setCanceled(true);
                return;
            }
        }
    }

    private static CollisionContext collisionContext(Entity entity) {
        return entity == null ? CollisionContext.empty() : CollisionContext.of(entity);
    }

    private static boolean crosses(TriangleMesh mesh, Level level, BlockPos pos, BlockState state, CollisionContext context) {
        var shape = state.getCollisionShape(level, pos, context);
        if (shape.isEmpty()) {
            return false;
        }
        List<AABB> pieces = shape.toAabbs();
        var receivers = NovalisMechanismCollision.pieces(level, shape.bounds().move(pos));
        if (pieces.stream().anyMatch(piece -> receivers.stream().anyMatch(receiver -> receiver.overlaps(piece.move(pos))))) {
            return true;
        }
        if (mesh == null || !TriangleMovement.near(mesh, shape.bounds().move(pos))) {
            return false;
        }
        for (AABB piece : pieces) {
            if (crosses(mesh, pos, piece)) {
                return true;
            }
        }
        // A face between two decomposition boxes can be inside the voxel shape.
        // Check the rectangular solid straddling a shared face where both pieces exist.
        for (int first = 0; first < pieces.size(); first++) {
            for (int second = first + 1; second < pieces.size(); second++) {
                if (crossesSharedFace(mesh, pos, pieces.get(first), pieces.get(second))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean crosses(TriangleMesh mesh, BlockPos pos, AABB piece) {
        return TriangleMovement.hasVolume(piece) && mesh.overlaps(piece.move(pos));
    }

    private static boolean crossesSharedFace(TriangleMesh mesh, BlockPos pos, AABB a, AABB b) {
        for (Axis axis : Axis.values()) {
            if (a.max(axis) != b.min(axis) && b.max(axis) != a.min(axis)) {
                continue;
            }
            double minX = axis == Axis.X ? Math.min(a.minX, b.minX) : Math.max(a.minX, b.minX);
            double minY = axis == Axis.Y ? Math.min(a.minY, b.minY) : Math.max(a.minY, b.minY);
            double minZ = axis == Axis.Z ? Math.min(a.minZ, b.minZ) : Math.max(a.minZ, b.minZ);
            double maxX = axis == Axis.X ? Math.max(a.maxX, b.maxX) : Math.min(a.maxX, b.maxX);
            double maxY = axis == Axis.Y ? Math.max(a.maxY, b.maxY) : Math.min(a.maxY, b.maxY);
            double maxZ = axis == Axis.Z ? Math.max(a.maxZ, b.maxZ) : Math.min(a.maxZ, b.maxZ);
            if (minX < maxX && minY < maxY && minZ < maxZ
                    && crosses(mesh, pos, new AABB(minX, minY, minZ, maxX, maxY, maxZ))) {
                return true;
            }
        }
        return false;
    }
}
