package com.github.giannigr.racmc.content.item;

import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.gameplay.weapons.BlasterAmmo;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The firing of the Blaster on the server.
 *
 * <p>The server is the only place where the Blaster fires: the client never spawns an arrow of
 * its own, so a shot cannot be seen twice and cannot be predicted wrongly. The player holds the
 * trigger, the item is used, and the shots are fired while the item is used.
 *
 * <p>The rules of the weapon are the rules of {@link Rac1FirePolicy}: the creative mode fires
 * without ammunition, the survival mode and the adventure mode need one Blaster Ammo item for every
 * shot, and the spectator mode never fires. A weapon without ammunition clicks instead of firing.
 *
 * <p>The weapon is fired with the main hand only. The shot leaves the mouth of the Blaster in the
 * main hand, and the arrow of the game of blocks is made from that very stack of the Blaster, so
 * that the arrow never carries an empty weapon.
 *
 * <p>The arrows of the Blaster are the arrows of the game. They are marked in the data of the
 * entity, so that only they are removed after {@link Rac1ArrowLifetime#LIFETIME_TICKS} ticks. The
 * arrows of the game keep their own life, and the life of the arrows of the game is not touched.
 *
 * <p>The arrow of the Blaster is a kind of arrow of its own: it flies straight, without the fall
 * of the arrows of the game, and every client knows which arrows the Blaster fired. The arrows of
 * the bow, of the crossbow and of the other mods keep their own kind and their own fall.
 */
public final class Rac1BlasterServer {

    /**
     * The speed of the arrow of the Blaster, in blocks per tick.
     *
     * <p>The arrow of the game flies at about three blocks per tick when a bow is drawn to its
     * full power. The bolt of the Blaster is quicker than that, but two blocks per tick is the
     * value of the proof of concept.
     */
    public static final float ARROW_SPEED = 2.0f;

    /** The volume of the click of the empty weapon. */
    public static final float DRY_FIRE_VOLUME = 0.7f;

    /** The distance the ray of the eyes of the player is followed, in blocks. */
    public static final double SHOT_RANGE = 100.0;

    /** The key of the marker of the arrows of the Blaster in the data of the entity. */
    private static final String MARKER = "racmcBlaster";

    /** The key of the tick of the birth of the arrow in the data of the entity. */
    private static final String BIRTH = "racmcBlasterBirth";

    /** The key of the tick of the last shot of a player in the data of the player. */
    private static final String LAST_SHOT = "racmcBlasterLastShot";

    /** The key of the tick of the last click of the empty weapon in the data of a player. */
    private static final String LAST_CLICK = "racmcBlasterLastClick";
    private static final String CLICKED = "racmcBlasterClicked";
    private static final String LAST_ATTEMPT = "racmcBlasterLastAttempt";

    private Rac1BlasterServer() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Fires the first shot of a burst.
     *
     * <p>The first shot is fired at once, when the trigger is pulled. The weapon keeps being used
     * afterwards, so that the shots of the burst follow.
     *
     * <p>The weapon is fired with the main hand only. When the Blaster is not in the main hand,
     * no shot is made and the weapon is not used.
     *
     * @param level the level the player is in
     * @param player the player that pulled the trigger
     * @return {@code false} when the mouth of the weapon is blocked and no shot was made
     */
    public static boolean fireFirstShot(Level level, Player player) {
        if (!validOwner(level, player)) {
            stopInvalidOwner(player);
            return false;
        }
        if (!blasterInMainHand(player)) {
            // The Blaster is not in the main hand: no shot is made and the weapon is not used.
            return false;
        }
        if (isFiring(player)) {
            // The trigger was pulled again while the burst is already running. The shot of the
            // burst is not fired twice, and the state of the burst is not touched.
            return true;
        }
        Rac1BurstState state = stateOf(player);
        long now = level.getGameTime();
        CompoundTag input = player.getPersistentData();
        // Duplicate packets in the same server tick cannot create a second immediate pull.
        if (input.contains(LAST_ATTEMPT) && input.getLong(LAST_ATTEMPT) == now) return false;
        input.putLong(LAST_ATTEMPT, now);
        state.beginPull();
        boolean fired;
        switch (Rac1FirePolicy.evaluate(modeOf(player), BlasterAmmo.count(player),
                Rac1FirePolicy.Hand.MAIN)) {
            case FIRE_WITHOUT_AMMO -> fired = fire(level, player, state, now, false);
            case FIRE_WITH_AMMO -> fired = fire(level, player, state, now, true);
            case DRY_FIRE -> {
                dryFire(level, player, state, now);
                fired = false;
            }
            case BLOCKED -> {
                // The spectator mode never fires and never clicks.
                fired = false;
            }
            default -> fired = false;
        }
        saveState(player, state);
        return fired;
    }

    /**
     * Fires the shots of a burst while the trigger is held.
     *
     * <p>The method is called once per tick of the server. A shot is only fired when the time of
     * the shot is due, so that the weapon fires ten shots a second and not twenty.
     *
     * <p>The burst only runs while the Blaster is used with the main hand. A burst that was
     * started in the other hand never fires.
     *
     * @param level the level the player is in
     * @param player the player that holds the trigger
     */
    public static void fireWhileHeld(Level level, Player player) {
        if (!validOwner(level, player)) {
            stopInvalidOwner(player);
            return;
        }
        if (!isFiring(player)) {
            // The Blaster is not used with the main hand: the burst does not fire.
            return;
        }
        Rac1BurstState state = stateOf(player);
        long now = level.getGameTime();
        if (!state.shotDue(now)) {
            return;
        }
        switch (Rac1FirePolicy.evaluate(modeOf(player), BlasterAmmo.count(player),
                Rac1FirePolicy.Hand.MAIN)) {
            case FIRE_WITHOUT_AMMO -> fire(level, player, state, now, false);
            case FIRE_WITH_AMMO -> fire(level, player, state, now, true);
            case DRY_FIRE -> dryFire(level, player, state, now);
            case BLOCKED -> {
                player.stopUsingItem();
                if (player instanceof ServerPlayer server)
                    com.github.giannigr.racmc.gameplay.weapons.RangedFireSessions.reject(server);
            }
        }
        saveState(player, state);
    }

    /**
     * Whether the Blaster is in the main hand of a player.
     *
     * @param player the player
     * @return {@code true} when the main hand of the player holds the Blaster
     */
    public static boolean blasterInMainHand(Player player) {
        return player.getMainHandItem().is(RacMcItems.BLASTER.get());
    }

    /**
     * Whether a player fires the Blaster with the main hand at the moment.
     *
     * <p>The player fires the weapon when the weapon is used with the main hand and when the main
     * hand holds the Blaster. The state of the use is the state of the server, so the answer is
     * the same on every client.
     *
     * @param player the player
     * @return {@code true} when the player fires the Blaster with the main hand
     */
    public static boolean isFiring(Player player) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND
                && blasterInMainHand(player);
    }

    /** Admission belongs to a live server-side owner in this exact world, not a stale callback. */
    private static boolean validOwner(Level level, Player player) {
        return !level.isClientSide() && player instanceof ServerPlayer server && player.level() == level
                && !Rac1GoldBoltStage.blocks(server)
                && player.isAlive() && !player.isRemoved() && !player.isSpectator();
    }

    private static void stopInvalidOwner(Player player) {
        player.stopUsingItem();
        resetBurst(player);
        if (player instanceof ServerPlayer server)
            com.github.giannigr.racmc.gameplay.weapons.RangedFireSessions.reject(server);
    }

    /**
     * Forgets the burst of a player.
     *
     * <p>The burst is forgotten when the trigger is released, so that the next pull of the
     * trigger fires at once.
     *
     * @param player the player that released the trigger
     */
    public static void resetBurst(Player player) {
        Rac1BurstState state = stateOf(player);
        state.reset();
        saveState(player, state);
    }

    /**
     * The way of play of a player.
     *
     * @param player the player
     * @return the way of play of the player
     */
    public static Rac1GameMode modeOf(Player player) {
        if (player instanceof ServerPlayer server) {
            return switch (server.gameMode.getGameModeForPlayer()) {
                case CREATIVE -> Rac1GameMode.CREATIVE;
                case SURVIVAL -> Rac1GameMode.SURVIVAL;
                case ADVENTURE -> Rac1GameMode.ADVENTURE;
                case SPECTATOR -> Rac1GameMode.SPECTATOR;
            };
        }
        return Rac1GameMode.SURVIVAL;
    }

    /**
     * Fires a shot of the Blaster.
     *
     * @param level the level the player is in
     * @param player the player that fires
     * @param state the bookkeeping of the burst
     * @param now the tick of the shot
     * @param withAmmo whether one Blaster Ammo item is consumed for the shot
     * @return {@code true} when the shot was made
     */
    private static boolean fire(Level level, Player player, Rac1BurstState state, long now,
                                boolean withAmmo) {
        if (!validOwner(level, player)) {
            state.reset();
            stopInvalidOwner(player);
            return false;
        }
        ItemStack heldWeapon = player.getMainHandItem();
        boolean fired = com.github.giannigr.racmc.gameplay.weapons.FireService.fire(
                () -> validOwner(level, player) ? reserveAmmo(player, withAmmo) : null,
                new com.github.giannigr.racmc.gameplay.weapons.FireService.ProjectileFactory<Rac1BlasterArrow>() {
                    public Rac1BlasterArrow prepare() {
                        return validOwner(level, player) ? spawnArrow(level, (ServerPlayer) player) : null;
                    }
                    public boolean admit(Rac1BlasterArrow arrow) {
                        // EntityJoinLevelEvent may synchronously kill/remove/transfer the owner.
                        // Reject before transaction commit/feedback and refund only its reservation.
                        return validOwner(level, player) && level.addFreshEntity(arrow)
                                && validOwner(level, player)
                                && (!arrow.isGold() || !arrow.isRemoved() && player.getMainHandItem() == heldWeapon);
                    }
                    public void discard(Rac1BlasterArrow arrow) { arrow.discard(); }
                }, arrow -> {
                    state.recordShot(now);
                    com.github.giannigr.racmc.gameplay.effect.Rac1EffectTriggers.shot(arrow);
                    if (player instanceof ServerPlayer server)
                        com.github.giannigr.racmc.gameplay.weapons.RangedFireSessions.accepted(server);
                });
        if (!validOwner(level, player)) {
            // If death happened in already-accepted feedback, the live shot stays paid; never
            // refund a committed shot, but do not let its callback restart item use/session.
            state.reset();
            stopInvalidOwner(player);
            return fired;
        }
        if (!fired) {
            player.stopUsingItem();
            if (player instanceof ServerPlayer server)
                com.github.giannigr.racmc.gameplay.weapons.RangedFireSessions.reject(server);
        }
        return fired;
    }

    /**
     * Plays the click of the empty weapon.
     *
     * <p>The click is played on the server, so that it is heard by the player that fired and by
     * the players around, and it is played once only: the bookkeeping of the burst holds the
     * click of a pull of the trigger and the bound on its rate.
     *
     * @param level the level the player is in
     * @param player the player that holds the empty weapon
     * @param state the bookkeeping of the burst
     * @param now the tick of the click
     */
    private static void dryFire(Level level, Player player, Rac1BurstState state, long now) {
        if (!validOwner(level, player)) {
            state.reset();
            stopInvalidOwner(player);
            return;
        }
        if (player instanceof ServerPlayer server)
            com.github.giannigr.racmc.gameplay.weapons.RangedFireSessions.reject(server);
        if (!state.dryClickAllowed(now)) {
            return;
        }
        state.recordDryClick(now);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.LEVER_CLICK,
                SoundSource.PLAYERS, DRY_FIRE_VOLUME, 1.0f);
    }

    /**
     * Spawns the arrow of a shot of the Blaster.
     *
     * <p>The arrow is an arrow of the game: it flies with the drag of the game, it hits with the
     * damage of the game, and it is never picked up. It does not fall: the arrow of the Blaster
     * flies straight, in the direction it was shot at. The drag of the game of blocks is a
     * measure of the speed alone, so the direction of the flight does not change.
     *
     * <p>The arrow leaves the mouth of the weapon and not the head of the shooter: the place of
     * the mouth is built out of the frame of the weapon and out of the place of the player, and it
     * is the same place the weapon is drawn at in the third person. When the mouth of the weapon
     * stands inside a wall, or when the way from the eyes of the player to the mouth is blocked,
     * no shot is made at all: the shot is not made through a wall, no ammunition is used and the
     * weapon stops being used, so that the shot is not drawn either.
     *
     * @param level the level the player is in
     * @param player the player that fires
     * @return the arrow, or {@code null} when the shot is blocked
     */
    private static Rac1BlasterArrow spawnArrow(Level level, ServerPlayer player) {
        // The weapon the shot was fired from is the stack of the Blaster in the main hand. The
        // arrow of the game of blocks refuses an empty weapon, so a shot is only made when the
        // main hand really holds the Blaster: no weapon is ever made up.
        ItemStack weapon = player.getMainHandItem();
        if (weapon.isEmpty() || !weapon.is(RacMcItems.BLASTER.get())) {
            return null;
        }
        // The mouth of the weapon, in the world. The place is built out of the frame of the
        // weapon and out of the place of the player, and it is the same place the weapon is
        // drawn at in the third person.
        Rac1BlasterGrip.Point muzzle = Rac1BlasterGrip.muzzle(
                com.github.giannigr.racmc.gameplay.weapons.RangedPlayerPose.of(player, 1,
                        com.github.giannigr.racmc.gameplay.weapons.RangedSkin.server(player)));
        Vec3 spawn = new Vec3(muzzle.x(), muzzle.y(), muzzle.z());
        Vec3 eyes = player.getEyePosition();
        if (Rac1BlasterObstruction.blocked(worldOf(level, player), new double[] { eyes.x, eyes.y,
                eyes.z }, new double[] { spawn.x, spawn.y, spawn.z })) {
            return null;
        }
        Vec3 target = target(player, eyes);
        Rac1BlasterGrip.Direction direction = Rac1BlasterGrip.direction(spawn.x, spawn.y, spawn.z,
                target.x, target.y, target.z);
        Rac1BlasterArrow arrow = new Rac1BlasterArrow(RacMcEntities.BLASTER_ARROW.get(), level,
                player, Rac1GoldWeaponVariants.isGoldForUse(player, Rac1GoldWeapon.BLASTER, weapon));
        arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
        arrow.setPos(spawn.x, spawn.y, spawn.z);
        if (direction.x() != 0.0 || direction.y() != 0.0 || direction.z() != 0.0) {
            arrow.shoot(direction.x(), direction.y(), direction.z(), ARROW_SPEED, 0.0f);
        } else {
            arrow.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0f, ARROW_SPEED,
                    0.0f);
        }
        CompoundTag data = arrow.getPersistentData();
        data.putBoolean(MARKER, true);
        data.putLong(BIRTH, level.getGameTime());
        return arrow;
    }

    /**
     * The look of a player.
     *
     * <p>The weapon is held by the arm of the player, and the arm follows the body of the player.
     * The turn of the head of the player around the body is therefore the turn that matters for
     * the weapon, and the turn of the body of the player is the turn of the weapon in the world.
     *
     * @param player the player
     * @return the look of the player
     */
    private static Rac1BlasterGrip.Look lookOf(Player player) {
        return new Rac1BlasterGrip.Look(
                Mth.wrapDegrees(player.getYRot() - player.yBodyRot), player.getXRot(),
                player.yBodyRot);
    }

    /**
     * The world a shot of the Blaster is made in.
     *
     * @param level the level the player is in
     * @param player the player that fires
     * @return the world
     */
    private static Rac1BlasterObstruction.World worldOf(Level level, Player player) {
        return new Rac1BlasterObstruction.World() {

            @Override
            public boolean solidAt(double x, double y, double z) {
                return isSolid(level, new Vec3(x, y, z));
            }

            @Override
            public boolean pathBlocked(double fromX, double fromY, double fromZ, double toX,
                                       double toY, double toZ) {
                ClipContext context = new ClipContext(new Vec3(fromX, fromY, fromZ),
                        new Vec3(toX, toY, toZ), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                        player);
                return !TriangleRays.misses(TriangleRays.clip(level, context));
            }
        };
    }

    /**
     * The place the shot of the Blaster goes to.
     *
     * <p>The shot goes to the place the player looks at: the ray of the eyes of the player is
     * followed, and the shot goes from the mouth of the weapon to the place where the ray met
     * something.
     *
     * @param player the player that fires
     * @param eyes the place of the eyes of the player
     * @return the place the shot goes to
     */
    private static Vec3 target(Player player, Vec3 eyes) {
        if (LevelTriangleMeshes.get(player.level()).isPresent()) {
            return TriangleRays.clip(player.level(), new ClipContext(eyes,
                    eyes.add(player.getViewVector(1).scale(SHOT_RANGE)),
                    ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player)).getLocation();
        }
        HitResult trace = player.pick(SHOT_RANGE, 1.0f, false);
        if (trace.getType() == HitResult.Type.MISS) {
            return eyes.add(player.getLookAngle().scale(SHOT_RANGE));
        }
        return trace.getLocation();
    }

    /**
     * Whether a place is inside a block that stops a shot.
     *
     * @param level the level the place is in
     * @param place the place
     * @return {@code true} when the place is inside a block
     */
    private static boolean isSolid(Level level, Vec3 place) {
        BlockPos block = BlockPos.containing(place);
        BlockState state = level.getBlockState(block);
        return !state.isAir() && state.blocksMotion();
    }

    /** Reserve exactly one Blaster Ammo item offhand-first, or a no-op for Creative. */
    private static com.github.giannigr.racmc.gameplay.weapons.FireService.AmmoReservation reserveAmmo(
            Player player, boolean withAmmo) {
        ItemStack reserved = ItemStack.EMPTY;
        int selected = -1;
        if (!withAmmo) return new com.github.giannigr.racmc.gameplay.weapons.FireService.AmmoReservation() {
            public void commit() {}
            public void refund() {}
        };
        ItemStack offhand = player.getOffhandItem();
        if (BlasterAmmo.matches(offhand)) {
            reserved = offhand.split(1);
        } else {
            for (int index = 0; index < player.getInventory().items.size(); index++) {
                ItemStack stack = player.getInventory().items.get(index);
                if (BlasterAmmo.matches(stack)) {
                    reserved = stack.split(1);
                    selected = index;
                    break;
                }
            }
        }
        if (reserved.isEmpty()) return null;
        ItemStack payment = reserved;
        int sourceSlot = selected;
        return new com.github.giannigr.racmc.gameplay.weapons.FireService.AmmoReservation() {
            private boolean resolved;
            public void commit() { resolved = true; }
            public void refund() {
                if (resolved) return;
                resolved = true;
                ItemStack current = sourceSlot < 0 ? player.getOffhandItem()
                        : player.getInventory().items.get(sourceSlot);
                if (current.isEmpty()) {
                    if (sourceSlot < 0) player.setItemInHand(InteractionHand.OFF_HAND, payment);
                    else player.getInventory().items.set(sourceSlot, payment);
                } else if (ItemStack.isSameItemSameComponents(current, payment)
                        && current.getCount() < current.getMaxStackSize()) {
                    current.grow(1);
                } else {
                    // Preserve callback-owned slot changes; return only the reservation.
                    player.getInventory().placeItemBackInInventory(payment);
                }
            }
        };
    }

    /**
     * Removes an arrow of the Blaster whose flight is over.
     *
     * <p>Only the arrows that the Blaster fired are removed. The arrows of the game keep their
     * own life, and the life of the arrows of the game is not touched.
     *
     * @param entity the entity that was ticked
     */
    public static void removeExpiredArrow(Entity entity) {
        if (entity.level().isClientSide() || !(entity instanceof AbstractArrow arrow)) {
            return;
        }
        CompoundTag data = arrow.getPersistentData();
        if (!data.getBoolean(MARKER)) {
            return;
        }
        boolean gold = arrow instanceof Rac1BlasterArrow blaster && blaster.isGold();
        if (Rac1ArrowLifetime.expired(data.getLong(BIRTH), entity.level().getGameTime(), gold)) {
            if (arrow instanceof Rac1BlasterArrow blaster) blaster.visualEnd();
            arrow.discard();
        }
    }

    /**
     * The bookkeeping of the burst of a player.
     *
     * <p>The bookkeeping is kept in the data of the player, so that it survives a change of the
     * dimension and the moment the player leaves and comes back.
     *
     * @param player the player
     * @return the bookkeeping of the burst
     */
    private static Rac1BurstState stateOf(Player player) {
        CompoundTag data = player.getPersistentData();
        Rac1BurstState state = new Rac1BurstState();
        state.restore(data.contains(LAST_SHOT) ? data.getLong(LAST_SHOT) : Long.MIN_VALUE,
                data.contains(LAST_CLICK) ? data.getLong(LAST_CLICK) : Long.MIN_VALUE,
                data.getBoolean(CLICKED));
        return state;
    }

    /**
     * Writes the bookkeeping of the burst of a player back into its data.
     *
     * @param player the player
     * @param state the bookkeeping of the burst
     */
    private static void saveState(Player player, Rac1BurstState state) {
        CompoundTag data = player.getPersistentData();
        data.putLong(LAST_SHOT, state.lastShotTick());
        data.putLong(LAST_CLICK, state.lastDryClickTick());
        data.putBoolean(CLICKED, state.dryClickPlayed());
    }
}
