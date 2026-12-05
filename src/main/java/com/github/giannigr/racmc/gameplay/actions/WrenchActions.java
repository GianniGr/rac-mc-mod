package com.github.giannigr.racmc.gameplay.actions;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.content.item.Rac1WrenchBlockPolicy;
import com.github.giannigr.racmc.content.item.Rac1WrenchCrateHits;
import com.github.giannigr.racmc.content.item.Rac1WrenchEvents;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Shared admission/exclusivity for native fallback, media-free grounded attacks and the
 * original-data slam/Comet sampler.
 */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class WrenchActions {
    public static final ResourceLocation ITEM_ID =
            ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "omniwrench");
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static Sampler sampler;
    private static ServerPlayer delivering;
    private static Harvest harvest;

    private WrenchActions() {}

    public static boolean isWrench(ItemStack stack) {
        return !stack.isEmpty() && ITEM_ID.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    /**
     * Install during server setup, not a render call. Null disables original-data actions.
     * Sampler owns clip clocks/retarget calibration, never damage or inventory.
     */
    public static void installSampler(Sampler value) {
        sampler = value;
        SESSIONS.values().forEach(session -> session.state.cancel());
    }

    public static boolean busy(Player player) {
        if (player.level().isClientSide) return false;
        Session session = SESSIONS.get(player.getUUID());
        return session != null && (session.ground != null || legacyBusy(session));
    }

    private static boolean legacyBusy(Session session) {
        return session.state.presentation().phase() != WrenchActionPresentation.Phase.IDLE;
    }

    static boolean ownsGround(ServerPlayer player, WrenchGroundAttack attack) {
        Session session = SESSIONS.get(player.getUUID());
        return session != null && session.ground == attack;
    }

    /** A nested Player.attack inside a grounded contact hook is not another native attack. */
    public static boolean insideGroundContact(Player player) {
        if (!(player instanceof ServerPlayer) || delivering != player) return false;
        Session session = SESSIONS.get(player.getUUID());
        return session != null && session.ground != null;
    }

    public static boolean normalAttackAllowed(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        return !Rac1GoldBoltStage.blocks(player)
                && !com.github.giannigr.racmc.gameplay.crank.CrankServer.ownsTravel(player)
                && !com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel.ownsTravel(player)
                && (session == null || session.ground == null
                && session.state.canStartAt(player.serverLevel().getGameTime()));
    }

    /** For P27's hook: allow protection dispatch but do not start a second normal attack here. */
    public static boolean deliveringContact(Player player) {
        return player != null && delivering == player;
    }

    public static void normalAttackAccepted(ServerPlayer player) {
        SESSIONS.computeIfAbsent(player.getUUID(), id -> new Session(player))
                .state.normalAttackAccepted(player.serverLevel().getGameTime());
    }

    public static void normalMeleeStarted(ServerPlayer player, Entity target) {
        normalAttackAccepted(player);
        SESSIONS.get(player.getUUID()).meleeAudio.arm(player.server.getTickCount(), target.getUUID());
    }

    static boolean claimMeleeAdmission(ServerPlayer player, Entity target) {
        Session session = SESSIONS.get(player.getUUID());
        return session != null && session.meleeAudio.claim(player.server.getTickCount(), target.getUUID());
    }

    private static boolean admitIntent(Session session, long serial, long tick) {
        // Consume monotonicity even when a request loses the shared receipt budget or is invalid.
        if (!session.state.consumeIntent(serial) || session.intentTick == tick) return false;
        session.intentTick = tick;
        return true;
    }

    static void groundIntent(ServerPlayer player, long serial) {
        Session session = SESSIONS.computeIfAbsent(player.getUUID(), id -> new Session(player));
        long tick = player.serverLevel().getGameTime();
        if (!admitIntent(session, serial, tick) || legacyBusy(session)) return;
        if (session.ground != null) {
            if (session.ground.valid(player)) session.ground.buffer(tick);
            else endGround(session);
            return;
        }
        if (!WrenchGroundAttack.eligible(player) || !session.state.canStartAt(tick)
                || player.getAttackStrengthScale(0) < .999F) return;
        session.ground = new WrenchGroundAttack(player, ++session.groundSerial, tick);
        session.state.normalAttackAccepted(tick);
        player.resetAttackStrengthTicker();
    }

    static void intent(ServerPlayer player, long serial, WrenchActionState.Intent intent, boolean slim) {
        Session session = SESSIONS.computeIfAbsent(player.getUUID(), id -> new Session(player));
        long tick = player.serverLevel().getGameTime();
        // Bound packet work before any raycast/sampling; no client coordinates or targets accepted.
        if (!admitIntent(session, serial, tick) || session.ground != null || !session.state.canStartAt(tick)
                || !isWrench(player.getMainHandItem()) || !player.isAlive() || !valid(player)
                || (intent == WrenchActionState.Intent.THROW) != player.isShiftKeyDown()) return;
        if (sampler == null || !sampler.ready(player)
                || player.getAttackStrengthScale(0) < 0.999F
                || player.getCooldowns().isOnCooldown(player.getMainHandItem().getItem())) return;
        double clearance = groundClearance(player);
        if (intent == WrenchActionState.Intent.SLAM && (session.airTicks < 4
                || clearance < (player.getDeltaMovement().y < 0 ? 0.57 : 0.1))) return;
        Sample initial = sampler.sample(player, WrenchActionPresentation.idle(), 0, slim);
        if (initial == null) return;
        boolean valid = valid(player);
        boolean accepted = session.state.startManaged(intent, tick,
                new WrenchActionState.Eligibility(isWrench(player.getMainHandItem()),
                        player.isAlive(), valid, player.isShiftKeyDown(), session.airTicks,
                        clearance, player.getDeltaMovement().y < 0, true),
                initial.hand, vector(player.getLookAngle()));
        if (accepted) {
            session.slot = player.getInventory().selected;
            session.stack = player.getMainHandItem();
            session.dimension = player.level().dimension().location();
            session.age = 0;
            session.audit = new WrenchHitAudit();
            session.actionSerial = session.state.presentation().serial();
            session.actionType = intent;
            session.previous = initial;
            session.slim = slim;
            session.wasBusy = true;
            player.resetAttackStrengthTicker();
            broadcast(player, session);
        }
    }

    static boolean valid(ServerPlayer player) {
        return !player.isSpectator() && !player.isSleeping() && !player.isPassenger()
                && !Rac1GoldBoltStage.blocks(player)
                && !com.github.giannigr.racmc.gameplay.crank.CrankServer.ownsTravel(player)
                && !com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel.ownsTravel(player)
                && !player.isUsingItem()
                && (player.getPose() == net.minecraft.world.entity.Pose.STANDING
                        || player.getPose() == net.minecraft.world.entity.Pose.CROUCHING)
                && !player.onClimbable()
                && !player.isFallFlying() && !player.getAbilities().flying
                && !player.isInWater() && !player.isInLava()
                && !player.gameMode.getGameModeForPlayer().isBlockPlacingRestricted();
    }

    public static double groundClearance(Player player) {
        Vec3 from = player.position().add(0, 0.01, 0);
        HitResult result = player.level().clip(new ClipContext(from, from.add(0, -4, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return result.getType() == HitResult.Type.MISS ? 4
                : Math.max(0, from.y - result.getLocation().y);
    }

    @SubscribeEvent
    public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Session session = SESSIONS.computeIfAbsent(player.getUUID(), id -> new Session(player));
        session.airTicks = player.onGround() ? 0 : Math.min(100, session.airTicks + 1);
        long tick = player.serverLevel().getGameTime();
        tickGround(player, session, tick);
        WrenchActionState.AudioEdge pendingAudio = null;
        if (sampler == null || !sampler.ready(player)) {
            session.state.cancel();
        } else if (legacyBusy(session)) {
            boolean validOwner = valid(player) && player.isAlive()
                    && isWrench(player.getMainHandItem())
                    && session.slot == player.getInventory().selected
                    && session.stack == player.getMainHandItem()
                    && session.dimension.equals(player.level().dimension().location());
            if (!validOwner) {
                session.state.cancel();
            } else {
                Sample sample = sampler.sample(player, session.state.presentation(), ++session.age,
                        session.slim);
                if (sample == null) {
                    session.state.cancel();
                } else {
                    var audioLevel = player.serverLevel();
                    var audio = session.state.tickSources(tick, true, sample.sources.stream()
                            .map(p -> new WrenchActionState.SourceFrame(p.frame(), p.hand(),
                                    p.rotation(), p.grounded(), p.visibleHead())).toList(),
                            new WrenchActionState.Surface() {
                                @Override
                                public ActionVector firstContact(ActionVector from, ActionVector to) {
                                    if (!loaded(player, from) || !loaded(player, to)) return from;
                                    return WrenchThrowContacts.surface(player, from, to);
                                }

                                @Override
                                public double groundHeight(ActionVector pos) {
                                    if (!loaded(player, pos)) return Double.NaN;
                                    HitResult hit = player.level().clip(new ClipContext(
                                            vec(pos).add(0, 0.5, 0),
                                            new Vec3(pos.x(), player.level().getMinBuildHeight()
                                                    + 0.01, pos.z()), ClipContext.Block.COLLIDER,
                                            ClipContext.Fluid.NONE, player));
                                    return hit.getType() == HitResult.Type.MISS ? Double.NaN
                                            : hit.getLocation().y;
                                }
                            });
                    var movementPhase = session.state.presentation().phase();
                    if (!player.onGround() && (movementPhase
                            == WrenchActionPresentation.Phase.SLAM_DESCENT
                            || movementPhase == WrenchActionPresentation.Phase.SLAM_WINDUP)) {
                        Vec3 velocity = player.getDeltaMovement();
                        player.setDeltaMovement(velocity.x,
                                WrenchSlamMotion.velocity(velocity.y, session.age,
                                        groundClearance(player)), velocity.z);
                        player.hurtMarked = true;
                    }
                    // Distinct calibrated slam and thrown contact paths, never a landing blast.
                    var phase = session.state.presentation().phase();
                    if ((phase == WrenchActionPresentation.Phase.SLAM_WINDUP
                            || phase == WrenchActionPresentation.Phase.SLAM_DESCENT
                            || phase == WrenchActionPresentation.Phase.RECOVERY)
                            && (sample.active || sample.descendingBody)) {
                        WrenchSlamContacts.deliver(player, session.state, session.previous, sample,
                                session.audit);
                    }
                    WrenchThrowContacts.deliver(player, session.state, sample, session.audit);
                    session.previous = sample;
                    if (audio != null && !Rac1GoldBoltStage.blocks(player)
                            && player.serverLevel() == audioLevel && player.isAlive()
                            && session.slot == player.getInventory().selected
                            && session.stack == player.getMainHandItem()) {
                        pendingAudio = audio;
                    }
                }
            }
        }
        if (legacyBusy(session) || session.wasBusy || tick % 20 == 0) broadcast(player, session);
        // The accepted state snapshot precedes the one-time audio edge on the ordered connection.
        if (pendingAudio != null) WrenchActionAudio.dispatch(player, pendingAudio,
                session.actionSerial, session.state.presentation().phase());
        if (session.wasBusy && !legacyBusy(session)) {
            com.github.giannigr.racmc.RacMcMod.LOGGER.info("Wrench {} #{} for {}: {}",
                    session.actionType, session.actionSerial, player.getUUID(), session.audit);
        }
        session.wasBusy = legacyBusy(session);
    }

    private static void tickGround(ServerPlayer player, Session session, long tick) {
        if (session.ground != null) {
            var attack = session.ground;
            var swing = attack.swing;
            if (!attack.advance(player, tick)) endGround(session);
            else if (attack.swing != swing) session.state.normalAttackAccepted(tick);
        }
        // One semantic update per tick with no repeated end messages or idle heartbeats.
        if (session.lastGroundSnapshot == tick) return;
        if (session.ground != null || session.closedGround != 0) {
            session.lastGroundSnapshot = tick;
            WrenchGroundNetwork.send(player, session.ground, session.closedGround, tick);
            session.closedGround = 0;
        }
    }

    private static void endGround(Session session) {
        if (session.ground == null) return;
        session.closedGround = session.ground.id;
        session.ground = null;
    }

    private static void broadcast(ServerPlayer player, Session session) {
        WrenchActionNetwork.broadcast(player, sampler != null && sampler.ready(player),
                session.slim, session.state.presentation());
    }

    private static boolean loaded(ServerPlayer player, ActionVector point) {
        return player.level().hasChunkAt(net.minecraft.core.BlockPos.containing(
                point.x(), point.y(), point.z()));
    }

    @SubscribeEvent
    public static void attack(AttackEntityEvent event) {
        // Forged vanilla attack packets cannot add normal/critical damage during a managed action.
        if (!(event.getEntity() instanceof ServerPlayer player) || delivering == player) return;
        if (busy(player) || event.getTarget() instanceof LivingEntity && useGroundChannel(player)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void lockedWrenchDamage(LivingIncomingDamageEvent event) {
        var source = event.getSource();
        // A synchronous protection/damage callback can accept a Gold Bolt after attack admission.
        if (source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() instanceof ServerPlayer player
                && source.getEntity() == player && isWrench(player.getMainHandItem())
                && Rac1GoldBoltStage.blocks(player)) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void mine(PlayerInteractEvent.LeftClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || delivering == player) return;
        Session session = SESSIONS.get(player.getUUID());
        if (session != null && legacyBusy(session)) {
            event.setCanceled(true);
            if (player.level().hasChunkAt(event.getPos())) {
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(
                        player.level(), event.getPos()));
            }
        } else if ((session != null && session.ground != null || useGroundChannel(player))
                && player.level().hasChunkAt(event.getPos())) {
            var policy = Rac1WrenchEvents.action(player.level().getBlockState(event.getPos()));
            if (policy == Rac1WrenchBlockPolicy.Action.INSTANT_CRATE
                    || policy == Rac1WrenchBlockPolicy.Action.EXPLOSIVE_ADAPTER_REQUIRED) {
                event.setCanceled(true);
                Rac1WrenchEvents.resync(player, event.getPos());
            } else if (policy == Rac1WrenchBlockPolicy.Action.NORMAL && session != null
                    && event.getAction() == PlayerInteractEvent.LeftClickBlock.Action.START
                    && player.canInteractWithBlock(event.getPos(), 0)) {
                // Native ordinary mining has priority over the buffered grounded sequence.
                endGround(session);
            }
        }
    }

    private static boolean useGroundChannel(ServerPlayer player) {
        return WrenchGroundAttack.eligible(player) && WrenchGroundNetwork.supported(player);
    }

    static boolean attackAllowed(ServerPlayer player, net.minecraft.world.entity.Entity target) {
        if (Rac1GoldBoltStage.blocks(player)) return false;
        ServerPlayer previous = delivering;
        delivering = player;
        try {
            return net.neoforged.neoforge.common.CommonHooks.onPlayerAttackTarget(player, target)
                    && !Rac1GoldBoltStage.blocks(player);
        } finally {
            delivering = previous;
        }
    }

    static boolean blockContactAllowed(ServerPlayer player, net.minecraft.core.BlockPos pos,
            net.minecraft.core.Direction face) {
        if (Rac1GoldBoltStage.blocks(player)) return false;
        ServerPlayer previous = delivering;
        delivering = player;
        try {
            var event = net.neoforged.neoforge.common.CommonHooks.onLeftClickBlock(player, pos, face,
                    net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
            return !event.isCanceled()
                    && event.getUseBlock() != net.neoforged.neoforge.common.util.TriState.FALSE
                    && event.getUseItem() != net.neoforged.neoforge.common.util.TriState.FALSE
                    && !Rac1GoldBoltStage.blocks(player);
        } finally {
            delivering = previous;
        }
    }

    static void harvestContact(ServerPlayer player, WrenchSlamBlocks.Candidate candidate) {
        harvestContact(player, candidate, null);
    }

    static void harvestContact(ServerPlayer player, WrenchSlamBlocks.Candidate candidate,
            ThrowReach ranged) {
        Harvest previous = harvest;
        harvest = new Harvest(player, candidate, player.getMainHandItem(), ranged, null);
        try {
            player.gameMode.destroyBlock(candidate.pos());
        } finally {
            harvest = previous;
        }
    }

    static void groundCrateContact(ServerPlayer player, WrenchSlamBlocks.Candidate candidate,
            BooleanSupplier currentContact) {
        if (Rac1WrenchEvents.action(candidate.state()) == Rac1WrenchBlockPolicy.Action.EXPLOSIVE_ADAPTER_REQUIRED) {
            explosiveContact(player, candidate, null, Rac1WrenchCrateHits.ContactKind.HELD, currentContact);
            return;
        }
        Harvest previous = harvest;
        harvest = new Harvest(player, candidate, player.getMainHandItem(), null, currentContact);
        try {
            player.gameMode.destroyBlock(candidate.pos());
        } finally {
            harvest = previous;
        }
    }

    static void explosiveContact(ServerPlayer player, WrenchSlamBlocks.Candidate candidate,
            ThrowReach ranged) {
        explosiveContact(player, candidate, ranged, ranged == null
                ? com.github.giannigr.racmc.content.item.Rac1WrenchCrateHits.ContactKind.SLAM
                : com.github.giannigr.racmc.content.item.Rac1WrenchCrateHits.ContactKind.THROWN);
    }

    /** Direct hits use the same protection event, identity check and short-fuse adapter as actions. */
    public static void heldExplosiveContact(ServerPlayer player, net.minecraft.core.BlockPos pos) {
        var level = player.serverLevel();
        if (busy(player) || !valid(player) || !player.isAlive() || !isWrench(player.getMainHandItem())
                || !normalAttackAllowed(player) || player.getAttackStrengthScale(0) < .999F
                || player.getCooldowns().isOnCooldown(player.getMainHandItem().getItem())
                || !level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos)
                || !level.getWorldBorder().isWithinBounds(pos) || !player.canInteractWithBlock(pos, 0)
                || !level.mayInteract(player, pos)
                || player.blockActionRestricted(level, pos, player.gameMode.getGameModeForPlayer())) return;
        var hit = level.clip(new ClipContext(player.getEyePosition(), Vec3.atCenterOf(pos),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(pos)) return;
        var state = level.getBlockState(pos);
        if (com.github.giannigr.racmc.content.item.Rac1WrenchEvents.action(state)
                != com.github.giannigr.racmc.content.item.Rac1WrenchBlockPolicy.Action.EXPLOSIVE_ADAPTER_REQUIRED)
            return;
        var lifecycle = level.getBlockEntity(pos);
        if (lifecycle == null) return;
        explosiveContact(player, new WrenchSlamBlocks.Candidate(pos, state, lifecycle), null,
                com.github.giannigr.racmc.content.item.Rac1WrenchCrateHits.ContactKind.HELD);
        if (!Rac1GoldBoltStage.blocks(player)) {
            normalAttackAccepted(player);
            player.resetAttackStrengthTicker();
        }
    }

    private static void explosiveContact(ServerPlayer player, WrenchSlamBlocks.Candidate candidate,
            ThrowReach ranged, com.github.giannigr.racmc.content.item.Rac1WrenchCrateHits.ContactKind kind) {
        explosiveContact(player, candidate, ranged, kind, null);
    }

    private static void explosiveContact(ServerPlayer player, WrenchSlamBlocks.Candidate candidate,
            ThrowReach ranged, Rac1WrenchCrateHits.ContactKind kind, BooleanSupplier currentContact) {
        if (Rac1GoldBoltStage.blocks(player) || !Rac1WrenchCrateHits.hasContactHandler()) return;
        Harvest previous = harvest;
        ServerPlayer priorDelivery = delivering;
        harvest = new Harvest(player, candidate, player.getMainHandItem(), ranged, currentContact);
        delivering = player;
        try {
            var event = net.neoforged.neoforge.common.CommonHooks.fireBlockBreak(player.serverLevel(),
                    player.gameMode.getGameModeForPlayer(), player, candidate.pos(), candidate.state());
            if (!event.isCanceled() && validHarvestLifecycle(player.level(), candidate.pos(), player)) {
                com.github.giannigr.racmc.content.item.Rac1WrenchCrateHits.contact(player, candidate.pos(),
                        candidate.state(), candidate.entity(), kind);
            }
        } finally {
            harvest = previous;
            delivering = priorDelivery;
        }
    }

    /** Rechecked by P27's removal seam AFTER native BreakEvent, including with no reward handler. */
    public static boolean validHarvestLifecycle(net.minecraft.world.level.Level level,
            net.minecraft.core.BlockPos pos, Player player) {
        if (player instanceof ServerPlayer server && (Rac1GoldBoltStage.blocks(server)
                || com.github.giannigr.racmc.gameplay.crank.CrankServer.ownsTravel(server)
                || com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel.ownsTravel(server))) return false;
        Harvest context = harvest;
        if (context == null) return true; // Ordinary native mining is still P27-owned.
        var expected = context.candidate;
        return context.player == player && player.level() == level && expected.pos().equals(pos)
                && level.hasChunkAt(pos)
                && (context.currentContact == null || context.currentContact.getAsBoolean())
                && player.isAlive() && player.getMainHandItem() == context.held
                && isWrench(context.held) && valid(context.player)
                && withinBlockReach(context.player, pos, context.ranged)
                && context.player.serverLevel().mayInteract(context.player, pos)
                && level.getBlockState(pos) == expected.state()
                && level.getBlockEntity(pos) == expected.entity();
    }

    static boolean withinBlockReach(ServerPlayer player, net.minecraft.core.BlockPos pos,
            ThrowReach ranged) {
        if (ranged == null) return player.canInteractWithBlock(pos, 0);
        var center = vector(net.minecraft.world.phys.Vec3.atCenterOf(pos));
        var owner = vector(player.position());
        var box = new WrenchContact.Box(new ActionVector(pos.getX(), pos.getY(), pos.getZ()),
                new ActionVector(pos.getX() + 1, pos.getY() + 1, pos.getZ() + 1));
        return center.subtract(owner).length() <= ranged.maximum + Math.sqrt(3) / 2
                && Double.isFinite(WrenchContact.sweptSphere(ranged.path, 0.4, box));
    }

    record ThrowReach(WrenchContact.Segment path, double maximum) {}
    private record Harvest(ServerPlayer player, WrenchSlamBlocks.Candidate candidate, ItemStack held,
            ThrowReach ranged, BooleanSupplier currentContact) {}

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        SESSIONS.remove(event.getEntity().getUUID());
        if (sampler != null) sampler.forget(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void started(ServerStartedEvent event) {
        installSampler(new WrenchOriginalSampler());
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        SESSIONS.clear();
        sampler = null;
        delivering = null;
        harvest = null;
    }

    @SubscribeEvent
    public static void clone(PlayerEvent.Clone event) {
        cancel(event.getEntity());
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        cancel(event.getEntity());
    }

    private static void cancel(Player player) {
        if (!(player instanceof ServerPlayer)) return;
        Session session = SESSIONS.get(player.getUUID());
        if (session != null) {
            session.state.cancel();
            endGround(session);
            session.meleeAudio.clear();
            if (sampler != null) sampler.forget(player.getUUID());
            if (player instanceof ServerPlayer server) broadcast(server, session);
        }
    }

    public static void cancelForGoldBolt(ServerPlayer player) {
        Session session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        session.airTicks = 0;
        if (busy(player)) cancel(player);
        else session.meleeAudio.clear();
    }

    public static ActionVector vector(Vec3 vector) {
        return new ActionVector(vector.x, vector.y, vector.z);
    }

    public static Vec3 vec(ActionVector vector) {
        return new Vec3(vector.x(), vector.y(), vector.z());
    }

    public interface Sampler {
        boolean ready(ServerPlayer player);
        /** Shared accepted action clock; never sample from a client's transmitted pose arrays. */
        Sample sample(ServerPlayer player, WrenchActionPresentation action, int elapsedTicks,
                boolean slim);
        default void forget(UUID player) {}
    }

    /** World-space anchors already projected onto the actual rigid Steve skeleton/socket. */
    public record Sample(WrenchActionState.ClipFrame frame, ActionVector hand, ActionVector head,
            ActionVector bodyContact, boolean active, boolean descendingBody,
            ActionRotation socketRotation, java.util.List<WrenchSlamSampling.Pose> sources) {}

    private static final class Session {
        private final WrenchActionState state = new WrenchActionState();
        private WrenchGroundAttack ground;
        private long groundSerial;
        private long closedGround;
        private long lastGroundSnapshot = Long.MIN_VALUE;
        private long intentTick = Long.MIN_VALUE;
        private int airTicks;
        private int age;
        private final WrenchActionAudio.MeleeGate meleeAudio = new WrenchActionAudio.MeleeGate();
        private int slot;
        private ItemStack stack;
        private ResourceLocation dimension;
        private Sample previous;
        private boolean wasBusy;
        private boolean slim;
        private WrenchHitAudit audit = new WrenchHitAudit();
        private long actionSerial;
        private WrenchActionState.Intent actionType;

        private Session(ServerPlayer player) {
            stack = player.getMainHandItem();
            dimension = player.level().dimension().location();
        }
    }
}
