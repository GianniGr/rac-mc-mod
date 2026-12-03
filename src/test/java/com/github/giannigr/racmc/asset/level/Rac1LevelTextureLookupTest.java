package com.github.giannigr.racmc.asset.level;

import static com.github.giannigr.racmc.asset.level.Rac1ArtLevel.NOVALIS;
import static com.github.giannigr.racmc.asset.level.Rac1LevelArt.TextureTable.MOBY;
import static com.github.giannigr.racmc.asset.level.Rac1LevelArt.TextureTable.TERRAIN;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.github.giannigr.racmc.asset.AssetFormatException;
import com.github.giannigr.racmc.asset.Rac1Texture;
import com.github.giannigr.racmc.asset.level.Rac1LevelArt.TextureKey;
import com.github.giannigr.racmc.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.iso.Rac1MediaManager;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class Rac1LevelTextureLookupTest {
    @TempDir Path temp;

    @Test
    void invalidSelectorsFailBeforeOpeningMedia() {
        assertThrows(IllegalArgumentException.class,
                () -> Rac1LevelTextureLookup.read(null, NOVALIS, null));
        assertThrows(IllegalArgumentException.class,
                () -> Rac1LevelTextureLookup.read(null, NOVALIS, new TextureKey(MOBY, -1)));
        assertThrows(IllegalArgumentException.class,
                () -> Rac1LevelTextureLookup.read(null, NOVALIS, new TextureKey(null, 80)));
    }

    @Test
    void invalidPlacementRowsFailBeforeOpeningMedia() {
        assertThrows(AssetFormatException.class, () -> Rac1MobyPlacement.read(null, NOVALIS, List.of(-1)));
        assertThrows(AssetFormatException.class, () -> Rac1MobyPlacement.read(null, NOVALIS, List.of(983)));
        assertThrows(AssetFormatException.class, () -> Rac1MobyPlacement.read(null, NOVALIS, List.of()));
    }

    @Test
    void verifiedLookupDistinguishesRealLevelConsumersAndChecksLeaseOnCacheHit() throws Exception {
        String path = System.getProperty("racmc.isoImage");
        assumeTrue(path != null, "Supply the owner-local ISO to run the retail lookup proof");
        try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), temp.resolve("unused"))) {
            manager.verifyTemporarily(Path.of(path)).get();
            assertTrue(manager.isReady());
            try (var lease = manager.leaseCurrent()) {
                assertEquals(System.getProperty("racmc.isoExpectedRevision"), lease.revision().name());
                var lookup = Rac1LevelTextureLookup.open(lease, NOVALIS);
                var crateKey = new TextureKey(MOBY, 80);
                var terrainKey = new TextureKey(TERRAIN, 80);
                var crate = lookup.read(NOVALIS, crateKey);
                assertChain(crate, 64, 32, 16, 8);
                assertChain(lookup.read(NOVALIS, terrainKey), 128, 64, 32, 16);
                assertSame(crate, lookup.read(NOVALIS, crateKey));
                assertArrayEquals(crate.getFirst().pixels(),
                        Rac1LevelTextureLookup.read(lease, NOVALIS, crateKey).getFirst().pixels());
                var source = lookup.source();
                var mobyClass = source.coreIndex().mobyClass(500);
                assertEquals(80, Byte.toUnsignedInt(mobyClass.textureSlots()[1]));
                var wallClass = source.coreIndex().mobyClass(729);
                for (int id = 161; id <= 163; id++) {
                    var wallKey = new TextureKey(MOBY, id);
                    var wrongBank = new TextureKey(TERRAIN, id);
                    assertEquals(id, Byte.toUnsignedInt(wallClass.textureSlots()[id - 161]));
                    assertChain(lookup.read(NOVALIS, wallKey), 128, 64, 32, 16);
                    assertThrows(AssetFormatException.class, () -> lookup.read(NOVALIS, wrongBank));
                }
                var materialDecoder = new Rac1LevelTextures(source);
                var terrain = Rac1LevelTerrain.read(source, lease, Rac1LevelImporter.mapping(source),
                        new Rac1LevelLights(source), materialDecoder);
                assertTrue(terrain.stream().filter(fragment -> fragment.id() == 428)
                        .flatMap(fragment -> fragment.mesh().faces().stream())
                        .anyMatch(face -> terrainKey.equals(face.material().texture())));
                assertArrayEquals(materialDecoder.textures().get(terrainKey).getFirst().pixels(),
                        lookup.read(NOVALIS, terrainKey).getFirst().pixels());
                assertThrows(IllegalArgumentException.class, () -> lookup.read(Rac1ArtLevel.KERWAN, crateKey));
                lease.close();
                assertThrows(IOException.class, () -> lookup.read(NOVALIS, crateKey));
            }
        }
    }

    private static void assertChain(List<Rac1Texture> chain, int... sizes) {
        assertArrayEquals(sizes, chain.stream().mapToInt(Rac1Texture::width).toArray());
        assertArrayEquals(sizes, chain.stream().mapToInt(Rac1Texture::height).toArray());
    }
}
