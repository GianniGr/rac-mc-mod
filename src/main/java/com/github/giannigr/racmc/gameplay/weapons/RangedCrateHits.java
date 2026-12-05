package com.github.giannigr.racmc.gameplay.weapons;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.Rac1CrateBlock;
import com.github.giannigr.racmc.content.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.content.block.Rac1ExplosiveFuse;
import com.github.giannigr.racmc.content.block.Rac1FallingExplosive;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.weapons.bomb.Rac1Bomb;
import com.github.giannigr.racmc.gameplay.weapons.devastator.Rac1DevastatorMissile;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateRewards;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

/** Authorizes ranged crate mutation, independently of direct impact admission
 * or a verified blast-wave query. Never melee harvest or generic tagged terrain destruction.
 * Owner must be online/alive in this dimension. Launch payment is not refunded on impact veto.
 */
public final class RangedCrateHits {
    private record Attempt(UUID owner, UUID reward) {}
    private record ContactTick(long tick, Set<Attempt> attempted) {}
    private static final WeakHashMap<ServerLevel, ContactTick> contacts = new WeakHashMap<>();

    private RangedCrateHits() {}

    public static boolean ordinary(BlockState state) {
        return eligible(state) && !((Rac1CrateBlock) state.getBlock()).explosive();
    }

    public static boolean eligible(BlockState state) {
        var block = state.getBlock();
        // Registry hard deny precedes all content checks, even Creative and tag spoofing.
        if (BuiltInRegistries.BLOCK.getKey(block).toString().equals("racmc:gadgetron_vendor")) return false;
        if (!(block instanceof Rac1CrateBlock)) return false;
        return RacMcBlocks.crates().values().stream().anyMatch(holder -> holder.get() == block);
    }

    private static ServerPlayer owner(Projectile projectile, BlockPos pos) {
        if (!(projectile.level() instanceof ServerLevel level) || projectile.isRemoved()
                || !(projectile.getOwner() instanceof ServerPlayer player)
                || !mayContact(player, level, pos)) return null;
        return player;
    }

