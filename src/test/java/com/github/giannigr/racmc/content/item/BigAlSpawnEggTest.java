package com.github.giannigr.racmc.content.item;

import com.github.giannigr.racmc.content.bigal.BigAlSpawnEgg;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.SpawnEggItem;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BigAlSpawnEggTest {
    @Test void itemHasOneVanillaSpawnEggSlotWithoutVanillaSpawnBehavior() throws Exception {
        var egg = RacMcItems.BIG_AL_SPAWN_EGG.get();
        var actor = RacMcEntities.BIG_AL.get();
        assertInstanceOf(BigAlSpawnEgg.class, egg);
        assertNull(SpawnEggItem.byId(actor));
        assertFalse(actor.canSummon());
        assertTrue(actor.canSerialize());
        var tab = BuiltInRegistries.CREATIVE_MODE_TAB.getOrThrow(CreativeModeTabs.SPAWN_EGGS);
        tab.buildContents(new CreativeModeTab.ItemDisplayParameters(
                FeatureFlags.DEFAULT_FLAGS, false,
                HolderLookup.Provider.create(java.util.stream.Stream.empty())));
        assertEquals(1, tab.getDisplayItems().stream().filter(stack -> stack.is(egg)).count());
        assertEquals(1, tab.getSearchTabDisplayItems().stream().filter(stack -> stack.is(egg)).count());
        var assets = Path.of(System.getProperty("racmc.projectDir"), "src/main/resources/assets/racmc");
        try (var model = Files.newBufferedReader(assets.resolve("models/item/big_al_spawn_egg.json"));
             var lang = Files.newBufferedReader(assets.resolve("lang/en_us.json"))) {
            assertEquals("minecraft:item/template_spawn_egg",
                    JsonParser.parseReader(model).getAsJsonObject().get("parent").getAsString());
            assertEquals("Big Al Spawn Egg",
                    JsonParser.parseReader(lang).getAsJsonObject().get(egg.getDescriptionId()).getAsString());
        }
    }
}
