package com.github.giannigr.racmc.gameplay.weapons.devastator;

import com.github.giannigr.racmc.gameplay.weapons.ArsenalCrateGameTests;

import com.github.giannigr.racmc.games.rac1.asset.Rac1CrateDefinition;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.content.block.Rac1ExplosiveFuse;
import com.github.giannigr.racmc.content.block.Rac1FallingExplosive;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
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
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.github.giannigr.racmc.gameplay.weapons.devastator.DevastatorActionEvent.Kind;

/** Opt-in ranged GameTests: native item use and server-level contact, with no negotiated client. */
@GameTestHolder("racmc_ranged")
@PrefixGameTestTemplate(false)
public final class DevastatorGameTests {
    private DevastatorGameTests() {}

    @GameTest(template = "empty", batch = "devastator_held", timeoutTicks = 50)
    public static void heldDryRefillReplacementAndCreativeKeepTheServerCadence(GameTestHelper h) {
        var player = player(h);
        var wrongAmmo = new ItemStack(RacMcItems.BLASTER_AMMO.get(), 4);
        player.setItemInHand(InteractionHand.OFF_HAND, wrongAmmo);
        var events = new ArrayList<DevastatorActionEvent>();
        var activeUse = new ArrayList<Boolean>();
        var acceptedAtLaunch = new ArrayList<Boolean>();
        Consumer<DevastatorActionEvent> observer = event -> {
            if (!event.ownerId().equals(player.getUUID())) return;
            events.add(event);
            if (event.kind() == Kind.LAUNCH
                    && event.level().getEntity(event.missileId()) instanceof Rac1DevastatorMissile missile) {
                var trackingCopy = new Rac1DevastatorMissile(RacMcEntities.DEVASTATOR_MISSILE.get(), event.level());
                var snapshot = missile.getEntityData().getNonDefaultValues();
                boolean pending = !trackingCopy.isAccepted();
                if (snapshot != null) trackingCopy.getEntityData().assignValues(snapshot);
                acceptedAtLaunch.add(pending && missile.isAccepted() && trackingCopy.isAccepted()
                        && player.getInventory().getItem(10).isEmpty());
            }
        };
        NeoForge.EVENT_BUS.addListener(observer);
        activeUse.add(use(player, InteractionHand.OFF_HAND));
        activeUse.add(use(player, InteractionHand.MAIN_HAND));
        for (int tick = 1; tick <= 32; tick++) {
            int step = tick;
            h.runAfterDelay(step, () -> {
                if (step == 9) {
                    player.getInventory().setItem(10, new ItemStack(RacMcItems.DEVASTATOR_AMMO.get()));
                    player.releaseUsingItem();
                    activeUse.add(use(player, InteractionHand.MAIN_HAND));
                }
                if (step == 21) player.setItemInHand(InteractionHand.MAIN_HAND, player.getMainHandItem().copy());
                if (step == 22) {
                    activeUse.add(player.isUsingItem());
                    activeUse.add(use(player, InteractionHand.MAIN_HAND));
                }
                if (step == 32) player.setGameMode(GameType.CREATIVE);
                player.doTick();
                if (step == 20 || step == 32) {
                    DevastatorLauncher.useTick(player, player.getMainHandItem()); // duplicate tick must have no effect
                }
            });
        }
        h.runAfterDelay(33, () -> {
            try {
                h.assertTrue(activeUse.equals(List.of(false, true, true, false, true)),
                        "Offhand/held/replacement intent leaked or never started");
                var starts = eventsOf(events, Kind.EQUIP_START);
                var first = eventsOf(events, Kind.EQUIP_FIRST);
                var second = eventsOf(events, Kind.EQUIP_SECOND);
                var dry = eventsOf(events, Kind.DRY);
                var shots = eventsOf(events, Kind.LAUNCH);
                h.assertTrue(starts.size() == 2 && first.size() == 2 && second.size() == 2
                                && dry.size() == 1 && shots.size() == 2,
                        "Expected two equip sequences, one dry attempt, a paid launch and a Creative launch");
                h.assertTrue(acceptedAtLaunch.equals(List.of(true, true)),
                        "LAUNCH must follow payment and publish accepted tracking data");
                for (int equip = 0; equip < starts.size(); equip++) {
                    checkCue(h, starts.get(equip), first.get(equip), 1);
                    checkCue(h, starts.get(equip), second.get(equip), 6);
                }
                h.assertTrue(!starts.get(0).equipId().equals(starts.get(1).equipId()),
                        "Replacement stack inherited its predecessor's equip identity");
                checkCue(h, starts.getFirst(), dry.getFirst(), 8);
                checkCue(h, starts.getFirst(), shots.getFirst(), 20);
                h.assertTrue(shots.get(1).serverTick() - shots.get(0).serverTick() == 12
                                && shots.get(1).equipId().equals(starts.get(1).equipId())
                                && !shots.get(0).missileId().equals(shots.get(1).missileId()),
                        "Replacing the launcher reset cadence or repeated a missile identity");
                h.assertTrue(player.getInventory().getItem(10).isEmpty()
                                && player.getOffhandItem() == wrongAmmo && wrongAmmo.getCount() == 4,
                        "Did not pay one dedicated round, or used other ammo");
                h.succeed();
            } finally {
                NeoForge.EVENT_BUS.unregister(observer);
                remove(player);
            }
        });
    }

