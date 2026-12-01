package com.github.giannigr.racmc.novalis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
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
    void nativeBlocksSupportArrivalWholeLaneAndStepOntoPad() {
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
    void laneSidesAndEndStopNativeMotionWithoutAProxyPerimeter() {
        RoomFixture room = new RoomFixture();
        AABB center = body(NovalisRoomLayout.ARRIVAL);
        assertTrue(slide(room, center, Direction.Axis.X, -4) > -2);
        assertTrue(slide(room, center, Direction.Axis.X, 4) < 2);
        assertTrue(slide(room, center, Direction.Axis.Z, -4) > -2);
        assertFalse(NovalisRoomLayout.admits(body(new Vec3(9, FLOOR, 4))));
        assertFalse(NovalisRoomLayout.admits(body(new Vec3(8, 70, 8))));
        assertFalse(NovalisRoomLayout.admits(body(new Vec3(500, FLOOR, 500))));
        assertTrue(NovalisRoomLayout.CELLS.keySet().stream().allMatch(pos -> new ChunkPos(pos).equals(new ChunkPos(0, 0))));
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
        assertFalse(NovalisRoomVisit.safeShape(room, null, body(new Vec3(9, FLOOR, 4)), pos -> true));
        assertFalse(NovalisRoomVisit.safeShape(room, null, body(new Vec3(1, FLOOR, 1)), pos -> true));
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
        playerTwoSave.putInt("version", 2);
        assertNull(NovalisReturnAnchor.read(playerTwoSave));
        playerOneSave.putDouble("x", Double.NaN);
        assertNull(NovalisReturnAnchor.read(playerOneSave));
        playerOneSave.putDouble("x", 31.5);
        playerOneSave.remove("pitch");
        assertNull(NovalisReturnAnchor.read(playerOneSave));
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
        @Override public CollisionGetter getChunkForCollisions(int x, int z) { return x == 0 && z == 0 ? this : null; }
        @Override public List<VoxelShape> getEntityCollisions(Entity ignored, AABB box) { return entities; }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public BlockState getBlockState(BlockPos pos) {
            Integer piece = NovalisRoomLayout.CELLS.get(pos);
            return piece == null || NovalisRoomLayout.PIECES.get(piece).collision().isEmpty()
                    ? Blocks.AIR.defaultBlockState() : block.stateFor(piece);
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public int getHeight() { return 128; }
        @Override public int getMinBuildHeight() { return 0; }
    }
}
