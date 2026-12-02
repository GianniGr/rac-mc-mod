package com.github.giannigr.racmc;

import com.github.giannigr.racmc.block.RacMcBlockEntities;
import com.github.giannigr.racmc.block.RacMcBlocks;
import com.github.giannigr.racmc.item.RacMcCreativeTabs;
import com.github.giannigr.racmc.item.RacMcEntities;
import com.github.giannigr.racmc.item.RacMcItems;
import com.github.giannigr.racmc.item.weapon.decoy.DecoySignal;
import com.github.giannigr.racmc.item.weapon.doom.DoomCue;
import com.github.giannigr.racmc.item.weapon.drone.DroneCue;
import com.github.giannigr.racmc.item.weapon.mine.MineGloveAction;
import com.github.giannigr.racmc.item.weapon.morph.MorphORayAction;
import com.github.giannigr.racmc.item.weapon.ryno.RynoPayload;
import com.github.giannigr.racmc.item.weapon.suckcannon.SuckCannonNetwork;
import com.github.giannigr.racmc.item.weapon.taunter.TaunterFrame;
import com.github.giannigr.racmc.item.weapon.tesla.TeslaClawNetwork;
import com.github.giannigr.racmc.item.weapon.visibomb.VisibombNetwork;
import com.github.giannigr.racmc.item.weapon.walloper.WalloperSignal;
import com.github.giannigr.racmc.rilgar.RilgarCityUpgrade;
import com.github.giannigr.racmc.worldgen.StructureSupplies;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

/**
 * Entry point of the mod.
 *
 * <p>The {@link Mod#value() mod id} must match the {@code modId} entry of the generated
 * {@code META-INF/neoforge.mods.toml} and the {@code MOD_ID} constant in {@link RacMcConstants}.
 * The focused tests in {@code src/test/java} verify that wiring.
 *
 * <p>This class currently only establishes the mod and logs its start-up. The selection and the
 * validation of a local disc image live in {@code com.github.giannigr.racmc.iso}, the client side
 * of the importer lives in {@code com.github.giannigr.racmc.client}. Gameplay content, the
 * extraction of the assets and their rendering are tracked in separate issues and are not
 * implemented here.
 */
@Mod(RacMcConstants.MOD_ID)
public class RacMcMod {

    /** Directly referenced slf4j logger. */
    public static final Logger LOGGER = LogUtils.getLogger();

    /**
     * The constructor for the mod class is the first code that runs when the mod is loaded.
     * FML recognises the parameter types and passes them in automatically.
     *
     * @param modEventBus the mod specific event bus
     * @param modContainer the container holding this mod's metadata
     */
    public RacMcMod(IEventBus modEventBus, ModContainer modContainer) {
        LOGGER.info("RaC Mod initialised: id={}, name={}, version={}",
                RacMcConstants.MOD_ID,
                RacMcConstants.MOD_NAME,
                modContainer.getModInfo().getVersion().toString());
        // The items of the mod are registered with the event bus of the mod.
        RacMcItems.register(modEventBus);
        modEventBus.addListener(TeslaClawNetwork::register);
        modEventBus.addListener(MineGloveAction::register);
        modEventBus.addListener(DoomCue::register);
        modEventBus.addListener(DecoySignal::register);
        modEventBus.addListener(DroneCue::register);
        modEventBus.addListener(SuckCannonNetwork::register);
        modEventBus.addListener(VisibombNetwork::register);
        modEventBus.addListener((net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) ->
                event.registrar("1").optional().playToClient(RynoPayload.TYPE, RynoPayload.STREAM_CODEC, RynoPayload::handle));
        modEventBus.addListener(WalloperSignal::register);
        modEventBus.addListener(TaunterFrame::register);
        modEventBus.addListener(MorphORayAction::register);
        com.github.giannigr.racmc.shop.Rac1StarterClaim.register(modEventBus);
        // The blocks of the mod are registered with the same bus.
        RacMcBlocks.register(modEventBus);
        // The kinds of block entity of the mod are registered with the same bus.
        RacMcBlockEntities.register(modEventBus);
        // The kinds of entity of the mod are registered with the same bus.
        RacMcEntities.register(modEventBus);
        com.github.giannigr.racmc.ship.Rac1Ships.register(modEventBus);
        com.github.giannigr.racmc.hoverboard.Hoverboards.register(modEventBus);
        // The tab of the creative mode of the mod is registered with the same bus.
        RacMcCreativeTabs.register(modEventBus);
        StructureSupplies.register(modEventBus);
        RilgarCityUpgrade.register(modEventBus);
        com.github.giannigr.racmc.novalis.collision.NovalisCollisionStorage.register(modEventBus);
        com.github.giannigr.racmc.sound.Rac1Sounds.register(modEventBus);
        com.github.giannigr.racmc.item.Rac1WrenchCrateHits.install((player, pos, state) -> {
            com.github.giannigr.racmc.loot.Rac1CrateRewards.destroy(
                    player.serverLevel(), pos, state, player);
            return player.level().getBlockState(pos) != state;
        });
        com.github.giannigr.racmc.item.Rac1WrenchCrateHits.installContactHandler(
                (player, pos, state, lifecycle, kind) ->
                        lifecycle instanceof com.github.giannigr.racmc.block.Rac1CrateBlockEntity crate
                                && crate.wrenchHit());
    }
}
