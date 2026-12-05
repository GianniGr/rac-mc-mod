package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import com.github.giannigr.racmc.gameplay.mechanism.MechanismBox;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismTracks;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Fixed-height player-sized passage witnesses against fresh generated native blocks. */
@GameTestHolder("racmc_novalis_mechanism_test")
@PrefixGameTestTemplate(false)
public final class NovalisMechanismTerrainGameTests {
    private static final ResourceKey<Level> TERRAIN = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath("racmc_novalis_test", "terrain"));

    private NovalisMechanismTerrainGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 200)
    public static void nativeReceiverPassages(GameTestHelper test) {
        ServerLevel level = test.getLevel().getServer().getLevel(TERRAIN);
        test.assertTrue(level != null && level.getChunkSource().getGenerator() instanceof NovalisTerrainGenerator,
                "The production native terrain generator is required");

        check(test, level, List.of(683, 684), new Vec3(10.02005, 66.75, 39.03064),
                new Vec3(8.12724, 66.75, 36.32744));
        check(test, level, List.of(685, 686), new Vec3(-35.47825, 63, 25.31180),
                new Vec3(-36.33236, 63, 28.49935));
        check(test, level, List.of(672), new Vec3(-8.12623, 65, 1.37448),
                new Vec3(-5.01852, 65, -1.14389));
        test.succeed();
    }

    private static void check(GameTestHelper test, ServerLevel level, List<Integer> ids, Vec3 from, Vec3 to) {
        Vec3 delta = to.subtract(from);
        AABB volume = body(from).expandTowards(delta).inflate(2, 1.5, 2);
        for (var pos : NovalisTerrainSupport.requiredChunks(volume)) {
            level.getChunk(pos.x, pos.z);
        }
        var closed = pieces(ids, 0);
        var opened = pieces(ids, 1);
        for (int height = -2; height <= 3; height++) {
            for (int x = -6; x <= 6; x++) {
                for (int z = -6; z <= 6; z++) {
                    AABB start = body(from.add(x * .25, height * .25, z * .25));
                    AABB end = start.move(delta);
                    if (clear(level, opened, start, delta) && clear(level, opened, end, delta.reverse())
                            && blocked(closed, start, delta) && blocked(closed, end, delta.reverse())
                            && !blocked(closed, start, Vec3.ZERO) && !blocked(closed, end, Vec3.ZERO)
                            && supported(level, start) && supported(level, end)) {
                        return;
                    }
                }
            }
        }
        test.fail("No supported bidirectional native passage through " + ids);
    }

    private static boolean clear(ServerLevel level, List<MechanismBox> pieces, AABB start, Vec3 delta) {
        if (blocked(pieces, start, delta)) {
            return false;
        }
        // Sweep by the maximum extent of short segments. This is conservative for
        // this fixture; the dedicated test does not use a client to drive movement.
        for (int i = 0; i < 32; i++) {
            AABB segment = start.move(delta.scale(i / 32.0)).expandTowards(delta.scale(1 / 32.0));
            if (level.getBlockCollisions(null, segment).iterator().hasNext()) {
                return false;
            }
        }
        return true;
    }

    private static boolean supported(ServerLevel level, AABB body) {
        var footProbe = new AABB(body.minX, body.minY - .51, body.minZ, body.maxX, body.minY, body.maxZ);
        for (VoxelShape shape : level.getBlockCollisions(null, footProbe)) {
            if (!shape.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static List<MechanismBox> pieces(List<Integer> ids, double progress) {
        return NovalisMechanismTracks.RECEIVERS.stream().filter(receiver -> ids.contains(receiver.placement()))
                .flatMap(receiver -> receiver.track().pieces(progress).stream()).toList();
    }

    private static boolean blocked(List<MechanismBox> pieces, AABB start, Vec3 delta) {
        return pieces.stream().anyMatch(piece -> piece.sweep(start, delta) < 1);
    }

    private static AABB body(Vec3 feet) {
        return new AABB(feet.x - .3, feet.y, feet.z - .3, feet.x + .3, feet.y + 1.8, feet.z + .3);
    }
}
