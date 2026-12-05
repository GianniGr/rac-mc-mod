package com.github.giannigr.racmc.gameplay.swingshot;

import com.github.giannigr.racmc.content.item.RacMcItems;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_swingshot_targets")
@PrefixGameTestTemplate(false)
public final class SwingshotTargetGameTests {
    private SwingshotTargetGameTests() {}

    @GameTest(template = "empty")
    public static void nativeCreativePlacementAndRemoval(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var creative = helper.makeMockPlayer(GameType.CREATIVE);
        var survival = helper.makeMockPlayer(GameType.SURVIVAL);
        var items = List.of(RacMcItems.SWINGSHOT_PULL_TARGET.get(), RacMcItems.SWINGSHOT_SWING_TARGET.get());
        for (int i = 0; i < items.size(); ++i) {
            BlockItem item = items.get(i);
            BlockPos support = helper.absolutePos(new BlockPos(2 + 3 * i, 2, 2));
            BlockPos pos = support.above();
            level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
            helper.assertFalse(place(survival, item, support), "Survival placed a target");
            helper.assertTrue(level.isEmptyBlock(pos), "Rejected placement changed the world");
            helper.assertTrue(place(creative, item, support), "Creative placement failed");
            var old = SwingshotTargets.loadedIn(level, Vec3.atCenterOf(pos), 0).getFirst();
            helper.assertValueEqual(old.kind().classId(), i == 0 ? 758 : 803, "Native target kind");
            var state = level.getBlockState(pos);
            helper.assertTrue(state.getCollisionShape(level, pos).isEmpty(), "Target obstructs movement");
            helper.assertFalse(state.getShape(level, pos).isEmpty(), "Target cannot be picked");
            level.removeBlock(support, false);
            helper.assertTrue(SwingshotTargets.resolve(level, old.identity()).isPresent(), "Target needs support");
            helper.assertFalse(state.getBlock().onDestroyedByPlayer(state, level, pos, survival, false,
                    state.getFluidState()), "Survival removed a target");
            helper.assertTrue(state.getBlock().onDestroyedByPlayer(state, level, pos, creative, false,
                    state.getFluidState()), "Creative could not remove a target");
            helper.assertTrue(SwingshotTargets.resolve(level, old.identity()).isEmpty(), "Removed target still resolves");
            level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
            helper.assertTrue(place(creative, item, support), "Same-site replacement failed");
            helper.assertTrue(SwingshotTargets.resolve(level, old.identity()).isEmpty(),
                    "Same-kind replacement reused the previous placement identity");
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void nativeChunkSaveReloadAndLoadedBounds(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos first = helper.absolutePos(new BlockPos(2, 3, 2));
        BlockPos second = first.offset(3, 0, 4);
        var pull = RacMcItems.SWINGSHOT_PULL_TARGET.get().getBlock().defaultBlockState();
        var swing = RacMcItems.SWINGSHOT_SWING_TARGET.get().getBlock().defaultBlockState();
        level.setBlockAndUpdate(first, pull);
        level.setBlockAndUpdate(second, swing);
        Vec3 origin = Vec3.atCenterOf(first);
        var targets = SwingshotTargets.loadedIn(level, origin, 5);
        helper.assertValueEqual(targets.stream().map(SwingshotTarget::kind).toList(),
                List.of(SwingshotTarget.Kind.PULL, SwingshotTarget.Kind.SWING), "Inclusive spherical bound");
        helper.assertValueEqual(SwingshotTargets.loadedIn(level, origin, 4.99).size(), 1, "Radius leak");
        for (double invalid : new double[]{-1, 30.01, Double.NaN, Double.POSITIVE_INFINITY}) {
            helper.assertTrue(SwingshotTargets.loadedIn(level, origin, invalid).isEmpty(), "Invalid radius accepted");
        }
        var identity = targets.getFirst().identity();
        var wrongDimension = new SwingshotTarget.Identity(Level.NETHER, first, identity.placement());
        helper.assertTrue(SwingshotTargets.resolve(level, wrongDimension).isEmpty(), "Cross-dimension identity resolved");
        var distant = new BlockPos(200_000, first.getY(), -200_000);
        var distantChunk = new ChunkPos(distant);
        var unloaded = new SwingshotTarget.Identity(level.dimension(), distant, UUID.randomUUID());
        var source = level.getChunkSource();
        helper.assertTrue(source.getChunkNow(distantChunk.x, distantChunk.z) == null, "Expected unloaded test site");
        helper.assertTrue(SwingshotTargets.resolve(level, unloaded).isEmpty(), "Unloaded identity resolved");
        helper.assertTrue(SwingshotTargets.loadedIn(level, Vec3.atCenterOf(distant), 30).isEmpty(),
                "Unloaded target query returned a result");
        helper.assertTrue(source.getChunkNow(distantChunk.x, distantChunk.z) == null, "Lookup loaded a chunk");

        // Encode native chunk NBT; decode a separate chunk image. Check both direct
        // post-load and the keepPacked promotion path queried in ordinary loaded chunks.
        var storage = new RegionStorageInfo("p107", level.dimension(), "chunk");
        for (var target : targets) {
            var pos = target.identity().pos();
            var chunk = level.getChunkAt(pos);
            var packed = ChunkSerializer.write(level, chunk);
            if (target.kind() == SwingshotTarget.Kind.PULL) {
                for (var entry : packed.getList("block_entities", Tag.TAG_COMPOUND)) {
                    var tag = (CompoundTag) entry;
                    if (tag.getInt("x") == pos.getX() && tag.getInt("y") == pos.getY()
                            && tag.getInt("z") == pos.getZ()) tag.putBoolean("keepPacked", true);
                }
            }
            var decoded = (ImposterProtoChunk) ChunkSerializer.read(level, source.getPoiManager(),
                    storage, chunk.getPos(), packed);
            var reloaded = decoded.getWrapped();
            reloaded.runPostLoad();
            helper.assertTrue(reloaded.getBlockEntitiesPos().contains(pos), "Reloaded target is not discoverable");
            var restored = (SwingshotTargetBlockEntity) reloaded.getBlockEntity(pos);
            helper.assertValueEqual(restored.placement(), target.identity().placement(), "Reload changed target identity");
            helper.assertValueEqual(restored.anchor(), target.anchor(), "Reload changed attachment point");
            helper.assertValueEqual(restored.kind(), target.kind(), "Reload changed target kind");
            var changed = restored.saveWithoutMetadata(level.registryAccess());
            changed.putUUID("Placement", UUID.randomUUID());
            restored.loadWithComponents(changed, level.registryAccess());
            helper.assertValueEqual(restored.placement(), target.identity().placement(),
                    "Live NBT replaced placement identity");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 80)
    public static void courseInstallationAndGeometry(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos start = helper.absolutePos(new BlockPos(0, 40, 0));
        ChunkPos min = new ChunkPos(start.offset(SwingshotTestCourse.MIN));
        ChunkPos max = new ChunkPos(start.offset(SwingshotTestCourse.MAX));
        for (int x = min.x; x <= max.x; x++) {
            for (int z = min.z; z <= max.z; z++) level.getChunk(x, z);
        }
        BlockPos obstruction = start.offset(5, 3, 0);
        level.setBlockAndUpdate(obstruction, Blocks.BEDROCK.defaultBlockState());
        helper.assertFalse(SwingshotTestCourse.install(level, start), "Occupied site installed anyway");
        helper.assertTrue(level.isEmptyBlock(start.below()), "Failed preflight wrote the start pad");
        helper.assertTrue(level.getBlockState(obstruction).is(Blocks.BEDROCK), "Preflight overwrote a block");
        level.removeBlock(obstruction, false);
        helper.assertTrue(SwingshotTestCourse.install(level, start), "Empty native course could not install");
        var feet = Vec3.atBottomCenterOf(start);
        var pull = at(level, start.offset(SwingshotTestCourse.PULL));
        var swingA = at(level, start.offset(SwingshotTestCourse.SWING_A));
        var swingB = at(level, start.offset(SwingshotTestCourse.SWING_B));
        var blocked = at(level, start.offset(SwingshotTestCourse.BLOCKED));
        helper.assertTrue(clear(level, feet.add(0, 0.5, 0), pull.anchor()), "Pull lane is blocked");
        helper.assertFalse(clear(level, feet.add(0, 0.5, 0), blocked.anchor()), "Blocked lane is open");
        helper.assertTrue(clear(level, feet.add(13, 2.5, 0), swingA.anchor()), "First swing cannot be targeted");
        helper.assertTrue(clear(level, feet.add(21, 5, 0), swingB.anchor()), "Chain sightline is blocked");
        helper.assertValueEqual(swingA.anchor().distanceTo(swingB.anchor()), 10.0, "Chain spacing");
        helper.assertTrue(level.getBlockState(start.offset(34, 1, 0)).is(Blocks.LIME_CONCRETE),
                "Missing second-swing landing");
        helper.assertTrue(SwingshotTestCourse.install(level, start), "Retry rejected its original layout");
        helper.assertTrue(SwingshotTargets.resolve(level, pull.identity()).isPresent(), "Retry replaced intact target");
        level.setBlock(swingB.identity().pos(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        helper.assertTrue(SwingshotTargets.resolve(level, swingB.identity()).isEmpty(), "Removed chain target survived");
        helper.assertTrue(SwingshotTestCourse.install(level, start), "Missing target cannot be reset");
        helper.assertTrue(SwingshotTargets.resolve(level, swingB.identity()).isEmpty(), "Reset restored a stale link");
        helper.succeed();
    }

    private static boolean place(Player player, BlockItem item, BlockPos support) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        var hit = new BlockHitResult(Vec3.atCenterOf(support).add(0, 0.5, 0), Direction.UP, support, false);
        return player.getMainHandItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit)).consumesAction();
    }

    private static SwingshotTarget at(ServerLevel level, BlockPos pos) {
        return SwingshotTargets.loadedIn(level, Vec3.atCenterOf(pos), 0).getFirst();
    }

    private static boolean clear(ServerLevel level, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                CollisionContext.empty())).getType() == HitResult.Type.MISS;
    }
}
