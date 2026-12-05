package com.github.giannigr.racmc.gameplay.actions;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.content.block.RacMcBlockEntities;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.effect.EffectSignal;
import com.github.giannigr.racmc.gameplay.effect.EffectTriggeredEvent;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltBlockEntity;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.BlasterAmmo;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateAmmoDrop;
import com.github.giannigr.racmc.platform.neoforge.server.Rac1WrenchServerData;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Combined #65/#67/#68 checks, using actual stage collection and in-process packet sinks. */
@GameTestHolder("racmc_wrench_arsenal")
@PrefixGameTestTemplate(false)
public final class WrenchArsenalGameTests {
    private WrenchArsenalGameTests() {}

    @GameTest(template = "empty", batch = "arsenal_ground", timeoutTicks = 170)
    public static void pickupClearsQueuedCAndConsumesLockedPresses(GameTestHelper h) {
        var actor = actor(h, 4, 4, true);
        var player = actor.player;
        h.assertTrue(Rac1WrenchServerData.data(player.server).isEmpty(), "expected an ISO-free server");
        press(actor, 1);
        forTicks(h, 154, tick -> {
            if (tick == 6) press(actor, 2);
            if (tick == 11) {
                h.assertTrue(actor.latestGround().swing() == WrenchGroundSwing.B, "B must be active");
                press(actor, 3); // C is queued before the real pickup.
                collect(h, actor);
                h.assertTrue(!WrenchActions.busy(player), "Gold acceptance retained grounded state");
            }
            if (tick == 14) {
                h.assertTrue(Rac1GoldBoltStage.blocks(player) && !WrenchActions.normalAttackAllowed(player),
                        "ceremony lost the native admission guard");
                press(actor, 4); // Sent to the ordinary C2S seam during the lock.
            }
            if (tick == 140) h.assertTrue(Rac1GoldBoltStage.blocks(player), "released the stage early");
            if (tick == 150) {
                h.assertTrue(!Rac1GoldBoltStage.blocks(player) && actor.packets(Rac1GoldBoltNetwork.StageEnded.class).size() == 1,
                        "stage did not end exactly once");
                h.assertTrue(actor.ground().stream().noneMatch(s -> s.swing() == WrenchGroundSwing.C)
                                && actor.ground().stream().filter(s -> s.swing() == null).count() == 1,
                        "queued C survived or the end snapshot repeated");
                press(actor, 4);
                h.assertTrue(!WrenchActions.busy(player), "locked edge replayed after stage end");
            }
            if (tick == 151) press(actor, 5);
            tick(actor);
            if (tick == 154) {
                var resumed = actor.latestGround();
                h.assertTrue(resumed.action() == 2 && resumed.swing() == WrenchGroundSwing.A,
                        "fresh attack did not resume at A");
                actor.close();
                h.succeed();
            }
        });
    }

    @GameTest(template = "empty", batch = "arsenal_legacy", timeoutTicks = 164)
    public static void goldCancelsAirborneSlamAndDetachedCometAndDeniesRestarts(GameTestHelper h) {
        var slam = actor(h, 3, 3, true);
        var thrower = actor(h, 8, 8, true);
        var sampler = new SyntheticLegacySampler();
        WrenchActions.installSampler(sampler);
        slam.player.moveTo(slam.feet.add(0, 3, 0));
        slam.player.setOnGround(false);
        thrower.player.setShiftKeyDown(true);
        WrenchActions.intent(thrower.player, 1, WrenchActionState.Intent.THROW, false);
        forTicks(h, 148, tick -> {
            if (tick == 5) WrenchActions.intent(slam.player, 1, WrenchActionState.Intent.SLAM, false);
            tick(slam);
            tick(thrower);
            if (tick == 6) {
                h.assertTrue(slam.legacyPhase() == WrenchActionPresentation.Phase.SLAM_DESCENT
                                && WrenchActionPresentation.inFlight(thrower.legacyPhase()),
                        "fixture must be airborne slam and detached Comet before acceptance");
                slam.player.moveTo(slam.feet);
                slam.player.setOnGround(true);
                slam.player.setDeltaMovement(Vec3.ZERO);
                collect(h, slam);
                collect(h, thrower);
                h.assertTrue(!WrenchActions.busy(slam.player) && !WrenchActions.busy(thrower.player)
                                && slam.legacyPhase() == WrenchActionPresentation.Phase.IDLE
                                && thrower.legacyPhase() == WrenchActionPresentation.Phase.IDLE,
                        "Gold did not synchronously retire legacy actions");
            }
            if (tick == 20) {
                int samplesBefore = sampler.samples;
                h.assertTrue(!WrenchActions.valid(slam.player) && !WrenchActions.valid(thrower.player),
                        "ceremony did not retain the legacy owner guard");
                WrenchActions.intent(slam.player, 2, WrenchActionState.Intent.SLAM, false);
                WrenchActions.intent(thrower.player, 2, WrenchActionState.Intent.THROW, false);
                h.assertTrue(sampler.samples == samplesBefore && sampler.forgotten.size() == 2
                                && sampler.forgotten.containsAll(List.of(slam.player.getUUID(), thrower.player.getUUID()))
                                && !WrenchActions.busy(slam.player) && !WrenchActions.busy(thrower.player),
                        "legacy stage guard sampled a new action or repeated cancellation");
            }
            if (tick == 145) {
                h.assertTrue(WrenchActions.valid(thrower.player), "legacy owner guard did not lift");
                WrenchActions.intent(thrower.player, 2, WrenchActionState.Intent.THROW, false);
                h.assertTrue(!WrenchActions.busy(thrower.player), "locked legacy edge survived the stage");
            }
            if (tick == 146) WrenchActions.intent(thrower.player, 3, WrenchActionState.Intent.THROW, false);
            if (tick == 148) {
                try {
                    h.assertTrue(WrenchActionPresentation.inFlight(thrower.legacyPhase()),
                            "fresh Comet did not reach flight after the stage");
                    h.succeed();
                } finally {
                    slam.close();
                    thrower.close();
                    WrenchActions.installSampler(new WrenchOriginalSampler());
                }
            }
        });
    }

