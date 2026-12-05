package com.github.giannigr.racmc.levels.rac1.kerwan;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.content.item.RacMcItems;
import java.util.List;
import java.util.Set;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Original route acceptance gates and the currently executable, unrelocated prefix. */
public final class KerwanHelgaCourseFixture {
    public enum Gate {
        SHIP_ARRIVAL, QWARK_APRON,
        LOWER_FIRST_ISLAND_WALLS, UPPER_FIRST_ISLAND_WALLS, FIRST_CABLE,
        TOWER_MOVERS_AND_WALLS, SECOND_CABLE, HELGA_OFFER, HELGA_PURCHASE,
        PULL_909, SWING_914, RETURN_CABLE, ORIGINAL_RETURN_MARKER, SAVED_OVERWORLD_BERTH
    }

    /** Frozen both-disc fit witnesses; used only by the separately named relocation probes. */
    public record CableWitness(int row, Vec3 entry, Vec3 release, Vec3 landing, float yaw) {}

    private static final List<CableWitness> PRE_PURCHASE = List.of(
            new CableWitness(0, new Vec3(-49.848510295, 81.11328125, -34.383368291),
                    new Vec3(-87.886830624, 62.091007045, -43.273497527),
                    new Vec3(-88.623973083, 60.125, -43.718287806), 103.154764f),
            new CableWitness(1, new Vec3(-107.178649573, 90.125, -63.160923247),
                    new Vec3(-111.311333975, 74.940236038, 9.939205021),
                    new Vec3(-111.432214023, 73.49609375, 10.066231918), 3.235748f));

    private record Corridor(Gate gate, AABB eyeSamples, Vec3 ray, Set<Integer> negative, Set<Integer> positive) {}

    private static final List<Corridor> FIRST_ISLAND = List.of(
            new Corridor(Gate.LOWER_FIRST_ISLAND_WALLS, new AABB(-43, 67, -30, -41.5, 70, -28.5),
                    new Vec3(0, 0, 2.2), Set.of(35425, 35426), Set.of(28737, 28738, 28782)),
            new Corridor(Gate.UPPER_FIRST_ISLAND_WALLS, new AABB(-49, 72, -30.5, -47.5, 80, -28.5),
                    new Vec3(2.2, 0, 0), Set.of(40024, 40025), Set.of(40076, 40077)));

    private KerwanHelgaCourseFixture() {}

    public static CableWitness prePurchaseCable(int row) {
        return PRE_PURCHASE.get(row);
    }

    /** Called only after the actual ship offer/arrival and the forward arcade walk. */
    public static void verifyFront(GameTestHelper h, ServerPlayer pilot, boolean requireFullCourse) {
        var mesh = LevelTriangleMeshes.get(pilot.level()).orElseThrow();
        verifyEquipment(h, pilot);
        System.out.printf("P173_COURSE_PREFIX gate=%s feet=%s mode=%s%n", Gate.QWARK_APRON, pilot.position(),
                pilot.gameMode.getGameModeForPlayer());
        for (var corridor : FIRST_ISLAND) verifyGeometry(h, mesh, corridor);
        System.out.println("P173_COURSE_ORDER " + List.of(Gate.values()));
        if (requireFullCourse) {
            h.fail("P173_COURSE_BLOCKED gate=" + Gate.LOWER_FIRST_ISLAND_WALLS
                    + " reason=normal-input kicks and landing through both shafts still lack a route witness");
        }
    }

    public static void verifyEquipment(GameTestHelper h, ServerPlayer pilot) {
        h.assertTrue(pilot.getInventory().getItem(17).is(RacMcItems.OMNIWRENCH.get())
                        && !pilot.getMainHandItem().is(RacMcItems.OMNIWRENCH.get())
                        && !pilot.getOffhandItem().is(RacMcItems.OMNIWRENCH.get())
                        && !pilot.getInventory().contains(stack -> stack.is(RacMcItems.SWINGSHOT.get())),
                "The course prefix must use a carried wrench without a Swingshot");
    }

    private static void verifyGeometry(GameTestHelper h, TriangleMesh mesh, Corridor corridor) {
        var bounds = corridor.eyeSamples();
        for (double y = bounds.minY; y <= bounds.maxY; y++) {
            for (double x = bounds.minX; x <= bounds.maxX; x += .5) {
                for (double z = bounds.minZ; z <= bounds.maxZ; z += .5) {
                    var center = new Vec3(x, y, z);
                    var first = mesh.clip(center, center.subtract(corridor.ray())).orElse(null);
                    var second = mesh.clip(center, center.add(corridor.ray())).orElse(null);
                    if (first != null && second != null && corridor.negative().contains(first.triangleId())
                            && corridor.positive().contains(second.triangleId())
                            && first.normal().dot(second.normal()) <= -.9848) {
                        System.out.printf("P173_COURSE_WALL_GEOMETRY gate=%s eye=%s faces=%d/%d%n",
                                corridor.gate(), center, first.triangleId(), second.triangleId());
                        return;
                    }
                }
            }
        }
        h.fail("Expected original wall faces missing at " + corridor.gate());
    }
}
