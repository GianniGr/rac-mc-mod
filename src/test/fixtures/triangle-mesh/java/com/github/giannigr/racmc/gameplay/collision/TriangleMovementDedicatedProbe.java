package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.RacMcConstants;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.server.dedicated.DedicatedServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Entry point for the same production-hook cases on a disposable dedicated server. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class TriangleMovementDedicatedProbe {
    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) throws Exception {
        if (!Boolean.getBoolean("racmc.triangleMovementDedicatedProbe")
                || !(event.getServer() instanceof DedicatedServer server) || server.getTickCount() != 10) {
            return;
        }
        Path pass = Path.of("triangle-movement-dedicated-passed.txt");
        if (Files.exists(pass)) {
            throw new AssertionError("Run the triangle movement probe in a fresh dedicated runtime");
        }
        var level = server.overworld();
        TriangleMovementGameTests.run(level, level.getSharedSpawnPos().atY(180));
        Files.writeString(pass, "P138 TRIANGLE MOVEMENT DEDICATED PASS\n");
        System.out.println("P138 TRIANGLE MOVEMENT DEDICATED PASS");
        server.halt(false);
    }
}
