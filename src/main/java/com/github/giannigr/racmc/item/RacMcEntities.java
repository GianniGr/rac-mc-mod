package com.github.giannigr.racmc.item;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.item.weapon.bomb.Rac1Bomb;
import com.github.giannigr.racmc.item.weapon.devastator.Rac1DevastatorMissile;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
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
    public static final DeferredHolder<EntityType<?>, EntityType<com.github.giannigr.racmc.loot.Rac1NanotechEntity>> NANOTECH =
            ENTITIES.register("nanotech_cluster", () -> EntityType.Builder
                    .<com.github.giannigr.racmc.loot.Rac1NanotechEntity>of(
                            com.github.giannigr.racmc.loot.Rac1NanotechEntity::new, MobCategory.MISC)
                    .sized(.3F, .3F).clientTrackingRange(8).updateInterval(3).fireImmune()
                    .build("nanotech_cluster"));
    public static final DeferredHolder<EntityType<?>, EntityType<com.github.giannigr.racmc.loot.Rac1BoltEntity>> BOLT =
            ENTITIES.register("bolt_pickup", () -> EntityType.Builder
                    .<com.github.giannigr.racmc.loot.Rac1BoltEntity>of(
                            com.github.giannigr.racmc.loot.Rac1BoltEntity::new, MobCategory.MISC)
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

    private RacMcEntities() {
        throw new UnsupportedOperationException("Utility class");
    }

    public static final DeferredHolder<EntityType<?>,
            EntityType<com.github.giannigr.racmc.block.Rac1FallingExplosive>> FALLING_EXPLOSIVE =
            ENTITIES.register("falling_explosive_crate", () -> EntityType.Builder
                    .<com.github.giannigr.racmc.block.Rac1FallingExplosive>of(
                            com.github.giannigr.racmc.block.Rac1FallingExplosive::new, MobCategory.MISC)
                    .sized(0.98F, 0.98F).clientTrackingRange(10).updateInterval(1)
                    .build("falling_explosive_crate"));

    /**
     * Registers the kinds of entity of the mod.
     *
     * @param modEventBus the event bus of the mod
     */
    public static void register(IEventBus modEventBus) {
        ENTITIES.register(modEventBus);
    }
}
