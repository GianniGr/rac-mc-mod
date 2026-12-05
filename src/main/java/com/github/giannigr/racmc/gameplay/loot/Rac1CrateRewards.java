package com.github.giannigr.racmc.gameplay.loot;

import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.Rac1CrateBlock;
import com.github.giannigr.racmc.content.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.gameplay.worldgen.Rac1AuthoredObjects;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** One genuine destruction entry point. Falling/removal callbacks must not award separately. */
public final class Rac1CrateRewards {
    private Rac1CrateRewards() {}

    /** A validated non-block carrier uses the same durable ammo payout as the native block. */
    static boolean releaseAuthoredAmmo(ServerLevel level, Vec3 origin, UUID id, Entity cause) {
        int kind = Rac1Crates.AMMO.classNumber();
        if (!award(level, BlockPos.containing(origin), origin, id, 0, kind, cause)) return false;
        sound(level, origin.add(0, .375, 0), kind);
        com.github.giannigr.racmc.gameplay.effect.Rac1EffectTriggers.crateBreak(level, id, origin, kind);
        return true;
    }

    public static boolean destroy(ServerLevel level, BlockPos pos, BlockState expectedState,
                                  @Nullable Entity cause) {
        if (level.getBlockState(pos) != expectedState
                || !(expectedState.getBlock() instanceof Rac1CrateBlock)
                || !(level.getBlockEntity(pos) instanceof Rac1CrateBlockEntity crate)) return false;
        crate.initializeReward();
        if (!crate.consumeReward()) return false; // guard before any reentrant neighbor callbacks
        boolean eligible = Rac1AuthoredObjects.beginCrateBreak(level, crate);
        var id = crate.rewardId();
        int base = crate.rewardBase();
        boolean removed = false;
        try {
            removed = level.removeBlock(pos, false);
        } finally {
            if (!removed) crate.restoreReward();
            if (eligible) Rac1AuthoredObjects.finishCrateBreak(level, crate, removed);
        }
        if (!removed) return false;
        if (!eligible) return true; // Moved or stale authored carrier; its ordinary removal pays nothing.
        // Spawn admission/retries and collection are owned by a single saved ledger.
        int kind = ((Rac1CrateBlock) expectedState.getBlock()).definition().classNumber();
        if (!award(level, pos, net.minecraft.world.phys.Vec3.atBottomCenterOf(pos), id, base, kind, cause))
            return false;
        sound(level, net.minecraft.world.phys.Vec3.atCenterOf(pos), kind);
        com.github.giannigr.racmc.gameplay.effect.Rac1EffectTriggers.crateBreak(level, id,
                net.minecraft.world.phys.Vec3.atBottomCenterOf(pos), kind);
        return true;
    }

    /** Same placement incarnation and ledger as grounded destruction; never pays on transfer. */
    public static boolean destroy(ServerLevel level,
            net.minecraft.world.entity.item.FallingBlockEntity falling, @Nullable Entity cause) {
        if (falling.level() != level || falling.isRemoved()
                || !(falling.getBlockState().getBlock() instanceof Rac1CrateBlock block)) return false;
        var data = falling.blockData;
        if (data == null) data = falling.blockData = new net.minecraft.nbt.CompoundTag();
        if (data.getBoolean("BoltRewardConsumed")) return false;
        if (Rac1AuthoredObjects.isAuthoredFallingCrate(data)) {
            falling.discard();
            return true;
        }
        if (!data.hasUUID("BoltRewardId")) {
            data.putUUID("BoltRewardId", java.util.UUID.randomUUID());
            data.putInt("BoltRewardBase", Rac1BoltPayout.selectBase(block.definition().classNumber(),
                    new java.util.Random(level.random.nextLong())));
        }
        data.putBoolean("BoltRewardConsumed", true);
        var id = data.getUUID("BoltRewardId");
        int base = Math.max(0, data.getInt("BoltRewardBase"));
        falling.discard();
        if (!award(level, falling.blockPosition(), falling.position(), id, base, block.definition().classNumber(), cause))
            return false;
        sound(level, falling.position(), block.definition().classNumber());
        com.github.giannigr.racmc.gameplay.effect.Rac1EffectTriggers.crateBreak(level, id, falling.position(),
                block.definition().classNumber());
        return true;
    }

    private static boolean award(ServerLevel level, BlockPos pos, net.minecraft.world.phys.Vec3 position,
                              java.util.UUID id, int base, int classId, @Nullable Entity cause) {
        if (classId == 501) {
            // One cluster, never a bolt reward (including zero-value currency tombstones).
            return Rac1NanotechLedger.get(level).release(id, level, position);
        }
        boolean first = Rac1BoltLedger.get(level).rewardOnce(id, level, pos,
                Rac1BoltPayout.roll(base, new java.util.Random(level.random.nextLong())));
        if (first && classId == Rac1Crates.AMMO.classNumber()) {
            int roll = level.random.nextInt(BlasterAmmoCratePolicy.ROLL_BOUND);
            var stock = Rac1AmmoCrateRouting.forCause(level, cause);
            var ammo = stock.ammo().orElseThrow(); // Blaster is always registered; candidates were checked.
            int bundleUnits = stock.pickupUnits();
            int maxStackSize = ammo.getDefaultMaxStackSize();
            if (!BlasterAmmoCratePolicy.fitsNativeStack(bundleUnits, maxStackSize)) {
                RacMcMod.LOGGER.error("Unsupported ammo crate payout at {}: {} with bundle size {} cannot fit both possible payouts in a stack of max {}",
                        pos, stock.ammoId(), bundleUnits, maxStackSize);
                return true; // The destruction still owns its break presentation.
            }
            // Vanilla pickup; no shop cap, direct inventory grant, or retry after a spawn veto.
            int units = BlasterAmmoCratePolicy.unitsForRoll(roll, bundleUnits);
            var drop = Rac1CrateAmmoDrop.create(level, position, new ItemStack(ammo, units), id);
            drop.setDefaultPickUpDelay();
            level.addFreshEntity(drop);
        }
        return first;
    }

    private static void sound(ServerLevel level, net.minecraft.world.phys.Vec3 position, int classId) {
        // Only proven associations. Other crate classes are not silently bound to class500.
        var event = com.github.giannigr.racmc.games.rac1.audio.Rac1AudioEvent.crateBreak(classId);
        if (event != null) com.github.giannigr.racmc.games.rac1.audio.Rac1AudioSignal.emit(level, position, event);
    }
}
