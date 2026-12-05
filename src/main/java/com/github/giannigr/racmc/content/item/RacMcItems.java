package com.github.giannigr.racmc.content.item;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.Rac1CrateDefinition;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.bigal.BigAlSpawnEgg;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.content.helga.HelgaSpawnEgg;
import com.github.giannigr.racmc.gameplay.hoverboard.HoverboardItem;
import com.github.giannigr.racmc.gameplay.weapons.decoy.DecoyGloveItem;
import com.github.giannigr.racmc.gameplay.weapons.doom.GloveOfDoomItem;
import com.github.giannigr.racmc.gameplay.weapons.drone.DroneDeviceItem;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveItem;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveStock;
import com.github.giannigr.racmc.gameplay.weapons.morph.MorphORayItem;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoItem;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonItem;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonMagazine;
import com.github.giannigr.racmc.gameplay.weapons.taunter.TaunterItem;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombGunItem;
import com.github.giannigr.racmc.gameplay.weapons.walloper.WalloperItem;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcSite;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcSpawnEgg;
import com.github.giannigr.racmc.content.shifty.ShiftyPlacementItem;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotItem;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The items of the mod.
 *
 * <p>The Blaster of the game is the first item of the mod. It is registered here and given to
 * the event bus of the mod in the constructor of {@link com.github.giannigr.racmc.RacMcMod}.
 *
 * <p>The crates of the game are blocks of the mod, so every crate of the table of
 * {@link Rac1Crates} gets an item of its own here. The item places the block of the crate.
 */
public final class RacMcItems {