    @GameTest(template = "empty", batch = "arsenal_native", timeoutTicks = 160)
    public static void nativeFallbackCannotDamageAfterMidAttackGoldAcceptance(GameTestHelper h) {
        float legacyDamage = unlockedNativeWrenchDamage(h);
        var actor = actor(h, 4, 4, false);
        var player = actor.player;
        prepareNativeWrench(h, actor);
        var target = WrenchGroundGameTests.spawnNativeReceiver(h, actor.feet.add(0, 0, 1.1));
        float fullHealth = target.getHealth();
        var hits = new NativeMeleeTrace(player, target, () -> collect(h, actor));
        Runnable cleanup = () -> {
            hits.close();
            target.discard();
            actor.close();
        };
        try {
            player.attack(target);
            h.assertTrue(hits.raw.equals(List.of(5.1F)) && hits.positive.isEmpty() && target.getHealth() == fullHealth
                            && Rac1GoldBoltStage.blocks(player),
                    "Gold acceptance during calibrated native incoming damage failed to veto it: " + hits.raw);
        } catch (RuntimeException | Error failure) {
            cleanup.run();
            throw failure;
        }
        h.runAfterDelay(5, () -> {
            try {
                WrenchGroundGameTests.assertNativeReceiver(h, target);
                h.assertTrue(Rac1GoldBoltStage.blocks(player), "old peer left the stage before the locked attack");
                player.attack(target);
                h.assertTrue(hits.raw.equals(List.of(5.1F)) && hits.positive.isEmpty() && target.getHealth() == fullHealth,
                        "locked old peer entered native hurt: " + hits.raw);
            } catch (RuntimeException | Error failure) {
                cleanup.run();
                throw failure;
            }
        });
        h.runAfterDelay(140, () -> {
            try {
                WrenchGroundGameTests.assertNativeReceiver(h, target);
                h.assertTrue(target.getHealth() == fullHealth && target.invulnerableTime == 0 && hits.other.isEmpty(),
                        "receiver accumulated ambient damage or immunity: " + hits.other);
                target.moveTo(actor.feet.add(0, 0, 1.1));
                h.assertTrue(WrenchActions.normalAttackAllowed(player), "native admission did not resume");
                player.attack(target);
                h.assertTrue(hits.raw.equals(List.of(5.1F, 5.1F)),
                        "resumed old peer did not enter calibrated native hurt exactly once: " + hits.raw);
                h.assertTrue(hits.positive.equals(List.of(legacyDamage)) && hits.other.isEmpty()
                                && target.getHealth() == fullHealth - legacyDamage,
                        "resumed old peer differed from the unlocked native control: " + hits.positive);
                h.succeed();
            } finally {
                cleanup.run();
            }
        });
    }

    private static float unlockedNativeWrenchDamage(GameTestHelper h) {
        var actor = actor(h, 8, 8, false);
        try {
            prepareNativeWrench(h, actor);
            var target = WrenchGroundGameTests.spawnNativeReceiver(h, actor.feet.add(0, 0, 1.1));
            try (var hits = new NativeMeleeTrace(actor.player, target, () -> { })) {
                float fullHealth = target.getHealth();
                actor.player.attack(target);
                h.assertTrue(hits.raw.equals(List.of(5.1F)) && hits.positive.size() == 1
                                && hits.other.isEmpty() && target.getHealth() < fullHealth,
                        "unlocked old-peer control did not land one calibrated native hit: "
                                + hits.raw + " / " + hits.positive);
                return hits.positive.getFirst();
            } finally {
                target.discard();
            }
        } finally {
            actor.close();
        }
    }

