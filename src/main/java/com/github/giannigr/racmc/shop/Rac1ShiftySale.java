package com.github.giannigr.racmc.shop;

import com.github.giannigr.racmc.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.shifty.ShiftySaleNetwork.Status;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Reuses complete inventory delivery and the same ledger commit as kiosk and PDA commerce. */
public final class Rac1ShiftySale {
    public static final long PRICE = 150_000;
    public static final int ROUNDS = 25;
    private static final Logger LOGGER = LoggerFactory.getLogger(Rac1ShiftySale.class);

    public record Assessment(Status status, long revision) {}

    private Rac1ShiftySale() {}

    public static Assessment assess(ServerPlayer player) {
        requireServerThread(player);
        var ledger = Rac1BoltLedger.get(player.serverLevel());
        var staged = stage(player, ledger);
        return new Assessment(staged.status, ledger.revision(player.getUUID()));
    }

    public static Status confirm(ServerPlayer player, long expectedRevision) {
        requireServerThread(player);
        var ledger = Rac1BoltLedger.get(player.serverLevel());
        var staged = stage(player, ledger);
        if (staged.status != Status.QUOTED) return staged.status;
        var buyer = player.getUUID();
        if (ledger.revision(buyer) != expectedRevision) return Status.STALE_BALANCE;
        var result = Rac1ShopAtomicCommit.run(player.getInventory(), staged.delivery, ledger.balance(buyer),
                expectedRevision, new Rac1ShopAtomicCommit.Debit() {
                    public long balance() { return ledger.balance(buyer); }
                    public long revision() { return ledger.revision(buyer); }
                    public boolean tryDebit(long amount) { return ledger.tryDebitShiftyPurchase(player, amount); }
                });
        if (result.failure() != null) {
            LOGGER.warn("Shifty Salesman debit notification failed (committed={})", result.committed(), result.failure());
        }
        if (!result.committed()) return Status.COMMIT_REJECTED;
        try {
            player.inventoryMenu.broadcastChanges();
        } catch (RuntimeException sync) {
            LOGGER.warn("Shifty Salesman purchase committed; inventory sync failed", sync);
        }
        return Status.PURCHASED;
    }

    private record Staged(Status status, Rac1ShopDelivery delivery) {}

    private static Staged stage(ServerPlayer player, Rac1BoltLedger ledger) {
        var buyer = player.getUUID();
        if (ledger.hasShiftyPurchase(buyer)) return new Staged(Status.ALREADY_PURCHASED, null);
        var staged = Rac1ShopDelivery.stageShiftySale(player.getInventory());
        if (staged.failure() != null) return new Staged(switch (staged.failure()) {
            case STALE_OFFER -> Status.ALREADY_OWNED;
            case STOCK_CAP -> Status.STOCK_CAP;
            case FULL -> Status.FULL;
            case INVALID_QUANTITY -> throw new IllegalStateException("The fixed Shifty sale quantity is invalid");
        }, null);
        if (ledger.balance(buyer) < PRICE) return new Staged(Status.INSUFFICIENT, null);
        return new Staged(Status.QUOTED, staged.delivery());
    }

    private static void requireServerThread(ServerPlayer player) {
        if (!player.server.isSameThread()) throw new IllegalStateException("Shifty sale requires the server thread");
    }
}
