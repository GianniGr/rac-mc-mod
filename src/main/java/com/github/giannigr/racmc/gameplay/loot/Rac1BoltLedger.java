package com.github.giannigr.racmc.gameplay.loot;

import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponCommerce;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import java.util.*;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltMotion.State;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltMotion.V;

/** Canonical world accounts and unclaimed value. Entities are disposable views of this ledger.
 * Normal save/restart consistency, NOT fsync/crash atomicity. No expiry or death balance loss. */
public final class Rac1BoltLedger extends SavedData {
    private final Map<UUID, Long> balances = new HashMap<>();
    private final Map<UUID, Long> revisions = new HashMap<>();
    private final Map<UUID, Integer> goldBoltGrants = new HashMap<>();
    private final Map<UUID, Integer> goldWeapons = new HashMap<>();
    private final Map<UUID, Set<ResourceLocation>> paidEntitlements = new HashMap<>();
    private final Map<UUID, Pickup> pickups = new LinkedHashMap<>();
    private final Set<UUID> rewarded = new HashSet<>();
    private final Map<RaceResult, RaceAward> raceAwards = new LinkedHashMap<>();

    private record RaceResult(UUID race, UUID rider) {}
    private record RaceAward(int amount, boolean paid) {}

    public enum RaceCredit { PAID, ALREADY_PAID, PENDING, NONE }
    public enum EntitlementPurchase { PURCHASED, ALREADY_OWNED, INSUFFICIENT }

    public record Pickup(UUID id, ResourceKey<Level> dimension, double x, double y, double z,
                         int value, State motion) {}

