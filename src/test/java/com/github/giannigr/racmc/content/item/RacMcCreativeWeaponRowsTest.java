package com.github.giannigr.racmc.content.item;

import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredItem;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RacMcCreativeWeaponRowsTest {
    private static final List<String> WEAPONS = List.of("blaster", "bomb_glove", "devastator",
            "pyrocitor", "tesla_claw", "mine_glove", "glove_of_doom", "decoy_glove", "drone_device",
            "suck_cannon", "visibomb_gun", "ryno", "walloper", "taunter", "morph_o_ray");
    private static final List<String> AMMO = List.of("blaster_ammo", "bomb_glove_ammo", "devastator_ammo",
            "pyrocitor_ammo", "tesla_claw_ammo", "mine_glove_ammo", "glove_of_doom_ammo", "decoy_glove_ammo",
            "drone_device_ammo", "visibomb_ammo", "ryno_ammo");

    @Test void allDedicatedAmmoPoliciesResolveTheCreativeHandlesInOrder() {
        var catalogAmmo = Arrays.stream(Rac1AmmoPolicy.values()).filter(Rac1AmmoPolicy::hasAmmo).toList();
        assertEquals(catalogAmmo.stream().map(Rac1AmmoPolicy::ammoId).toList(),
                RacMcCreativeTabs.ammoRows().stream().map(DeferredItem::getId).toList());
        assertEquals(catalogAmmo.stream().map(stock -> stock.ammo().orElseThrow()).toList(),
                RacMcCreativeTabs.ammoRows().stream().map(DeferredItem::get).toList());
    }

    @Test void producerProjectileAndCompanionTypesAreRegisteredWithNativeTracking() {
        var types = List.of(RacMcEntities.MINE_GLOVE_MINE, RacMcEntities.DOOM_CANISTER, RacMcEntities.DOOM_BOT,
                RacMcEntities.DECOY, RacMcEntities.DRONE, RacMcEntities.SUCK_CANNON_SHOT,
                RacMcEntities.VISIBOMB_MISSILE, RacMcEntities.RYNO_MISSILE, RacMcEntities.MORPH_O_RAY_CHICKEN);
        var names = List.of("mine_glove_mine", "doom_canister", "doom_bot", "decoy", "drone", "suck_cannon_shot",
                "visibomb_missile", "ryno_missile", "morph_o_ray_chicken");
        for (int i = 0; i < names.size(); i++) {
            var id = ResourceLocation.fromNamespaceAndPath("racmc", names.get(i));
            var type = types.get(i).get();
            assertSame(type, BuiltInRegistries.ENTITY_TYPE.get(id), id.toString());
            assertTrue(type.clientTrackingRange() > 0, id.toString());
        }
        assertSame(RacMcItems.SUCK_CANNON_MAGAZINE.get(), BuiltInRegistries.DATA_COMPONENT_TYPE.get(
                ResourceLocation.fromNamespaceAndPath("racmc", "suck_cannon_magazine")));
    }

    @Test void theNewCreativeWeaponAndAmmoPairsHaveUtf8Names() throws Exception {
        var path=Path.of(System.getProperty("racmc.projectDir"),"src/main/resources/assets/racmc/lang/en_us.json");
        try (var reader=Files.newBufferedReader(path,java.nio.charset.StandardCharsets.UTF_8)) {
            var lang=JsonParser.parseReader(reader).getAsJsonObject();
            for (String id : Stream.concat(WEAPONS.stream(), AMMO.stream()).toList()) {
                assertFalse(lang.get("item.racmc." + id).getAsString().isBlank(), id);
                assertTrue(Files.isRegularFile(path.getParent().resolve("../models/item/" + id + ".json")), id);
            }
            assertEquals("Pyrocitor",lang.get("item.racmc.pyrocitor").getAsString());
            assertEquals("Pyrocitor Ammo",lang.get("item.racmc.pyrocitor_ammo").getAsString());
            assertEquals("Tesla Claw",lang.get("item.racmc.tesla_claw").getAsString());
            assertEquals("Tesla Claw Ammo",lang.get("item.racmc.tesla_claw_ammo").getAsString());
        }
    }

    @Test void creativeDisplayAndSearchKeepNormalAndGoldWeaponsInSeparateGroups() {
        var tab = RacMcCreativeTabs.RACMC.get();
        tab.buildContents(new CreativeModeTab.ItemDisplayParameters(
                FeatureFlags.DEFAULT_FLAGS, false, HolderLookup.Provider.create(Stream.empty())));

        var expected = new ArrayList<>(WEAPONS);
        for (var family : Rac1GoldWeapon.values()) expected.add(family.id());
        expected.addAll(AMMO);
        expected.addAll(List.of("pda", "gadgetron_vendor", "shifty_salesman_placement", "gold_bolt"));
        expected.addAll(RacMcItems.BOLTS.keySet());
        expected.addAll(List.of("omniwrench", "clank_heli_pack", "clank_thruster_pack", "swingshot", "bolt_grabber",
                 "decorative_crashed_pod", "travel_ship_fixture", "hoverboard"));
        expected.addAll(RacMcItems.crates().keySet());
        expected.addAll(List.of("swingshot_pull_target", "swingshot_swing_target", "big_al_spawn_egg", "helga_spawn_egg",
                "plumber_spawn_egg", "chairman_spawn_egg"));
        var ids = expected.stream().map(id -> "racmc:" + id).toList();
        var display = List.copyOf(tab.getDisplayItems());
        assertEquals(ids, display.stream().map(stack ->
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()).toList());
        var gold = display.stream().filter(Rac1GoldWeaponVariants::isCreativeGold).toList();
        assertEquals(List.of(Rac1GoldWeapon.values()),
                gold.stream().map(Rac1GoldWeaponVariants::family).toList());
        assertEquals(gold, display.subList(WEAPONS.size(), WEAPONS.size() + gold.size()));
        for (var stack : gold) {
            var name = assertInstanceOf(TranslatableContents.class, stack.getHoverName().getContents());
            assertEquals("item.racmc.gold_weapon", name.getKey());
            var base = new ItemStack(stack.getItem());
            assertFalse(ItemStack.isSameItemSameComponents(base, stack));
        }
        var searchable = tab.getSearchTabDisplayItems();
        assertEquals(ids.size(), searchable.size());
        assertTrue(display.stream().allMatch(item -> searchable.stream()
                .anyMatch(result -> ItemStack.isSameItemSameComponents(item, result))));
        assertEquals(1, new ItemStack(RacMcItems.HOVERBOARD.get()).getMaxStackSize());
    }
}
