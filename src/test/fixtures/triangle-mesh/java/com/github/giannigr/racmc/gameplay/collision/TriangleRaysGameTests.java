package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.gameplay.weapons.bomb.Rac1Bomb;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_triangle_mesh")
@PrefixGameTestTemplate(false)
public final class TriangleRaysGameTests {
    @GameTest(template = "empty")
    public static void composedRayConsumers(GameTestHelper helper) {
        var level = helper.getLevel();
        var course = new Course(level, helper.absolutePos(new BlockPos(1, 1, 1)).atY(180));
        var viewer = course.mob(EntityType.ZOMBIE, 1.5);
        var behind = course.mob(EntityType.ZOMBIE, 8.5);
        check(viewer.hasLineOfSight(behind), "Ordinary LOS before opt-in was obstructed");
        check(TriangleRays.misses(course.clip(ClipContext.Fluid.NONE)), "Ordinary ray before opt-in was obstructed");
        var free = course.shot(EntityType.SNOWBALL);
        free.setDeltaMovement(5.5, 0, 0);
        free.tick();
        check(!free.isRemoved() && free.getX() > course.origin.getX() + 6, "Off-mesh flight was obstructed");
        free.discard();

        LevelTriangleMeshes.register(level, course.mesh());
        var impacts = new ArrayList<ProjectileImpactEvent>();
        Consumer<ProjectileImpactEvent> capture = impacts::add;
        try {
            NeoForge.EVENT_BUS.addListener(ProjectileImpactEvent.class, capture);
            course.rays(helper, viewer, behind);
            course.projectiles(behind, impacts);
        } finally {
            NeoForge.EVENT_BUS.unregister(capture);
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
            viewer.discard();
            behind.discard();
        }
        check(TriangleRays.misses(course.clip(ClipContext.Fluid.NONE)), "Unload left a mesh obstruction");
        System.out.println("P139 RAYS PASS precedence, fluids, picking, LOS, native projectiles, and RaC flight");
        helper.succeed();
    }

    private record Course(ServerLevel level, BlockPos origin) {
        TriangleMesh mesh() {
            double nearTie = 6 - .5e-6;
            return new TriangleMesh(List.of(
                    new TriangleMesh.Triangle(at(6, 0, 0), at(6, 0, 3), at(6, 4, 3)),
                    new TriangleMesh.Triangle(at(6, 0, 0), at(6, 4, 3), at(6, 4, 0)),
                    new TriangleMesh.Triangle(at(nearTie, 0, 4), at(nearTie, 0, 6), at(nearTie, 4, 6)),
                    new TriangleMesh.Triangle(at(nearTie, 0, 4), at(nearTie, 4, 6), at(nearTie, 4, 4))));
        }

        void rays(GameTestHelper helper, LivingEntity viewer, LivingEntity behind) {
            var mesh = clip(ClipContext.Fluid.NONE);
            check(mesh instanceof TriangleRays.MeshHit hit && hit.triangle().normal().equals(new Vec3(-1, 0, 0)),
                    "Mesh collision lacked independent identity and the true normal: " + mesh);
            check(!viewer.hasLineOfSight(behind), "Native LivingEntity LOS leaked through a mesh");
            behind.setPos(at(3.5, 0, 1.5));
            check(viewer.hasLineOfSight(behind), "Native LOS did not stop at the nearer entity");
            behind.setPos(at(9.5, 0, 1.5));

            var ordinary = origin.offset(8, 1, 1);
            var support = ordinary.below();
            level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
            var editor = helper.makeMockPlayer(GameType.CREATIVE);
            editor.setPos(at(7.5, 1, 1.5));
            editor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STONE));
            var place = new UseOnContext(editor, InteractionHand.MAIN_HAND,
                    new BlockHitResult(at(8.5, 1, 1.5), Direction.UP, support, false));
            check(editor.getMainHandItem().useOn(place).consumesAction() && level.getBlockState(ordinary).is(Blocks.STONE),
                    "Real stone could not be placed beyond the mesh");
            check(clip(ClipContext.Fluid.NONE) instanceof TriangleRays.MeshHit, "Far block beat a near mesh");
            viewer.setYRot(-90);
            viewer.setYHeadRot(-90);
            check(TriangleRays.hitsBlock(viewer.pick(10, 1, false), ordinary),
                    "Ordinary outline picking did not see the real block beyond the mesh");
            check(level.removeBlock(ordinary, false), "The picked block could not be removed");
            level.removeBlock(support, false);
            behind.setPos(at(8.5, 0, 1.5));
            check(TriangleRays.misses(viewer.pick(10, 1, false)), "The mesh produced a pickable block");

            var nearer = origin.offset(4, 1, 1);
            level.setBlockAndUpdate(nearer, Blocks.STONE.defaultBlockState());
            check(TriangleRays.hitsBlock(clip(ClipContext.Fluid.NONE), nearer), "Far mesh beat near block");
            level.setBlockAndUpdate(nearer, Blocks.WATER.defaultBlockState());
            check(TriangleRays.hitsBlock(clip(ClipContext.Fluid.WATER), nearer), "WATER mode lost the nearby fluid");
            check(clip(ClipContext.Fluid.NONE) instanceof TriangleRays.MeshHit, "NONE mode picked a fluid");
            level.removeBlock(nearer, false);

