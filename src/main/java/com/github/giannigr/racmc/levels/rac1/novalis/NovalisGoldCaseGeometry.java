package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisRoomCollision;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Picking geometry derived from the exposed part of each authored collision case. */
public final class NovalisGoldCaseGeometry {
    private static final Map<BlockPos, List<Surface>> CELLS = build();

    private NovalisGoldCaseGeometry() {}

    public record Target(Rac1GoldWeapon weapon, BlockHitResult hit) {}

    private record Surface(Rac1GoldWeapon weapon, VoxelShape shape) {}

    static VoxelShape outline(BlockPos pos, BlockState state, VoxelShape pad) {
        if (!matchesLayout(pos, state)) return pad;
        for (Surface surface : CELLS.getOrDefault(pos, List.of())) {
            pad = Shapes.or(pad, surface.shape());
        }
        return pad;
    }

    static boolean hasCase(BlockPos pos, BlockState state) {
        return CELLS.containsKey(pos) && matchesLayout(pos, state);
    }

    @Nullable
    public static Target firstHit(Level level, Player player) {
        if (!NovalisRoomLayout.admits(player.getBoundingBox())) return null;
        Vec3 eye = player.getEyePosition();
        double reach = Math.min(6.0, player.blockInteractionRange());
        if (!(reach > 0)) return null;
        Vec3 end = eye.add(player.getLookAngle().scale(reach));
        var ray = new ClipContext(eye, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player);
        boolean original = NovalisGoldRoom.original(level);
        if (original
                && LevelTriangleMeshes.get(level).orElseThrow().overlaps(player.getBoundingBox())) return null;
        Target target = original ? originalHit(level, ray) : firstHit(level, ray);
        if (target == null || !player.canInteractWithBlock(target.hit().getBlockPos(), 0)) return null;
        Vec3 contact = target.hit().getLocation();
        var intervening = ProjectileUtil.getEntityHitResult(player, eye, contact,
                player.getBoundingBox().expandTowards(contact.subtract(eye)).inflate(1.0),
                entity -> !entity.isSpectator() && entity.isPickable(), eye.distanceToSqr(contact));
        return intervening == null ? target : null;
    }

    @Nullable
    private static Target originalHit(Level level, ClipContext ray) {
        if (!(TriangleRays.clip(level, ray) instanceof TriangleRays.MeshHit hit)) return null;
        var triangle = hit.triangle();
        int weaponIndex = NovalisRoomCollision.offerIndex(triangle.triangleId());
        var weapon = Rac1GoldWeapon.byIndex(weaponIndex).orElse(null);
        if (weapon == null) return null;
        var point = triangle.point();
        var normal = triangle.normal();
        var pos = BlockPos.containing(point.subtract(normal.scale(1e-5)));
        var direction = Direction.getNearest(normal.x, normal.y, normal.z);
        return new Target(weapon, new BlockHitResult(point, direction, pos, false));
    }

    @Nullable
    static Target firstHit(BlockGetter level, ClipContext ray) {
        BlockHitResult solid = level.clip(ray);
        if (solid.getType() != HitResult.Type.BLOCK || solid.isInside()) return null;
        BlockPos pos = solid.getBlockPos();
        if (!hasCase(pos, level.getBlockState(pos))) return null;
        for (Surface surface : CELLS.get(pos)) {
            BlockHitResult hit = surface.shape().clip(ray.getFrom(), ray.getTo(), pos);
            if (hit != null && !hit.isInside() && hit.getDirection() == solid.getDirection()
                    && hit.getLocation().distanceToSqr(solid.getLocation()) < 1e-12) {
                return new Target(surface.weapon(), solid);
            }
        }
        return null;
    }

    private static boolean matchesLayout(BlockPos pos, BlockState state) {
        Integer piece = NovalisRoomLayout.CELLS.get(pos);
        return piece != null && state.getBlock() instanceof NovalisCollisionBlock block
                && state == block.stateFor(piece);
    }

    private static Map<BlockPos, List<Surface>> build() {
        var result = new HashMap<BlockPos, List<Surface>>();
        int grid = NovalisRoomProfile.GRID;
        int steps = NovalisRoomProfile.ELEVATION_STEPS;
        for (var display : NovalisRoomProfile.CASES) {
            var weapon = Rac1GoldWeapon.byIndex(display.offerIndex()).orElseThrow();
            var pieces = new HashMap<BlockPos, VoxelShape>();
            for (int x = (int) Math.floor(display.x() - 1); x <= display.x() + 1; x++) {
                for (int z = (int) Math.floor(display.z() - 1); z <= display.z() + 1; z++) {
                    for (int row = 0; row < grid; row++) {
                        for (int col = 0; col < grid; col++) {
                            double tileX = x + (col + 0.5) / grid;
                            double tileZ = z + (row + 0.5) / grid;
                            var shell = NovalisRoomProfile.shellColumn(tileX, tileZ);
                            int top = NovalisRoomProfile.caseHeight(display, tileX, tileZ);
                            if (top <= shell.lowerTop() || top >= shell.upperBottom()) continue;
                            for (int y = shell.lowerTop() / steps; y <= (top - 1) / steps; y++) {
                                var pos = new BlockPos(x, y, z);
                                var tile = Shapes.box((double) col / grid, Math.max(0, (double) shell.lowerTop() / steps - y),
                                        (double) row / grid, (col + 1.0) / grid, Math.min(1, (double) top / steps - y),
                                        (row + 1.0) / grid);
                                pieces.merge(pos, tile, (a, b) -> Shapes.joinUnoptimized(a, b, BooleanOp.OR));
                            }
                        }
                    }
                }
            }
            pieces.forEach((pos, shape) ->
                    result.computeIfAbsent(pos, key -> new ArrayList<>()).add(new Surface(weapon, shape.optimize())));
        }
        result.replaceAll((pos, surfaces) -> List.copyOf(surfaces));
        return Map.copyOf(result);
    }
}
