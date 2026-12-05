package com.github.giannigr.racmc.gameplay.gold.weapon;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltProgress;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltNetwork;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Server-thread bridge for the native case session. No client command calls the ledger directly. */
public final class Rac1GoldWeaponCommerce {
    public enum Status { PURCHASED, ALREADY_OWNED, MISSING_BASE, SHORT_NORMAL, SHORT_GOLD, INVALID_BUYER }

    public record Quote(Rac1GoldWeapon weapon, boolean owned, boolean hasBase, long normalBalance,
                        int goldAvailable, int normalPrice, int goldPrice) {}

    private Rac1GoldWeaponCommerce() {}

    /** Private to the authenticated buyer. Informational: no balance or stock is reserved. */
    public static Quote quote(ServerPlayer player, Rac1GoldWeapon weapon) {
        var id = player.getUUID();
        var ledger = Rac1BoltLedger.get(player.serverLevel());
        int collected = Rac1GoldBoltProgress.collected(player.serverLevel(), id);
        return new Quote(weapon, ledger.ownsGoldWeapon(id, weapon), hasBase(player, weapon), ledger.balance(id),
                ledger.availableGoldBolts(id, collected), weapon.normalBoltPrice(), Rac1GoldWeapon.GOLD_BOLT_PRICE);
    }

    /**
     * The case service must first consume the player's live quote and recheck case/visit/reach/permission.
     * Call synchronously after that check; the family is from the server quote, never from confirmation input.
     */
    public static Status confirmAuthorized(ServerPlayer player, Rac1GoldWeapon weapon) {
        var connection = player.connection;
        var id = player.getUUID();
        if (!player.server.isSameThread() || !player.isAlive() || player.isRemoved() || player.isSpectator()
                || player.server.getPlayerList().getPlayer(id) != player || connection == null
                || connection.player != player || !connection.isAcceptingMessages()
                || Rac1GoldBoltStage.blocks(player)) return Status.INVALID_BUYER;

        var level = player.serverLevel();
        var ledger = Rac1BoltLedger.get(level);
        if (ledger.ownsGoldWeapon(id, weapon)) return Status.ALREADY_OWNED;
        if (!hasBase(player, weapon)) return Status.MISSING_BASE;
        var result = ledger.commitGoldWeapon(id, weapon, Rac1GoldBoltProgress.collected(level, id));
        if (result != Status.PURCHASED) return result;

        try {
            Rac1BoltNetwork.send(player, ledger, false);
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.warn("Gold weapon purchase committed; wallet sync failed for {}", id, failure);
        }
        Rac1GoldBoltNetwork.syncSpendable(player);
        Rac1GoldWeaponNetwork.Sync.purchased(player, ledger);
        return result;
    }

    private static boolean hasBase(ServerPlayer player, Rac1GoldWeapon weapon) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.parse(weapon.baseItemId()))
                .filter(item -> Rac1AmmoPolicy.owns(player.getInventory(), item)).isPresent();
    }
}