    /** The items of the mod, registered under the identifier of the mod. */
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(RacMcConstants.MOD_ID);
    private static final DeferredRegister<DataComponentType<?>> SUCK_COMPONENTS =
            DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, RacMcConstants.MOD_ID);
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<SuckCannonMagazine>> SUCK_CANNON_MAGAZINE =
            SUCK_COMPONENTS.register("suck_cannon_magazine", () -> DataComponentType.<SuckCannonMagazine>builder()
                    .persistent(SuckCannonMagazine.CODEC).networkSynchronized(SuckCannonMagazine.STREAM_CODEC).build());

    /**
     * The Blaster of the game.
     *
     * <p>The weapon holds one round at a time, so a stack of it holds a single weapon.
     */
    public static final DeferredItem<BlasterItem> BLASTER =
            ITEMS.registerItem("blaster", BlasterItem::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> BLASTER_AMMO =
            ITEMS.registerItem("blaster_ammo", Item::new, new Item.Properties().stacksTo(64));

    /** P38 loot contract: ordinary count-one stack, no required custom components. */
    public static final DeferredItem<Rac1PdaItem> PDA =
            ITEMS.registerItem("pda", Rac1PdaItem::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<BombGloveItem> BOMB_GLOVE =
            ITEMS.registerItem("bomb_glove", BombGloveItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredItem<Item> BOMB_GLOVE_AMMO =
            ITEMS.registerItem("bomb_glove_ammo", Item::new, new Item.Properties().stacksTo(64));

    public static final DeferredItem<DevastatorItem> DEVASTATOR =
            ITEMS.registerItem("devastator", DevastatorItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredItem<Item> DEVASTATOR_AMMO =
            ITEMS.registerItem("devastator_ammo", Item::new, new Item.Properties().stacksTo(64));

    public static final DeferredItem<PyrocitorItem> PYROCITOR =
            ITEMS.registerItem("pyrocitor", PyrocitorItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredItem<Item> PYROCITOR_AMMO =
            ITEMS.registerItem("pyrocitor_ammo", Item::new, new Item.Properties().stacksTo(64));

    public static final DeferredItem<Item> TESLA_CLAW_AMMO =
            ITEMS.registerItem("tesla_claw_ammo", Item::new, new Item.Properties().stacksTo(64));
    public static final DeferredItem<TeslaClawItem> TESLA_CLAW =
            ITEMS.registerItem("tesla_claw", props -> new TeslaClawItem(props, TESLA_CLAW_AMMO),
                    new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> MINE_GLOVE_AMMO =
            ITEMS.registerItem(MineGloveStock.AMMO, Item::new, new Item.Properties().stacksTo(64));
    public static final DeferredItem<MineGloveItem> MINE_GLOVE =
            ITEMS.registerItem(MineGloveStock.WEAPON, props -> new MineGloveItem(props, MINE_GLOVE_AMMO,
                    RacMcEntities.MINE_GLOVE_MINE), new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> GLOVE_OF_DOOM_AMMO =
            ITEMS.registerItem("glove_of_doom_ammo", Item::new, new Item.Properties().stacksTo(64));
    public static final DeferredItem<GloveOfDoomItem> GLOVE_OF_DOOM =
            ITEMS.registerItem("glove_of_doom", properties -> new GloveOfDoomItem(properties, GLOVE_OF_DOOM_AMMO,
                    RacMcEntities.DOOM_CANISTER, RacMcEntities.DOOM_BOT), new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> DECOY_GLOVE_AMMO =
            ITEMS.registerItem("decoy_glove_ammo", Item::new, new Item.Properties().stacksTo(64));
    public static final DeferredItem<DecoyGloveItem> DECOY_GLOVE =
            ITEMS.registerItem("decoy_glove", properties -> new DecoyGloveItem(properties,
                    DECOY_GLOVE_AMMO, RacMcEntities.DECOY), new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> DRONE_DEVICE_AMMO =
            ITEMS.registerItem("drone_device_ammo", Item::new, new Item.Properties().stacksTo(64));
    public static final DeferredItem<DroneDeviceItem> DRONE_DEVICE =
            ITEMS.registerItem("drone_device", props -> new DroneDeviceItem(props, DRONE_DEVICE_AMMO, RacMcEntities.DRONE),
                    new Item.Properties().stacksTo(1));

    public static final DeferredItem<SuckCannonItem> SUCK_CANNON =
            ITEMS.registerItem("suck_cannon", properties ->
                    new SuckCannonItem(properties, SUCK_CANNON_MAGAZINE, RacMcEntities.SUCK_CANNON_SHOT),
                    new Item.Properties());

    public static final DeferredItem<Item> VISIBOMB_AMMO =
            ITEMS.registerItem("visibomb_ammo", Item::new, new Item.Properties().stacksTo(64));
    public static final DeferredItem<VisibombGunItem> VISIBOMB_GUN =
            ITEMS.registerItem("visibomb_gun", props -> new VisibombGunItem(props, VISIBOMB_AMMO,
                    RacMcEntities.VISIBOMB_MISSILE), new Item.Properties().stacksTo(1));

    public static final DeferredItem<Item> RYNO_AMMO =
            ITEMS.registerItem("ryno_ammo", Item::new, new Item.Properties().stacksTo(64));
    public static final DeferredItem<RynoItem> RYNO =
            ITEMS.registerItem("ryno", props -> new RynoItem(props, RYNO_AMMO, RacMcEntities.RYNO_MISSILE),
                    new Item.Properties().stacksTo(1));

    public static final DeferredItem<WalloperItem> WALLOPER =
            ITEMS.registerItem("walloper", WalloperItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredItem<TaunterItem> TAUNTER =
            ITEMS.registerItem("taunter", TaunterItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredItem<MorphORayItem> MORPH_O_RAY =
            ITEMS.registerItem("morph_o_ray", MorphORayItem::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<BigAlSpawnEgg> BIG_AL_SPAWN_EGG =
            ITEMS.registerItem("big_al_spawn_egg", BigAlSpawnEgg::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<HelgaSpawnEgg> HELGA_SPAWN_EGG =
            ITEMS.registerItem("helga_spawn_egg", HelgaSpawnEgg::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<NovalisNpcSpawnEgg> PLUMBER_SPAWN_EGG =
            ITEMS.registerItem("plumber_spawn_egg", props -> new NovalisNpcSpawnEgg(props, NovalisNpcSite.PLUMBER),
                    new Item.Properties().stacksTo(1));
    public static final DeferredItem<NovalisNpcSpawnEgg> CHAIRMAN_SPAWN_EGG =
            ITEMS.registerItem("chairman_spawn_egg", props -> new NovalisNpcSpawnEgg(props, NovalisNpcSite.CHAIRMAN),
                    new Item.Properties().stacksTo(1));

    public static final DeferredItem<Rac1WrenchItem> OMNIWRENCH =
            ITEMS.registerItem("omniwrench", Rac1WrenchItem::new, new Item.Properties());
    public static final DeferredItem<Rac1ClankItem> CLANK =
            ITEMS.registerItem("clank", Rac1ClankItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredItem<Item> BOLT_GRABBER =
            ITEMS.registerItem("bolt_grabber", Rac1BeltTestItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredItem<Rac1ClankPackItem> CLANK_HELI_PACK =
            ITEMS.registerItem("clank_heli_pack", properties -> new Rac1ClankPackItem(properties,
                    com.github.giannigr.racmc.gameplay.clank.Rac1ClankEquipment.Module.HELI));
    public static final DeferredItem<Rac1ClankPackItem> CLANK_THRUSTER_PACK =
            ITEMS.registerItem("clank_thruster_pack", properties -> new Rac1ClankPackItem(properties,
                    com.github.giannigr.racmc.gameplay.clank.Rac1ClankEquipment.Module.THRUSTER));
    public static final DeferredItem<SwingshotItem> SWINGSHOT =
            ITEMS.registerItem("swingshot", SwingshotItem::new, new Item.Properties().stacksTo(1));
    public static final DeferredItem<HoverboardItem> HOVERBOARD =
            ITEMS.registerItem("hoverboard", HoverboardItem::new, new Item.Properties().stacksTo(1));

    /**
     * The picture of the tab of the creative mode of the mod.
     *
     * <p>The game draws the sign of a tab as an item, so the picture of the mod is an item of its
     * own. The item is a sign and nothing else: it is in no list of the creative mode and it has
     * no use in a world. Its picture is the picture the owner of the project gave for the tab.
     */
    public static final DeferredItem<Item> TAB_ICON =
            ITEMS.registerItem("tab_icon", Item::new, new Item.Properties().stacksTo(1));
    /** Creative cosmetics only: no redemption, pickup or minting path. */
    public static final Map<String, DeferredItem<Item>> BOLTS = new LinkedHashMap<>();

    static {
        for (var bolt : com.github.giannigr.racmc.games.rac1.asset.Rac1Bolts.definitions()) {
            BOLTS.put(bolt.key(), ITEMS.registerItem(bolt.key(), Item::new, new Item.Properties()));
        }
    }

    public static final DeferredItem<BlockItem> VENDOR =
            ITEMS.registerSimpleBlockItem("gadgetron_vendor", RacMcBlocks.VENDOR);

    public static final DeferredItem<ShiftyPlacementItem> SHIFTY_SALESMAN_PLACEMENT =
            ITEMS.registerItem("shifty_salesman_placement", ShiftyPlacementItem::new, new Item.Properties().stacksTo(1));

    public static final DeferredItem<BlockItem> GOLD_BOLT =
            ITEMS.registerSimpleBlockItem("gold_bolt", RacMcBlocks.GOLD_BOLT);

    public static final DeferredItem<BlockItem> SWINGSHOT_PULL_TARGET =
            ITEMS.registerSimpleBlockItem("swingshot_pull_target", RacMcBlocks.SWINGSHOT_PULL_TARGET);
    public static final DeferredItem<BlockItem> SWINGSHOT_SWING_TARGET =
            ITEMS.registerSimpleBlockItem("swingshot_swing_target", RacMcBlocks.SWINGSHOT_SWING_TARGET);

    /** The items of the crates of the game, by the key of the crate. */
    private static final Map<String, DeferredItem<BlockItem>> CRATES = new LinkedHashMap<>();

    static {
        // Every crate of the game is an item of the mod, so that it can be placed and so that
        // it is in the tab of the creative mode of the mod.
        for (Rac1CrateDefinition definition : Rac1Crates.definitions()) {
            CRATES.put(definition.key(), ITEMS.registerSimpleBlockItem(definition.key(),
                    () -> RacMcBlocks.crate(definition).get()));
        }
    }

    private RacMcItems() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * The items of the crates of the game, by the key of the crate.
     *
     * @return the items of the crates, in the order of the table of the crates
     */
    public static Map<String, DeferredItem<BlockItem>> crates() {
        return Collections.unmodifiableMap(CRATES);
    }

    /**
     * Registers the items of the mod.
     *
     * @param modEventBus the event bus of the mod
     */
    public static void register(IEventBus modEventBus) {
        SUCK_COMPONENTS.register(modEventBus);
        ITEMS.register(modEventBus);
        Rac1ClankItem.register(modEventBus);
    }
}
