package com.github.giannigr.racmc.gameplay.weapons.walloper;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.content.block.Rac1ExplosiveFuse;
import com.github.giannigr.racmc.content.block.Rac1FallingExplosive;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.mojang.authlib.GameProfile;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_walloper")
@PrefixGameTestTemplate(false)
public final class WalloperGameTests {
    private WalloperGameTests() {}

    @GameTest(template = "empty", batch = "walloper_native")
    public static void nativeUseWindupDamageKnockbackCooldownAndSwap(GameTestHelper h) {
        floor(h);
        var owner = player(h, 4, 3);
        var level = h.getLevel();
        var mob = EntityType.IRON_GOLEM.create(level);
        var target = owner.position().add(0, 0, 1.65);
        mob.setPos(target);
        mob.setNoAi(true);
        level.addFreshEntity(mob);
        var stack = owner.getMainHandItem();
        h.assertTrue(!use(owner, InteractionHand.OFF_HAND), "Offhand accepted");
        var veto = (Consumer<LivingEntityUseItemEvent.Start>) event -> {
            if (event.getEntity() == owner) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            h.assertTrue(!use(owner, InteractionHand.MAIN_HAND)
                    && !owner.getCooldowns().isOnCooldown(stack.getItem()), "Native Use veto still admitted a punch");
        } finally { NeoForge.EVENT_BUS.unregister(veto); }
        h.assertTrue(use(owner, InteractionHand.MAIN_HAND) && owner.isUsingItem(), "Native main hand rejected");
        owner.releaseUsingItem();
        h.assertTrue(!use(owner, InteractionHand.MAIN_HAND), "Cooldown bypassed by release");
        h.runAtTickTime(2, () -> {
            tick(owner);
            h.assertTrue(mob.getHealth() == 100, "Contact before windup");
            h.assertTrue(owner.getDeltaMovement().horizontalDistanceSqr() == 0, "Lunged during windup");
        });
        h.runAtTickTime(4, () -> {
            tick(owner);
            h.assertTrue(mob.getHealth() == 100 - WalloperPunch.DAMAGE, "Wrong timed damage: " + mob.getHealth());
            h.assertTrue(Math.abs(owner.getDeltaMovement().z - .55) < .001, "Missing first lunge impulse");
        });
        h.runAtTickTime(5, () -> {
            tick(owner);
            h.assertTrue(mob.getHealth() == 100 - WalloperPunch.DAMAGE, "Duplicate contact");
            owner.getCooldowns().removeCooldown(stack.getItem());
            h.assertTrue(!use(owner, InteractionHand.MAIN_HAND), "Active punch reentered");
        });
        h.runAtTickTime(18, () -> {
            tick(owner);
            h.assertTrue(use(owner, InteractionHand.MAIN_HAND), "Recovery did not expire");
            owner.getInventory().selected = 1;
        });
        h.runAtTickTime(22, () -> {
            mob.invulnerableTime = 0;
            mob.setPos(target);
            tick(owner);
            h.assertTrue(mob.getHealth() == 100 - WalloperPunch.DAMAGE, "Old slot retained contact");
            h.assertTrue(stack.getCount() == 1, "Punch spent its item");
            forget(owner);
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "walloper_lunge")
    public static void lungeDisplacementUsesNativeCollisionAndSupportsOwnerMotion(GameTestHelper h) {
        floor(h);
        var old = player(h, 2, 2);
        double beforeStart = old.getZ();
        for (double speed : new double[]{.35, .65, .18, .18 * .6f * .91f}) {
            h.assertTrue(WalloperContacts.canLunge(old, new Vec3(0, 0, speed)), "Baseline corridor obstructed");
            old.setDeltaMovement(0, -.01, speed);
            old.travel(Vec3.ZERO);
        }
        double before = old.getZ() - beforeStart;
        var owner = player(h, 4, 2);
        var control = player(h, 5, 2);
        double start = owner.getZ();
        var lunge = new WalloperLunge(new Vec3(0, 0, 1));
        owner.setDeltaMovement(.07, -.11, 0);
        control.setDeltaMovement(.07, -.11, 0);
        for (int step = 0; step < 4; step++) {
            lunge.sample(owner, step);
            var velocity = owner.getDeltaMovement();
            var nativeVelocity = control.getDeltaMovement();
            h.assertTrue(Math.abs(velocity.x - nativeVelocity.x) < 1e-8 && velocity.y == nativeVelocity.y,
                    "Lunge replaced native lateral or vertical motion: " + velocity);
            owner.travel(Vec3.ZERO);
            control.travel(Vec3.ZERO);
        }
        double after = owner.getZ() - start;
        h.assertTrue(Math.abs(before - 1.27828) < .001 && Math.abs(after - 1.73) < .001
                && Math.abs(owner.getDeltaMovement().z) < 1e-8, "Incorrect controlled corridor travel: " + before + " -> " + after);
        System.out.printf("P93 Walloper native flat baseline %.3f, updated %.3f blocks%n", before, after);

        h.setBlock(new BlockPos(6, 2, 4), Blocks.STONE);
        h.setBlock(new BlockPos(6, 3, 4), Blocks.STONE);
        var blocked = player(h, 6, 3);
        var wallLunge = new WalloperLunge(new Vec3(0, 0, 1));
        double wallStart = blocked.getZ();
        for (int step = 0; step < 4; step++) {
            wallLunge.sample(blocked, step);
            blocked.move(MoverType.PLAYER, blocked.getDeltaMovement().multiply(1, 0, 1).add(0, -.01, 0));
        }
        double wallTravel = blocked.getZ() - wallStart;
        h.assertTrue(wallTravel > 0 && wallTravel < .20 && !blocked.horizontalCollision,
                "Lunge did not brake before the wall: " + wallTravel);

        var atEdge = player(h, 4, 6);
        for (int x = 1; x <= 7; x++) {
            h.setBlock(new BlockPos(x, 1, 7), Blocks.AIR);
            h.setBlock(new BlockPos(x, 1, 8), Blocks.AIR);
        }
        double edgeStart = atEdge.getZ();
        var edgeLunge = new WalloperLunge(new Vec3(0, 0, 1));
        for (int step = 0; step < 4; step++) {
            edgeLunge.sample(atEdge, step);
            atEdge.move(MoverType.PLAYER, atEdge.getDeltaMovement().multiply(1, 0, 1).add(0, -.01, 0));
        }
        var edgeTravel = atEdge.getZ() - edgeStart;
        h.assertTrue(atEdge.onGround() && edgeTravel > 0 && edgeTravel < .80, "Lunged into unsupported space: " + edgeTravel);

        var external = new Vec3(-.25, .6, .32);
        var upset = new WalloperLunge(new Vec3(0, 0, 1));
        upset.sample(owner, 0);
        owner.setDeltaMovement(external);
        owner.setOnGround(false);
        upset.sample(owner, 1);
        upset.stop(owner);
        h.assertTrue(owner.getDeltaMovement().equals(external), "Lunge canceled another impulse in the air");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "walloper_airborne")
    public static void fallingCratesKeepProtectionAndRewardIdentity(GameTestHelper h) {
        floor(h);
        var owner = player(h, 4, 3);
        register(h, owner);
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4, 2, 4));
        try {
            level.removeBlock(pos.below(), false);
            var ordinary = place(h, pos, Rac1Crates.BOLT);
            var reward = ordinary.rewardId();
            var data = ordinary.saveWithoutMetadata(level.registryAccess());
            var falling = FallingBlockEntity.fall(level, pos, ordinary.getBlockState());
            falling.blockData = data;
            falling.dropItem = false;
            var veto = (Consumer<BlockEvent.BreakEvent>) event -> {
                if (event.getPlayer() == owner) event.setCanceled(true);
            };
            NeoForge.EVENT_BUS.addListener(veto);
            try {
                contacts(owner);
                h.assertTrue(!falling.isRemoved() && reward.equals(falling.blockData.getUUID("BoltRewardId")),
                        "Falling protection lost its original reward identity");
            } finally { NeoForge.EVENT_BUS.unregister(veto); }
            h.runAtTickTime(2, () -> {
                try {
                    contacts(owner);
                    h.assertTrue(falling.isRemoved(), "Falling ordinary crate did not use reward lifecycle");
                    var red = place(h, pos, Rac1Crates.EXPLOSIVE);
                    Rac1FallingExplosive.fall(level, pos, red.getBlockState());
                    var airborne = level.getEntitiesOfClass(Rac1FallingExplosive.class, new AABB(pos)).getFirst();
                    contacts(owner);
                    h.assertTrue(!airborne.isRemoved() && airborne.fuse.remaining() == 1
                            && !airborne.blockData.getBoolean("BoltRewardConsumed"), "Falling red fuse bypassed lifecycle");
                    h.succeed();
                } finally { forget(owner); }
            });
        } catch (RuntimeException | AssertionError failure) {
            forget(owner);
            throw failure;
        }
    }

