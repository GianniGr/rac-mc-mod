package com.github.giannigr.racmc.gold;

import com.github.giannigr.racmc.gold.Rac1GoldBoltNetwork.CountSnapshot;
import com.github.giannigr.racmc.gold.Rac1GoldBoltNetwork.PickupFeedback;
import com.github.giannigr.racmc.gold.Rac1GoldBoltNetwork.StageEnded;
import java.util.OptionalLong;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/** Client play-thread bridge. The dedicated server need not load any client classes. */
public final class GoldBoltClientSync {
    private static Supplier<? extends Player> localPlayer = () -> null;
    private static BiConsumer<Player, PickupFeedback> pickups = (player, packet) -> {};
    private static BiConsumer<Player, StageEnded> endings = (player, packet) -> {};
    private static Player actor;
    private static Level level;
    private static long count = -1;

    private GoldBoltClientSync() {}

    public static void install(Supplier<? extends Player> currentPlayer,
                               BiConsumer<Player, PickupFeedback> onPickup,
                               BiConsumer<Player, StageEnded> onStageEnded) {
        localPlayer = currentPlayer;
        pickups = onPickup;
        endings = onStageEnded;
        clear();
    }

    /** Empty until the server supplies a total for the current player/world. */
    public static OptionalLong count() {
        refreshContext();
        return count < 0 ? OptionalLong.empty() : OptionalLong.of(count);
    }

    public static void clear() {
        actor = null;
        level = null;
        count = -1;
    }

    static void snapshot(Player receiver, CountSnapshot packet) {
        if (matches(receiver, packet.dimension()) && packet.count() >= count) count = packet.count();
    }

    static void pickup(Player receiver, PickupFeedback packet) {
        if (!matches(receiver, packet.dimension()) || packet.count() <= count) return;
        count = packet.count();
        pickups.accept(receiver, packet);
    }

    static void ended(Player receiver, StageEnded packet) {
        if (matches(receiver, packet.dimension())) endings.accept(receiver, packet);
    }

    private static boolean matches(Player receiver, ResourceLocation dimension) {
        refreshContext();
        return receiver == actor && level != null && level.dimension().location().equals(dimension);
    }

    private static void refreshContext() {
        Player current = localPlayer.get();
        Level currentLevel = current == null ? null : current.level();
        if (actor == current && level == currentLevel) return;
        actor = current;
        level = currentLevel;
        count = -1;
    }
}
