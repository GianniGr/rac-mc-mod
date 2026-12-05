package com.github.giannigr.racmc.games.rac1.asset.drone;

import com.github.giannigr.racmc.games.rac1.asset.hud.Rac1HudImporter;
import com.github.giannigr.racmc.presentation.client.drone.DroneFitTest;
import com.github.giannigr.racmc.presentation.client.drone.DroneVoiceTest;
import com.github.giannigr.racmc.games.rac1.disc.Rac1DiscTables;
import com.github.giannigr.racmc.games.rac1.disc.Rac1LevelHeader;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscCatalog;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscRevision;
import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaConfig;
import com.github.giannigr.racmc.games.rac1.wad.WadDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

public class RealDiscDroneTest {
    private static final Pattern ISO_PATH = Pattern.compile("(?i)[a-z]:[\\\\/][^\\r\\n]*?\\.iso\\b");

    @Test void ntsc() { check("RACMC_DRONE_NTSC_PROPERTIES", false); }
    @Test void pal() { check("RACMC_DRONE_PAL_POINTER", true); }

    private static void check(String variable, boolean pal) {
        String selection = System.getenv(variable);
        assumeTrue(selection != null && !selection.isBlank(), "Private Drone Device disc pointer not supplied");
        try (var checked = new Rac1DiscValidator().inspect(readPointer(Path.of(selection), pal))) {
            assertTrue(checked.isSupported(), "Full retail validation");
            var image = checked.image();
            assertEquals(pal ? Rac1DiscRevision.PAL_V2_00 : Rac1DiscRevision.NTSC_U_V1_00, image.revision());
            byte[] boot = image.readFile(pal ? "SCES_509.16" : "SCUS_971.99", 8 * 1024 * 1024);
            var price = view(Rac1HudImporter.elfRange(boot, (pal ? 0x1e02b0 : 0x1dffb0) + 24 * 24, 24));
            assertEquals(7500, price.getInt(0));
            assertEquals(5000, price.getInt(4));
            assertEquals(40, price.getShort(8));
            assertEquals(100, price.getShort(10));
            assertEquals(1, price.getShort(12));
            assertEquals(10, price.getShort(14));
            assertEquals(3, price.getShort(18));
            assertEquals(24, view(Rac1HudImporter.elfRange(boot, (pal ? 0x1e0098 : 0x1dfd98) + 12 * 4, 4)).getInt());
            var tables = Rac1DiscTables.read(image);
            var header = Rac1LevelHeader.read(image, tables.levelSector(1));
            long base = header.dataSector() * 2048L;
            var container = view(image.readBytes(base, 8));
            int size = container.getInt(4);
            assertTrue(size > 0 && size <= 4 * 1024 * 1024);
            byte[] overlay = image.readBytes(base + container.getInt(0), size);
            if (WadDecoder.isWad(overlay)) overlay = WadDecoder.decode(overlay, -1);
            int delta = pal ? 0x280 : 0;
            var item = view(Rac1HudImporter.overlayRange(overlay, (pal ? 0x179fc0 : 0x179f40) + 24 * 0x4c, 0x4c));
            var ammo = view(Rac1HudImporter.overlayRange(overlay, 0x1c9480 + delta + 24 * 0x40, 36));
            assertEquals(20034, item.getShort(0));
            assertEquals(DroneArt.HELD_CLASS, item.getInt(0x10));
            assertEquals(DroneArt.ICON, Short.toUnsignedInt(item.getShort(0x38)));
            assertEquals(DroneArt.AMMO_CLASS, item.getShort(0x3a));
            assertEquals(DroneArt.AMMO_CLASS, ammo.getInt(32));
            var profile = Rac1DiscCatalog.supported().profiles().stream()
                    .filter(disc -> disc.revision() == image.revision()).findFirst().orElseThrow();
            var art = DroneArt.readVerified(image, profile.imageSha1());
            assertEquals(DroneArt.AMMO_CLASS, art.ammo().classNumber());
            assertEquals(DroneArt.DRONE_CLASS, art.drone().classNumber());
            assertEquals(40, art.trail().id());
            assertEquals(0, art.spark().id());
            assertEquals(1, art.puff().id());
            assertTrue(art.spark().texture().width() > 0 && art.puff().texture().width() > 0);
            assertEquals(4, art.icons().size());
            assertSame(art.icons().get(3), art.activeIcon());
            byte[] emblem = art.activeIcon().pixels();
            int transparent = 0, partial = 0;
            for (int i = 0; i < emblem.length; i += 4) {
                int alpha = Byte.toUnsignedInt(emblem[i]);
                if (alpha == 0) transparent++;
                else if (alpha < 255) partial++;
            }
            assertTrue(transparent > 0 && transparent < 1024 && partial > 0);
            DroneVoiceTest.checkRetail(art.sounds());
            DroneFitTest.checkRetail(art);
        } catch (Exception failure) {
            fail("Verified Drone Device fixture rejected (" + failure.getClass().getSimpleName()
                    + " at " + failure.getStackTrace()[0] + ")");
        }
    }

    public static Path readPointer(Path path, boolean pal) throws Exception {
        if (!pal) {
            var config = Rac1MediaConfig.read(path);
            if (config == null || !config.revision().equals("NTSC-U v1.00")) throw new IllegalStateException();
            return config.path();
        }
        try (var reader = Files.newBufferedReader(path)) {
            String first = reader.readLine();
            if (first == null || first.length() > 4096) throw new IllegalStateException();
            var match = ISO_PATH.matcher(first);
            if (!match.find()) throw new IllegalStateException();
            Path selected = Path.of(match.group());
            if (match.find()) throw new IllegalStateException();
            return selected;
        }
    }

    private static ByteBuffer view(byte[] bytes) {
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

}
