package com.github.giannigr.racmc.gameplay.actions;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.platform.neoforge.server.Rac1WrenchServerData;
import com.github.giannigr.racmc.games.rac1.audio.WrenchMeleeSignal;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Real loaded world and native damage/harvest hooks; synthetic accounts are local packet sinks. */
@GameTestHolder("racmc_wrench_ground")
@PrefixGameTestTemplate(false)
public final class WrenchGroundGameTests {
    private WrenchGroundGameTests() {}

    @GameTest(template = "empty", batch = "ground_chain", timeoutTicks = 45)
    public static void noIsoChainOnWhiffsUsesFreshEdgesAndStopsAtC(GameTestHelper h) {
        var level = h.getLevel();
        h.assertTrue(Rac1WrenchServerData.data(level.getServer()).isEmpty(), "expected an ISO-free server");
        var actor = account(level, origin(h), true);
        var player = actor.player;
        press(actor, 10);
        press(actor, 11); // Shared one-per-tick budget consumes this ID without buffering it.
        h.assertTrue(WrenchActions.busy(player), "optional normal press did not enter A");
        h.assertTrue(actor.resets.get() == 1, "opener did not spend native charge once");
        simulate(h, actor, 33, tick -> {
            if (tick == 6) {
                press(actor, 11); // Same-tick rejected duplicate is no longer fresh.
                press(actor, 12);
            }
            if (tick == 13) {
                player.setYRot(90);
                press(actor, 13);
            }
            if (tick == 25) press(actor, 14); // C never buffers a continuation.
            if (tick == 33) {
                var views = actor.views();
                var entries = views.stream().map(WrenchGroundNetwork.Snapshot::swing).distinct().toList();
                h.assertTrue(entries.equals(java.util.Arrays.asList(
                        WrenchGroundSwing.A, WrenchGroundSwing.B, WrenchGroundSwing.C, null)),
                        "wrong accepted snapshots: " + entries);
                var b = views.stream().filter(s -> s.swing() == WrenchGroundSwing.B).findFirst().orElseThrow();
                var c = views.stream().filter(s -> s.swing() == WrenchGroundSwing.C).findFirst().orElseThrow();
                h.assertTrue(b.outgoingAge() == 24 && c.outgoingAge() == 16,
                        "handoff not at normalized A25/B17");
                h.assertTrue(b.yaw() == 0 && c.yaw() == 90 && c.outgoingYaw() == 0, "swing yaw was not pinned");
                h.assertTrue(views.stream().map(WrenchGroundNetwork.Snapshot::tick).distinct().count() == views.size(),
                        "sent more than one state per tick");
                h.assertTrue(!WrenchActions.busy(player) && actor.resets.get() == 1, "unexpected restart or reset");
                h.succeed();
            }
        });
    }

    @GameTest(template = "empty", batch = "ground_holds", timeoutTicks = 30)
    public static void staleInputAndAirDiscardTheOldSwing(GameTestHelper h) {
        var level = h.getLevel();
        var player = account(level, origin(h), true);
        var other = account(level, origin(h), false);
        press(other, 1);
        h.assertTrue(!WrenchActions.busy(other.player), "old peer unexpectedly entered grounded mode");
        press(player, 1);
        simulate(h, player, 22, tick -> {
            if (tick == 1) press(player, 2); // Too early to survive to A25.
            if (tick == 13) {
                h.assertTrue(!WrenchActions.busy(player.player), "stale edge/hold extended A");
                player.player.setOnGround(false);
                press(player, 3);
                h.assertTrue(!WrenchActions.busy(player.player), "airborne normal start was accepted");
            }
            if (tick == 14) {
                player.player.setOnGround(true);
                press(player, 3);
                h.assertTrue(!WrenchActions.busy(player.player), "invalid intent replayed on landing");
            }
            if (tick == 15) press(player, 4);
            if (tick == 16) {
                player.player.setOnGround(false);
            }
            if (tick == 17) {
                h.assertTrue(!WrenchActions.busy(player.player), "jump retained an old contact window");
                player.player.setOnGround(true);
                press(player, 5);
                h.assertTrue(!WrenchActions.busy(player.player), "air cancel skipped shared start gate");
            }
            if (tick == 22) {
                h.assertTrue(player.views().stream().noneMatch(s -> s.swing() == WrenchGroundSwing.B),
                        "stale buffer was retained");
                h.succeed();
            }
        });
    }