    @GameTest(template = "empty", batch = "devastator_admission")
    public static void obstructedMuzzleAndStackSwapDuringInsertionDoNotSpendOrLaunch(GameTestHelper h) {
        var player = player(h);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(RacMcItems.DEVASTATOR_AMMO.get()));
        long equippedAt = player.level().getGameTime();
        h.assertTrue(use(player, InteractionHand.MAIN_HAND), "Obstruction fixture did not start native use");
        var wall = BlockPos.containing(DevastatorFlight.muzzle(player));
        var proposed = new ArrayList<Rac1DevastatorMissile>();
        var acceptedAtInsertion = new ArrayList<Boolean>();
        var events = new ArrayList<DevastatorActionEvent>();
        var observer = observe(player, events);
        Consumer<EntityJoinLevelEvent> swap = event -> {
            if (event.getEntity() instanceof Rac1DevastatorMissile missile && missile.getOwner() == player) {
                proposed.add(missile);
                acceptedAtInsertion.add(missile.isAccepted());
                player.setItemInHand(InteractionHand.MAIN_HAND, player.getMainHandItem().copy());
            }
        };
        h.runAfterDelay(8, () -> {
            h.getLevel().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
            NeoForge.EVENT_BUS.addListener(observer);
            NeoForge.EVENT_BUS.addListener(swap);
            try {
                h.assertTrue(player.level().getGameTime() == equippedAt + DevastatorTiming.READY_TICKS,
                        "Obstruction must be exercised after the actual ready age");
                DevastatorLauncher.useTick(player, player.getMainHandItem());
            } finally {
                NeoForge.EVENT_BUS.unregister(swap);
                NeoForge.EVENT_BUS.unregister(observer);
                h.getLevel().setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
            }
        });
        h.runAfterDelay(10, () -> {
            NeoForge.EVENT_BUS.addListener(observer);
            NeoForge.EVENT_BUS.addListener(swap);
            try {
                h.assertTrue(proposed.isEmpty(), "Obstructed muzzle reached the insertion callback");
                DevastatorLauncher.useTick(player, player.getMainHandItem());
                h.assertTrue(proposed.size() == 1 && proposed.getFirst().isRemoved() && events.isEmpty()
                                && player.getOffhandItem().is(RacMcItems.DEVASTATOR_AMMO.get())
                                && player.getOffhandItem().getCount() == 1,
                        "Insertion-time replacement did not refund exactly one round and suppress launch");
                h.assertTrue(acceptedAtInsertion.equals(List.of(false)) && !proposed.getFirst().isAccepted(),
                        "The rejected missile was accepted during insertion or rollback");
                h.succeed();
            } finally {
                NeoForge.EVENT_BUS.unregister(swap);
                NeoForge.EVENT_BUS.unregister(observer);
                remove(player);
            }
        });
    }

    @GameTest(template = "empty", batch = "devastator_contact", setupTicks = DevastatorTiming.READY_TICKS)
    public static void contactIsDirectOnceAndFlatSplashHonorsWallsAndInvulnerability(GameTestHelper h) {
        var player = player(h);
        Vec3 center = center(h, 6, 4, 6);
        var direct = pig(h, center);
        var splash = pig(h, center.add(1.5, 0, -.7));
        var behindStone = pig(h, center.add(-2, 0, 0));
        var protectedPig = pig(h, center.add(0, 0, -1.6));
        protectedPig.setInvulnerable(true);
        var wall = BlockPos.containing(center.add(-1, 0, -.4));
        h.getLevel().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        var events = new ArrayList<DevastatorActionEvent>();
        var observer = observe(player, events);
        var directAmounts = new ArrayList<Float>();
        var splashAmounts = new ArrayList<Float>();
        var missile = prepare(player, center.add(0, .4, -1.6), new Vec3(0, 0, 1));
        Consumer<LivingIncomingDamageEvent> damage = event -> {
            if (event.getSource().getDirectEntity() != missile) return;
            if (event.getEntity() == direct && event.getSource().is(DamageTypes.THROWN))
                directAmounts.add(event.getOriginalAmount());
            if (event.getEntity() == splash && event.getSource().is(DamageTypes.PLAYER_EXPLOSION))
                splashAmounts.add(event.getOriginalAmount());
        };
        NeoForge.EVENT_BUS.addListener(observer);
        NeoForge.EVENT_BUS.addListener(damage);
        try {
            missile.commit(h.getLevel());
            for (int tick = 0; tick < 8; tick++) missile.tick();
            var blasts = eventsOf(events, Kind.BLAST);
            h.assertTrue(blasts.size() == 1 && missile.isRemoved(), "Contact did not emit exactly one terminal blast");
            var blast = blasts.getFirst();
            h.assertTrue(blast.contact() instanceof EntityHitResult hit && hit.getEntity() == direct
                            && blast.position().z < direct.getZ() && blast.position().equals(blast.contact().getLocation())
                            && blast.direction().equals(new Vec3(0, 0, 1))
                            && blast.missileId().equals(eventsOf(events, Kind.LAUNCH).getFirst().missileId()),
                    "Blast origin or incoming direction was not the actual swept contact");
            h.assertTrue(directAmounts.equals(List.of(18.75F)) && splashAmounts.equals(List.of(18.75F))
                            && direct.getHealth() == 21.25F && splash.getHealth() == 21.25F
                            && behindStone.getHealth() == 40 && protectedPig.getHealth() == 40
                            && h.getLevel().getBlockState(wall).is(Blocks.STONE),
                    "Wrong raw HP, direct/splash duplication, blocked damage, or terrain mutation");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(observer);
            NeoForge.EVENT_BUS.unregister(damage);
            missile.discard();
            List.of(direct, splash, behindStone, protectedPig).forEach(Entity::discard);
            remove(player);
        }
    }

    @GameTest(template = "empty", batch = "devastator_contact", setupTicks = DevastatorTiming.READY_TICKS,
            skyAccess = true)
    public static void vetoedSolidAndLifetimeEndRemoveWithoutABlast(GameTestHelper h) {
        var player = player(h);
        Vec3 center = center(h, 6, 4, 6);
        var wall = BlockPos.containing(center);
        h.getLevel().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        var blocked = prepare(player, center.add(0, .4, -1.2), new Vec3(0, 0, 1));
        var timedOut = prepare(player, center.add(0, 3, 0), new Vec3(0, 1, 0));
        var goldTimedOut = prepare(player, center.add(0, 3, 0), new Vec3(0, 1, 0), true);
        var events = new ArrayList<DevastatorActionEvent>();
        var observer = observe(player, events);
        var solidVetoes = new ArrayList<HitResult>();
        Consumer<ProjectileImpactEvent> veto = event -> {
            if (event.getProjectile() == blocked && event.getRayTraceResult().getType() == HitResult.Type.BLOCK) {
                solidVetoes.add(event.getRayTraceResult());
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(observer);
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            blocked.commit(h.getLevel());
            timedOut.commit(h.getLevel());
            goldTimedOut.commit(h.getLevel());
            for (int tick = 0; tick < DevastatorFlight.LIFE_TICKS - 1; tick++) {
                blocked.tick();
                timedOut.tick();
                goldTimedOut.tick();
            }
            h.assertTrue(!timedOut.isRemoved() && !goldTimedOut.isRemoved(),
                    "Clear vertical flight expired before the lifetime budget");
            timedOut.tick();
            goldTimedOut.tick();
            var blasts = eventsOf(events, Kind.BLAST);
            h.assertTrue(blocked.isRemoved() && timedOut.isRemoved() && solidVetoes.size() == 1
                            && blasts.stream().allMatch(event -> event.missileId().equals(goldTimedOut.getUUID())),
                    "Vetoed solid tunneled or quiet removal emitted a contact blast");
            h.assertTrue(goldTimedOut.isRemoved() && blasts.size() == 1 && blasts.getFirst().gold()
                            && blasts.getFirst().blastIndex() == 1 && !blasts.getFirst().continuing()
                            && blasts.getFirst().contact() == null,
                    "Gold lifetime expiry must blast once with no fabricated receiver");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(observer);
            NeoForge.EVENT_BUS.unregister(veto);
            blocked.discard();
            timedOut.discard();
            goldTimedOut.discard();
            remove(player);
        }
    }

    @GameTest(template = "empty", batch = "devastator_crates", setupTicks = DevastatorTiming.READY_TICKS)
    public static void directOrdinaryCratePaysOnceWithoutChangingNearbyCratesOrTerrain(GameTestHelper h) {
        var level = h.getLevel();
        var player = player(h);
        var pos = h.absolutePos(new BlockPos(6, 4, 6));
        var ordinary = crate(level, pos, Rac1Crates.BOLT);
        var nearby = crate(level, pos.east(), Rac1Crates.BOLT);
        var explosive = crate(level, pos.west(), Rac1Crates.EXPLOSIVE);
        var stone = pos.south();
        level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
        var breaks = new ArrayList<BlockPos>();
        Consumer<BlockEvent.BreakEvent> observeBreak = e -> {
            if (e.getPlayer() == player) breaks.add(e.getPos().immutable());
        };
        NeoForge.EVENT_BUS.addListener(observeBreak);
        try {
            shootAt(player, pos);
            shootAt(player, stone);
            h.assertTrue(level.getBlockState(pos).isAir() && rewardCount(level, ordinary.rewardId()) == 1,
                    "Direct ordinary contact did not break and reward the crate once");
            h.assertTrue(breaks.equals(List.of(pos)) && level.getBlockEntity(nearby.getBlockPos()) == nearby
                            && rewardCount(level, nearby.rewardId()) == 0,
                    "Crate splash or ordinary terrain went through the crate break transaction");
            h.assertTrue(level.getBlockState(stone).is(Blocks.STONE)
                            && level.getBlockEntity(explosive.getBlockPos()) == explosive
                            && explosive.fuse.remaining() == Rac1ExplosiveFuse.IDLE,
                    "Terrain or adjacent red crate changed during missile contact");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(observeBreak);
            remove(player);
        }
    }

    @GameTest(template = "empty", batch = "devastator_crates", setupTicks = DevastatorTiming.READY_TICKS)
    public static void bothProjectileImpactAndPlayerBreakVetoProtectTheContactCrate(GameTestHelper h) {
        var level = h.getLevel();
        var player = player(h);
        var pos = h.absolutePos(new BlockPos(6, 4, 6));
        var protectedCrate = crate(level, pos, Rac1Crates.BOLT);
        var events = new ArrayList<DevastatorActionEvent>();
        var observer = observe(player, events);
        var breakAttempts = new ArrayList<BlockPos>();
        Consumer<BlockEvent.BreakEvent> protection = e -> {
            if (e.getPlayer() == player && pos.equals(e.getPos())) {
                breakAttempts.add(pos);
                e.setCanceled(true);
            }
        };
        Consumer<ProjectileImpactEvent> impact = e -> {
            if (e.getProjectile().getOwner() == player
                    && e.getRayTraceResult() instanceof BlockHitResult block && pos.equals(block.getBlockPos())) {
                e.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(observer);
        NeoForge.EVENT_BUS.addListener(protection);
        try {
            NeoForge.EVENT_BUS.addListener(impact);
            try {
                shootAt(player, pos);
            } finally {
                NeoForge.EVENT_BUS.unregister(impact);
            }
            h.assertTrue(breakAttempts.isEmpty() && eventsOf(events, Kind.BLAST).isEmpty(),
                    "Vetoed solid contact still attempted to break or blast");
            shootAt(player, pos);
            h.assertTrue(breakAttempts.equals(List.of(pos)) && eventsOf(events, Kind.BLAST).size() == 1
                            && level.getBlockEntity(pos) == protectedCrate
                            && rewardCount(level, protectedCrate.rewardId()) == 0,
                    "BreakEvent veto failed or suppressed feedback for accepted physical contact");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(observer);
            NeoForge.EVENT_BUS.unregister(protection);
            remove(player);
        }
    }

    @GameTest(template = "empty", batch = "devastator_crates", setupTicks = DevastatorTiming.READY_TICKS)
    public static void airborneCrateMustBeTheNearestContactBeforeASolid(GameTestHelper h) {
        var level = h.getLevel();
        var player = player(h);
        var pos = h.absolutePos(new BlockPos(6, 4, 6));
        var ordinary = crate(level, pos, Rac1Crates.BOLT);
        var id = ordinary.rewardId();
        var rewardData = ordinary.saveWithoutMetadata(level.registryAccess());
        var carrier = FallingBlockEntity.fall(level, pos, ordinary.getBlockState());
        carrier.blockData = rewardData;
        var wall = pos.north();
        level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        var events = new ArrayList<DevastatorActionEvent>();
        var observer = observe(player, events);
        NeoForge.EVENT_BUS.addListener(observer);
        try {
            shootAt(player, wall);
            h.assertTrue(!carrier.isRemoved() && rewardCount(level, id) == 0 && level.getBlockState(wall).is(Blocks.STONE),
                    "Solid contact allowed the missile to reach an occluded falling crate");
            level.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
            shootAt(player, pos);
            var blasts = eventsOf(events, Kind.BLAST);
            h.assertTrue(carrier.isRemoved() && rewardCount(level, id) == 1 && level.getBlockState(pos).isAir()
                            && blasts.size() == 2 && blasts.getFirst().contact() instanceof BlockHitResult
                            && blasts.getLast().contact() instanceof EntityHitResult hit && hit.getEntity() == carrier,
                    "Nearest airborne contact did not consume the same incarnation through normal rewards");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(observer);
            carrier.discard();
            remove(player);
        }
    }

    @GameTest(template = "empty", batch = "devastator_red", timeoutTicks = 30)
    public static void realMainHandShotArmsIdleRedOnFirstStepAndDetonatesNextLoadedTick(GameTestHelper h) {
        var level = h.getLevel();
        var player = player(h);
        var pos = h.absolutePos(new BlockPos(6, 4, 6));
        var red = crate(level, pos, Rac1Crates.EXPLOSIVE);
        var neighbor = crate(level, pos.east(), Rac1Crates.EXPLOSIVE);
        player.setPos(pos.getX() + .5, pos.getY() - 1, pos.getZ() - .8);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(RacMcItems.DEVASTATOR_AMMO.get(), 2));
        long equippedAt = level.getGameTime();
        h.assertTrue(use(player, InteractionHand.MAIN_HAND) && player.isUsingItem(), "Native main hand use failed");
        player.getMainHandItem().onUseTick(level, player, player.getUseItemRemainingTicks());
        h.assertTrue(player.getOffhandItem().getCount() == 2, "Unready launch spent ammo");

        h.runAfterDelay(DevastatorTiming.READY_TICKS, () -> {
            var events = new ArrayList<DevastatorActionEvent>();
            var observer = observe(player, events);
            NeoForge.EVENT_BUS.addListener(observer);
            try {
                h.assertTrue(level.getGameTime() == equippedAt + DevastatorTiming.READY_TICKS,
                        "Native use fixture must age by eight server-world ticks");
                player.getMainHandItem().onUseTick(level, player, player.getUseItemRemainingTicks());
                var launches = eventsOf(events, Kind.LAUNCH);
                h.assertTrue(launches.size() == 1 && player.getOffhandItem().getCount() == 1,
                        "Clear launch must commit and charge one round");
                var missile = (Rac1DevastatorMissile) level.getEntity(launches.getFirst().missileId());
                h.assertTrue(missile != null && missile.isAccepted(), "Paid missile was not tracked");
                missile.tick(); // exactly the first clear post-launch sweep
                var blasts = eventsOf(events, Kind.BLAST);
                h.assertTrue(missile.isRemoved() && blasts.size() == 1
                                && blasts.getFirst().contact() instanceof BlockHitResult block
                                && block.getBlockPos().equals(pos),
                        "First clear step did not contact the red near face exactly once");
                Rac1CrateBlockEntity.serverTick(level, pos, red.getBlockState(), red);
                h.assertTrue(level.getBlockEntity(pos) == red && red.fuse.remaining() == 1
                                && red.fuse.lastTick() == level.getGameTime() && red.fuse.bombOwner() == null
                                && rewardCount(level, red.rewardId()) == 0
                                && neighbor.fuse.remaining() == Rac1ExplosiveFuse.IDLE,
                        "Contact or same-tick crate update resolved a reward, chained, or changed attribution");
                player.stopUsingItem();
                player.setPos(player.position().add(0, 12, 0)); // no negotiated knockback recipient
            } catch (RuntimeException | AssertionError failure) {
                remove(player);
                throw failure;
            } finally {
                NeoForge.EVENT_BUS.unregister(observer);
            }
        });
        h.runAfterDelay(DevastatorTiming.READY_TICKS + 1, () -> {
            try {
                h.assertTrue(level.getGameTime() == equippedAt + DevastatorTiming.READY_TICKS + 1
                                && level.getBlockState(pos).isAir() && rewardCount(level, red.rewardId()) == 1,
                        "The next loaded crate-owned tick did not detonate/pay exactly once");
                h.assertTrue(level.getBlockEntity(neighbor.getBlockPos()) == neighbor && neighbor.fuse.remaining() == 1,
                        "Existing crate-owned chain did not start separately on expiry");
                h.succeed();
            } finally {
                remove(player);
            }
        });
    }

    @GameTest(template = "empty", batch = "devastator_red", setupTicks = DevastatorTiming.READY_TICKS)
    public static void nativeFallingRedNeedsNearestContactAndDetonatesWhileAirborne(GameTestHelper h) {
        var level = h.getLevel();
        var player = player(h);
        var pos = h.absolutePos(new BlockPos(6, 4, 6));
        var red = crate(level, pos, Rac1Crates.EXPLOSIVE);
        var id = red.rewardId();
        level.setBlockAndUpdate(pos.below(), Blocks.AIR.defaultBlockState());
        Rac1FallingExplosive.fall(level, pos, red.getBlockState());
        var carrier = level.getEntitiesOfClass(Rac1FallingExplosive.class, new AABB(pos),
                entity -> entity.blockData.hasUUID("BoltRewardId") && entity.blockData.getUUID("BoltRewardId").equals(id))
                .getFirst();
        carrier.setNoGravity(true);
        var wall = pos.north();
        level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        try {
            shootAt(player, wall);
            h.assertTrue(carrier.fuse.remaining() == Rac1ExplosiveFuse.IDLE && level.getBlockState(wall).is(Blocks.STONE),
                    "Missile armed a falling red behind solid contact");
            level.setBlockAndUpdate(wall, Blocks.AIR.defaultBlockState());
            shootAt(player, pos);
            h.assertTrue(!carrier.isRemoved() && carrier.fuse.remaining() == 1 && carrier.visualFuse() == 1
                            && carrier.blockData.getInt("RacFuse") == 1 && rewardCount(level, id) == 0,
                    "Direct airborne contact did not preserve the carrier and synchronize its one-tick fuse");
            player.setPos(player.position().add(0, 12, 0));
        } catch (RuntimeException | AssertionError failure) {
            remove(player);
            throw failure;
        }
        h.runAfterDelay(1, () -> {
            try {
                h.assertTrue(carrier.isRemoved() && level.getBlockState(pos).isAir() && rewardCount(level, id) == 1,
                        "Native carrier did not detonate once before landing");
                h.succeed();
            } finally {
                remove(player);
            }
        });
    }

    @GameTest(template = "empty", batch = "devastator_red", setupTicks = DevastatorTiming.READY_TICKS)
    public static void legacyFallOverlaySurvivesMigrationAndSameTickLanding(GameTestHelper h) {
        var level = h.getLevel();
        var player = player(h);
        var pos = h.absolutePos(new BlockPos(6, 4, 6));
        var red = crate(level, pos, Rac1Crates.EXPLOSIVE);
        var id = red.rewardId();
        var data = red.saveWithoutMetadata(level.registryAccess());
        var legacy = FallingBlockEntity.fall(level, pos, red.getBlockState());
        legacy.blockData = data;
        try {
            long now = level.getGameTime();
            shootAt(player, pos);
            h.assertTrue(!legacy.isRemoved() && legacy.blockData == data && data.getInt("RacFuse") == 1
                            && data.getLong("RacFuseTick") == now && rewardCount(level, id) == 0,
                    "Legacy direct contact failed to update only the existing overlay");
            var carrier = Rac1FallingExplosive.migrate(level, legacy);
            h.assertTrue(carrier != null && legacy.isRemoved() && carrier.fuse.remaining() == 1
                            && carrier.fuse.lastTick() == now && carrier.blockData.getUUID("BoltRewardId").equals(id),
                    "Native migration lost the armed clock or reward incarnation");
            carrier.setDeltaMovement(0, -.2, 0);
            carrier.tick(); // onLand precedes the BE overlay, still within the contact tick
            h.assertTrue(carrier.isRemoved() && level.getBlockEntity(pos) instanceof Rac1CrateBlockEntity landed
                            && landed.rewardId().equals(id) && landed.fuse.remaining() == 1
                            && landed.fuse.lastTick() == now && rewardCount(level, id) == 0,
                    "Landing lost or resolved the original fuse at the contact tick");
            player.setPos(player.position().add(0, 12, 0));
        } catch (RuntimeException | AssertionError failure) {
            remove(player);
            throw failure;
        }
        h.runAfterDelay(1, () -> {
            try {
                h.assertTrue(level.getBlockState(pos).isAir() && rewardCount(level, id) == 1,
                        "Migrated and landed incarnation failed to resolve exactly once");
                h.succeed();
            } finally {
                remove(player);
            }
        });
    }

    @GameTest(template = "empty", batch = "devastator_red", setupTicks = DevastatorTiming.READY_TICKS)
    public static void redProtectionAndReentrantReplacementNeverArmTheWrongCrate(GameTestHelper h) {
        var level = h.getLevel();
        var player = player(h);
        var pos = h.absolutePos(new BlockPos(6, 4, 6));
        try {
            for (int step = 0; step < 5; step++) {
                int attempt = step;
                var red = crate(level, pos, Rac1Crates.EXPLOSIVE);
                var id = red.rewardId();
                var splash = attempt == 4 ? pig(h, Vec3.atBottomCenterOf(pos).add(1.3, 0, -.8)) : null;
                var callbacks = new ArrayList<String>();
                Consumer<ProjectileImpactEvent> impact = e -> {
                    if (e.getProjectile().getOwner() != player
                            || !(e.getRayTraceResult() instanceof BlockHitResult block)
                            || !pos.equals(block.getBlockPos())) return;
                    callbacks.add("impact");
                    if (attempt == 0) e.setCanceled(true);
                    if (attempt == 1) replaceRed(level, pos);
                };
                Consumer<BlockEvent.BreakEvent> protection = e -> {
                    if (e.getPlayer() != player || !pos.equals(e.getPos())) return;
                    callbacks.add("break");
                    if (attempt == 2) e.setCanceled(true);
                    if (attempt == 3) replaceRed(level, pos);
                };
                Consumer<LivingIncomingDamageEvent> damage = e -> {
                    if (e.getEntity() == splash && e.getSource().getDirectEntity() instanceof Rac1DevastatorMissile) {
                        callbacks.add("damage");
                        replaceRed(level, pos);
                    }
                };
                NeoForge.EVENT_BUS.addListener(impact);
                NeoForge.EVENT_BUS.addListener(protection);
                NeoForge.EVENT_BUS.addListener(damage);
                try {
                    shootAt(player, pos);
                    var current = (Rac1CrateBlockEntity) level.getBlockEntity(pos);
                    var expected = switch (attempt) {
                        case 2, 3 -> List.of("impact", "break");
                        case 4 -> List.of("impact", "damage");
                        default -> List.of("impact");
                    };
                    h.assertTrue(callbacks.equals(expected) && current.fuse.remaining() == Rac1ExplosiveFuse.IDLE
                                    && red.fuse.remaining() == Rac1ExplosiveFuse.IDLE && rewardCount(level, id) == 0,
                            "Veto or stale replacement changed a fuse at step " + attempt + ": " + callbacks);
                } finally {
                    NeoForge.EVENT_BUS.unregister(impact);
                    NeoForge.EVENT_BUS.unregister(protection);
                    NeoForge.EVENT_BUS.unregister(damage);
                    if (splash != null) splash.discard();
                }
            }
            h.succeed();
        } finally {
            remove(player);
        }
    }

    @GameTest(template = "empty", batch = "devastator_red", setupTicks = DevastatorTiming.READY_TICKS)
    public static void movingFallingRedDuringImpactCannotArmItOrTheCrateBehind(GameTestHelper h) {
        var level = h.getLevel();
        var player = player(h);
        var pos = h.absolutePos(new BlockPos(6, 4, 6));
        var red = crate(level, pos, Rac1Crates.EXPLOSIVE);
        var data = red.saveWithoutMetadata(level.registryAccess());
        var carrier = FallingBlockEntity.fall(level, pos, red.getBlockState());
        carrier.blockData = data;
        var behind = crate(level, pos.south(), Rac1Crates.EXPLOSIVE);
        var contacts = new ArrayList<Entity>();
        Consumer<ProjectileImpactEvent> move = e -> {
            if (e.getProjectile().getOwner() == player
                    && e.getRayTraceResult() instanceof EntityHitResult hit && hit.getEntity() == carrier) {
                contacts.add(carrier);
                carrier.setPos(carrier.position().add(.1, 0, 0));
            }
        };
        NeoForge.EVENT_BUS.addListener(move);
        try {
            shootAt(player, pos);
            h.assertTrue(contacts.equals(List.of(carrier)) && !carrier.isRemoved()
                            && carrier.blockPosition().equals(pos) && data.getInt("RacFuse") == Rac1ExplosiveFuse.IDLE
                            && behind.fuse.remaining() == Rac1ExplosiveFuse.IDLE && rewardCount(level, red.rewardId()) == 0,
                    "A moved carrier in the same cell or the crate behind it was re-targeted");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(move);
            carrier.discard();
            remove(player);
        }
    }

    private static void replaceRed(ServerLevel level, BlockPos pos) {
        level.removeBlock(pos, false);
        crate(level, pos, Rac1Crates.EXPLOSIVE);
    }

    private static Rac1CrateBlockEntity crate(ServerLevel level, BlockPos pos, Rac1CrateDefinition definition) {
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, RacMcBlocks.crate(definition).get().defaultBlockState());
        var crate = (Rac1CrateBlockEntity) level.getBlockEntity(pos);
        crate.initializeReward();
        return crate;
    }

    private static long rewardCount(ServerLevel level, UUID id) {
        return Rac1BoltLedger.get(level).save(new CompoundTag(), level.registryAccess())
                .getList("rewarded", Tag.TAG_COMPOUND).stream()
                .filter(entry -> ((CompoundTag) entry).getUUID("id").equals(id)).count();
    }

    private static void shootAt(ServerPlayer player, BlockPos pos) {
        var missile = prepare(player, Vec3.atBottomCenterOf(pos).add(0, .45, -.9), new Vec3(0, 0, 1));
        try {
            missile.commit(player.serverLevel());
            for (int tick = 0; tick < 3 && !missile.isRemoved(); tick++) missile.tick();
        } finally {
            missile.discard();
        }
    }

    private static ServerPlayer player(GameTestHelper h) {
        var level = h.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "devastator-probe");
        var player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                player, CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet) {}
            @Override public boolean hasChannel(ResourceLocation id) { return false; }
        };
        player.setGameMode(GameType.SURVIVAL);
        player.setNoGravity(true);
        player.setPos(center(h, 4, 4, 4));
        player.setYRot(0);
        player.setXRot(0);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RacMcItems.DEVASTATOR.get()));
        level.addNewPlayer(player);
        ArsenalCrateGameTests.registerOwner(player);
        return player;
    }

    private static void remove(ServerPlayer player) {
        player.serverLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        DevastatorLauncher.logout(new PlayerEvent.PlayerLoggedOutEvent(player));
        ArsenalCrateGameTests.unregisterOwner(player);
    }

    private static Vec3 center(GameTestHelper h, int x, int y, int z) {
        return Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(x, y, z)));
    }

    private static Pig pig(GameTestHelper h, Vec3 point) {
        var pig = EntityType.PIG.create(h.getLevel());
        pig.setPos(point);
        pig.setNoAi(true);
        pig.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(40);
        pig.setHealth(40);
        h.getLevel().addFreshEntity(pig);
        return pig;
    }

    private static Rac1DevastatorMissile prepare(ServerPlayer shooter, Vec3 from, Vec3 heading) {
        return prepare(shooter, from, heading, false);
    }

    private static Rac1DevastatorMissile prepare(ServerPlayer shooter, Vec3 from, Vec3 heading, boolean gold) {
        var level = shooter.serverLevel();
        var missile = new Rac1DevastatorMissile(RacMcEntities.DEVASTATOR_MISSILE.get(), level);
        var equip = new DevastatorActionEvent.EquipIdentity(shooter.getUUID(), UUID.randomUUID(),
                level.getGameTime() - DevastatorTiming.READY_TICKS);
        missile.prepare(shooter, equip, new DevastatorFlight.Launch(from, heading, null), gold);
        level.addFreshEntity(missile);
        return missile;
    }

    private static boolean use(ServerPlayer player, InteractionHand hand) {
        return player.getItemInHand(hand).use(player.level(), player, hand).getResult().consumesAction();
    }

    private static Consumer<DevastatorActionEvent> observe(ServerPlayer player, List<DevastatorActionEvent> events) {
        return event -> {
            if (event.ownerId().equals(player.getUUID())) events.add(event);
        };
    }

    private static List<DevastatorActionEvent> eventsOf(List<DevastatorActionEvent> events, Kind kind) {
        return events.stream().filter(event -> event.kind() == kind).toList();
    }

    private static void checkCue(GameTestHelper h, DevastatorActionEvent start, DevastatorActionEvent cue, int delay) {
        h.assertTrue(cue.serverTick() - start.serverTick() == delay && cue.equipTick() == start.equipTick()
                        && cue.equipId().equals(start.equipId()) && cue.level() == start.level(),
                "Action timing or accepted equip identity changed at " + cue.kind());
    }
}
