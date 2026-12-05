package com.github.giannigr.racmc.gameplay.weapons.mine;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.WeakHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** Tracks the third-person loaded prop without exposing inventory or granting an action. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class MineGloveHeld {
    private static final WeakHashMap<ServerPlayer, Boolean> LOADED = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer, Long> NEXT_PROP = new WeakHashMap<>();
    private static final WeakHashMap<ServerPlayer, Long> LAST_PICKUP = new WeakHashMap<>();
    private static final ResourceLocation AMMO_ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, MineGloveStock.AMMO);

    private MineGloveHeld() {}

    static void cast(ServerPlayer owner) { NEXT_PROP.put(owner, owner.serverLevel().getGameTime() + 4); }

    private static boolean loaded(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator()
                && player.getMainHandItem().getItem() instanceof MineGloveItem item
                && player.serverLevel().getGameTime() >= NEXT_PROP.getOrDefault(player, 0L) && item.hasAmmo(player);
    }

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (loaded(player)) {
            if (LOADED.put(player, true) == null) MineGloveAction.ready(player, null, true);
        } else if (LOADED.remove(player) != null) {
            MineGloveAction.ready(player, null, false);
        }
    }

    @SubscribeEvent public static void track(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer player && event.getEntity() instanceof ServerPlayer watcher
                && loaded(player)) MineGloveAction.ready(player, watcher, true);
    }

    @SubscribeEvent public static void changeLevel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LOADED.remove(player);
            NEXT_PROP.remove(player);
            LAST_PICKUP.remove(player);
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LOADED.remove(player);
            NEXT_PROP.remove(player);
            LAST_PICKUP.remove(player);
        }
    }

    @SubscribeEvent public static void pickup(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) return;
        var previous = event.getOriginalStack();
        if (!BuiltInRegistries.ITEM.getKey(previous.getItem()).equals(AMMO_ID)
                || event.getCurrentStack().getCount() >= previous.getCount()) return;
        long tick = player.serverLevel().getGameTime();
        if (tick - LAST_PICKUP.getOrDefault(player, tick - 4) < 4) return;
        LAST_PICKUP.put(player, tick);
        MineGloveAction.personal(player, MineGloveAction.Kind.PICKUP, event.getItemEntity().position());
    }
}
