package com.github.giannigr.racmc.item.weapon.devastator;

import com.github.giannigr.racmc.asset.Rac1CrateDefinition;
import com.github.giannigr.racmc.asset.Rac1Crates;
import com.github.giannigr.racmc.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.block.Rac1ExplosiveFuse;
import com.github.giannigr.racmc.block.RacMcBlocks;
import com.github.giannigr.racmc.item.RacMcEntities;
import com.github.giannigr.racmc.item.RacMcItems;
import com.github.giannigr.racmc.loot.Rac1BoltLedger;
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

import static com.github.giannigr.racmc.item.weapon.devastator.DevastatorActionEvent.Kind;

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
        use(player, InteractionHand.MAIN_HAND);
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

    @GameTest(template = "empty", batch = "devastator_contact")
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

    @GameTest(template = "empty", batch = "devastator_contact")
    public static void vetoedSolidAndLifetimeEndRemoveWithoutABlast(GameTestHelper h) {
        var player = player(h);
        Vec3 center = center(h, 6, 4, 6);
        var wall = BlockPos.containing(center);
        h.getLevel().setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        var blocked = prepare(player, center.add(0, .4, -1.2), new Vec3(0, 0, 1));
        var timedOut = prepare(player, center.add(0, 3, 0), new Vec3(0, 1, 0));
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
            for (int tick = 0; tick < DevastatorFlight.LIFE_TICKS - 1; tick++) {
                blocked.tick();
                timedOut.tick();
            }
            h.assertTrue(!timedOut.isRemoved(), "Clear vertical flight expired before the lifetime budget");
            timedOut.tick();
            h.assertTrue(blocked.isRemoved() && timedOut.isRemoved() && solidVetoes.size() == 1
                            && eventsOf(events, Kind.BLAST).isEmpty(),
                    "Vetoed solid tunneled or quiet removal emitted a contact blast");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(observer);
            NeoForge.EVENT_BUS.unregister(veto);
            blocked.discard();
            timedOut.discard();
            remove(player);
        }
    }

    @GameTest(template = "empty", batch = "devastator_crates")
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
            shootAt(player, explosive.getBlockPos());
            h.assertTrue(level.getBlockState(pos).isAir() && rewardCount(level, ordinary.rewardId()) == 1,
                    "Direct ordinary contact did not break and reward the crate once");
            h.assertTrue(breaks.equals(List.of(pos)) && level.getBlockEntity(nearby.getBlockPos()) == nearby
                            && rewardCount(level, nearby.rewardId()) == 0,
                    "Crate splash or ordinary terrain went through the crate break transaction");
            h.assertTrue(level.getBlockState(stone).is(Blocks.STONE)
                            && level.getBlockEntity(explosive.getBlockPos()) == explosive
                            && explosive.fuse.remaining() == Rac1ExplosiveFuse.IDLE,
                    "Terrain changed or direct red-crate contact armed a fuse");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(observeBreak);
            remove(player);
        }
    }

    @GameTest(template = "empty", batch = "devastator_crates")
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

    @GameTest(template = "empty", batch = "devastator_crates")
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
        };
        player.setGameMode(GameType.SURVIVAL);
        player.setNoGravity(true);
        player.setPos(center(h, 4, 4, 4));
        player.setYRot(0);
        player.setXRot(0);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RacMcItems.DEVASTATOR.get()));
        level.addNewPlayer(player);
        return player;
    }

    private static void remove(ServerPlayer player) {
        player.serverLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
        DevastatorLauncher.logout(new PlayerEvent.PlayerLoggedOutEvent(player));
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
        var level = shooter.serverLevel();
        var missile = new Rac1DevastatorMissile(RacMcEntities.DEVASTATOR_MISSILE.get(), level);
        var equip = new DevastatorActionEvent.EquipIdentity(shooter.getUUID(), UUID.randomUUID(), level.getGameTime());
        missile.prepare(shooter, equip, new DevastatorFlight.Launch(from, heading, null));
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
