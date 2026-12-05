package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponCommerce;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldCaseNetwork.Decision;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldCaseNetwork.Offer;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldCaseNetwork.Result;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisGoldCaseNetwork.Status;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Owns the live case and confirmation context; the commerce service owns entitlement and funds. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class NovalisGoldCaseSale {
    static final int QUOTE_TICKS = 200;
    private static final ConcurrentHashMap<ServerPlayer, Active> ACTIVE = new ConcurrentHashMap<>();

    private static final class Active {
        final ServerLevel level;
        final NovalisVisitAnchor visit;
        final Offer offer;
        boolean consumed;

        Active(ServerLevel level, NovalisVisitAnchor visit, Offer offer) {
            this.level = level;
            this.visit = visit;
            this.offer = offer;
        }
    }

    private NovalisGoldCaseSale() {}

    // Called after NeoForge's native main-hand block-use permission hook.
    static void open(ServerPlayer buyer, BlockHitResult clicked) {
        if (!buyer.server.isSameThread() || NovalisGoldRoom.original(buyer.serverLevel())) return;
        var visit = NovalisRoomVisit.goldRoomVisit(buyer);
        var target = authorizedTarget(buyer, visit);
        if (target == null || !target.hit().getBlockPos().equals(clicked.getBlockPos())
                || target.hit().getDirection() != clicked.getDirection()) return;
        offer(buyer, visit, target);
    }

    static void openOriginal(ServerPlayer buyer, Rac1GoldWeapon requested) {
        if (!buyer.server.isSameThread() || !NovalisGoldRoom.original(buyer.serverLevel())) return;
        var visit = NovalisRoomVisit.goldRoomVisit(buyer);
        var target = authorizedTarget(buyer, visit);
        if (target == null || target.weapon() != requested || !allowed(buyer, target.hit())) return;
        var checked = authorizedTarget(buyer, visit);
        if (sameContact(target, checked)) offer(buyer, visit, checked);
    }

    private static void offer(ServerPlayer buyer, NovalisVisitAnchor visit, NovalisGoldCaseGeometry.Target target) {
        var quote = Rac1GoldWeaponCommerce.quote(buyer, target.weapon());
        var level = buyer.serverLevel();
        var offer = new Offer(UUID.randomUUID(), target.weapon(), target.hit().getBlockPos().immutable(),
                level.getGameTime() + QUOTE_TICKS, quote.owned(), quote.hasBase(), quote.normalBalance(),
                quote.goldAvailable(), quote.normalPrice(), quote.goldPrice());
        var active = new Active(level, visit, offer);
        ACTIVE.put(buyer, active);
        if (!NovalisGoldCaseNetwork.send(buyer, offer)) ACTIVE.remove(buyer, active);
    }

    @Nullable
    static Result decide(ServerPlayer buyer, Decision decision) {
        if (!buyer.server.isSameThread()) return null;
        var active = ACTIVE.get(buyer);
        if (active == null || active.consumed || !active.offer.quoteId().equals(decision.quoteId())
                || active.offer.weapon() != decision.weapon()) {
            return new Result(decision.quoteId(), Status.STALE);
        }
        // Keep the consumed entry until revalidation completes, so a lifecycle event can invalidate it.
        active.consumed = true;
        try {
            return decision.confirm() ? new Result(decision.quoteId(), confirm(buyer, active)) : null;
        } finally {
            ACTIVE.remove(buyer, active);
        }
    }

    private static Status confirm(ServerPlayer buyer, Active active) {
        if (buyer.serverLevel() != active.level || active.level.getGameTime() >= active.offer.expiresAt()) {
            return Status.STALE;
        }
        var weapon = active.offer.weapon();
        var target = authorizedTarget(buyer, active.visit);
        if (target == null || target.weapon() != weapon) return Status.BLOCKED;

        if (!allowed(buyer, target.hit())) return Status.BLOCKED;

        // Hooks can change the world or move the player. Revalidate the authorized contact before spending.
        var checked = authorizedTarget(buyer, active.visit);
        if (!sameContact(target, checked) || ACTIVE.get(buyer) != active
                || active.level.getGameTime() >= active.offer.expiresAt()) return Status.BLOCKED;

        var blocking = active.offer.blockingStatus();
        if (blocking != null) return blocking;
        var current = Rac1GoldWeaponCommerce.quote(buyer, weapon);
        if (current.normalPrice() != active.offer.normalPrice() || current.goldPrice() != active.offer.goldPrice()) {
            return Status.STALE;
        }
        return switch (Rac1GoldWeaponCommerce.confirmAuthorized(buyer, weapon)) {
            case PURCHASED -> Status.PURCHASED;
            case ALREADY_OWNED -> Status.ALREADY_OWNED;
            case MISSING_BASE -> Status.MISSING_BASE;
            case SHORT_NORMAL -> Status.SHORT_NORMAL;
            case SHORT_GOLD -> Status.SHORT_GOLD;
            case INVALID_BUYER -> Status.INVALID_BUYER;
        };
    }

    private static boolean allowed(ServerPlayer buyer, BlockHitResult hit) {
        var permission = CommonHooks.onRightClickBlock(buyer, InteractionHand.MAIN_HAND, hit.getBlockPos(), hit);
        return !permission.isCanceled() && permission.getUseBlock() != TriState.FALSE;
    }

    private static boolean sameContact(NovalisGoldCaseGeometry.Target target,
                                       @Nullable NovalisGoldCaseGeometry.Target checked) {
        return checked != null && checked.weapon() == target.weapon()
                && checked.hit().getBlockPos().equals(target.hit().getBlockPos())
                && checked.hit().getDirection() == target.hit().getDirection();
    }

    @Nullable
    private static NovalisGoldCaseGeometry.Target authorizedTarget(ServerPlayer buyer, @Nullable NovalisVisitAnchor visit) {
        if (visit == null || !Objects.equals(visit, NovalisRoomVisit.goldRoomVisit(buyer))
                || buyer.isSpectator() || !buyer.isAlive() || buyer.isRemoved() || buyer.isPassenger()
                || Rac1GoldBoltStage.blocks(buyer)
                || buyer.containerMenu != buyer.inventoryMenu || !NovalisGoldCaseNetwork.supported(buyer)
                || buyer.server.getPlayerList().getPlayer(buyer.getUUID()) != buyer
                || !NovalisRoomVisit.isReady(buyer.server)) return null;
        var level = buyer.serverLevel();
        var target = NovalisGoldCaseGeometry.firstHit(level, buyer);
        if (target == null) return null;
        var pos = target.hit().getBlockPos();
        return level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos) && level.mayInteract(buyer, pos)
                ? target : null;
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) ACTIVE.remove(player);
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) ACTIVE.remove(player);
    }

    @SubscribeEvent
    public static void onClone(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer player) ACTIVE.remove(player);
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        ACTIVE.entrySet().removeIf(entry -> entry.getKey().server == event.getServer()
                && (entry.getValue().level.getGameTime() >= entry.getValue().offer.expiresAt()
                || !entry.getKey().isAlive() || entry.getKey().isRemoved() || entry.getKey().hasDisconnected()));
    }

    @SubscribeEvent
    public static void onStopped(ServerStoppedEvent event) {
        ACTIVE.keySet().removeIf(player -> player.server == event.getServer());
    }
}
