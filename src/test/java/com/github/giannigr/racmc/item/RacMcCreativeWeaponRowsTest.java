package com.github.giannigr.racmc.item;

import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.HolderLookup;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.neoforge.registries.DeferredItem;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RacMcCreativeWeaponRowsTest {
    @Test void actualRegisteredWeaponAmmoPairsAppearOnceInOrder() {
        var rows = RacMcCreativeTabs.weaponRows();
        assertEquals(List.of("racmc:blaster", "racmc:blaster_ammo", "racmc:bomb_glove", "racmc:bomb_glove_ammo",
                        "racmc:devastator", "racmc:devastator_ammo"),
                rows.stream().map(DeferredItem::getId).map(Object::toString).toList());
        assertSame(RacMcItems.BOMB_GLOVE, rows.get(2));
        assertSame(RacMcItems.BOMB_GLOVE_AMMO, rows.get(3));
        assertSame(RacMcItems.DEVASTATOR, rows.get(4));
        assertSame(RacMcItems.DEVASTATOR_AMMO, rows.get(5));
        assertEquals(rows.size(), rows.stream().map(DeferredItem::getId).distinct().count());
    }

    @Test void devastatorAndAmmoAppearInTheModTabAndCreativeSearchWithoutOperatorPermissions() {
        var tab = RacMcCreativeTabs.RACMC.get();
        tab.buildContents(new CreativeModeTab.ItemDisplayParameters(
                FeatureFlags.DEFAULT_FLAGS, false, HolderLookup.Provider.create(Stream.empty())));

        for (var item : List.of(RacMcItems.DEVASTATOR.get(), RacMcItems.DEVASTATOR_AMMO.get())) {
            assertEquals(1, tab.getDisplayItems().stream().filter(stack -> stack.is(item)).count());
            assertEquals(1, tab.getSearchTabDisplayItems().stream().filter(stack -> stack.is(item)).count());
        }
    }
}
