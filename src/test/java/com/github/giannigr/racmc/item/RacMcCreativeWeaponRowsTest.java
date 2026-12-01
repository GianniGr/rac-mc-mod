package com.github.giannigr.racmc.item;

import com.github.giannigr.racmc.item.weapon.Rac1AmmoPolicy;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.neoforged.neoforge.registries.DeferredItem;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RacMcCreativeWeaponRowsTest {
    @Test void actualRegisteredWeaponAmmoPairsAppearOnceInOrder() {
        var rows = RacMcCreativeTabs.weaponRows();
        assertEquals(List.of("racmc:blaster", "racmc:blaster_ammo", "racmc:bomb_glove", "racmc:bomb_glove_ammo",
                        "racmc:pyrocitor", "racmc:pyrocitor_ammo",
                        "racmc:tesla_claw", "racmc:tesla_claw_ammo"),
                rows.stream().map(DeferredItem::getId).map(Object::toString).toList());
        assertSame(RacMcItems.BOMB_GLOVE, rows.get(2));
        assertSame(RacMcItems.BOMB_GLOVE_AMMO, rows.get(3));
        assertSame(RacMcItems.PYROCITOR, rows.get(4));
        assertSame(RacMcItems.PYROCITOR_AMMO, rows.get(5));
        assertSame(RacMcItems.TESLA_CLAW, rows.get(6));
        assertSame(RacMcItems.TESLA_CLAW_AMMO, rows.get(7));
        assertEquals(Rac1AmmoPolicy.PYROCITOR.weaponId(),RacMcItems.PYROCITOR.getId());
        assertEquals(Rac1AmmoPolicy.PYROCITOR.ammoId(),RacMcItems.PYROCITOR_AMMO.getId());
        assertEquals(Rac1AmmoPolicy.TESLA_CLAW.weaponId(),RacMcItems.TESLA_CLAW.getId());
        assertEquals(Rac1AmmoPolicy.TESLA_CLAW.ammoId(),RacMcItems.TESLA_CLAW_AMMO.getId());
        assertEquals(rows.size(), rows.stream().map(DeferredItem::getId).distinct().count());
    }

    @Test void theNewCreativeWeaponAndAmmoPairsHaveUtf8Names() throws Exception {
        var path=Path.of(System.getProperty("racmc.projectDir"),"src/main/resources/assets/racmc/lang/en_us.json");
        try (var reader=Files.newBufferedReader(path,java.nio.charset.StandardCharsets.UTF_8)) {
            var lang=JsonParser.parseReader(reader).getAsJsonObject();
            assertEquals("Pyrocitor",lang.get("item.racmc.pyrocitor").getAsString());
            assertEquals("Pyrocitor Ammo",lang.get("item.racmc.pyrocitor_ammo").getAsString());
            assertEquals("Tesla Claw",lang.get("item.racmc.tesla_claw").getAsString());
            assertEquals("Tesla Claw Ammo",lang.get("item.racmc.tesla_claw_ammo").getAsString());
        }
    }
}