            var tie = origin.offset(6, 1, 1);
            level.setBlockAndUpdate(tie, Blocks.STONE.defaultBlockState());
            check(TriangleRays.hitsBlock(clip(ClipContext.Fluid.NONE), tie), "Native block lost the exact tie");
            level.removeBlock(tie, false);
            var nearTie = tie.south(4);
            level.setBlockAndUpdate(nearTie, Blocks.STONE.defaultBlockState());
            var tiedRay = new ClipContext(at(1.5, 1.4, 5.5), at(10, 1.4, 5.5), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, CollisionContext.empty());
            check(TriangleRays.hitsBlock(TriangleRays.clip(level, tiedRay), nearTie),
                    "Native block lost the near tie");
            level.removeBlock(nearTie, false);

            var remote = at(600, 1.4, 1.5);
            int chunkX = SectionPos.blockToSectionCoord(BlockPos.containing(remote).getX());
            int chunkZ = SectionPos.blockToSectionCoord(origin.getZ());
            check(level.getChunkSource().getChunkNow(chunkX, chunkZ) == null, "Remote fixture chunk was already loaded");
            var longRay = new ClipContext(at(1.5, 1.4, 1.5), remote, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, CollisionContext.empty());
            check(TriangleRays.clip(level, longRay) instanceof TriangleRays.MeshHit
                    && level.getChunkSource().getChunkNow(chunkX, chunkZ) == null, "Ray forced a remote chunk");
        }

        void projectiles(LivingEntity behind, List<ProjectileImpactEvent> impacts) {
            float health = behind.getHealth();
            var arrow = shot(EntityType.ARROW);
            arrow.tick();
            check(arrow.isRemoved() && sameX(arrow, 6), "Native arrow did not stop at the mesh");
            var snowball = shot(EntityType.SNOWBALL);
            snowball.tick();
            check(snowball.isRemoved() && sameX(snowball, 6), "ProjectileUtil snowball did not stop at the mesh");
            var blaster = shot(RacMcEntities.BLASTER_ARROW.get());
            blaster.tick();
            check(blaster.isRemoved() && sameX(blaster, 6), "RaC Blaster did not stop at the mesh");
            var fireball = shot(EntityType.SMALL_FIREBALL);
            fireball.tick();
            check(fireball.isRemoved() && sameX(fireball, 6) && level.isEmptyBlock(origin.offset(6, 1, 1)),
                    "Fireball failed to stop at the mesh without igniting a fictitious face");
            var bomb = shot(RacMcEntities.BOMB.get());
            bomb.tick();
            check(bomb.phase() == Rac1Bomb.Phase.BLAST && sameX(bomb, 5.98),
                    "RaC Bomb did not start a blast on the incident side of the mesh");
            bomb.discard();
            check(impacts.isEmpty(), "A mesh impact published a native block/entity event");
            check(behind.getHealth() == health, "Projectile or blast damaged an entity behind the mesh");

            var front = mob(EntityType.ZOMBIE, 3.5);
            var near = shot(EntityType.SNOWBALL);
            near.tick();
            check(impacts.size() == 1 && impacts.getFirst().getRayTraceResult() instanceof EntityHitResult entity
                    && entity.getEntity() == front, "Nearest entity lost to the terrain");
            impacts.clear();
            var piercing = shot(EntityType.ARROW);
            var data = new CompoundTag();
            piercing.addAdditionalSaveData(data);
            data.putByte("PierceLevel", (byte) 1);
            piercing.readAdditionalSaveData(data);
            piercing.tick();
            check(piercing.isRemoved() && sameX(piercing, 6) && impacts.size() == 1
                    && impacts.getFirst().getRayTraceResult() instanceof EntityHitResult pierced
                    && pierced.getEntity() == front, "Piercing arrow lost entity/mesh ordering");
            front.discard();
            impacts.clear();

            var target = origin.offset(4, 1, 1);
            level.setBlockAndUpdate(target, Blocks.TARGET.defaultBlockState());
            var ordinary = shot(EntityType.ARROW);
            ordinary.tick();
            check(!ordinary.isRemoved() && impacts.size() == 1 && impacts.getFirst().getRayTraceResult()
                    instanceof BlockHitResult block && block.getBlockPos().equals(target),
                    "Native arrow did not keep its ordinary block impact");
            ordinary.tick();
            check(!ordinary.isRemoved() && ordinary.getX() < origin.getX() + 4.01,
                    "Native arrow did not remain embedded in the real block");
            ordinary.discard();
            level.removeBlock(target, false);
        }

        HitResult clip(ClipContext.Fluid fluids) {
            return TriangleRays.clip(level, new ClipContext(at(1.5, 1.4, 1.5), at(10, 1.4, 1.5),
                    ClipContext.Block.COLLIDER, fluids, CollisionContext.empty()));
        }

        <T extends Projectile> T shot(EntityType<T> type) {
            T projectile = type.create(level);
            projectile.setPos(at(1.5, 1.4, 1.5));
            projectile.setDeltaMovement(8, 0, 0);
            return projectile;
        }

        <T extends LivingEntity> T mob(EntityType<T> type, double x) {
            T mob = type.create(level);
            mob.setPos(at(x, 0, 1.5));
            // The viewer is needed for native LOS only, and must not intersect the projectile's start.
            if (x != 1.5) level.addFreshEntity(mob);
            return mob;
        }

        boolean sameX(Entity entity, double x) {
            return Math.abs(entity.getX() - origin.getX() - x) < 1e-6;
        }

        Vec3 at(double x, double y, double z) {
            return Vec3.atLowerCornerOf(origin).add(x, y, z);
        }
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new AssertionError(message);
    }
}
