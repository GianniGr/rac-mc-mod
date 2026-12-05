package com.github.giannigr.racmc.games.rac1.asset.novalis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisRoomTerrainGenerator;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NovalisRoomCollisionTest {
    @TempDir Path temp;

    @Test void ntsc() throws Exception {
        verify("RACMC_COLLISION_NTSC_ISO");
    }

    @Test void pal() throws Exception {
        verify("RACMC_COLLISION_PAL_ISO");
    }

    private void verify(String variable) throws Exception {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank());
        try (var media = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("unused"))) {
            media.verifyTemporarily(Path.of(selection)).get(90, TimeUnit.SECONDS);
            try (var lease = media.leaseCurrent()) {
                var room = NovalisRoomCollision.load(lease);
                var floor = room.mesh().clip(new Vec3(6.7, 66, 4.86), new Vec3(6.7, 64, 4.86)).orElseThrow();
                assertEquals(1152, room.mesh().size());
                assertEquals(65.0001165, floor.point().y, 1e-8);
                assertTrue(NovalisRoomTerrainGenerator.ORIGINAL.digests().contains(room.geometrySha256()));
                System.out.printf("%s solid=%d water=%d bounds=%s floor=%s sha=%s%n",
                        lease.revision(), room.mesh().size(), room.waterFaces().size(),
                        room.solidBounds(), floor.point().y, room.geometrySha256());
            }
        }
    }
}