    private static boolean mayContact(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return present(player, level) && level.hasChunkAt(pos)
                && !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.mayInteract(player, pos)
                && !player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer());
    }

    private static boolean present(ServerPlayer player, ServerLevel level) {
        return player.isAlive() && !player.isRemoved() && player.level() == level && !player.isSpectator();
    }

    public static boolean activeOwner(ServerPlayer player, ServerLevel level) {
        return level.getServer().isSameThread() && !player.hasDisconnected()
                && level.getServer().getPlayerList().getPlayer(player.getUUID()) == player
                && present(player, level);
    }

    public static boolean activeOwner(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return activeOwner(player, level) && mayContact(player, level, pos);
    }

    private static synchronized boolean firstContact(ServerPlayer player, ServerLevel level, UUID rewardId) {
        var current = contacts.get(level);
        long tick = level.getGameTime();
        if (current == null || current.tick() != tick) {
            current = new ContactTick(tick, new HashSet<>());
            contacts.put(level, current);
        }
        // A veto for one player must not consume another player's permitted contact.
        return current.attempted().add(new Attempt(player.getUUID(), rewardId));
    }

    /** Caller supplies a contact already selected by an accepted, paid server-side attack. */
    public static boolean groundedOrdinary(ServerPlayer owner, ServerLevel level, BlockPos pos) {
        return groundedOrdinary(owner, level, pos, () -> true);
    }

    /** A held attack must still own its contact when the protection callback returns. */
    public static boolean groundedOrdinary(ServerPlayer owner, ServerLevel level, BlockPos pos, BooleanSupplier current) {
        pos = pos.immutable();
        if (!activeOwner(owner, level, pos) || !current.getAsBoolean()) return false;
        var state = level.getBlockState(pos);
        if (!ordinary(state) || !(level.getBlockEntity(pos) instanceof Rac1CrateBlockEntity crate)
                || crate.isRemoved() || crate.rewardConsumed()) return false;
        crate.initializeReward();
        var id = crate.rewardId();
        if (id == null || !firstContact(owner, level, id)
                || NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, owner)).isCanceled()) return false;
        if (!activeOwner(owner, level, pos) || level.getBlockState(pos) != state
                || level.getBlockEntity(pos) != crate || crate.isRemoved() || crate.rewardConsumed()
                || !id.equals(crate.rewardId()) || !ordinary(state) || !current.getAsBoolean()) return false;
        Rac1CrateRewards.destroy(level, pos, state, owner);
        return level.getBlockEntity(pos) != crate;
    }

    /** Falling crates carry the same reward incarnation; the carrier's cell is protection context only. */
    public static boolean airborneOrdinary(ServerPlayer owner, ServerLevel level, FallingBlockEntity carrier) {
        return airborneOrdinary(owner, level, carrier, () -> true);
    }

    /** A held attack must still own its contact when the protection callback returns. */
    public static boolean airborneOrdinary(ServerPlayer owner, ServerLevel level, FallingBlockEntity carrier,
                                          BooleanSupplier current) {
        var pos = carrier.blockPosition();
        if (!activeOwner(owner, level, pos) || carrier.level() != level || carrier.isRemoved()
                || !current.getAsBoolean()) return false;
        var state = carrier.getBlockState();
        var data = carrier.blockData;
        if (!ordinary(state) || data == null || !data.hasUUID("BoltRewardId")
                || data.getBoolean("BoltRewardConsumed")) return false;
        var id = data.getUUID("BoltRewardId");
        var position = carrier.position();
        if (!firstContact(owner, level, id)
                || NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, owner)).isCanceled()) return false;
        if (!activeOwner(owner, level, pos) || carrier.isRemoved() || carrier.level() != level
                || carrier.getBlockState() != state || carrier.blockData != data || !position.equals(carrier.position())
                || !data.hasUUID("BoltRewardId") || !id.equals(data.getUUID("BoltRewardId"))
                || data.getBoolean("BoltRewardConsumed") || !ordinary(state) || !current.getAsBoolean()) return false;
        Rac1CrateRewards.destroy(level, carrier, owner);
        return carrier.isRemoved();
    }

    public static boolean redCrate(BlockState state) {
        return state.is(RacMcBlocks.crate(Rac1Crates.EXPLOSIVE).get());
    }

    public enum Fuse {
        SHORT, IMPACT
    }

    /** Captures the selected incarnation before a projectile, damage, or other external callback. */
    public static @Nullable Contact capture(ServerLevel level, @Nullable HitResult hit) {
        if (hit instanceof BlockHitResult block && hit.getType() == HitResult.Type.BLOCK)
            return capture(level, block.getBlockPos());
        if (hit instanceof EntityHitResult direct && direct.getEntity() instanceof FallingBlockEntity carrier)
            return capture(level, carrier);
        return null;
    }

    /** Match a repeat geometric sample to the original direct collision, including its endpoint. */
    public static boolean sameHit(HitResult original, @Nullable HitResult next) {
        if (next == null || original.getType() != next.getType()
                || !original.getLocation().equals(next.getLocation())) return false;
        if (original instanceof BlockHitResult block && next instanceof BlockHitResult other)
            return block.getBlockPos().equals(other.getBlockPos()) && block.getDirection() == other.getDirection();
        if (original instanceof TriangleRays.MeshHit mesh && next instanceof TriangleRays.MeshHit other)
            return mesh.triangle().equals(other.triangle());
        return original instanceof EntityHitResult direct && next instanceof EntityHitResult other
                && direct.getEntity() == other.getEntity();
    }

    public static @Nullable Contact capture(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos)) return null;
        var state = level.getBlockState(pos);
        if (!eligible(state) || !(level.getBlockEntity(pos) instanceof Rac1CrateBlockEntity crate)
                || crate.isRemoved() || crate.rewardConsumed()) return null;
        return new Contact(level, pos.immutable(), state, crate, null, null, crate.rewardId(), null);
    }

    public static @Nullable Contact capture(ServerLevel level, FallingBlockEntity carrier) {
        var state = carrier.getBlockState();
        var data = carrier.blockData;
        if (carrier.isRemoved() || carrier.level() != level || level.getEntity(carrier.getUUID()) != carrier
                || !eligible(state) || data == null || !data.hasUUID("BoltRewardId")
                || data.getBoolean("BoltRewardConsumed")) return null;
        return new Contact(level, carrier.blockPosition(), state, null, carrier, data,
                data.getUUID("BoltRewardId"), carrier.position());
    }

    /** Only callers with an admitted attack and its geometry may commit a captured contact. */
    public static final class Contact {
        private final ServerLevel level;
        private final BlockPos pos;
        private final BlockState state;
        private final @Nullable Rac1CrateBlockEntity crate;
        private final @Nullable FallingBlockEntity carrier;
        private final @Nullable CompoundTag data;
        private final @Nullable Vec3 position;
        private final @Nullable UUID rewardId;

        private Contact(ServerLevel level, BlockPos pos, BlockState state, @Nullable Rac1CrateBlockEntity crate,
                        @Nullable FallingBlockEntity carrier, @Nullable CompoundTag data, @Nullable UUID rewardId,
                        @Nullable Vec3 position) {
            this.level = level;
            this.pos = pos;
            this.state = state;
            this.crate = crate;
            this.carrier = carrier;
            this.data = data;
            this.rewardId = rewardId;
            this.position = position;
        }

        public boolean stillCurrent() {
            return sameIncarnation(rewardId);
        }

        /** A held or homing attack may keep tracking the same crate as its carrier moves. */
        public boolean sameTarget(@Nullable Contact other) {
            return other != null && level == other.level && state == other.state && crate == other.crate
                    && carrier == other.carrier && data == other.data && Objects.equals(rewardId, other.rewardId);
        }

        private boolean sameIncarnation(@Nullable UUID id) {
            if (!level.hasChunkAt(pos)) return false;
            if (crate != null) {
                return level.getBlockState(pos) == state && level.getBlockEntity(pos) == crate
                        && !crate.isRemoved() && !crate.rewardConsumed() && Objects.equals(id, crate.rewardId());
            }
            return !carrier.isRemoved() && carrier.level() == level && level.getEntity(carrier.getUUID()) == carrier
                    && carrier.getBlockState() == state && carrier.position().equals(position)
                    && carrier.blockData == data && data.hasUUID("BoltRewardId")
                    && Objects.equals(id, data.getUUID("BoltRewardId")) && !data.getBoolean("BoltRewardConsumed");
        }

        /** Ordinary crates use the existing protected reward path; red crates only accept a fuse change. */
        public boolean commit(ServerPlayer owner, Fuse fuse, BooleanSupplier current) {
            if (!activeOwner(owner, level, pos) || !current.getAsBoolean() || !stillCurrent()) return false;
            if (ordinary(state)) {
                return crate != null ? groundedOrdinary(owner, level, pos, current)
                        : airborneOrdinary(owner, level, carrier, current);
            }
            if (!allowMutation(owner, current, true)) return false;
            boolean impact = fuse == Fuse.IMPACT;
            return crate != null ? weaponHit(level, owner, crate, impact)
                    : weaponHit(level, owner, carrier, data, impact);
        }

        /** Bomb Glove owns its fuse exclusively; ordinary rewards still use the same path. */
        public boolean commitBomb(Rac1Bomb bomb, BooleanSupplier current) {
            var owner = bomb.acceptedOwner();
            if (owner == null) return false;
            BooleanSupplier accepted = () -> bomb.acceptedOwner() == owner && current.getAsBoolean();
            if (ordinary(state)) return commit(owner, Fuse.SHORT, accepted);
            if (!allowMutation(owner, accepted, true)) return false;
            if (crate != null) {
                if (!crate.fuse.armFromBomb(owner.getUUID(), level.getGameTime())) return false;
                crate.sync();
            } else if (carrier instanceof Rac1FallingExplosive explosive) {
                return explosive.armFromBomb(owner.getUUID());
            } else {
                var legacy = new Rac1ExplosiveFuse();
                legacy.load(data);
                if (!legacy.armFromBomb(owner.getUUID(), level.getGameTime())) return false;
                legacy.save(data);
            }
            return true;
        }

        /** The blast adapter applies this to its captured crate candidates, including the emitter. */
        public boolean allowBlastMutation(ServerPlayer owner, BooleanSupplier current) {
            return allowMutation(owner, current, false);
        }

        private boolean allowMutation(ServerPlayer owner, BooleanSupplier current, boolean direct) {
            if (!activeOwner(owner, level, pos) || !current.getAsBoolean() || !stillCurrent()) return false;
            if (crate != null) crate.initializeReward();
            UUID id = crate != null ? crate.rewardId() : rewardId;
            return id != null && (!direct || firstContact(owner, level, id))
                    && !NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, owner)).isCanceled()
                    && activeOwner(owner, level, pos) && current.getAsBoolean() && sameIncarnation(id);
        }
    }

    private static boolean weaponHit(ServerLevel level, ServerPlayer player, Rac1CrateBlockEntity crate,
                                     boolean impact) {
        if (!crate.fuse.weaponHit(player.getUUID(), impact, () -> 5 + level.random.nextInt(11), level.getGameTime()))
            return false;
        crate.sync();
        return true;
    }

    private static boolean weaponHit(ServerLevel level, ServerPlayer player, FallingBlockEntity carrier,
                                     CompoundTag data, boolean impact) {
        if (carrier instanceof Rac1FallingExplosive explosive) return explosive.weaponHit(player.getUUID(), impact);
        // Legacy vanilla carrier: the next migration or landing owns transfer of this overlay.
        var fuse = new Rac1ExplosiveFuse();
        fuse.load(data);
        if (!fuse.weaponHit(player.getUUID(), impact, () -> 5 + level.random.nextInt(11), level.getGameTime()))
            return false;
        fuse.save(data);
        return true;
    }

    /** Captures only the directly contacted red incarnation, before the projectile impact hook. */
    public static @Nullable DevastatorRedContact captureDevastatorRed(Rac1DevastatorMissile missile, HitResult hit) {
        var player = missile.acceptedOwner();
        if (player == null) return null;
        var level = player.serverLevel();
        if (hit instanceof BlockHitResult block) {
            var pos = block.getBlockPos();
            if (!level.hasChunkAt(pos)) return null;
            var state = level.getBlockState(pos);
            if (!redCrate(state) || !(level.getBlockEntity(pos) instanceof Rac1CrateBlockEntity crate)) return null;
            var id = crate.rewardId();
            if (id == null || crate.rewardConsumed()) return null;
            return new DevastatorRedContact(missile, player, pos, state, hit.getLocation(), new GroundedRed(crate, id));
        }
        if (hit instanceof EntityHitResult entity && entity.getEntity() instanceof FallingBlockEntity carrier) {
            var state = carrier.getBlockState();
            var data = carrier.blockData;
            if (!redCrate(state) || data == null || !data.hasUUID("BoltRewardId")) return null;
            var contact = new DevastatorRedContact(missile, player, carrier.blockPosition(), state, hit.getLocation(),
                    new FallingRed(carrier, data, data.getUUID("BoltRewardId"), carrier.position()));
            return contact.stillCurrent() ? contact : null;
        }
        return null;
    }

    public static final class DevastatorRedContact {
        private final Rac1DevastatorMissile missile;
        private final ServerPlayer player;
        private final ServerLevel level;
        private final BlockPos pos;
        private final BlockState state;
        private final Vec3 point;
        private final RedCrate target;

        private DevastatorRedContact(Rac1DevastatorMissile missile, ServerPlayer player, BlockPos pos,
                                     BlockState state, Vec3 point, RedCrate target) {
            this.missile = missile;
            this.player = player;
            this.level = player.serverLevel();
            this.pos = pos.immutable();
            this.state = state;
            this.point = point;
            this.target = target;
        }

        public boolean stillCurrent() {
            return missile.acceptedOwner() == player && level.hasChunkAt(pos)
                    && target.stillCurrent(level, pos, state, point);
        }

        public boolean arm() {
            return arm(() -> true);
        }

        public boolean arm(BooleanSupplier current) {
            if (!authorized() || !current.getAsBoolean()) return false;
            if (NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, player)).isCanceled()) return false;
            return authorized() && current.getAsBoolean() && target.arm(level, player);
        }

        private boolean authorized() {
            return owner(missile, pos) == player && missile.acceptedContactOwner(point) == player && stillCurrent();
        }
    }

    private interface RedCrate {
        boolean stillCurrent(ServerLevel level, BlockPos pos, BlockState state, Vec3 point);
        boolean arm(ServerLevel level, ServerPlayer owner);
    }

    private record GroundedRed(Rac1CrateBlockEntity crate, UUID rewardId) implements RedCrate {
        @Override public boolean stillCurrent(ServerLevel level, BlockPos pos, BlockState state, Vec3 point) {
            return !crate.isRemoved() && level.getBlockState(pos) == state && level.getBlockEntity(pos) == crate
                    && rewardId.equals(crate.rewardId()) && !crate.rewardConsumed();
        }

        @Override public boolean arm(ServerLevel level, ServerPlayer owner) {
            return weaponHit(level, owner, crate, true);
        }
    }

    private record FallingRed(FallingBlockEntity carrier, CompoundTag data, UUID rewardId, Vec3 position)
            implements RedCrate {
        @Override public boolean stillCurrent(ServerLevel level, BlockPos pos, BlockState state, Vec3 point) {
            return !carrier.isRemoved() && carrier.level() == level && level.getEntity(carrier.getUUID()) == carrier
                    && carrier.getBlockState() == state && carrier.blockPosition().equals(pos)
                    && carrier.position().equals(position) && carrier.getBoundingBox().inflate(1.0E-6).contains(point)
                    && carrier.blockData == data && data.hasUUID("BoltRewardId")
                    && rewardId.equals(data.getUUID("BoltRewardId"))
                    && (!data.contains("BoltRewardConsumed") || data.contains("BoltRewardConsumed", Tag.TAG_BYTE)
                        && !data.getBoolean("BoltRewardConsumed"));
        }

        @Override public boolean arm(ServerLevel level, ServerPlayer owner) {
            return weaponHit(level, owner, carrier, data, true);
        }
    }

    public static boolean grounded(Projectile projectile, BlockPos pos) {
        return grounded(projectile,pos,false);
    }

    public static boolean groundedBomb(com.github.giannigr.racmc.gameplay.weapons.bomb.Rac1Bomb bomb,BlockPos pos) {
        return grounded(bomb,pos,true);
    }

    private static boolean grounded(Projectile projectile, BlockPos pos,boolean bomb) {
        var player = owner(projectile, pos);
        if (player == null) return false;
        var level = player.serverLevel();
        var state = level.getBlockState(pos);
        if (!eligible(state) || !(level.getBlockEntity(pos) instanceof Rac1CrateBlockEntity crate)) return false;
        crate.initializeReward();
        var id = crate.rewardId();
        if (NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(level, pos, state, player)).isCanceled()) return false;
        if (owner(projectile, pos) != player || level.getBlockState(pos) != state
                || level.getBlockEntity(pos) != crate || !id.equals(crate.rewardId()) || !eligible(state)) return false;
        if (((Rac1CrateBlock) state.getBlock()).explosive()) {
            if (bomb) {
                var accepted=(com.github.giannigr.racmc.gameplay.weapons.bomb.Rac1Bomb) projectile;
                if (accepted.acceptedOwner()!=player || !crate.fuse.armFromBomb(player.getUUID(),level.getGameTime())) return false;
                crate.sync();
                return true;
            }
            weaponHit(level, player, crate, false);
            return true; // contact handled, NEVER contact removal or reward
        }
        Rac1CrateRewards.destroy(level, pos, state, projectile);
        return level.getBlockEntity(pos) != crate;
    }

    public static boolean airborne(Projectile projectile, FallingBlockEntity carrier) {
        return airborne(projectile,carrier,false);
    }

    public static boolean airborneBomb(com.github.giannigr.racmc.gameplay.weapons.bomb.Rac1Bomb bomb,FallingBlockEntity carrier) {
        return airborne(bomb,carrier,true);
    }

    private static boolean airborne(Projectile projectile, FallingBlockEntity carrier,boolean bomb) {
        var pos = carrier.blockPosition();
        var player = owner(projectile, pos);
        if (player == null || carrier.level() != projectile.level() || carrier.isRemoved()) return false;
        var state = carrier.getBlockState();
        if (!eligible(state) || carrier.blockData == null || !carrier.blockData.hasUUID("BoltRewardId")
                || carrier.blockData.getBoolean("BoltRewardConsumed")) return false;
        var data = carrier.blockData;
        var id = data.getUUID("BoltRewardId");
        var position = carrier.position();
        // Real BreakEvent at the carrier cell with its captured state: protection plugins may
        // veto. It does not claim that the carrier has become a block or mutate terrain there.
        if (NeoForge.EVENT_BUS.post(new BlockEvent.BreakEvent(player.serverLevel(), pos, state, player)).isCanceled())
            return false;
        if (owner(projectile, pos) != player || carrier.isRemoved() || carrier.level() != player.level()
                || carrier.getBlockState() != state || carrier.blockData != data
                || !id.equals(data.getUUID("BoltRewardId")) || data.getBoolean("BoltRewardConsumed")
                || !position.equals(carrier.position()) || !eligible(state)) return false;
        if (((Rac1CrateBlock) state.getBlock()).explosive()) {
            if (bomb) {
                var accepted=(com.github.giannigr.racmc.gameplay.weapons.bomb.Rac1Bomb) projectile;
                if (accepted.acceptedOwner()!=player) return false;
                if (carrier instanceof com.github.giannigr.racmc.content.block.Rac1FallingExplosive explosive)
                    return explosive.armFromBomb(player.getUUID());
                var fuse=new com.github.giannigr.racmc.content.block.Rac1ExplosiveFuse();
                fuse.load(data);
                if (!fuse.armFromBomb(player.getUUID(),player.serverLevel().getGameTime())) return false;
                fuse.save(data);
                return true;
            }
            weaponHit(player.serverLevel(), player, carrier, data, false);
            return true;
        }
        Rac1CrateRewards.destroy(player.serverLevel(), carrier, projectile);
        return carrier.isRemoved();
    }
}