    private static void prepareNativeWrench(GameTestHelper h, Actor actor) {
        var player = actor.player;
        // The in-process connection is not ticked. Run vanilla's equipment update before the first attack.
        player.doTick();
        player.moveTo(actor.feet, 0, 0);
        player.setDeltaMovement(Vec3.ZERO);
        player.setOnGround(true);
        h.assertTrue(Math.abs(player.getAttributeValue(Attributes.ATTACK_DAMAGE) - 5.1) < .000001,
                "fixture OmniWrench did not receive its native main-hand attribute");
    }

    private static final class NativeMeleeTrace implements AutoCloseable {
        final List<Float> raw = new ArrayList<>();
        final List<Float> positive = new ArrayList<>();
        final List<String> other = new ArrayList<>();
        private final Consumer<LivingIncomingDamageEvent> incoming;
        private final Consumer<LivingDamageEvent.Post> dealt;

        NativeMeleeTrace(ServerPlayer owner, Zombie receiver, Runnable firstIncoming) {
            incoming = event -> {
                if (event.getEntity() != receiver) return;
                var source = event.getSource();
                if (source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() == owner) {
                    raw.add(event.getAmount());
                    if (raw.size() == 1) firstIncoming.run();
                } else {
                    other.add(source.getMsgId());
                }
            };
            dealt = event -> {
                if (event.getEntity() == receiver && event.getSource().is(DamageTypes.PLAYER_ATTACK)
                        && event.getSource().getDirectEntity() == owner && event.getNewDamage() > 0) {
                    positive.add(event.getNewDamage());
                }
            };
            NeoForge.EVENT_BUS.addListener(incoming);
            NeoForge.EVENT_BUS.addListener(dealt);
        }

        @Override public void close() {
            NeoForge.EVENT_BUS.unregister(incoming);
            NeoForge.EVENT_BUS.unregister(dealt);
        }
    }

