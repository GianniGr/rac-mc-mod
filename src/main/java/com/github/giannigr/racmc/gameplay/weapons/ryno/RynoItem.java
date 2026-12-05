package com.github.giannigr.racmc.gameplay.weapons.ryno;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.weapons.FireService;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** One native main-hand press may buy one finite salvo; continued use buys nothing. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class RynoItem extends Item {
    public static final int EQUIP_TICKS = 7;
    private static final int FIRST_DRAW_CUE = 1;
    private static final int SECOND_DRAW_CUE = 3;
    private static final Map<ServerPlayer, State> PLAYERS = new WeakHashMap<>();
    private static final FireService.AmmoReservation PREPAID = new FireService.AmmoReservation() {
        @Override public void commit() {}
        @Override public void refund() {}
    };

    private final Supplier<? extends Item> ammo;
    private final Supplier<? extends EntityType<RynoMissile>> missiles;

    public RynoItem(Properties properties, Supplier<? extends Item> ammo,
                    Supplier<? extends EntityType<RynoMissile>> missiles) {
        super(properties);
        this.ammo = Objects.requireNonNull(ammo);
        this.missiles = Objects.requireNonNull(missiles);
    }

    @Override public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand != InteractionHand.MAIN_HAND) return InteractionResultHolder.pass(stack);
        if (player.isUsingItem() || player.isSpectator()) return InteractionResultHolder.fail(stack);
        if (player instanceof ServerPlayer owner) {
            State state = owner.level() == level ? observe(owner) : null;
            if (state == null || !state.equipped(owner)) return InteractionResultHolder.fail(stack);
            owner.startUsingItem(hand);
            if (owner.getUseItem() == stack) press(owner, state);
        } else {
            player.startUsingItem(hand);
        }
        return InteractionResultHolder.consume(stack);
    }

    @Override public int getUseDuration(ItemStack stack, LivingEntity user) { return 72_000; }

    @SubscribeEvent public static void playerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer owner)) return;
        State state = observe(owner);
        if (state == null || state.stack.isEmpty() || state.admitting) return;
        var launcher = (RynoItem) state.stack.getItem();
        long now = state.level.getGameTime();
        if (state.audibleDraw && now - state.equippedAt == FIRST_DRAW_CUE) cue(owner, state, RynoPayload.Kind.DRAW_FIRST);
        if (state.audibleDraw && now - state.equippedAt == SECOND_DRAW_CUE) cue(owner, state, RynoPayload.Kind.DRAW_SECOND);
        if (state.salvo != null) {
            if (now == state.salvo.nextShot) launcher.continueSalvo(owner, state);
            else if (now > state.salvo.nextShot) state.salvo = null; // no delayed replay
            return;
        }
        if (state.ready(now) && now >= state.nextSearch) launcher.refreshLock(owner, state, now);
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer owner) PLAYERS.remove(owner);
    }

    private void press(ServerPlayer owner, State state) {
        long now = state.level.getGameTime();
        if (state.admitting || state.salvo != null || !state.ready(now) || now < state.nextPress) return;
        state.nextPress = now + 2;
        Item ammunition = ammo.get();
        if (!owner.getAbilities().instabuild && Rac1AmmoPolicy.count(owner.getInventory(), ammunition) == 0) return;
        if (now >= state.nextSearch || !RynoAim.lockable(owner, state.lock, RynoAim.muzzle(owner, 0), RynoAim.INITIAL_RANGE)) {
            refreshLock(owner, state, now);
        }
        var salvo = new Salvo(state.lock, now);
        fire(owner, state, salvo, ammunition);
    }

    private void continueSalvo(ServerPlayer owner, State state) {
        fire(owner, state, state.salvo, null);
    }

    /** A veto on the first add refunds; later vetoes consume only that already-paid salvo slot. */
    private void fire(ServerPlayer owner, State state, Salvo salvo, Item ammunition) {
        boolean first = salvo.barrel == 1;
        state.admitting = true;
        try {
            var start = RynoAim.launch(owner, salvo.barrel);
            var lock = salvo.target;
            boolean accepted = FireService.fire(() -> first ? reserve(owner, ammunition) : PREPAID,
                    new FireService.ProjectileFactory<RynoMissile>() {
                        @Override public RynoMissile prepare() {
                            if (start == null) return null;
                            RynoMissile missile = missiles.get().create(state.level);
                            if (missile != null) missile.prepare(owner, salvo.barrel, start, lock);
                            return missile;
                        }

                        @Override public boolean admit(RynoMissile missile) {
                            return state.level.addFreshEntity(missile) && state.equipped(owner) && missile.canCommit(state.level);
                        }

                        @Override public void discard(RynoMissile missile) { missile.discard(); }
                    }, missile -> {
                        if (first) {
                            state.salvo = salvo;
                            state.recoverUntil = salvo.nextShot + (RynoBallistics.SALVO_SIZE - 1) * RynoBallistics.SHOT_TICKS
                                    + RynoBallistics.RECOVERY_TICKS;
                        }
                        missile.commit(state.level);
                    });
            if ((accepted || !first) && state.equipped(owner)) {
                if (salvo.barrel == RynoBallistics.SALVO_SIZE) state.salvo = null;
                else {
                    if (accepted || salvo.target != null) retarget(owner, salvo, start == null ? owner.getEyePosition() : start.muzzle());
                    salvo.barrel++;
                    salvo.nextShot += RynoBallistics.SHOT_TICKS;
                }
            }
        } finally {
            state.admitting = false;
        }
    }

    private static void retarget(ServerPlayer owner, Salvo salvo, Vec3 start) {
        if (--salvo.remaining > 0 && RynoAim.lockable(owner, salvo.target, start, RynoAim.FOLLOWUP_RANGE)) return;
        if (salvo.target != null && salvo.excluded.add(salvo.target.getUUID())) salvo.past.add(salvo.target);
        LivingEntity next = RynoAim.search(owner, start, true, salvo.excluded);
        if (next == null && !salvo.past.isEmpty() && (owner.getRandom().nextInt() & (salvo.past.size() + 1)) == 0) {
            var previous = salvo.past.get(owner.getRandom().nextInt(salvo.past.size()));
            if (RynoAim.lockable(owner, previous, start, RynoAim.FOLLOWUP_RANGE)) next = previous;
        }
        salvo.target(next);
    }

    private void refreshLock(ServerPlayer owner, State state, long now) {
        state.nextSearch = now + 2;
        if (!owner.getAbilities().instabuild && Rac1AmmoPolicy.count(owner.getInventory(), ammo.get()) == 0) {
            state.lock = null;
            return;
        }
        var muzzle = RynoAim.muzzle(owner, 0);
        if (now >= state.lockUntil || !RynoAim.lockable(owner, state.lock, muzzle, RynoAim.INITIAL_RANGE)) {
            state.lock = RynoAim.search(owner, muzzle, false, Set.of());
            state.lockUntil = now + 7;
        }
        if (state.lock != null) RynoPayload.owner(RynoPayload.Kind.LOCK, state.level, owner, RynoAim.aimPoint(state.lock));
    }

    private static void cue(ServerPlayer owner, State state, RynoPayload.Kind kind) {
        RynoPayload.owner(kind, state.level, owner, owner.getEyePosition());
    }

    private static State observe(ServerPlayer owner) {
        var level = owner.serverLevel();
        if (!RynoAim.activeOwner(owner, level)) {
            PLAYERS.remove(owner);
            return null;
        }
        State state = PLAYERS.get(owner);
        boolean seeded = state != null && state.level == level;
        if (!seeded) {
            state = new State(level);
            PLAYERS.put(owner, state);
        }
        ItemStack hand = owner.getMainHandItem();
        ItemStack current = hand.getItem() instanceof RynoItem ? hand : ItemStack.EMPTY;
        GameType mode = owner.gameMode.getGameModeForPlayer();
        if (state.stack != current || !current.isEmpty() && (state.slot != owner.getInventory().selected || state.mode != mode)) {
            state.stack = current;
            state.slot = owner.getInventory().selected;
            state.mode = mode;
            state.equippedAt = level.getGameTime();
            state.nextSearch = state.equippedAt;
            state.lock = null;
            state.salvo = null;
            state.audibleDraw = seeded && !current.isEmpty();
            if (state.audibleDraw) cue(owner, state, RynoPayload.Kind.DRAW);
        }
        return state;
    }

    private static FireService.AmmoReservation reserve(ServerPlayer owner, Item ammo) {
        if (owner.getAbilities().instabuild) return PREPAID;
        Inventory inventory = owner.getInventory();
        int slot = Inventory.SLOT_OFFHAND;
        if (!inventory.getItem(slot).is(ammo)) {
            for (slot = 0; slot < inventory.items.size(); slot++) {
                if (inventory.items.get(slot).is(ammo)) break;
            }
            if (slot == inventory.items.size()) return null;
        }
        int source = slot;
        ItemStack round = inventory.getItem(source).split(1);
        inventory.setChanged();
        return new FireService.AmmoReservation() {
            @Override public void commit() {}
            @Override public void refund() {
                ItemStack current = inventory.getItem(source);
                if (current.isEmpty()) inventory.setItem(source, round);
                else if (ItemStack.isSameItemSameComponents(current, round) && current.getCount() < current.getMaxStackSize()) {
                    current.grow(1);
                } else inventory.placeItemBackInInventory(round);
                inventory.setChanged();
            }
        };
    }

    private static final class State {
        final ServerLevel level;
        ItemStack stack = ItemStack.EMPTY;
        GameType mode;
        int slot;
        long equippedAt, recoverUntil, nextPress, nextSearch, lockUntil;
        boolean admitting, audibleDraw;
        LivingEntity lock;
        Salvo salvo;

        State(ServerLevel level) { this.level = level; }

        boolean equipped(ServerPlayer owner) {
            return RynoAim.activeOwner(owner, level) && !stack.isEmpty() && stack == owner.getMainHandItem()
                    && slot == owner.getInventory().selected && mode == owner.gameMode.getGameModeForPlayer();
        }

        boolean ready(long now) { return now - equippedAt >= EQUIP_TICKS && now >= recoverUntil; }
    }

    private static final class Salvo {
        int barrel = 1, remaining;
        long nextShot;
        LivingEntity target;
        final Set<UUID> excluded = new HashSet<>();
        final ArrayList<LivingEntity> past = new ArrayList<>();

        Salvo(LivingEntity target, long now) {
            target(target);
            nextShot = now;
        }

        void target(LivingEntity next) {
            target = next;
            // Source target-record budget translated back from Minecraft damage units.
            remaining = next == null ? 1 : Math.max(1, (int) Math.ceil(next.getHealth() / 7.5));
        }
    }
}
