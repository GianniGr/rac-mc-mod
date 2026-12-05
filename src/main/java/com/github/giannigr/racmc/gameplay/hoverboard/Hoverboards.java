package com.github.giannigr.racmc.gameplay.hoverboard;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class Hoverboards {
    private static final DeferredRegister<EntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.ENTITY_TYPE, RacMcConstants.MOD_ID);
    public static final Supplier<EntityType<Rac1Hoverboard>> TYPE = ENTITIES.register("hoverboard",
            () -> EntityType.Builder.<Rac1Hoverboard>of(Rac1Hoverboard::new, MobCategory.MISC)
                    .sized(HoverboardSpace.WIDTH, HoverboardSpace.HEIGHT).clientTrackingRange(10)
                    .updateInterval(1).build("racmc:hoverboard"));

    public static void register(IEventBus bus) { ENTITIES.register(bus); }

    @SubscribeEvent public static void mount(EntityMountEvent event) {
        if (!event.isMounting() || event.getLevel().isClientSide) return;
        if (event.getEntityMounting() instanceof Rac1Hoverboard
                || event.getEntityBeingMounted() instanceof Rac1Hoverboard board
                   && !board.canAddPassenger(event.getEntityMounting())) event.setCanceled(true);
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer rider && rider.getVehicle() instanceof Rac1Hoverboard board) {
            board.releaseForLogout(rider);
        }
    }

    private Hoverboards() {}
}
