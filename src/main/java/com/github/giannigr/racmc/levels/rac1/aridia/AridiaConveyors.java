package com.github.giannigr.racmc.levels.rac1.aridia;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformCarryNetwork;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformMovement;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Class 652/653 connected roller beds have no baked floor at belt height. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class AridiaConveyors {
    private static final double SPEED_PER_TICK = 2.5 / 20;
    private static final double ROLLER_TOP = .3357;
    private static final List<Belt> BELTS = List.of(
            belt(82, 305.75, 98, 310.22, 39, -1, 0),             // rows 567, 579, 568, 580
            belt(169.75, 232, 174.25, 248, 31, 0, 1),           // rows 581, 569–571
            belt(157.75, 250, 162.25, 270, 33, 0, -1),          // rows 572–575, 582
            belt(73.75, 288, 78.25, 304, 44.93988037109375, 0, -1)); // rows 576–578, 583

    private AridiaConveyors() {}

    private static Belt belt(double x0, double y0, double x1, double y1, double z, double dx, double dy) {
        var first = AridiaLevel.sourceToWorld(x0, y0, z + ROLLER_TOP);
        var last = AridiaLevel.sourceToWorld(x1, y1, z + ROLLER_TOP);
        return new Belt(new AABB(first, last), AridiaLevel.sourceToWorldDirection(dx, dy, 0).scale(SPEED_PER_TICK));
    }

    public static List<TriangleMesh.Triangle> supportFaces() {
        return BELTS.stream().flatMap(Belt::faces).toList();
    }

    @SubscribeEvent
    public static void tick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !AridiaLevel.KEY.equals(level.dimension())
                || !level.tickRateManager().runsNormally() || level.players().isEmpty()) return;
        var mesh = LevelTriangleMeshes.get(level).orElse(null);
        if (mesh == null) return;
        for (var player : level.players()) carry(level, mesh, player);
    }

    private static void carry(ServerLevel level, TriangleMesh mesh, ServerPlayer player) {
        if (!player.onGround() || !player.isAlive() || player.isSpectator() || player.isPassenger()
                || player.getAbilities().flying || !(player.connection instanceof PlatformMovement movement)
                || !movement.canCarryOnPlatform()) return;
        for (var belt : BELTS) {
            if (!belt.touches(player.position())) continue;
            var box = player.getBoundingBox();
            var swept = box.expandTowards(belt.step());
            var blocks = NovalisTerrainSupport.loadedBlocks(level, swept);
            if (blocks == null || !blocks.noBlockCollision(player, swept)
                    || !level.getEntities(player, swept, entity -> !entity.isSpectator()).isEmpty()) return;
            var trial = mesh.sweep(box, belt.step());
            if (trial.embedded() || trial.contact().isPresent()) return;
            player.setPos(player.position().add(belt.step()));
            PlatformCarryNetwork.sendSurfaceStep(player, belt.step());
            return;
        }
    }

    private record Belt(AABB plane, Vec3 step) {
        boolean touches(Vec3 feet) {
            return Math.abs(feet.y - plane.minY) < .001 && feet.x >= plane.minX && feet.x <= plane.maxX
                    && feet.z >= plane.minZ && feet.z <= plane.maxZ;
        }

        Stream<TriangleMesh.Triangle> faces() {
            var a = new Vec3(plane.minX, plane.minY, plane.minZ);
            var b = new Vec3(plane.minX, plane.minY, plane.maxZ);
            var c = new Vec3(plane.maxX, plane.minY, plane.maxZ);
            var d = new Vec3(plane.maxX, plane.minY, plane.minZ);
            return Stream.of(new TriangleMesh.Triangle(a, b, c), new TriangleMesh.Triangle(a, c, d));
        }
    }
}