    @GameTest(template = "empty", batch = "walloper_entities")
    public static void terrainProtectionAndPvp(GameTestHelper h) {
        floor(h);
        var owner = player(h, 4, 3);
        var receiver = player(h, 4, 4);
        register(h, owner, receiver);
        var level = h.getLevel();
        level.addNewPlayer(receiver);
        for (int i = 0; i < 60; i++) receiver.tick(); // Expire native post-login damage immunity.
        var server = level.getServer();
        boolean pvp = server.isPvpAllowed();
        var stone = h.absolutePos(new BlockPos(4, 2, 4));
        var veto = (Consumer<AttackEntityEvent>) event -> {
            if (event.getEntity() == owner) event.setCanceled(true);
        };
        try {
            server.setPvpAllowed(false);
            contacts(owner);
            h.assertTrue(receiver.getHealth() == 20, "Disabled PvP allowed hit");
            server.setPvpAllowed(true);
            var team = level.getScoreboard().addPlayerTeam("p83-safe");
            try {
                team.setAllowFriendlyFire(false);
                level.getScoreboard().addPlayerToTeam(owner.getScoreboardName(), team);
                level.getScoreboard().addPlayerToTeam(receiver.getScoreboardName(), team);
                contacts(owner);
                h.assertTrue(receiver.getHealth() == 20, "Team gate bypassed");
            } finally { level.getScoreboard().removePlayerTeam(team); }
            level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
            contacts(owner);
            h.assertTrue(receiver.getHealth() == 20, "Punch passed through stone");
            level.removeBlock(stone, false);
            NeoForge.EVENT_BUS.addListener(veto);
            try {
                contacts(owner);
                h.assertTrue(receiver.getHealth() == 20, "Native attack event protection bypassed");
            } finally { NeoForge.EVENT_BUS.unregister(veto); }
            // Keep a surviving target so its server-applied native push is observable.
            receiver.getAttributes().getInstance(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH)
                    .setBaseValue(40);
            receiver.setHealth(40);
            contacts(owner);
            h.assertTrue(receiver.getHealth() == 40 - WalloperPunch.DAMAGE
                    && receiver.getDeltaMovement().z > .3, "Wrong admitted health/push: "
                    + receiver.getHealth() + "/" + receiver.getDeltaMovement().z);
            h.succeed();
        } finally {
            server.setPvpAllowed(pvp);
            receiver.discard();
            forget(owner, receiver);
        }
    }

