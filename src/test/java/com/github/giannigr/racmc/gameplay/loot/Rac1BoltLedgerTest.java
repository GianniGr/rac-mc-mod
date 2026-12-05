package com.github.giannigr.racmc.gameplay.loot;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldBoltSites;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.nio.file.Path;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger.RaceCredit.*;
import static org.junit.jupiter.api.Assertions.*;

class Rac1BoltLedgerTest {
    @Test void authoredReceiptsRetainSavedIds() {
        assertEquals(legacyNovalisId(550), NovalisAmmoCrate.RECEIPT);
        for (var site : NovalisLooseBolts.SITES) assertEquals(legacyNovalisId(site.row()), site.receipt());
        for (var site : NovalisGoldBoltSites.SITES) assertEquals(legacyNovalisId(site.row()), site.receipt());
    }

    private static UUID legacyNovalisId(int row) {
        return UUID.nameUUIDFromBytes(("racmc:novalis/1/moby/" + row).getBytes(StandardCharsets.UTF_8));
    }

    @Test void goldGrantsPersistWithoutNormalCreditsAndRejectOverflow() {
        UUID player = UUID.randomUUID();
        var ledger = new Rac1BoltLedger();
        assertTrue(ledger.creditGoldBolts(player, Integer.MAX_VALUE - 1, 1));
        assertFalse(ledger.creditGoldBolts(player, 1, 1));
        assertFalse(ledger.creditGoldBolts(player, 0, 0));
        var reloaded = Rac1BoltLedger.load(ledger.save(new CompoundTag(), null), null);
        assertEquals(Integer.MAX_VALUE - 1, reloaded.availableGoldBolts(player, 0));
        assertEquals(Integer.MAX_VALUE, reloaded.availableGoldBolts(player, 1));
        assertEquals(0, reloaded.balance(player));
        assertEquals(0, reloaded.revision(player));
        assertEquals(0, reloaded.availableGoldBolts(UUID.randomUUID(), 0));
    }

    @Test void accountsAndUnspawnedRewardsRoundtripExactlyWithoutPlayerEntity() {
        UUID player = UUID.randomUUID(), pickup = UUID.randomUUID(), incarnation = UUID.randomUUID();
        CompoundTag input = new CompoundTag();
        ListTag accounts = new ListTag(), pickups = new ListTag(), rewarded = new ListTag();
        CompoundTag account = new CompoundTag();
        account.putUUID("id", player);
        account.putLong("balance", 9876543210L);
        account.putLong("revision", 19);
        accounts.add(account);
        CompoundTag pending = new CompoundTag();
        pending.putUUID("id", pickup);
        pending.putString("dimension", "minecraft:the_nether");
        pending.putDouble("x", 2.5); pending.putDouble("y", 70); pending.putDouble("z", -4.5);
        pending.putInt("value", 50);
        pickups.add(pending);
        CompoundTag consumed = new CompoundTag();
        consumed.putUUID("id", incarnation); rewarded.add(consumed);
        input.put("accounts", accounts); input.put("pickups", pickups); input.put("rewarded", rewarded);
        var ledger = Rac1BoltLedger.load(input, null);
        assertEquals(9876543210L, ledger.balance(player));
        assertEquals(19, ledger.revision(player));
        assertEquals(50, ledger.pickup(pickup).value());
        assertEquals(input, ledger.save(new CompoundTag(), null));
        ledger.move(pickup, 10, 30, 40);
        var reloaded = Rac1BoltLedger.load(ledger.save(new CompoundTag(), null), null);
        assertEquals(10, reloaded.pickup(pickup).x());
        assertEquals(9876543210L, reloaded.balance(player));
    }

    @Test void raceReceiptsReplayFromDiskAndOverflowKeepsAnUnpaidAward(@TempDir Path temp) throws Exception {
        var ledger = new Rac1BoltLedger();
        UUID race = UUID.randomUUID(), later = UUID.randomUUID();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), third = UUID.randomUUID(), fourth = UUID.randomUUID();
        assertTrue(ledger.credit(first, 17));
        assertTrue(ledger.credit(third, Long.MAX_VALUE - 499));
        assertEquals(PAID, ledger.confirmRaceFinish(race, first, 1));
        assertEquals(PAID, ledger.confirmRaceFinish(race, second, 2));
        assertEquals(PENDING, ledger.confirmRaceFinish(race, third, 3));
        assertEquals(NONE, ledger.confirmRaceFinish(race, fourth, 4));
        assertEquals(ALREADY_PAID, ledger.confirmRaceFinish(race, first, 1));
        assertEquals(2017, ledger.balance(first));
        assertEquals(1000, ledger.balance(second));
        assertEquals(Long.MAX_VALUE - 499, ledger.balance(third));
        assertEquals(1, ledger.revision(third));
        assertEquals(0, ledger.revision(fourth));

        var saved = temp.resolve("racmc_bolts.dat");
        NbtIo.writeCompressed(ledger.save(new CompoundTag(), null), saved);
        var reloaded = Rac1BoltLedger.load(NbtIo.readCompressed(saved, NbtAccounter.unlimitedHeap()), null);
        assertEquals(ALREADY_PAID, reloaded.confirmRaceFinish(race, first, 2));
        assertEquals(ALREADY_PAID, reloaded.confirmRaceFinish(race, second, 1));
        assertEquals(PENDING, reloaded.confirmRaceFinish(race, third, 1));
        assertEquals(2017, reloaded.balance(first));
        assertEquals(2, reloaded.revision(first));
        assertEquals(1000, reloaded.balance(second));
        assertEquals(1, reloaded.revision(second));
        assertEquals(Long.MAX_VALUE - 499, reloaded.balance(third));
        assertEquals(1, reloaded.revision(third));
        assertEquals(PAID, reloaded.confirmRaceFinish(later, first, 3));
        assertEquals(2517, reloaded.balance(first));
        assertEquals(3, reloaded.revision(first));
    }

    @Test void pendingRacePrizeRemainsPersonalAndCannotBeClaimedByAnotherRun() {
        var ledger = new Rac1BoltLedger();
        UUID originalRun = UUID.randomUUID(), nextRun = UUID.randomUUID();
        UUID rider = UUID.randomUUID(), other = UUID.randomUUID();
        assertTrue(ledger.credit(rider, Long.MAX_VALUE - 499));
        assertEquals(PENDING, ledger.confirmRaceFinish(originalRun, rider, 3));
        assertEquals(NONE, ledger.confirmRaceFinish(nextRun, rider, 4));
        assertEquals(NONE, ledger.confirmRaceFinish(originalRun, other, 4));
        assertEquals(PAID, ledger.confirmRaceFinish(nextRun, other, 1));
        assertEquals(2000, ledger.balance(other));

        var saved = ledger.save(new CompoundTag(), null);
        var restored = Rac1BoltLedger.load(saved, null);
        assertEquals(PENDING, restored.confirmRaceFinish(originalRun, rider, 1));
        assertEquals(NONE, restored.confirmRaceFinish(nextRun, rider, 4));
        assertEquals(NONE, restored.confirmRaceFinish(originalRun, other, 4));
        assertEquals(ALREADY_PAID, restored.confirmRaceFinish(nextRun, other, 1));
        assertEquals(Long.MAX_VALUE - 499, restored.balance(rider));
        assertEquals(1, restored.revision(rider));
        assertEquals(saved, restored.save(new CompoundTag(), null), "the pending 500 cannot become a 2000 award");
    }
}
