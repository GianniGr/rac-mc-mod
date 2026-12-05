package com.github.giannigr.racmc.presentation.client.render;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;

class Rac1AmmoDropRenderTest {
    @Test
    void catalogAmmoDrawsOneModelWithoutChangingTheStack() {
        for (var stock : Rac1AmmoPolicy.values()) {
            if (!stock.hasAmmo()) {
                var weapons = new ItemStack(stock.weapon().orElseThrow(), 2);
                assertEquals(2, drawnCopies(weapons, 2), stock.name());
                continue;
            }
            var ammo = stock.ammo().orElseThrow();
            for (int count : new int[]{stock.pickupUnits(), 2 * stock.pickupUnits()}) {
                var stack = new ItemStack(ammo, count);
                stack.set(DataComponents.CUSTOM_NAME, Component.literal("Test ammo"));
                var before = stack.copy();
                for (int vanillaCopies = 1; vanillaCopies <= 5; vanillaCopies++) {
                    assertEquals(count == 1 ? vanillaCopies : 1, drawnCopies(stack, vanillaCopies), stock.name());
                }
                assertTrue(ItemStack.matches(before, stack), stock.name());
                assertEquals(5, Rac1AmmoDropRender.modelCopies(stack, 5), "Non-entity renderer");
            }
        }
    }

    @Test
    void otherWorldStacksKeepTheNativeCopyCount() {
        var vanillaAmmo = new ItemStack(Items.ARROW, 64);
        var weapon = Rac1AmmoPolicy.BLASTER.weapon().orElseThrow().getDefaultInstance();
        for (int vanillaCopies = 2; vanillaCopies <= 5; vanillaCopies++) {
            assertEquals(vanillaCopies, drawnCopies(vanillaAmmo, vanillaCopies));
            assertEquals(vanillaCopies, drawnCopies(weapon, vanillaCopies));
        }
        assertEquals(1, drawnCopies(ItemStack.EMPTY, 1));
        assertEquals(1, drawnCopies(Rac1AmmoPolicy.BLASTER.ammo().orElseThrow().getDefaultInstance(), 1));
    }

    @Test
    void nestedAndFailedDrawsDoNotLeakTheWorldCopyOverride() {
        var stack = new ItemStack(Rac1AmmoPolicy.BLASTER.ammo().orElseThrow(), 50);
        var other = stack.copy();
        Rac1AmmoDropRender.drawDroppedStack(stack, () -> {
            assertEquals(5, Rac1AmmoDropRender.modelCopies(other, 5));
            assertEquals(1, drawnCopies(other, 5));
            assertEquals(1, Rac1AmmoDropRender.modelCopies(stack, 5));
            assertEquals(5, Rac1AmmoDropRender.modelCopies(stack, 5));
        });
        assertThrows(IllegalStateException.class, () -> Rac1AmmoDropRender.drawDroppedStack(stack, () -> {
            throw new IllegalStateException("Draw failed");
        }));
        assertEquals(5, Rac1AmmoDropRender.modelCopies(stack, 5));
    }

    @Test
    void droppedItemHookIsRegisteredOnlyOnTheClient() throws Exception {
        var root = Path.of(System.getProperty("racmc.projectDir"));
        var configName = "racmc.ammo-drop-render.mixins.json";
        var metadata = Path.of(System.getProperty("racmc.buildDir"), "generated/sources/modMetadata/META-INF/neoforge.mods.toml");
        assertEquals(1, Files.readAllLines(metadata).stream()
                .filter(line -> line.equals("config=\"" + configName + "\"")).count());
        var config = JsonParser.parseString(Files.readString(root.resolve("src/main/resources").resolve(configName)))
                .getAsJsonObject();
        assertFalse(config.has("mixins"));
        assertFalse(config.has("server"));
        assertEquals(1, config.getAsJsonArray("client").size());
        assertEquals("AmmoItemEntityRendererMixin", config.getAsJsonArray("client").get(0).getAsString());
        assertTrue(config.get("required").getAsBoolean());
        assertEquals(1, config.getAsJsonObject("injectors").get("defaultRequire").getAsInt());
    }

    private static int drawnCopies(ItemStack stack, int vanillaCopies) {
        int[] copies = {-1};
        Rac1AmmoDropRender.drawDroppedStack(stack, () -> copies[0] = Rac1AmmoDropRender.modelCopies(stack, vanillaCopies));
        return copies[0];
    }
}
