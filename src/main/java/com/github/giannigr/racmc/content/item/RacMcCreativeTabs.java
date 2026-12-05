package com.github.giannigr.racmc.content.item;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1CrateDefinition;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.gameplay.rescue.Rac1PodRegistration;
import com.github.giannigr.racmc.gameplay.ship.Rac1Ships;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The tab of the creative mode of the mod.
 *
 * <p>The items of the mod have a tab of their own, so that they are easy to find in the lists of
 * the creative mode. The tab is named after the mod and shows the Blaster as its sign: the sign is
 * the Blaster itself, drawn by the renderer of the Blaster, so that no new picture is needed.
 *
 * <p>The tab holds the items of the mod. The Blaster is the first of them; every item that the
 * mod gets later is added to the same tab.
 *
 * <p>The registration of the tab holds no types of the client, so that a dedicated server can
 * start with it.
 */
public final class RacMcCreativeTabs {

    /** The key of the name of the tab in the language file. */
    public static final String TITLE_KEY = "itemGroup.racmc";

    /** The name of the tab in the registry of the game. */
    public static final String TAB_NAME = "racmc";

    /** The tabs of the creative mode of the mod, registered under the identifier of the mod. */
    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, RacMcConstants.MOD_ID);

    static List<DeferredItem<?>> weaponRows() {
        return List.of(RacMcItems.BLASTER, RacMcItems.BOMB_GLOVE, RacMcItems.DEVASTATOR,
                RacMcItems.PYROCITOR, RacMcItems.TESLA_CLAW, RacMcItems.MINE_GLOVE, RacMcItems.GLOVE_OF_DOOM,
                RacMcItems.DECOY_GLOVE, RacMcItems.DRONE_DEVICE, RacMcItems.SUCK_CANNON, RacMcItems.VISIBOMB_GUN,
                RacMcItems.RYNO, RacMcItems.WALLOPER, RacMcItems.TAUNTER, RacMcItems.MORPH_O_RAY);
    }

    static List<DeferredItem<?>> ammoRows() {
        return List.of(RacMcItems.BLASTER_AMMO, RacMcItems.BOMB_GLOVE_AMMO, RacMcItems.DEVASTATOR_AMMO,
                RacMcItems.PYROCITOR_AMMO, RacMcItems.TESLA_CLAW_AMMO, RacMcItems.MINE_GLOVE_AMMO,
                RacMcItems.GLOVE_OF_DOOM_AMMO, RacMcItems.DECOY_GLOVE_AMMO, RacMcItems.DRONE_DEVICE_AMMO,
                RacMcItems.VISIBOMB_AMMO, RacMcItems.RYNO_AMMO);
    }

    /**
     * The tab of the mod.
     *
     * <p>The sign of the tab is the picture of the mod. The picture is drawn as an item, because
     * the game draws the sign of a tab as an item; the item is a sign and nothing else.
     *
     * <p>The tab holds the items of the mod: the Blaster and the crates of the game.
     */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> RACMC =
            TABS.register(TAB_NAME, () -> CreativeModeTab.builder()
                    .title(Component.translatable(TITLE_KEY))
                    .icon(() -> new ItemStack(RacMcItems.TAB_ICON.get()))
                    .displayItems((parameters, output) -> {
                         weaponRows().forEach(item -> output.accept(item.get()));
                         for (var family : Rac1GoldWeapon.values()) {
                             output.accept(Rac1GoldWeaponVariants.creativeStack(family));
                         }
                         ammoRows().forEach(item -> output.accept(item.get()));
                        output.accept(RacMcItems.PDA.get());
                        output.accept(RacMcItems.VENDOR.get());
                        output.accept(RacMcItems.SHIFTY_SALESMAN_PLACEMENT.get());
                        output.accept(RacMcItems.GOLD_BOLT.get());
                        RacMcItems.BOLTS.values().forEach(item -> output.accept(item.get()));
                        output.accept(RacMcItems.OMNIWRENCH.get());
                        output.accept(RacMcItems.CLANK_HELI_PACK.get());
                        output.accept(RacMcItems.CLANK_THRUSTER_PACK.get());
                        output.accept(RacMcItems.SWINGSHOT.get());
                        output.accept(RacMcItems.BOLT_GRABBER.get());
                        output.accept(Rac1PodRegistration.DECORATIVE.get());
                        output.accept(Rac1Ships.PLACEMENT_ITEM.get());
                        output.accept(RacMcItems.HOVERBOARD.get());
                        // Every crate of the game is in the tab, in the order of the table of
                        // the crates.
                        for (Rac1CrateDefinition definition : Rac1Crates.definitions()) {
                            output.accept(RacMcBlocks.crate(definition).get().asItem());
                        }
                        output.accept(RacMcItems.SWINGSHOT_PULL_TARGET.get());
                        output.accept(RacMcItems.SWINGSHOT_SWING_TARGET.get());
                        output.accept(RacMcItems.BIG_AL_SPAWN_EGG.get());
                        output.accept(RacMcItems.HELGA_SPAWN_EGG.get());
                        output.accept(RacMcItems.PLUMBER_SPAWN_EGG.get());
                        output.accept(RacMcItems.CHAIRMAN_SPAWN_EGG.get());
                    })
                    .build());

    private RacMcCreativeTabs() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Registers the tabs of the creative mode of the mod.
     *
     * @param modEventBus the event bus of the mod
     */
    public static void register(IEventBus modEventBus) {
        TABS.register(modEventBus);
        modEventBus.addListener(RacMcCreativeTabs::addSpawnEggs);
    }

    private static void addSpawnEggs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CreativeModeTabs.SPAWN_EGGS)) {
            event.accept(RacMcItems.SHIFTY_SALESMAN_PLACEMENT.get());
            event.accept(RacMcItems.HELGA_SPAWN_EGG.get());
            event.accept(RacMcItems.PLUMBER_SPAWN_EGG.get());
            event.accept(RacMcItems.CHAIRMAN_SPAWN_EGG.get());
        }
    }
}
