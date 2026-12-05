package com.github.giannigr.racmc.gameplay.gold;

import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.CountSnapshot;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.PickupFeedback;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.SpendableSnapshot;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.StageEnded;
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
    private static final Recipient recipient = new Recipient();

    private GoldBoltClientSync() {}

    public static void install(Supplier<? extends Player> currentPlayer,
                               BiConsumer<Player, PickupFeedback> onPickup,
                               BiConsumer<Player, StageEnded> onStageEnded) {
        localPlayer = currentPlayer;
        pickups = onPickup;
        endings = onStageEnded;
        clear();
    }

    /** Legacy servers still provide their collectible counter via the original protocol. */
    public static OptionalLong walletCount() {
        refreshContext();
        return recipient.walletCount();
    }

    public static void clear() {
        recipient.context(null, null, null);
    }

    static void snapshot(Player receiver, CountSnapshot packet) {
        refreshContext();
        recipient.snapshot(receiver, packet);
    }

    static void spendable(Player receiver, SpendableSnapshot packet) {
        refreshContext();
        recipient.spendable(receiver, packet);
    }

    static void pickup(Player receiver, PickupFeedback packet) {
        refreshContext();
        if (recipient.pickup(receiver, packet)) pickups.accept(receiver, packet);
    }

    static void ended(Player receiver, StageEnded packet) {
        refreshContext();
        if (recipient.matches(receiver, packet.dimension())) endings.accept(receiver, packet);
    }

    private static void refreshContext() {
        Player current = localPlayer.get();
        Level currentLevel = current == null ? null : current.level();
        recipient.context(current, currentLevel, currentLevel == null ? null : currentLevel.dimension().location());
    }

    static final class Recipient {
        private Object actor;
        private Object world;
        private ResourceLocation dimension;
        private long count = -1;
        private int spendable = -1;

        void context(Object actor, Object world, ResourceLocation dimension) {
            if (this.actor == actor && this.world == world) return;
            this.actor = actor;
            this.world = world;
            this.dimension = dimension;
            count = -1;
            spendable = -1;
        }

        OptionalLong count() {
            return count < 0 ? OptionalLong.empty() : OptionalLong.of(count);
        }

        OptionalLong walletCount() {
            return spendable < 0 ? count() : OptionalLong.of(spendable);
        }

        boolean matches(Object receiver, ResourceLocation dimension) {
            return receiver == actor && world != null && dimension.equals(this.dimension);
        }

        void snapshot(Object receiver, CountSnapshot packet) {
            if (matches(receiver, packet.dimension()) && packet.revision() >= count) count = packet.count();
        }

        void spendable(Object receiver, SpendableSnapshot packet) {
            if (matches(receiver, packet.dimension())) spendable = packet.balance();
        }

        boolean pickup(Object receiver, PickupFeedback packet) {
            if (!matches(receiver, packet.dimension()) || packet.revision() <= count) return false;
            count = packet.count();
            return true;
        }
    }
}