    @GameTest(template = "empty", batch = "walloper_crates")
    public static void ordinaryAndRedUseProtectedLifecycles(GameTestHelper h) {
        floor(h);
        var owner = player(h, 4, 3);
        register(h, owner);
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4, 2, 4));
        var veto = (Consumer<BlockEvent.BreakEvent>) event -> {
            if (event.getPlayer() == owner && event.getPos().equals(pos)) event.setCanceled(true);
        };
        try {
            var ordinary = place(h, pos, Rac1Crates.BOLT);
            NeoForge.EVENT_BUS.addListener(veto);
            try {
                contacts(owner);
                h.assertTrue(level.getBlockEntity(pos) == ordinary && !ordinary.rewardConsumed(), "Ordinary protection bypassed");
            } finally { NeoForge.EVENT_BUS.unregister(veto); }
            // Shared ordinary-contact deduplication is per player/reward/tick, so re-admit on the next tick.
            h.runAtTickTime(2, () -> {
                try {
                    contacts(owner);
                    h.assertTrue(level.getBlockState(pos).isAir(), "Ordinary crate did not use shared reward destruction");
                    var red = place(h, pos, Rac1Crates.EXPLOSIVE);
                    NeoForge.EVENT_BUS.addListener(veto);
                    try {
                        contacts(owner);
                        h.assertTrue(red.fuse.remaining() == Rac1ExplosiveFuse.IDLE, "Protected red crate armed");
                    } finally { NeoForge.EVENT_BUS.unregister(veto); }
                    // A vetoed red hit cannot be replayed as a new contact in that same loaded tick.
                    contacts(owner);
                    h.assertTrue(red.fuse.remaining() == Rac1ExplosiveFuse.IDLE, "Same-tick replay bypassed the veto");
                    h.runAtTickTime(3, () -> {
                        try {
                            contacts(owner);
                            h.assertTrue(level.getBlockEntity(pos) == red && !red.rewardConsumed()
                                    && red.fuse.remaining() == 1 && !red.fuse.tick(level.getGameTime()),
                                    "Red crate removed, paid, or did not enter the one-tick native fuse");
                            h.succeed();
                        } finally { forget(owner); }
                    });
                } catch (RuntimeException | AssertionError failure) {
                    forget(owner);
                    throw failure;
                }
            });
        } catch (RuntimeException | AssertionError failure) {
            forget(owner);
            throw failure;
        }
    }

    private static void floor(GameTestHelper h) {
        for (int x = 1; x < 8; x++) for (int z = 1; z < 8; z++) {
            h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        }
    }

    private static boolean use(ServerPlayer owner, InteractionHand hand) {
        return owner.gameMode.useItem(owner, owner.level(), owner.getItemInHand(hand), hand).consumesAction();
    }

    private static void tick(ServerPlayer owner) { WalloperPunch.tick(new PlayerTickEvent.Post(owner)); }

    private static void contacts(ServerPlayer owner) {
        WalloperContacts.deliver(owner, owner.getLookAngle(), new HashSet<>(), new HashSet<>(), () -> true,
                (point, living) -> {});
    }

    private static Rac1CrateBlockEntity place(GameTestHelper h, BlockPos pos,
            com.github.giannigr.racmc.games.rac1.asset.Rac1CrateDefinition definition) {
        h.getLevel().setBlockAndUpdate(pos, RacMcBlocks.crate(definition).get().defaultBlockState());
        var crate = (Rac1CrateBlockEntity) h.getLevel().getBlockEntity(pos);
        crate.initializeReward();
        return crate;
    }

    private static ServerPlayer player(GameTestHelper h, int x, int z) {
        var level = h.getLevel();
        var id = UUID.randomUUID();
        var profile = new GameProfile(id, "p83-" + id.toString().substring(0, 8));
        var player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND) {
            private final io.netty.channel.embedded.EmbeddedChannel channel = new io.netty.channel.embedded.EmbeddedChannel();
            @Override public io.netty.channel.Channel channel() { return channel; }
        }, player, CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet) {}
        };
        player.setGameMode(GameType.SURVIVAL);
        player.setPos(Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(x, 2, z))));
        player.setYRot(0);
        player.setXRot(0);
        player.setOnGround(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath("racmc", "walloper"))));
        return player;
    }

    private static void register(GameTestHelper h, ServerPlayer... players) {
        try {
            var field = PlayerList.class.getDeclaredField("playersByUUID");
            field.setAccessible(true);
            @SuppressWarnings("unchecked")
            var index = (Map<UUID, ServerPlayer>) field.get(h.getLevel().getServer().getPlayerList());
            for (var player : players) index.put(player.getUUID(), player);
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }

    private static void forget(ServerPlayer... players) {
        try {
            var field = PlayerList.class.getDeclaredField("playersByUUID");
            field.setAccessible(true);
            var index = (Map<?, ?>) field.get(players[0].server.getPlayerList());
            for (var player : players) {
                index.remove(player.getUUID());
                WalloperPunch.logout(new PlayerEvent.PlayerLoggedOutEvent(player));
            }
        } catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
    }
}
