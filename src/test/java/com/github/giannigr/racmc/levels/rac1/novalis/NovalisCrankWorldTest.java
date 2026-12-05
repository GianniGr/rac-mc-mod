package com.github.giannigr.racmc.levels.rac1.novalis;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NovalisCrankWorldTest {
    @TempDir Path world;

    @Test
    void existingWorldWithoutCrankProofStaysIneligible() throws Exception {
        Path collisionRecord = world.resolve("racmc_novalis_collision");
        Files.writeString(collisionRecord, "unchanged");
        assertFalse(NovalisCrankWorld.eligible(world, false));
        assertFalse(Files.exists(world.resolve("racmc_novalis_cranks")));
        assertEquals("unchanged", Files.readString(collisionRecord));
    }

    @Test
    void newWorldProofSurvivesRestartAndUnknownFormatDoesNotActivate() throws Exception {
        assertTrue(NovalisCrankWorld.eligible(world, true));
        assertTrue(NovalisCrankWorld.eligible(world, false));
        var marker = world.resolve("racmc_novalis_cranks");
        Files.writeString(marker, "unrecognized");
        assertFalse(NovalisCrankWorld.eligible(world, false));
        assertFalse(NovalisCrankWorld.eligible(world, true));
        assertEquals("unrecognized", Files.readString(marker));
    }
}
