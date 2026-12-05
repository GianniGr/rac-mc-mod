package com.github.giannigr.racmc.games.rac1.iso;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.levels.rac1.rilgar.RilgarCollisionProfile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReferenceCollisionLoadingTest {
    @TempDir Path root;

    @Test
    void launchAndReconnectRejectASelectedNoncanonicalDiscRatherThanFallingBack() throws Exception {
        var disc = SyntheticDisc.create(Rac1DiscRevision.PAL_V2_00, "SCES_509.16", SyntheticIso.elf(4096));
        var image = Files.write(root.resolve("synthetic.iso"), disc.image());
        try (var media = new Rac1MediaManager(disc.validator(), root.resolve("media.properties"))) {
            media.verifyTemporarily(image).get(20, TimeUnit.SECONDS);
            assertTrue(media.isReady());
            var opens = new AtomicInteger();
            NovalisCollisionMedia.Source source = () -> {
                opens.incrementAndGet();
                return media.leaseCurrent();
            };
            try (var storage = LevelStorageSource.createDefault(root).validateAndCreateAccess("reference")) {
                var failed = assertThrows(IllegalStateException.class,
                        () -> NovalisCollisionWorld.integratedLaunch(storage, true, source));
                assertEquals("Novalis collision startup refused: Verified local collision could not be prepared",
                        failed.getMessage());
                assertEquals(1, opens.get());
            }
            List<OriginalCollisionProfile> profiles = List.of(NovalisExteriorProfile.LEGACY,
                    AridiaLevel.ORIGINAL_COLLISION, KerwanLevel.BAKED_COLLISION, RilgarCollisionProfile.ORIGINAL);
            for (var profile : profiles) {
                var identity = new NovalisCollisionIdentity(profile.version(), profile.digests().iterator().next());
                var failed = assertThrows(IOException.class,
                        () -> NovalisCollisionMedia.loadMatching(source, Map.of(profile.level(), identity)));
                assertEquals("Unsupported verified RaC1 media identity", failed.getMessage());
            }
            assertEquals(1 + profiles.size(), opens.get());
        }
    }
}