    public static Rac1BoltLedger get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(Rac1BoltLedger::new, Rac1BoltLedger::load), "racmc_bolts");
    }

    public long balance(UUID player) { return balances.getOrDefault(player, 0L); }
    public long revision(UUID player) { return revisions.getOrDefault(player, 0L); }
    public Pickup pickup(UUID id) { return pickups.get(id); }

    boolean rewarded(UUID id) { return rewarded.contains(id); }

    /** A fixed level pickup joins the ordinary one-bolt collection path without a synthetic drop. */
    void enrollLoose(UUID id, ServerLevel level, Vec3 at) {
        if (!rewarded.add(id)) return;
        var motion = Rac1BoltMotion.legacy(new V(at.x, at.y, at.z));
        pickups.put(id, new Pickup(id, level.dimension(), at.x, at.y, at.z, 1, motion));
        setDirty();
    }

    public boolean ownsGoldWeapon(UUID player, Rac1GoldWeapon weapon) {
        return (goldWeaponMask(player) & (1 << weapon.index())) != 0;
    }

    public int goldWeaponMask(UUID player) {
        return goldWeapons.getOrDefault(player, 0);
    }

    public int availableGoldBolts(UUID player, int collected) {
        int spent = Rac1GoldWeapon.GOLD_BOLT_PRICE * Integer.bitCount(goldWeaponMask(player));
        long total = (long) Math.max(0, collected) + goldBoltGrants.getOrDefault(player, 0);
        return Math.clamp(total - spent, 0, Integer.MAX_VALUE);
    }

    /** Main server thread only. Grants are spendable but do not count as world pickups. */
    boolean creditGoldBolts(UUID player, int amount, int collected) {
        int before = goldBoltGrants.getOrDefault(player, 0);
        if (amount <= 0 || collected < 0 || (long) before + collected + amount > Integer.MAX_VALUE) return false;
        goldBoltGrants.put(player, before + amount);
        balances.putIfAbsent(player, 0L);
        setDirty();
        return true;
    }

    /** Main server thread only. Administrative credits use the same saved account as pickups. */
    boolean credit(UUID player, long amount) {
        long before = balance(player);
        if (amount <= 0 || before > Long.MAX_VALUE - amount) return false;
        balances.put(player, before + amount);
        revisions.merge(player, 1L, Long::sum);
        setDirty();
        return true;
    }

    /** Called only for a server-confirmed race finish. Balance and receipt share one SavedData update. */
    public static RaceCredit confirmRaceFinish(ServerPlayer rider, UUID race, int place) {
        if (!rider.server.isSameThread()) throw new IllegalStateException("Race prize off the server thread");
        var ledger = get(rider.serverLevel());
        var result = ledger.confirmRaceFinish(new RaceResult(race, rider.getUUID()), place);
        if (result == RaceCredit.PAID && rider.connection != null && rider.connection.isAcceptingMessages()
                && rider.connection.hasChannel(Rac1BoltNetwork.Balance.TYPE)) {
            Rac1BoltNetwork.send(rider, ledger, false);
        }
        return result;
    }

    RaceCredit confirmRaceFinish(UUID race, UUID rider, int place) {
        return confirmRaceFinish(new RaceResult(race, rider), place);
    }

    private RaceCredit confirmRaceFinish(RaceResult result, int place) {
        var award = raceAwards.get(result);
        if (award != null && award.paid()) return RaceCredit.ALREADY_PAID;
        int amount = award != null ? award.amount() : racePrize(place);
        if (amount == 0) return RaceCredit.NONE;
        boolean paid = credit(result.rider(), amount);
        if (paid || award == null) {
            // A full account keeps the confirmed award for replay or settlement after spending.
            raceAwards.put(result, new RaceAward(amount, paid));
            setDirty();
        }
        return paid ? RaceCredit.PAID : RaceCredit.PENDING;
    }

    public static int racePrize(int place) {
        return switch (place) {
            case 1 -> 2000;
            case 2 -> 1000;
            case 3 -> 500;
            default -> 0;
        };
    }

    public void reward(UUID incarnation, ServerLevel level, BlockPos pos, int total) {
        rewardOnce(incarnation, level, pos, total);
    }

    /** True only for the first accepted reward for this placement, including zero-bolt rewards. */
    boolean rewardOnce(UUID incarnation, ServerLevel level, BlockPos pos, int total) {
        if (!rewarded.add(incarnation)) return false;
        for (int value : Rac1BoltPayout.split(total)) {
            UUID id = UUID.randomUUID();
            // Source is crate bottom-center, not block center plus another half-block.
            State motion = Rac1BoltMotion.launch(new V(pos.getX() + .5, pos.getY(), pos.getZ() + .5),
                    new Random(level.random.nextLong()));
            V p = motion.position();
            pickups.put(id, new Pickup(id, level.dimension(), p.x(), p.y(), p.z(), value, motion));
        }
        setDirty();
        return true;
    }

    /** Main server thread only. Reject overflow without consuming the uncredited pickup. */
    public boolean collect(UUID id, ServerPlayer player) {
        Pickup pickup = pickups.get(id);
        if (pickup == null || !player.isAlive() || player.isSpectator()
                || player.level().dimension() != pickup.dimension()) return false;
        long before = balance(player.getUUID());
        if (before > Long.MAX_VALUE - pickup.value()) return false;
        pickups.remove(id);
        balances.put(player.getUUID(), before + pickup.value());
        revisions.merge(player.getUUID(), 1L, Long::sum);
        setDirty();
        Rac1BoltNetwork.send(player, this, true);
        return true;
    }

    /** Vendors use this account, never inventory cosmetic items. */
    public boolean tryDebit(ServerPlayer player, long amount) {
        if (!debit(player.getUUID(), amount)) return false;
        Rac1BoltNetwork.send(player, this, false);
        return true;
    }

    public boolean ownsPaidEntitlement(UUID player, ResourceLocation entitlement) {
        return paidEntitlements.getOrDefault(player, Set.of()).contains(entitlement);
    }

    /** A trusted offer supplies terms. The receipt and balance are saved in the same account. */
    public EntitlementPurchase buyEntitlement(ServerPlayer player, ResourceLocation entitlement, long price) {
        if (!player.server.isSameThread()) throw new IllegalStateException("Entitlement purchase off the server thread");
        Objects.requireNonNull(entitlement);
        if (price <= 0) throw new IllegalArgumentException("Invalid entitlement price");
        UUID id = player.getUUID();
        if (ownsPaidEntitlement(id, entitlement)) return EntitlementPurchase.ALREADY_OWNED;
        if (!debit(id, price)) return EntitlementPurchase.INSUFFICIENT;
        paidEntitlements.computeIfAbsent(id, key -> new HashSet<>()).add(entitlement);
        if (player.connection != null && player.connection.isAcceptingMessages()
                && player.connection.hasChannel(Rac1BoltNetwork.Balance.TYPE)) {
            Rac1BoltNetwork.send(player, this, false);
        }
        return EntitlementPurchase.PURCHASED;
    }

    private boolean debit(UUID id, long amount) {
        long balance = balance(id);
        if (amount < 0 || balance < amount) return false;
        balances.put(id, balance - amount);
        revisions.merge(id, 1L, Long::sum);
        setDirty();
        for (var entry : raceAwards.entrySet()) {
            var award = entry.getValue();
            if (!award.paid() && entry.getKey().rider().equals(id) && credit(id, award.amount())) {
                entry.setValue(new RaceAward(award.amount(), true));
            }
        }
        return true;
    }

    /**
     * The authorized case service supplies a current collected count after validating the buyer and base weapon.
     * Main server thread only. The debit and paid entitlement are serialized in the same SavedData account.
     */
    public Rac1GoldWeaponCommerce.Status commitGoldWeapon(UUID player, Rac1GoldWeapon weapon, int collected) {
        long price = weapon.normalBoltPrice();
        long before = balance(player);
        if (ownsGoldWeapon(player, weapon)) return Rac1GoldWeaponCommerce.Status.ALREADY_OWNED;
        if (before < price) return Rac1GoldWeaponCommerce.Status.SHORT_NORMAL;
        if (availableGoldBolts(player, collected) < Rac1GoldWeapon.GOLD_BOLT_PRICE)
            return Rac1GoldWeaponCommerce.Status.SHORT_GOLD;

        goldWeapons.put(player, goldWeaponMask(player) | (1 << weapon.index()));
        balances.put(player, before - price);
        revisions.put(player, revision(player) + 1);
        setDirty();
        return Rac1GoldWeaponCommerce.Status.PURCHASED;
    }

    public void move(UUID id, double x, double y, double z) {
        Pickup old = pickups.get(id);
        if (old == null) return;
        State motion = old.motion() == null ? null : Rac1BoltMotion.relocated(old.motion(), new V(x, y, z));
        pickups.put(id, new Pickup(id, old.dimension(), x, y, z, old.value(), motion));
        setDirty();
    }

    public void move(UUID id, State motion) {
        Pickup old = pickups.get(id);
        if (old == null) return;
        V p = motion.position();
        pickups.put(id, new Pickup(id, old.dimension(), p.x(), p.y(), p.z(), old.value(), motion));
        setDirty();
    }

    public void emit(ServerLevel level) {
        emitPending(level.dimension(),
                p -> level.hasChunkAt(BlockPos.containing(p.x(), p.y(), p.z()))
                        && !NovalisLooseBolts.idleObstructed(level, p),
                id -> level.getEntity(id) != null, pickup -> {
            Rac1BoltEntity entity = new Rac1BoltEntity(RacMcEntities.BOLT.get(), level);
            entity.setUUID(pickup.id());
            entity.setValue(pickup.value());
            entity.restoreMotion(pickup.motion() == null
                    ? Rac1BoltMotion.legacy(new V(pickup.x(), pickup.y(), pickup.z())) : pickup.motion());
            return level.addFreshEntity(entity);
        });
    }

    /** Admission boundary, also exercised without a running world. Views never consume value. */
    void emitPending(ResourceKey<Level> dimension, Predicate<Pickup> chunkLoaded,
                     Predicate<UUID> entityPresent, Predicate<Pickup> admission) {
        for (Pickup pickup : List.copyOf(pickups.values())) {
            if (pickup.dimension() != dimension || !chunkLoaded.test(pickup)
                    || entityPresent.test(pickup.id())) continue;
            // Both success and failure retain the exact record. Only collect consumes currency.
            admission.test(pickup);
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag accounts = new ListTag();
        balances.forEach((id, value) -> {
            CompoundTag account = new CompoundTag();
            account.putUUID("id", id); account.putLong("balance", value);
            account.putLong("revision", revision(id));
            int grant = goldBoltGrants.getOrDefault(id, 0);
            if (grant != 0) account.putInt("goldBoltGrants", grant);
            int paid = goldWeaponMask(id);
            if (paid != 0) account.putInt("goldWeapons", paid);
            var entitlements = paidEntitlements.get(id);
            if (entitlements != null) {
                var ids = new ListTag();
                entitlements.stream().sorted().forEach(key -> ids.add(StringTag.valueOf(key.toString())));
                account.put("paidEntitlements", ids);
            }
            accounts.add(account);
        });
        tag.put("accounts", accounts);
        ListTag pending = new ListTag();
        pickups.values().forEach(p -> {
            CompoundTag value = new CompoundTag();
            value.putUUID("id", p.id()); value.putString("dimension", p.dimension().location().toString());
            value.putDouble("x", p.x()); value.putDouble("y", p.y()); value.putDouble("z", p.z());
            value.putInt("value", p.value());
            if (p.motion() != null) value.put("motion", Rac1BoltMotionTag.save(p.motion()));
            pending.add(value);
        });
        tag.put("pickups", pending);
        ListTag consumed = new ListTag();
        rewarded.forEach(id -> { CompoundTag entry = new CompoundTag(); entry.putUUID("id", id); consumed.add(entry); });
        tag.put("rewarded", consumed);
        ListTag awards = new ListTag();
        raceAwards.forEach((result, award) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("race", result.race());
            entry.putUUID("rider", result.rider());
            entry.putInt("amount", award.amount());
            entry.putBoolean("paid", award.paid());
            awards.add(entry);
        });
        if (!awards.isEmpty()) tag.put("raceAwards", awards);
        return tag;
    }

    static Rac1BoltLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        Rac1BoltLedger ledger = new Rac1BoltLedger();
        for (Tag entry : tag.getList("accounts", Tag.TAG_COMPOUND)) {
            CompoundTag account = (CompoundTag) entry;
            UUID id = account.getUUID("id");
            ledger.balances.put(id, Math.max(0, account.getLong("balance")));
            ledger.revisions.put(id, account.getLong("revision"));
            int grant = account.getInt("goldBoltGrants");
            if (grant > 0) ledger.goldBoltGrants.put(id, grant);
            int mask = account.getInt("goldWeapons");
            int paid = 0;
            for (Rac1GoldWeapon weapon : Rac1GoldWeapon.values()) {
                paid |= mask & (1 << weapon.index());
            }
            if (paid != 0) ledger.goldWeapons.put(id, paid);
            for (Tag entitlement : account.getList("paidEntitlements", Tag.TAG_STRING)) {
                ledger.paidEntitlements.computeIfAbsent(id, key -> new HashSet<>())
                        .add(ResourceLocation.parse(entitlement.getAsString()));
            }
            // Legacy accounts may also contain shiftyPurchase. Sale eligibility now uses carried stock.
        }
        for (Tag entry : tag.getList("pickups", Tag.TAG_COMPOUND)) {
            CompoundTag value = (CompoundTag) entry;
            UUID id = value.getUUID("id");
            int amount = value.getInt("value");
            if (amount != 1 && amount != 5 && amount != 20 && amount != 50)
                throw new IllegalArgumentException("Invalid saved bolt denomination");
            ResourceKey<Level> dimension = ResourceKey.create(Registries.DIMENSION,
                    ResourceLocation.parse(value.getString("dimension")));
            V position = new V(value.getDouble("x"), value.getDouble("y"), value.getDouble("z"));
            State motion = value.contains("motion", Tag.TAG_COMPOUND)
                    ? Rac1BoltMotionTag.load(value.getCompound("motion"), position) : null;
            ledger.pickups.put(id, new Pickup(id, dimension, position.x(), position.y(), position.z(), amount, motion));
        }
        for (Tag entry : tag.getList("rewarded", Tag.TAG_COMPOUND))
            ledger.rewarded.add(((CompoundTag) entry).getUUID("id"));
        for (Tag tagEntry : tag.getList("raceAwards", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) tagEntry;
            int amount = entry.getInt("amount");
            if (amount != 500 && amount != 1000 && amount != 2000) {
                throw new IllegalArgumentException("Invalid saved race prize");
            }
            ledger.raceAwards.put(new RaceResult(entry.getUUID("race"), entry.getUUID("rider")),
                    new RaceAward(amount, entry.getBoolean("paid")));
        }
        return ledger;
    }
}
