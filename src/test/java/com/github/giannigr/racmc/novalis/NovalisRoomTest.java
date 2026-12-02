package com.github.giannigr.racmc.novalis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.giannigr.racmc.gold.weapon.Rac1GoldWeapon;
import com.google.gson.JsonParser;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class NovalisRoomTest {
    private static final double EPSILON = 1e-6;
    private static final Vec3 PAD = NovalisGoldRoom.PAD_POSITION;
    private static final double FLOOR = NovalisRoomLayout.FLOOR;
    private static final double PAD_TOP = NovalisRoomLayout.PAD_TOP;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void sharesOnePadOriginScaleAndFacing() {
        assertEquals("racmc:novalis_gold_room", NovalisGoldRoom.LEVEL.location().toString());
        assertEquals(PAD, NovalisGoldRoom.sourceToWorld(253.863800, 128.129501, 54.468517));
        assertEquals(PAD.add(1, 3, -2), NovalisGoldRoom.sourceToWorld(255.863800, 132.129501, 60.468517));
        assertEquals(new Vec3(1, 3, -2), NovalisGoldRoom.sourceToWorldDirection(1, 2, 3));
        double yaw = 1.838649;
        Vec3 facing = Vec3.directionFromRotation(0, NovalisGoldRoom.PAD_YAW);
        assertEquals(Math.cos(yaw), facing.x, 0.001);
        assertEquals(-Math.sin(yaw), facing.z, 0.001);
    }

    @Test
    void dimensionUsesEmptyFlatSettingsAndValidDimensionType() throws Exception {
        var typeJson = resource("/data/racmc/dimension_type/novalis_gold_room.json");
        DimensionType type = DimensionType.DIRECT_CODEC.parse(JsonOps.INSTANCE, typeJson).getOrThrow();
        assertTrue(type.minY() < FLOOR && type.minY() + type.height() > NovalisRoomLayout.ROOF);
        assertFalse(type.bedWorks());
        assertFalse(type.respawnAnchorWorks());
        var level = resource("/data/racmc/dimension/novalis_gold_room.json");
        assertEquals(NovalisGoldRoom.LEVEL.location().toString(), level.get("type").getAsString());
        var generator = level.getAsJsonObject("generator");
        assertEquals("minecraft:flat", generator.get("type").getAsString());
        var settings = generator.getAsJsonObject("settings");
        assertEquals("minecraft:the_void", settings.get("biome").getAsString());
        assertFalse(settings.get("features").getAsBoolean());
        assertFalse(settings.get("lakes").getAsBoolean());
        assertTrue(settings.getAsJsonArray("structure_overrides").isEmpty());
        assertEquals(1, settings.getAsJsonArray("layers").size());
        assertEquals("minecraft:air", settings.getAsJsonArray("layers").get(0).getAsJsonObject()
                .get("block").getAsString());
    }

    @Test
    void nativeBlocksSupportArrivalCenterToPadAndStepOntoPad() {
        RoomFixture room = new RoomFixture();
        Vec3 from = NovalisRoomLayout.ARRIVAL;
        assertTrue(NovalisRoomLayout.admits(body(from)));
        assertTrue(NovalisRoomVisit.safeShape(room, null, body(from), pos -> true));
        assertEquals(0, slide(room, body(from), Direction.Axis.Y, -1), EPSILON);
        assertEquals(NovalisRoomLayout.ROOF - body(from).maxY,
                slide(room, body(from), Direction.Axis.Y, 2), EPSILON);
        assertEquals(0.5 * (54.46875 - 54.468517), FLOOR - PAD.y, 1.0 / 32);
        assertEquals(0.5 * (60.125 - 54.468517), NovalisRoomLayout.ROOF - PAD.y, 1.0 / 32);
        assertEquals(0.5 * 0.249993, PAD_TOP - PAD.y, 1.0 / 32);

        for (int step = 0; step <= 64; step++) {
            Vec3 feet = from.lerp(PAD, step / 64.0);
            AABB standing = body(feet);
            if (!room.noCollision(standing)) {
                standing = standing.move(0, PAD_TOP - FLOOR, 0);
                assertEquals(PAD_TOP - FLOOR, slide(room, body(feet), Direction.Axis.Y, 0.125), EPSILON);
            }
            assertTrue(NovalisRoomLayout.admits(standing), "route sample " + step);
            assertTrue(NovalisRoomVisit.safeShape(room, null, standing, pos -> true), "route sample " + step);
        }
        Vec3 approach = new Vec3(PAD.x, FLOOR, PAD.z - 1);
        AABB approachBody = body(approach);
        assertTrue(slide(room, approachBody, Direction.Axis.Z, 1) < 1);
        AABB raised = approachBody.move(0, PAD_TOP - FLOOR, 0);
        assertEquals(1, slide(room, raised, Direction.Axis.Z, 1), EPSILON);
        assertEquals(0, slide(room, raised.move(0, 0, 1), Direction.Axis.Y, -1), EPSILON);
        AABB onPad = body(PAD.add(0, PAD_TOP - FLOOR, 0));
        assertTrue(NovalisRoomLayout.supportedOnPad(onPad));
        assertTrue(NovalisRoomLayout.ROOF - onPad.maxY > 0.9);
        assertEquals(NovalisRoomLayout.ROOF - onPad.maxY, slide(room, onPad, Direction.Axis.Y, 2), EPSILON);
        assertFalse(NovalisRoomLayout.supportedOnPad(body(PAD)));
        assertFalse(NovalisRoomLayout.supportedOnPad(body(PAD.add(0, 0.25, 0))));
    }

    @Test
    void returnOutlineUsesRealPadPiecesWithoutSquareCornerSupport() {
        RoomFixture room = new RoomFixture();
        int supported = 0;
        for (int x = -10; x <= 10; x++) {
            for (int z = -10; z <= 10; z++) {
                double dx = x / 16.0;
                double dz = z / 16.0;
                Vec3 probe = PAD.add(dx, 0, dz);
                var hit = room.clip(new ClipContext(probe.add(0, 1, 0), probe,
                        ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, CollisionContext.empty()));
                if (hit.getType() == HitResult.Type.BLOCK) {
                    supported++;
                    assertEquals(PAD_TOP, hit.getLocation().y, EPSILON);
                    assertTrue(Math.hypot(dx, dz) <= NovalisRoomLayout.PAD_RADIUS);
                    var state = room.getBlockState(hit.getBlockPos());
                    var local = hit.getLocation().subtract(Vec3.atLowerCornerOf(hit.getBlockPos()));
                    assertTrue(state.getCollisionShape(room, hit.getBlockPos()).toAabbs().stream()
                            .anyMatch(box -> box.inflate(EPSILON).contains(local)));
                }
            }
        }
        assertTrue(supported > 230 && supported < 285, "conservative interior sample count: " + supported);
        assertFalse(NovalisRoomLayout.supportedOnPad(body(new Vec3(9, PAD_TOP, 9))));
        assertFalse(NovalisRoomLayout.supportedOnPad(body(new Vec3(8.5, PAD_TOP, 7.9))));
        Vec3 skirt = PAD.add(0, 0, -0.9);
        var skirtRay = new ClipContext(skirt.add(0, 1, 0), skirt, ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, CollisionContext.empty());
        assertEquals(HitResult.Type.MISS, room.clip(skirtRay).getType());
    }

    @Test
    void caseSurfacesMatchTheTenAuthoredNativeCollidersAndNeverTakeThePad() {
        var room = new RoomFixture();
        var weapons = List.of(Rac1GoldWeapon.SUCK_CANNON, Rac1GoldWeapon.DECOY_GLOVE, Rac1GoldWeapon.GLOVE_OF_DOOM,
                Rac1GoldWeapon.MORPH_O_RAY, Rac1GoldWeapon.BLASTER, Rac1GoldWeapon.MINE_GLOVE,
                Rac1GoldWeapon.PYROCITOR, Rac1GoldWeapon.DEVASTATOR, Rac1GoldWeapon.BOMB_GLOVE, Rac1GoldWeapon.TESLA_CLAW);
        for (int i = 0; i < weapons.size(); i++) {
            var display = NovalisRoomProfile.CASES.get(i);
            Vec3 center = new Vec3(display.x(), FLOOR + 0.75, display.z());
            Vec3 inward = new Vec3(6.78 - center.x, 0, 4.875 - center.z).normalize();
            Vec3 sideways = new Vec3(-inward.z, 0, inward.x);
            for (double offset : new double[]{-0.4, 0.4}) {
                for (double distance : new double[]{1.6, 2.4}) {
                    Vec3 eye = center.add(inward.scale(distance)).add(sideways.scale(offset)).add(0, .87, 0);
                    var target = NovalisGoldCaseGeometry.firstHit(room, solidRay(eye, center));
                    assertNotNull(target, weapons.get(i) + " at " + eye);
                    assertEquals(weapons.get(i), target.weapon());
                    var pos = target.hit().getBlockPos();
                    var state = room.getBlockState(pos);
                    var shape = NovalisGoldCaseGeometry.outline(pos, state, Shapes.empty());
                    assertTrue(Shapes.joinIsNotEmpty(shape, state.getCollisionShape(room, pos), BooleanOp.AND));
                    assertFalse(Shapes.joinIsNotEmpty(shape, state.getCollisionShape(room, pos), BooleanOp.ONLY_FIRST));
                }
            }
        }

        var tesla = NovalisRoomProfile.CASES.getLast();
        Vec3 beyondPad = new Vec3(9.5, FLOOR + .08, PAD.z);
        Vec3 lowCase = new Vec3(tesla.x(), beyondPad.y, tesla.z());
        var throughPad = solidRay(beyondPad, lowCase);
        assertEquals(new BlockPos(9, 65, 8), room.clip(throughPad).getBlockPos());
        assertNull(NovalisGoldCaseGeometry.firstHit(room, throughPad));
        assertEquals(Rac1GoldWeapon.TESLA_CLAW,
                NovalisGoldCaseGeometry.firstHit(room, solidRay(PAD.add(0, .18, 0), lowCase)).weapon());
        assertNull(NovalisGoldCaseGeometry.firstHit(room, solidRay(PAD.add(0, 1, 0), PAD)));
        assertNull(NovalisGoldCaseGeometry.firstHit(room,
                solidRay(new Vec3(7, FLOOR + 1.6, 5), new Vec3(7, FLOOR - 1, 5))));
    }

    private static ClipContext solidRay(Vec3 from, Vec3 to) {
        return new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
    }

    @Test
    void opensOldLaneAndKeepsTheWholeShellClosedInAllFourChunks() {
        RoomFixture room = new RoomFixture();
        AABB center = body(NovalisRoomLayout.ARRIVAL);
        for (Direction.Axis axis : List.of(Direction.Axis.X, Direction.Axis.Z)) {
            for (int sign : List.of(-1, 1)) {
                assertEquals(sign * 3, slide(room, center, axis, sign * 3), EPSILON);
                assertTrue(Math.abs(slide(room, center, axis, sign * 12)) < 6.5);
            }
        }
        assertTrue(room.noCollision(body(new Vec3(9, FLOOR, 4))));
        assertFalse(NovalisRoomLayout.admits(body(new Vec3(8, 70, 8))));
        assertFalse(NovalisRoomLayout.admits(body(new Vec3(500, FLOOR, 500))));
        assertEquals(Set.of(new ChunkPos(-1, -1), new ChunkPos(-1, 0), new ChunkPos(0, -1), new ChunkPos(0, 0)),
                NovalisRoomLayout.CHUNKS);
        for (var entry : NovalisRoomLayout.CELLS.entrySet()) {
            BlockPos pos = entry.getKey();
            var shape = room.getBlockState(pos).getCollisionShape(room, pos);
            if (pos.getX() == NovalisRoomProfile.MIN_X) assertCovered(shape, Shapes.box(0, 0, 0, .0625, 1, 1), pos);
            if (pos.getX() == NovalisRoomProfile.MAX_X - 1) assertCovered(shape, Shapes.box(.9375, 0, 0, 1, 1, 1), pos);
            if (pos.getZ() == NovalisRoomProfile.MIN_Z) assertCovered(shape, Shapes.box(0, 0, 0, 1, 1, .0625), pos);
            if (pos.getZ() == NovalisRoomProfile.MAX_Z - 1) assertCovered(shape, Shapes.box(0, 0, .9375, 1, 1, 1), pos);
            if (pos.getY() == NovalisRoomProfile.BASE_Y || pos.getY() == NovalisRoomProfile.TOP_Y - 1) {
                assertCovered(shape, Shapes.block(), pos);
            }
        }
    }

    @Test
    void caseBasesBlockIndividuallyAndSteveCanWalkTheRaisedRimAndCrossTheSeam() {
        RoomFixture room = new RoomFixture();
        for (var display : NovalisRoomProfile.CASES) {
            assertFalse(room.noCollision(body(new Vec3(display.x(), FLOOR, display.z()))));
            AABB capProbe = new AABB(display.x() - .02, 66.65, display.z() - .02,
                    display.x() + .02, 66.7, display.z() + .02);
            double drop = slide(room, capProbe, Direction.Axis.Y, -1);
            assertTrue(drop <= -.18 && drop >= -.32, "case cap at " + display);
        }

        AABB betweenCases = body(new Vec3(6.4375, FLOOR, 1));
        AABB outsideSeam = walk(room, betweenCases, Direction.Axis.Z, -2.25);
        assertEquals(-1.25, outsideSeam.getCenter().z, EPSILON);
        assertTrue(outsideSeam.minY > FLOOR);
        assertTrue(outsideSeam.minY <= FLOOR + .1875 + EPSILON);
        assertTrue(room.noCollision(outsideSeam));
        AABB crouched = new AABB(outsideSeam.minX, outsideSeam.minY, outsideSeam.minZ,
                outsideSeam.maxX, outsideSeam.minY + 1.5, outsideSeam.maxZ);
        assertTrue(room.noCollision(crouched));
        double crouchRise = slide(room, crouched, Direction.Axis.Y, 1.25);
        double standingRise = slide(room, outsideSeam, Direction.Axis.Y, 1.25);
        assertTrue(crouchRise < 1.25);
        assertEquals(.3, crouchRise - standingRise, EPSILON);
        assertTrue(slide(room, body(new Vec3(6.4375, FLOOR, -.6)), Direction.Axis.Y, 1.25) > .6);
        assertEquals(1, walk(room, outsideSeam, Direction.Axis.Z, 2.25).getCenter().z, EPSILON);
    }

    @Test
    void migratesKnownLaneAcrossAllChunksAndRefusesForeignOrIncompleteLayouts() {
        RoomFixture room = new RoomFixture();
        var old = new HashMap<BlockPos, BlockState>();
        NovalisRoomLayout.LEGACY_CELLS.forEach((pos, piece) ->
                old.put(pos, NovalisRoomInstallation.expected(room.block, piece)));
        assertEquals(240, old.size());
        var saved = new HashMap<>(old);
        java.util.function.Function<BlockPos, BlockState> read =
                pos -> saved.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        java.util.function.BiPredicate<BlockPos, BlockState> write = (pos, state) -> {
            saved.put(pos, state);
            return true;
        };
        assertFalse(NovalisRoomInstallation.ready(room.block, pos -> true, read));
        assertFalse(NovalisRoomInstallation.install(room.block, pos -> pos.x >= 0, read, write));
        assertEquals(old, saved, "A missing chunk must fail before any mutation");
        BlockPos foreign = new BlockPos(-1, 65, -1);
        saved.put(foreign, Blocks.STONE.defaultBlockState());
        assertFalse(NovalisRoomInstallation.install(room.block, pos -> true, read, write));
        assertEquals(old.size() + 1, saved.size());
        assertEquals(Blocks.STONE.defaultBlockState(), saved.remove(foreign));
        assertEquals(old, saved);

        var limit = new java.util.concurrent.atomic.AtomicInteger(5);
        assertFalse(NovalisRoomInstallation.install(room.block, pos -> true, read,
                (pos, state) -> limit.getAndDecrement() > 0 && write.test(pos, state)));
        assertFalse(NovalisRoomInstallation.ready(room.block, pos -> true, read));
        assertTrue(NovalisRoomInstallation.install(room.block, pos -> true, read, write));
        assertFalse(NovalisRoomInstallation.ready(room.block, pos -> pos.z >= 0, read));
        assertTrue(NovalisRoomInstallation.ready(room.block, pos -> true, read));
        assertTrue(NovalisRoomInstallation.install(room.block, pos -> true, read, (pos, value) -> {
            throw new AssertionError("Current layout must be idempotent");
        }));
        BlockPos oldWall = new BlockPos(9, 65, 4);
        assertFalse(old.get(oldWall).isAir());
        assertTrue(read.apply(oldWall).isAir());
    }

    @Test
    void invisibleBlockstateCoversEveryPalettePieceWithoutModelGeometry() throws Exception {
        var variants = resource("/assets/racmc/blockstates/novalis_route_collision.json").getAsJsonObject("variants");
        assertEquals(Set.of(""), variants.keySet());
        assertEquals("racmc:block/novalis_route_collision", variants.getAsJsonObject("").get("model").getAsString());
        assertTrue(resource("/assets/racmc/models/block/novalis_route_collision.json")
                .getAsJsonArray("elements").isEmpty());
        var room = new RoomFixture();
        assertTrue(room.block.getStateDefinition().getPossibleStates().stream()
                .allMatch(state -> state.getRenderShape() == net.minecraft.world.level.block.RenderShape.INVISIBLE));
    }

    @Test
    void destinationsDenyUnloadedChunksObstructionOverlapVoidAndBorder() {
        RoomFixture room = new RoomFixture();
        AABB arrival = body(NovalisRoomLayout.ARRIVAL);
        assertTrue(NovalisRoomVisit.safeShape(room, null, arrival, pos -> true));
        assertFalse(NovalisRoomVisit.safeShape(room, null, arrival, pos -> false));
        room.entities = List.of(Shapes.create(arrival));
        assertFalse(NovalisRoomVisit.safeShape(room, null, arrival, pos -> true));
        room.entities = List.of();
        assertFalse(NovalisRoomVisit.safeShape(room, null, body(new Vec3(12.4375, FLOOR, 5.375)), pos -> true));
        assertFalse(NovalisRoomVisit.safeShape(room, null, body(new Vec3(-4, FLOOR, -4)), pos -> true));
        List<ChunkPos> checked = new ArrayList<>();
        assertFalse(NovalisRoomVisit.safeShape(room, null, body(new Vec3(16, FLOOR, 16)), pos -> {
            checked.add(pos);
            return !pos.equals(new ChunkPos(1, 1));
        }));
        assertEquals(List.of(new ChunkPos(0, 0), new ChunkPos(0, 1), new ChunkPos(1, 0), new ChunkPos(1, 1)), checked);
        room.border.setSize(4);
        assertFalse(NovalisRoomVisit.safeShape(room, null, arrival, pos -> true));
    }

    @Test
    void persistedReturnContextIsIndependentAndRejectsLegacyOrMalformedRecords() {
        var one = new NovalisReturnAnchor(new Vec3(31.5, 65, -44.25), 90, 15);
        var other = new NovalisReturnAnchor(new Vec3(-99, 70, 16), -45, 0);
        CompoundTag playerOneSave = one.save().copy();
        CompoundTag playerTwoSave = other.save().copy();
        assertEquals(one, NovalisReturnAnchor.read(playerOneSave));
        assertEquals(other, NovalisReturnAnchor.read(playerTwoSave));
        assertNull(NovalisReturnAnchor.read(new CompoundTag()));
        playerTwoSave.putInt("version", 3);
        assertNull(NovalisReturnAnchor.read(playerTwoSave));
        playerOneSave.putDouble("x", Double.NaN);
        assertNull(NovalisReturnAnchor.read(playerOneSave));
        playerOneSave.putDouble("x", 31.5);
        playerOneSave.remove("pitch");
        assertNull(NovalisReturnAnchor.read(playerOneSave));
    }

    @Test
    void shipBerthPersistsWithoutChangingOperatorAnchorFormat() {
        Vec3 feet = new Vec3(31.5, 65, -44.25);
        var berth = new NovalisReturnAnchor(feet, 90, 0, true);
        var operator = new NovalisReturnAnchor(feet, 90, 0);
        assertEquals(1, operator.save().getInt("version"));
        assertEquals(2, berth.save().getInt("version"));
        assertEquals(operator, NovalisReturnAnchor.read(operator.save().copy()));
        assertEquals(berth, NovalisReturnAnchor.read(berth.save().copy()));
        CompoundTag unsafe = berth.save();
        unsafe.putDouble("z", 30_000_000);
        assertNull(NovalisReturnAnchor.read(unsafe));
    }

    private static JsonObject resource(String name) throws Exception {
        var stream = NovalisRoomTest.class.getResourceAsStream(name);
        assertNotNull(stream);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static AABB body(Vec3 feet) {
        return EntityType.PLAYER.getDimensions().makeBoundingBox(feet);
    }

    private static void assertCovered(VoxelShape cover, VoxelShape required, BlockPos pos) {
        assertFalse(Shapes.joinIsNotEmpty(required, cover, BooleanOp.ONLY_FIRST), "Shell leak at " + pos);
    }

    private static AABB walk(RoomFixture room, AABB body, Direction.Axis axis, double amount) {
        int steps = (int) Math.ceil(Math.abs(amount) * 8);
        double advance = amount / steps;
        for (int i = 0; i < steps; i++) {
            AABB moving = body;
            double use = slide(room, body, axis, advance);
            if (Math.abs(use - advance) > EPSILON) {
                // Vanilla tries candidate step heights, including a low step below an overhang.
                double up = slide(room, body, Direction.Axis.Y, 0.6);
                for (double step = 1.0 / 32; step <= up + EPSILON; step += 1.0 / 32) {
                    moving = body.move(0, step, 0);
                    if (Math.abs(slide(room, moving, axis, advance) - advance) <= EPSILON) {
                        break;
                    }
                }
                assertEquals(advance, slide(room, moving, axis, advance), EPSILON, "step " + i);
            }
            moving = axis == Direction.Axis.X ? moving.move(advance, 0, 0) : moving.move(0, 0, advance);
            body = moving.move(0, slide(room, moving, Direction.Axis.Y, -.65), 0);
            assertTrue(NovalisRoomVisit.safeShape(room, null, body, pos -> true), "support at step " + i);
        }
        return body;
    }

    private static double slide(RoomFixture room, AABB body, Direction.Axis axis, double amount) {
        var swept = switch (axis) {
            case X -> body.expandTowards(amount, 0, 0);
            case Y -> body.expandTowards(0, amount, 0);
            case Z -> body.expandTowards(0, 0, amount);
        };
        return Shapes.collide(axis, body, room.getBlockCollisions(null, swept), amount);
    }

    private static final class RoomFixture implements CollisionGetter {
        private final NovalisCollisionBlock block = NovalisCollisionBlock.registeredBlock();
        private final WorldBorder border = new WorldBorder();
        private List<VoxelShape> entities = List.of();

        private RoomFixture() {
            assertNotNull(block, "The actual mod registry must contain the common route block");
        }

        @Override public WorldBorder getWorldBorder() { return border; }
        @Override public CollisionGetter getChunkForCollisions(int x, int z) {
            return NovalisRoomLayout.CHUNKS.contains(new ChunkPos(x, z)) ? this : null;
        }
        @Override public List<VoxelShape> getEntityCollisions(Entity ignored, AABB box) { return entities; }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) {
            Integer piece = NovalisRoomLayout.CELLS.get(pos);
            return piece == null ? Blocks.AIR.defaultBlockState() : NovalisRoomInstallation.expected(block, piece);
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 128; }
        @Override public int getMinBuildHeight() { return 0; }
    }
}
