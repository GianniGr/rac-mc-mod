package com.github.giannigr.racmc.gameplay.shop;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Status;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import net.minecraft.server.level.ServerPlayer;

/** One existing Swingshot, paid with the same staged delivery and ledger commit as other shops. */
public final class Rac1HelgaSale {
    public static final long PRICE = 1_000;
    public static final int QUANTITY = 1;

    public record Assessment(Status status, long revision) {}
    private record Staged(Status status, Rac1ShopDelivery delivery) {}

    private Rac1HelgaSale() {}

    public static Assessment assess(ServerPlayer player) {
        var ledger = ledger(player);
        return new Assessment(stage(player, ledger).status(), ledger.revision(player.getUUID()));
    }

    public static Status confirm(ServerPlayer player, long expectedRevision) {
        var ledger = ledger(player);
        var staged = stage(player, ledger);
        if (staged.status() != Status.OFFERED) return staged.status();
        var buyer = player.getUUID();
        if (ledger.revision(buyer) != expectedRevision) return Status.STALE_BALANCE;
        var result = Rac1ShopAtomicCommit.run(player.getInventory(), staged.delivery(), ledger.balance(buyer),
                expectedRevision, new Rac1ShopAtomicCommit.Debit() {
                    @Override public long balance() { return ledger.balance(buyer); }
                    @Override public long revision() { return ledger.revision(buyer); }
                    @Override public boolean tryDebit(long amount) { return ledger.tryDebit(player, amount); }
                });
        if (result.failure() != null) {
            RacMcMod.LOGGER.warn("Helga debit notification failed (committed={})", result.committed(), result.failure());
        }
        if (!result.committed()) return Status.COMMIT_REJECTED;
        try {
            player.inventoryMenu.broadcastChanges();
        } catch (RuntimeException failure) {
            RacMcMod.LOGGER.warn("Helga purchase committed; inventory sync failed", failure);
        }
        return Status.PURCHASED;
    }

    private static Staged stage(ServerPlayer player, Rac1BoltLedger ledger) {
        var delivery = Rac1ShopDelivery.stageHelgaSale(player.getInventory(), player.inventoryMenu.getCarried());
        if (delivery.failure() == Rac1ShopDelivery.Failure.STALE_OFFER) {
            return new Staged(Status.ALREADY_CARRYING, null);
        }
        if (delivery.failure() == Rac1ShopDelivery.Failure.FULL) return new Staged(Status.FULL, null);
        if (ledger.balance(player.getUUID()) < PRICE) return new Staged(Status.INSUFFICIENT, null);
        return new Staged(Status.OFFERED, delivery.delivery());
    }

    private static Rac1BoltLedger ledger(ServerPlayer player) {
        if (!player.server.isSameThread()) throw new IllegalStateException("Helga sale requires the server thread");
        return Rac1BoltLedger.get(player.serverLevel());
    }
}
