package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.RacMcConstants;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.server.dedicated.DedicatedServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Same proof on a fresh no-client dedicated runtime, outside the GameTest framework. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class TriangleMeshDedicatedProbe {
    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) throws Exception {
        if (!Boolean.getBoolean("racmc.triangleMeshDedicatedProbe")
                || !(event.getServer() instanceof DedicatedServer server) || server.getTickCount() != 10) {
            return;
        }
        Path pass = Path.of("triangle-mesh-dedicated-passed.txt");
        if (Files.exists(pass)) {
            throw new AssertionError("Run the triangle probe in a fresh dedicated runtime");
        }
        var level = server.overworld();
        var origin = level.getSharedSpawnPos().atY(180);
        TriangleMeshGameTests.ramp(level, origin);
        TriangleMeshGameTests.diagonalAndCeiling(level, origin);
        TriangleMeshGameTests.stackedAndSpawn(level, origin);
        TriangleMeshGameTests.seamAndRays(level, origin);
        Files.writeString(pass, "P137 TRIANGLE MESH DEDICATED PASS\n");
        System.out.println("P137 TRIANGLE MESH DEDICATED PASS");
        server.halt(false);
    }
}
