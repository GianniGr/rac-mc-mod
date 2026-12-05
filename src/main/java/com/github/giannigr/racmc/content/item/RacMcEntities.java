package com.github.giannigr.racmc.content.item;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.content.bigal.BigAl;
import com.github.giannigr.racmc.content.helga.Helga;
import com.github.giannigr.racmc.gameplay.weapons.bomb.Rac1Bomb;
import com.github.giannigr.racmc.gameplay.weapons.decoy.Rac1Decoy;
import com.github.giannigr.racmc.gameplay.weapons.devastator.Rac1DevastatorMissile;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomBot;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomCanister;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomRules;
import com.github.giannigr.racmc.gameplay.weapons.drone.DroneEntity;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveMine;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveStock;
import com.github.giannigr.racmc.gameplay.weapons.morph.MorphORayChicken;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoMissile;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonShot;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombMissile;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpc;
import com.github.giannigr.racmc.content.shifty.ShiftySalesman;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The kinds of entity of the mod.
 *
 * <p>The arrow that the Blaster fired is a kind of entity of its own, so that every client knows
 * which arrows the Blaster fired. The kinds of entity of the game of blocks and of the other mods
 * are not touched.
 */
public final class RacMcEntities {

    /** The kinds of entity of the mod, registered under the identifier of the mod. */
    public static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, RacMcConstants.MOD_ID);
    public static final DeferredHolder<EntityType<?>, EntityType<com.github.giannigr.racmc.gameplay.loot.Rac1NanotechEntity>> NANOTECH =
            ENTITIES.register("nanotech_cluster", () -> EntityType.Builder
                    .<com.github.giannigr.racmc.gameplay.loot.Rac1NanotechEntity>of(
                            com.github.giannigr.racmc.gameplay.loot.Rac1NanotechEntity::new, MobCategory.MISC)
                    .sized(.3F, .3F).clientTrackingRange(8).updateInterval(3).fireImmune()
                    .build("nanotech_cluster"));
    public static final DeferredHolder<EntityType<?>, EntityType<com.github.giannigr.racmc.gameplay.loot.Rac1BoltEntity>> BOLT =
            ENTITIES.register("bolt_pickup", () -> EntityType.Builder
                    .<com.github.giannigr.racmc.gameplay.loot.Rac1BoltEntity>of(
                            com.github.giannigr.racmc.gameplay.loot.Rac1BoltEntity::new, MobCategory.MISC)
                    .sized(.3F, .3F).clientTrackingRange(8).updateInterval(1).fireImmune()
                    .build("bolt_pickup"));

    /**
     * The arrow that the Blaster fired.
     *
     * <p>The arrow is the arrow of the game of blocks, with the size, the eye and the reach of the
     * arrows of the game.
     */
    public static final DeferredHolder<EntityType<?>, EntityType<Rac1BlasterArrow>> BLASTER_ARROW =
            ENTITIES.register("blaster_arrow", () -> EntityType.Builder
                    .<Rac1BlasterArrow>of(Rac1BlasterArrow::new, MobCategory.MISC)
                    .sized(0.5F, 0.5F)
                    .eyeHeight(0.13F)
                    .clientTrackingRange(4)
                    .updateInterval(1) // short twelve-tick flight must not outlive its update interval
                    .build("blaster_arrow"));

    public static final DeferredHolder<EntityType<?>, EntityType<Rac1Bomb>> BOMB =
            ENTITIES.register("bomb", () -> EntityType.Builder.<Rac1Bomb>of(Rac1Bomb::new, MobCategory.MISC)
                    .sized(.24F, .24F).clientTrackingRange(6).updateInterval(1).fireImmune().build("bomb"));

    public static final DeferredHolder<EntityType<?>, EntityType<Rac1DevastatorMissile>> DEVASTATOR_MISSILE =
            ENTITIES.register("devastator_missile", () -> EntityType.Builder
                    .<Rac1DevastatorMissile>of(Rac1DevastatorMissile::new, MobCategory.MISC)
                    .sized(.24F, .24F).clientTrackingRange(8).updateInterval(1).fireImmune().noSave()
                    .build("devastator_missile"));

    public static final DeferredHolder<EntityType<?>, EntityType<MineGloveMine>> MINE_GLOVE_MINE =
            ENTITIES.register(MineGloveStock.ENTITY, () -> EntityType.Builder.<MineGloveMine>of(MineGloveMine::new,
                    MobCategory.MISC).sized(.30f, .25f).clientTrackingRange(6).updateInterval(1).fireImmune()
                    .build(MineGloveStock.ENTITY));

    public static final DeferredHolder<EntityType<?>, EntityType<DoomCanister>> DOOM_CANISTER =
            ENTITIES.register("doom_canister", () -> EntityType.Builder.<DoomCanister>of(DoomCanister::new, MobCategory.MISC)
                    .sized(DoomRules.CANISTER_WIDTH, .28f)
                    .clientTrackingRange(6).updateInterval(1).noSave().fireImmune().build("doom_canister"));
    public static final DeferredHolder<EntityType<?>, EntityType<DoomBot>> DOOM_BOT =
            ENTITIES.register("doom_bot", () -> EntityType.Builder.<DoomBot>of(DoomBot::new, MobCategory.MISC)
                    .sized(.44f, .65f).clientTrackingRange(6).updateInterval(1).noSave().fireImmune().build("doom_bot"));

    public static final DeferredHolder<EntityType<?>, EntityType<Rac1Decoy>> DECOY =
            ENTITIES.register("decoy", Rac1Decoy::entityType);

    public static final DeferredHolder<EntityType<?>, EntityType<DroneEntity>> DRONE =
            ENTITIES.register("drone", () -> EntityType.Builder.<DroneEntity>of(DroneEntity::new, MobCategory.MISC)
                    .sized(.32f, .29f).clientTrackingRange(6).updateInterval(1).noSave().noSummon().build("drone"));

    public static final DeferredHolder<EntityType<?>, EntityType<SuckCannonShot>> SUCK_CANNON_SHOT =
            ENTITIES.register("suck_cannon_shot", () -> EntityType.Builder.<SuckCannonShot>of(SuckCannonShot::new, MobCategory.MISC)
                    .sized(.22f, .22f).noSave().clientTrackingRange(8).updateInterval(1).build("suck_cannon_shot"));

    public static final DeferredHolder<EntityType<?>, EntityType<VisibombMissile>> VISIBOMB_MISSILE =
            ENTITIES.register("visibomb_missile", () -> EntityType.Builder
                    .<VisibombMissile>of(VisibombMissile::new, MobCategory.MISC).sized(.32F, .32F)
                    .eyeHeight(.20F).clientTrackingRange(5).updateInterval(1).noSave().fireImmune().build("visibomb_missile"));

    public static final DeferredHolder<EntityType<?>, EntityType<RynoMissile>> RYNO_MISSILE =
            ENTITIES.register("ryno_missile", () -> EntityType.Builder.<RynoMissile>of(RynoMissile::new, MobCategory.MISC)
                    .sized(.24F, .24F).clientTrackingRange(8).updateInterval(1).fireImmune().noSave().build("ryno_missile"));

    public static final DeferredHolder<EntityType<?>, EntityType<ShiftySalesman>> SHIFTY_SALESMAN =
            ENTITIES.register("shifty_salesman", () -> EntityType.Builder.<ShiftySalesman>of(ShiftySalesman::new, MobCategory.MISC)
                    .sized(.65F, 1.8F).eyeHeight(1.55F).clientTrackingRange(8).fireImmune().noSummon()
                    .build("shifty_salesman"));

    public static final DeferredHolder<EntityType<?>, EntityType<MorphORayChicken>> MORPH_O_RAY_CHICKEN =
            ENTITIES.register(MorphORayChicken.KEY, MorphORayChicken::createType);

    public static final DeferredHolder<EntityType<?>, EntityType<BigAl>> BIG_AL =
            ENTITIES.register("big_al", () -> EntityType.Builder.<BigAl>of(BigAl::new, MobCategory.MISC)
                    .sized(2.0F, 2.15F).eyeHeight(1.0F).clientTrackingRange(8).updateInterval(1)
                    .fireImmune().noSummon().build("big_al"));

    public static final DeferredHolder<EntityType<?>, EntityType<Helga>> HELGA =
            ENTITIES.register("helga", () -> EntityType.Builder.<Helga>of(Helga::new, MobCategory.MISC)
                    .sized(2.8F, 2.0F).eyeHeight(1.6F).clientTrackingRange(8).updateInterval(1)
                    .fireImmune().noSummon().build("helga"));

    public static final DeferredHolder<EntityType<?>, EntityType<NovalisNpc>> NOVALIS_NPC =
            ENTITIES.register("novalis_npc", () -> EntityType.Builder.<NovalisNpc>of(NovalisNpc::new, MobCategory.MISC)
                    .sized(.85F, 1.65F).eyeHeight(1.35F).clientTrackingRange(8)
                    .fireImmune().noSummon().build("novalis_npc"));

    private RacMcEntities() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static final DeferredHolder<EntityType<?>,
            EntityType<com.github.giannigr.racmc.content.block.Rac1FallingExplosive>> FALLING_EXPLOSIVE =
            ENTITIES.register("falling_explosive_crate", () -> EntityType.Builder
                    .<com.github.giannigr.racmc.content.block.Rac1FallingExplosive>of(
                            com.github.giannigr.racmc.content.block.Rac1FallingExplosive::new, MobCategory.MISC)
                    .sized(0.98F, 0.98F).clientTrackingRange(10).updateInterval(1)
                    .build("falling_explosive_crate"));

    /**
     * Registers the kinds of entity of the mod.
     *
     * @param modEventBus the event bus of the mod
     */
    public static void register(IEventBus modEventBus) {
        ENTITIES.register(modEventBus);
        modEventBus.addListener(RacMcEntities::weaponAttributes);
    }

    private static void weaponAttributes(EntityAttributeCreationEvent event) {
        event.put(DOOM_BOT.get(), DoomBot.attributes().build());
        event.put(DECOY.get(), Rac1Decoy.attributes());
    }
}