    @GameTest(template = "empty", batch = "ground_damage", timeoutTicks = 30)
    public static void hitUsesNativeMitigationProtectionDedupAndExactFallback(GameTestHelper h) {
        var level = h.getLevel();
        var position = origin(h);
        var actor = account(level, position, true);
        var old = account(level, position.add(3, 0, 0), false);
        var roster = roster(level.getServer().getPlayerList());
        roster.addAll(List.of(actor.player, old.player));
        var target = EntityType.ZOMBIE.create(level);
        target.setNoAi(true);
        target.setNoGravity(true);
        target.setSilent(true);
        target.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        target.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        target.moveTo(position.x, position.y, position.z + 1.1, 180, 0);
        level.addFreshEntity(target);
        var attempts = new AtomicInteger();
        var raw = new ArrayList<Float>();
        Consumer<AttackEntityEvent> guard = event -> {
            if (event.getTarget() == target && event.getEntity() == actor.player) {
                int count = attempts.incrementAndGet();
                // B still finds the target and dispatches native protection independently.
                if (count == 2) event.setCanceled(true);
            }
        };
        Consumer<LivingIncomingDamageEvent> incoming = event -> {
            if (event.getEntity() == target && event.getSource().getEntity() == actor.player)
                raw.add(event.getAmount());
        };
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, guard);
        NeoForge.EVENT_BUS.addListener(incoming);
        float hp = target.getHealth();
        press(actor, 1);
        // A stray native packet is represented by the real Player.attack call.
        actor.player.attack(target);
        h.assertTrue(target.getHealth() == hp, "vanilla hit escaped the action guard");
        actor.player.setSprinting(true);
        actor.player.setYRot(28); // A remains in the accepted yaw.
        simulate(h, actor, 20, tick -> {
            if (tick == 6) {
                actor.player.setYRot(0);
                press(actor, 2);
            }
            if (tick == 20) {
                try {
                    h.assertTrue(attempts.get() == 2 && raw.equals(List.of(5.1F)),
                            "expected one native attempt per swing, one vetoed: " + attempts + " / " + raw);
                    h.assertTrue(target.getHealth() < hp && target.getHealth() > hp - 5.1F,
                            "native armor did not mitigate damage");
                    var offers = actor.packets.stream().filter(p -> p instanceof ClientboundCustomPayloadPacket packet
                            && packet.payload() instanceof WrenchMeleeSignal).toList();
                    h.assertTrue(offers.size() == 1, "expected exactly one positive-damage offer");
                    h.assertTrue(old.packets.stream().filter(p -> p instanceof ClientboundSoundPacket sound
                            && sound.getSound().value() == SoundEvents.PLAYER_ATTACK_STRONG).count() == 1,
                            "old listener did not receive exactly one vanilla fallback");
                    h.succeed();
                } finally {
                    roster.removeAll(List.of(actor.player, old.player));
                    target.discard();
                    NeoForge.EVENT_BUS.unregister(guard);
                    NeoForge.EVENT_BUS.unregister(incoming);
                }
            }
        });
    }

    @GameTest(template = "empty", batch = "ground_immunity", timeoutTicks = 28)
    public static void nativeImmunityDenialIsNotRetriedWithinThatSwing(GameTestHelper h) {
        var level = h.getLevel();
        var pos = origin(h);
        var actor = account(level, pos, true);
        var target = spawnNativeReceiver(h, pos.add(0, 0, 1.1));
        target.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        var priming = level.damageSources().generic();
        var attempts = new ArrayList<Long>();
        var raw = new ArrayList<Float>();
        var primingDamage = new ArrayList<Float>();
        var wrenchDamage = new ArrayList<Float>();
        var unexpected = new ArrayList<String>();
        float fullHealth = target.getHealth();
        var afterPriming = new float[1];
        var timerAtB = new int[1];
        Consumer<AttackEntityEvent> guard = event -> {
            if (event.getTarget() != target || event.getEntity() != actor.player) return;
            attempts.add(h.getTick());
            if (attempts.size() == 1) {
                h.assertTrue(target.hurt(priming, 6), "receiver rejected the native priming hit");
                afterPriming[0] = target.getHealth();
                target.invulnerableTime = 12; // Expires within A's remaining contact samples.
            } else if (attempts.size() == 2) {
                timerAtB[0] = target.invulnerableTime;
            }
        };
        Consumer<LivingIncomingDamageEvent> incoming = event -> {
            if (event.getEntity() != target) return;
            var source = event.getSource();
            if (source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() == actor.player) {
                raw.add(event.getAmount());
            } else if (source != priming) {
                unexpected.add(source.getMsgId());
            }
        };
        Consumer<LivingDamageEvent.Post> dealt = event -> {
            if (event.getEntity() != target) return;
            var source = event.getSource();
            if (source == priming) primingDamage.add(event.getNewDamage());
            else if (source.is(DamageTypes.PLAYER_ATTACK) && source.getDirectEntity() == actor.player) {
                wrenchDamage.add(event.getNewDamage());
            }
        };
        NeoForge.EVENT_BUS.addListener(guard);
        NeoForge.EVENT_BUS.addListener(incoming);
        NeoForge.EVENT_BUS.addListener(dealt);
        Runnable cleanup = () -> {
            NeoForge.EVENT_BUS.unregister(guard);
            NeoForge.EVENT_BUS.unregister(incoming);
            NeoForge.EVENT_BUS.unregister(dealt);
            target.discard();
        };
        press(actor, 1);
        simulate(h, actor, 21, tick -> {
            try {
                if (tick == 6) press(actor, 2);
                if (tick == 9 || tick == 21) {
                    assertNativeReceiver(h, target);
                    h.assertTrue(unexpected.isEmpty() && primingDamage.equals(List.of(6.0F))
                                    && afterPriming[0] == fullHealth - 6,
                            "receiver was not cleanly primed: damage=" + primingDamage + ", other=" + unexpected);
                }
                if (tick == 9) {
                    h.assertTrue(attempts.size() == 1, "A retried against the same receiver: " + attempts);
                    h.assertTrue(raw.equals(List.of(5.1F)) && wrenchDamage.isEmpty()
                                    && target.getHealth() == afterPriming[0],
                            "A was not denied by native immunity: raw=" + raw + ", post=" + wrenchDamage);
                }
                if (tick == 21) {
                    h.assertTrue(attempts.size() == 2 && timerAtB[0] <= 10 && raw.equals(List.of(5.1F, 5.1F)),
                            "B did not make one native attempt after immunity: " + attempts + ", raw="
                                    + raw + ", timer at B=" + timerAtB[0]);
                    h.assertTrue(wrenchDamage.size() == 1 && wrenchDamage.getFirst() > 0
                                    && Math.abs(afterPriming[0] - target.getHealth() - wrenchDamage.getFirst()) < .0001F,
                            "B's native damage did not account for the health change: " + wrenchDamage);
                    h.succeed();
                }
            } catch (RuntimeException | Error failure) {
                cleanup.run();
                throw failure;
            }
            if (tick == 21) cleanup.run();
        });
    }

    static Zombie spawnNativeReceiver(GameTestHelper h, Vec3 feet) {
        var level = h.getLevel();
        // A husk keeps the zombie's dimensions and native hurt logic without random daylight ignition.
        var receiver = EntityType.HUSK.create(level);
        receiver.setNoAi(true);
        receiver.setNoGravity(true);
        receiver.setPersistenceRequired();
        receiver.moveTo(feet.x, feet.y, feet.z, 180, 0);
        h.assertTrue(level.addFreshEntity(receiver), "could not spawn the native receiver");
        assertNativeReceiver(h, receiver);
        return receiver;
    }

    static void assertNativeReceiver(GameTestHelper h, Zombie receiver) {
        var level = h.getLevel();
        h.assertTrue(level.getEntity(receiver.getId()) == receiver && receiver.isAlive() && !receiver.isOnFire(),
                "native receiver must be tracked, alive and not burning: " + receiver.getUUID());
    }

    @GameTest(template = "empty", batch = "ground_crates", timeoutTicks = 35)
    public static void nativeMiningAndCrateHarvestHonorBreakCallbacks(GameTestHelper h) {
        var level = h.getLevel();
        var position = origin(h);
        var actor = account(level, position, true);
        var pos = BlockPos.containing(position).south();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        press(actor, 1);
        var mining = net.neoforged.neoforge.common.CommonHooks.onLeftClickBlock(actor.player, pos,
                Direction.NORTH, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
        h.assertTrue(!mining.isCanceled() && !WrenchActions.busy(actor.player), "normal mining lost priority");
        level.setBlockAndUpdate(pos, RacMcBlocks.crate(Rac1Crates.BOLT).get().defaultBlockState());
        var directCrate = net.neoforged.neoforge.common.CommonHooks.onLeftClickBlock(actor.player, pos,
                Direction.NORTH, ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK);
        h.assertTrue(directCrate.isCanceled(), "compatible peer still has a direct vanilla crate route");
        var crate = (Rac1CrateBlockEntity) level.getBlockEntity(pos);
        crate.initializeReward();
        var stoneStack = new ItemStack(Items.STONE);
        var nativeBreaks = new AtomicInteger();
        Consumer<BlockEvent.BreakEvent> changeHeld = event -> {
            if (event.getPlayer() != actor.player || !event.getPos().equals(pos)) return;
            if (nativeBreaks.incrementAndGet() == 1)
                actor.player.setItemInHand(InteractionHand.MAIN_HAND, stoneStack);
        };
        NeoForge.EVENT_BUS.addListener(changeHeld);
        simulate(h, actor, 29, tick -> {
            if (tick == 10) press(actor, 2);
            if (tick == 19) {
                h.assertTrue(level.getBlockEntity(pos) == crate && nativeBreaks.get() == 1,
                        "changing the hand at BreakEvent removed or retried the crate");
                h.assertTrue(rewardCount(level, crate.rewardId()) == 0, "denied break paid rewards");
                actor.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RacMcItems.OMNIWRENCH.get()));
            }
            if (tick == 20) press(actor, 3);
            if (tick == 29) {
                try {
                    h.assertTrue(level.getBlockState(pos).isAir() && nativeBreaks.get() == 2,
                            "ordinary crate did not use one native transaction after replacement");
                    h.assertTrue(rewardCount(level, crate.rewardId()) == 1, "expected exactly one payout");
                    h.succeed();
                } finally {
                    NeoForge.EVENT_BUS.unregister(changeHeld);
                }
            }
        });
    }

    @GameTest(template = "empty", batch = "ground_shield", timeoutTicks = 32)
    public static void pvpAndShieldUseNativePermissionAndHurt(GameTestHelper h) {
        var level = h.getLevel();
        var pos = origin(h);
        var actor = account(level, pos, true);
        var defender = account(level, pos.add(0, 0, 1.15), false).player;
        var server = level.getServer();
        boolean pvp = server.isPvpAllowed();
        server.setPvpAllowed(false);
        defender.setYRot(180);
        defender.setNoGravity(true);
        defender.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
        defender.startUsingItem(InteractionHand.OFF_HAND);
        // Mature native spawn protection and shield without adding a network client.
        for (int age = 0; age < 60; age++) defender.tick();
        for (int age = 0; age < 6; age++) defender.doTick();
        h.assertTrue(defender.isBlocking(), "fixture did not raise its native shield");
        defender.moveTo(pos.x, pos.y, pos.z + 1.15, 180, 0);
        level.addNewPlayer(defender);
        var shields = new AtomicInteger();
        var attacks = new AtomicInteger();
        float hp = defender.getHealth();
        Consumer<LivingShieldBlockEvent> block = e -> {
            if (e.getEntity() == defender && e.getBlocked()) shields.incrementAndGet();
        };
        Consumer<AttackEntityEvent> guard = e -> {
            if (e.getTarget() == defender && e.getEntity() == actor.player) attacks.incrementAndGet();
        };
        NeoForge.EVENT_BUS.addListener(block);
        NeoForge.EVENT_BUS.addListener(guard);
        press(actor, 1);
        simulate(h, actor, 22, tick -> {
            if (tick == 13) {
                h.assertTrue(attacks.get() == 0 && defender.getHealth() == hp, "PvP was not authoritative");
                server.setPvpAllowed(true);
                press(actor, 2);
            }
            if (tick == 22) {
                try {
                    h.assertTrue(attacks.get() == 1 && shields.get() == 1 && defender.getHealth() == hp,
                            "expected one native shield block and no damage: " + attacks + "/" + shields);
                    h.assertTrue(actor.packets.stream().noneMatch(p -> p instanceof ClientboundCustomPayloadPacket packet
                            && packet.payload() instanceof WrenchMeleeSignal), "blocked attack emitted success");
                    h.succeed();
                } finally {
                    server.setPvpAllowed(pvp);
                    level.removePlayerImmediately(defender, Entity.RemovalReason.DISCARDED);
                    NeoForge.EVENT_BUS.unregister(guard);
                    NeoForge.EVENT_BUS.unregister(block);
                }
            }
        });
    }

    @GameTest(template = "empty", batch = "ground_wall", timeoutTicks = 34)
    public static void wallShieldsReceiverAndCannotBeActionMined(GameTestHelper h) {
        var level = h.getLevel();
        var pos = origin(h).add(0, 0, .45);
        var obstruction = BlockPos.containing(pos).south();
        level.setBlockAndUpdate(obstruction, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(obstruction.above(), Blocks.STONE.defaultBlockState());
        var actor = account(level, pos, true);
        var target = EntityType.ZOMBIE.create(level);
        target.setNoAi(true);
        target.setNoGravity(true);
        target.moveTo(pos.x, pos.y, pos.z + 1.50, 180, 0);
        level.addFreshEntity(target);
        h.assertTrue(!actor.player.hasLineOfSight(target), "fixture wall does not shield both native eyes");
        var attacks = new AtomicInteger();
        Consumer<AttackEntityEvent> guard = event -> {
            if (event.getTarget() == target && event.getEntity() == actor.player) attacks.incrementAndGet();
        };
        NeoForge.EVENT_BUS.addListener(guard);
        press(actor, 1);
        simulate(h, actor, 24, tick -> {
            target.moveTo(pos.x, pos.y, pos.z + 1.50, 180, 0);
            target.setDeltaMovement(Vec3.ZERO);
            if (tick == 14) {
                h.assertTrue(level.getBlockState(obstruction).is(Blocks.STONE) && attacks.get() == 0,
                        "an active sample crossed or removed solid terrain");
                level.removeBlock(obstruction, false);
                level.removeBlock(obstruction.above(), false);
                press(actor, 2);
            }
            if (tick == 24) {
                try {
                    h.assertTrue(attacks.get() == 1, "wall comparison did not contact the unobstructed receiver");
                    h.succeed();
                } finally {
                    target.discard();
                    NeoForge.EVENT_BUS.unregister(guard);
                }
            }
        });
    }

    @GameTest(template = "empty", batch = "ground_fuse", timeoutTicks = 20)
    public static void explosiveUsesExistingShortFuseWithoutDirectRemoval(GameTestHelper h) {
        var level = h.getLevel();
        var pos = origin(h);
        var block = BlockPos.containing(pos).south();
        level.setBlockAndUpdate(block.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(block, RacMcBlocks.crate(Rac1Crates.EXPLOSIVE).get().defaultBlockState());
        var crate = (Rac1CrateBlockEntity) level.getBlockEntity(block);
        crate.initializeReward();
        var actor = account(level, pos, true);
        press(actor, 1);
        for (int count = 1; count <= 8; count++) {
            int tick = count;
            h.runAfterDelay(tick, () -> {
                WrenchActions.tick(new PlayerTickEvent.Post(actor.player));
                if (crate.fuse.remaining() > 0) {
                    h.assertTrue(crate.fuse.remaining() >= 2 && crate.fuse.remaining() <= 5
                            && level.getBlockEntity(block) == crate && rewardCount(level, crate.rewardId()) == 0,
                            "ground contact did more than arm a short fuse");
                    h.succeed();
                }
                if (tick == 8) h.fail("ground swing never armed the explosive");
            });
        }
    }

    private static Vec3 origin(GameTestHelper h) {
        return Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(4, 3, 4)));
    }

    private static long rewardCount(ServerLevel level, UUID lifecycle) {
        return Rac1BoltLedger.get(level).save(new CompoundTag(), level.registryAccess())
                .getList("rewarded", Tag.TAG_COMPOUND).stream()
                .filter(tag -> ((CompoundTag) tag).getUUID("id").equals(lifecycle)).count();
    }

    private static void press(Account actor, long serial) {
        new WrenchGroundNetwork.Press(serial).apply(actor.player);
    }

    private static void simulate(GameTestHelper h, Account account, int count, IntConsumer next) {
        for (int tick = 1; tick <= count; tick++) {
            final int step = tick;
            h.runAfterDelay(tick, () -> {
                next.accept(step);
                WrenchActions.tick(new PlayerTickEvent.Post(account.player));
            });
        }
    }

    private static Account account(ServerLevel level, Vec3 pos, boolean capable) {
        var profile = new GameProfile(UUID.randomUUID(), "ground-" + UUID.randomUUID().toString().substring(0, 6));
        var resets = new AtomicInteger();
        var player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault()) {
            @Override public float getAttackStrengthScale(float adjust) { return 1; }
            @Override public void resetAttackStrengthTicker() { super.resetAttackStrengthTicker(); resets.incrementAndGet(); }
        };
        List<Packet<?>> packets = new ArrayList<>();
        var connection = new Connection(PacketFlow.SERVERBOUND);
        if (capable) new EmbeddedChannel(connection); // In-process channel, no listener or network I/O.
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), connection,
                player, CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet) { packets.add(packet); }
            @Override public boolean hasChannel(ResourceLocation id) {
                return capable && (id.equals(WrenchGroundNetwork.Press.TYPE.id())
                        || id.equals(WrenchGroundNetwork.Snapshot.TYPE.id())
                        || id.equals(WrenchMeleeSignal.TYPE.id()));
            }
        };
        player.setGameMode(GameType.SURVIVAL);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RacMcItems.OMNIWRENCH.get()));
        player.moveTo(pos.x, pos.y, pos.z, 0, 0);
        player.setOnGround(true);
        resets.set(0);
        packets.clear();
        return new Account(player, packets, resets);
    }

    @SuppressWarnings("unchecked")
    private static List<ServerPlayer> roster(PlayerList list) {
        try {
            var field = PlayerList.class.getDeclaredField("players");
            field.setAccessible(true);
            return (List<ServerPlayer>) field.get(list);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private record Account(ServerPlayer player, List<Packet<?>> packets, AtomicInteger resets) {
        List<WrenchGroundNetwork.Snapshot> views() {
            return packets.stream().filter(p -> p instanceof ClientboundCustomPayloadPacket packet
                    && packet.payload() instanceof WrenchGroundNetwork.Snapshot).map(p ->
                    (WrenchGroundNetwork.Snapshot) ((ClientboundCustomPayloadPacket) p).payload()).toList();
        }
    }
}