    @GameTest(template = "empty", batch = "arsenal_ammo", timeoutTicks = 174)
    public static void reentrantGoldVetoesGroundAmmoButFreshHarvestPaysOneDropAndBurst(GameTestHelper h) {
        var actor = actor(h, 4, 4, true);
        var player = actor.player;
        var level = h.getLevel();
        var pos = BlockPos.containing(actor.feet).south();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, RacMcBlocks.crate(Rac1Crates.AMMO).get().defaultBlockState());
        var crate = (Rac1CrateBlockEntity) level.getBlockEntity(pos);
        crate.initializeReward();
        UUID id = crate.rewardId();
        player.getInventory().setItem(1, new ItemStack(RacMcItems.BLASTER.get()));
        var breaks = new AtomicInteger();
        var bursts = new AtomicInteger();
        Consumer<BlockEvent.BreakEvent> pickup = event -> {
            if (event.getPlayer() == player && event.getPos().equals(pos) && breaks.incrementAndGet() == 1) {
                collect(h, actor);
            }
        };
        Consumer<EffectTriggeredEvent> observe = event -> {
            if (event.signal().lifecycle().equals(id)
                    && event.signal().semantic() == EffectSignal.Semantic.CRATE_BREAK_AMMO) bursts.incrementAndGet();
        };
        NeoForge.EVENT_BUS.addListener(pickup);
        NeoForge.EVENT_BUS.addListener(observe);
        press(actor, 1);
        forTicks(h, 159, tick -> {
            if (tick == 9) {
                h.assertTrue(Rac1GoldBoltStage.blocks(player) && breaks.get() == 1 && bursts.get() == 0
                                && level.getBlockEntity(pos) == crate && rewards(level, id) == 0,
                        "Gold inside BreakEvent did not veto the one harvest before reward/burst");
                h.assertTrue(!player.gameMode.destroyBlock(pos), "Gold native mining gate was bypassed");
            }
            if (tick == 150) press(actor, 2);
            tick(actor);
            if (tick == 159) {
                try {
                    var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3),
                            item -> BlasterAmmo.matches(item.getItem()));
                    h.assertTrue(breaks.get() == 2 && bursts.get() == 1 && rewards(level, id) == 1
                                    && level.getBlockState(pos).isAir() && drops.size() == 1,
                            "fresh grounded harvest did not deliver the one native payout and burst");
                    var drop = drops.getFirst();
                    int count = drop.getItem().getCount();
                    h.assertTrue(drop.getType() == EntityType.ITEM && Rac1CrateAmmoDrop.isMarked(drop)
                                    && (count == 25 || count == 50) && !drop.position().equals(Vec3.atBottomCenterOf(pos)),
                            "native Blaster ammo quantity/motion marker was lost");
                    h.succeed();
                } finally {
                    NeoForge.EVENT_BUS.unregister(pickup);
                    NeoForge.EVENT_BUS.unregister(observe);
                    actor.close();
                }
            }
        });
    }

    private static long rewards(ServerLevel level, UUID lifecycle) {
        return Rac1BoltLedger.get(level).save(new CompoundTag(), level.registryAccess())
                .getList("rewarded", Tag.TAG_COMPOUND).stream()
                .filter(tag -> ((CompoundTag) tag).getUUID("id").equals(lifecycle)).count();
    }

    private static void collect(GameTestHelper h, Actor actor) {
        var level = h.getLevel();
        BlockPos pos = BlockPos.containing(actor.feet).east();
        var block = RacMcBlocks.GOLD_BOLT.get();
        var state = block.defaultBlockState();
        level.setBlockAndUpdate(pos, state);
        var bolt = (Rac1GoldBoltBlockEntity) level.getBlockEntity(pos);
        // Invoke the registered native block ticker at the exact requested callback boundary.
        block.getTicker(level, state, RacMcBlockEntities.GOLD_BOLT.get()).tick(level, pos, state, bolt);
        var pickups = actor.packets(Rac1GoldBoltNetwork.PickupFeedback.class);
        h.assertTrue(level.getBlockState(pos).isAir() && pickups.size() == 1
                        && pickups.getFirst().stage() != null && Rac1GoldBoltStage.blocks(actor.player),
                "fixture did not collect a supported Gold Bolt and start the real stage");
    }

    private static void press(Actor actor, long serial) {
        new WrenchGroundNetwork.Press(serial).apply(actor.player);
    }

    private static void tick(Actor actor) {
        NeoForge.EVENT_BUS.post(new PlayerTickEvent.Post(actor.player));
    }

    private static void forTicks(GameTestHelper h, int ticks, IntConsumer step) {
        for (int tick = 1; tick <= ticks; tick++) {
            int current = tick;
            h.runAfterDelay(current, () -> step.accept(current));
        }
    }

    private static Actor actor(GameTestHelper h, int x, int z, boolean groundChannel) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(x, 3, z));
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        var feet = Vec3.atBottomCenterOf(pos);
        var profile = new GameProfile(UUID.randomUUID(), "arsenal-test");
        var player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault()) {
            @Override public float getAttackStrengthScale(float adjust) { return 1; }
        };
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        List<Packet<?>> packets = new ArrayList<>();
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), connection,
                player, CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet) { packets.add(packet); }
            @Override public boolean hasChannel(ResourceLocation id) {
                return groundChannel && (id.equals(WrenchGroundNetwork.Press.TYPE.id())
                        || id.equals(WrenchGroundNetwork.Snapshot.TYPE.id()));
            }
        };
        player.setGameMode(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RacMcItems.OMNIWRENCH.get()));
        player.moveTo(feet, 0, 0);
        player.setOnGround(true);
        level.addNewPlayer(player);
        return new Actor(player, feet, channel, packets);
    }

    private record Actor(ServerPlayer player, Vec3 feet, EmbeddedChannel channel, List<Packet<?>> received) {
        <T extends CustomPacketPayload> List<T> packets(Class<T> type) {
            return received.stream().filter(ClientboundCustomPayloadPacket.class::isInstance)
                    .map(p -> ((ClientboundCustomPayloadPacket) p).payload())
                    .filter(type::isInstance).map(type::cast).toList();
        }

        List<WrenchGroundNetwork.Snapshot> ground() { return packets(WrenchGroundNetwork.Snapshot.class); }
        WrenchGroundNetwork.Snapshot latestGround() { return ground().getLast(); }
        WrenchActionPresentation.Phase legacyPhase() {
            return packets(WrenchActionNetwork.Snapshot.class).getLast().view().phase();
        }

        void close() {
            player.serverLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            channel.finishAndReleaseAll();
        }
    }

    private static final class SyntheticLegacySampler implements WrenchActions.Sampler {
        private final List<UUID> forgotten = new ArrayList<>();
        private int samples;

        @Override public boolean ready(ServerPlayer player) { return true; }
        @Override public void forget(UUID id) { forgotten.add(id); }
        @Override public WrenchActions.Sample sample(ServerPlayer player, WrenchActionPresentation action,
                int elapsed, boolean slim) {
            samples++;
            var hand = WrenchActions.vector(player.position().add(0, 1, 0));
            var frame = new WrenchActionState.ClipFrame(elapsed / 20.0, elapsed == 1, elapsed > 0, false);
            var sample = new WrenchSlamSampling.Pose(hand, hand, hand, ActionRotation.IDENTITY,
                    false, false, player.onGround(), frame);
            return new WrenchActions.Sample(frame, hand, hand, hand, false, false, ActionRotation.IDENTITY,
                    List.of(sample, sample, sample));
        }
    }
}
