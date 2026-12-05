package com.github.giannigr.racmc.gameplay.weapons.decoy;

import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.weapons.bomb.BombGlovePose;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateRewards;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_decoy")
@PrefixGameTestTemplate(false)
public final class DecoyGameTests {
    private DecoyGameTests() {}

    @GameTest(template = "empty", batch = "decoy")
    public static void nativeCastChargesExactlyOnceAndRefundsVeto(GameTestHelper h) throws Exception {
        var player = player(h, GameType.SURVIVAL);
        var world = h.getLevel();
        var glove = new ItemStack(item("decoy_glove"));
        var ammo = item("decoy_glove_ammo");
        player.setItemInHand(InteractionHand.MAIN_HAND, glove);
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.ARROW));
        var denied = new ArrayList<Rac1Decoy>();
        Consumer<EntityJoinLevelEvent> veto = event -> {
            if (event.getLevel() == world && event.getEntity() instanceof Rac1Decoy decoy) {
                denied.add(decoy);
                event.setCanceled(true);
            }
        };
        try {
            h.assertTrue(use(player), "Empty native press not captured");
            player.advance(20);
            h.assertTrue(count(world, player) == 0 && player.getOffhandItem().is(Items.ARROW),
                    "Arrow admitted as Decoy Glove ammo");
            player.stopUsingItem();
            player.getCooldowns().removeCooldown(glove.getItem());
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(ammo, 3));
            player.getInventory().setItem(2, new ItemStack(ammo, 2));
            h.assertTrue(use(player), "Native windup rejected");
            player.advance(BombGlovePose.WINDUP_TICKS - 1);
            h.assertTrue(count(world, player) == 0 && player.getOffhandItem().getCount() == 3,
                    "Paid or cast before release");
            player.stopUsingItem();
            h.assertTrue(use(player), "Second windup rejected");
            player.getInventory().selected = 2;
            player.advance(20);
            player.stopUsingItem();
            player.getInventory().selected = 0;
            h.assertTrue(count(world, player) == 0 && player.getOffhandItem().getCount() == 3, "Stale slot cast");
            NeoForge.EVENT_BUS.addListener(veto);
            h.assertTrue(use(player), "Veto probe windup rejected");
            player.advance(20);
            player.stopUsingItem();
            NeoForge.EVENT_BUS.unregister(veto);
            h.assertTrue(denied.size() == 1 && count(world, player) == 0 && player.getOffhandItem().getCount() == 3,
                    "Entity join veto did not refund exactly once");
            h.assertTrue(use(player), "Final windup rejected");
            player.advance(20);
            h.assertTrue(count(world, player) == 1 && player.getOffhandItem().getCount() == 2
                    && player.getInventory().getItem(2).getCount() == 2, "Held use repeated or charged wrong slot");
            var spawned = decoys(world, player).getFirst();
            h.assertTrue(spawned.position().distanceToSqr(BombGlovePose.palm(player)) < 1e-10,
                    "Release did not use the wearable palm socket");
            var crate = new BlockPos(8, 2, 8);
            h.setBlock(crate, RacMcBlocks.crates().get("ammo_crate").get());
            var crateInWorld = h.absolutePos(crate);
            Rac1CrateRewards.destroy(world, crateInWorld, world.getBlockState(crateInWorld), player);
            var pickups = world.getEntitiesOfClass(ItemEntity.class, new AABB(crateInWorld).inflate(1.0));
            h.assertTrue(pickups.size() == 1 && pickups.getFirst().getItem().is(ammo),
                    "Ordinary crate did not emit one owned Decoy Glove ammo stack");
            int units = pickups.getFirst().getItem().getCount();
            h.assertTrue(units == 2 || units == 4, "Ordinary crate did not pay a single or double Decoy Glove bundle");
            playerIndex(world).remove(player.getUUID());
            spawned.tick();
            h.assertTrue(spawned.isRemoved(), "Disconnected owner left an active decoy");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
            playerIndex(world).remove(player.getUUID());
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "decoy", timeoutTicks = 100)
    public static void landingRetargetProtectionAndDeath(GameTestHelper h) throws Exception {
        var world = h.getLevel();
        var player = player(h, GameType.SURVIVAL);
        var roster = playerIndex(world);
        floor(h);
        var decoy = deploy(h, player, at(h, 6, 3, 6));
        var zombie = mob(h, EntityType.ZOMBIE, 3, 6);
        var excluded = mob(h, EntityType.CREEPER, 7, 6);
        var replacement = mob(h, EntityType.COW, 8, 8);
        var canceled = mob(h, EntityType.HUSK, 5, 4);
        var ally = mob(h, EntityType.ZOMBIE, 6, 4);
        var scoreboard = world.getScoreboard();
        var team = scoreboard.addPlayerTeam("p78decoy_ally");
        scoreboard.addPlayerToTeam(player.getScoreboardName(), team);
        scoreboard.addPlayerToTeam(ally.getScoreboardName(), team);
        zombie.setTarget(player);
        excluded.setTarget(player);
        canceled.setTarget(player);
        var stone = new BlockPos(7, 2, 7);
        h.setBlock(stone, Blocks.STONE);
        var ordinary = new BlockPos(6, 2, 7);
        var red = new BlockPos(5, 2, 7);
        h.setBlock(ordinary, RacMcBlocks.crates().get("bolt_crate").get());
        h.setBlock(red, RacMcBlocks.crates().get("explosive_crate").get());
        var acceptedAttempts = new AtomicInteger();
        var canceledAttempts = new AtomicInteger();
        Consumer<LivingChangeTargetEvent> changing = event -> {
            if (event.getNewAboutToBeSetTarget() != decoy) return;
            if (event.getEntity() == canceled) {
                canceledAttempts.incrementAndGet();
                event.setCanceled(true);
            } else if (event.getEntity() == zombie) {
                acceptedAttempts.incrementAndGet();
            }
        };
        NeoForge.EVENT_BUS.addListener(changing);
        h.runAfterDelay(32, () -> {
            try {
                h.assertTrue(decoy.phase() == Rac1Decoy.Phase.INFLATED, "Decoy did not bounce and inflate");
                h.assertTrue(zombie.getTarget() == decoy, "Supported creature did not retain the target: attempted "
                        + acceptedAttempts.get() + "; alive=" + zombie.isAlive() + "; AI=" + !zombie.isNoAi()
                        + "; sight=" + zombie.getSensing().hasLineOfSight(decoy));
                h.assertTrue(excluded.getTarget() != decoy, "Explosive mob was redirected");
                h.assertTrue(ally.getTarget() != decoy, "Owner's allied mob was redirected");
                h.assertTrue(canceledAttempts.get() > 0 && canceled.getTarget() != decoy,
                        "Target listener veto was skipped or overridden");
                h.assertTrue(!decoy.hurt(world.damageSources().playerAttack(player), 40), "Player could hit the decoy");
                float health = decoy.getHealth();
                decoy.invulnerableTime = 0;
                Consumer<LivingIncomingDamageEvent> cancelHit = event -> {
                    if (event.getEntity() == decoy) event.setCanceled(true);
                };
                NeoForge.EVENT_BUS.addListener(cancelHit);
                try {
                    decoy.hurt(world.damageSources().mobAttack(zombie), 40);
                    h.assertTrue(decoy.getHealth() == health, "Damage listener veto was overridden");
                } finally {
                    NeoForge.EVENT_BUS.unregister(cancelHit);
                }
                canceled.setTarget(replacement);
                decoy.hurt(world.damageSources().mobAttack(zombie), 40);
                h.assertTrue(decoy.isDeadOrDying(), "Lethal admitted hostile hit was ignored");
                decoy.tick();
                h.assertTrue(decoy.isRemoved() && zombie.getTarget() != decoy
                        && canceled.getTarget() == replacement, "Burst kept or overwrote unrelated mob targets");
                h.assertBlockPresent(Blocks.STONE, stone);
                h.assertBlockPresent(RacMcBlocks.crates().get("bolt_crate").get(), ordinary);
                h.assertBlockPresent(RacMcBlocks.crates().get("explosive_crate").get(), red);
                h.succeed();
            } finally {
                NeoForge.EVENT_BUS.unregister(changing);
                scoreboard.removePlayerTeam(team);
                roster.remove(player.getUUID());
            }
        });
    }

    @GameTest(template = "empty", batch = "decoy")
    public static void capWallWaterAndInvalidOwner(GameTestHelper h) throws Exception {
        var world = h.getLevel();
        var owner = player(h, GameType.CREATIVE);
        floor(h);
        try {
            var oldest = deploy(h, owner, at(h, 6, 4, 6));
            for (int i = 0; i < DecoyRules.CAP; i++) deploy(h, owner, at(h, 6, 4, 6).add(i * .15, 0, 0));
            h.assertTrue(oldest.phase() == Rac1Decoy.Phase.SHRINK, "Cap did not retire the oldest decoy");
            h.assertTrue(decoys(world, owner).stream().filter(d -> d.phase() == Rac1Decoy.Phase.FLIGHT).count() == 6,
                    "Cap did not preserve the six newest decoys");

            var wall = new BlockPos(3, 3, 5);
            h.setBlock(wall, Blocks.STONE);
            owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("decoy_glove")));
            owner.setPos(at(h, 3, 2, 4).add(0, 0, .35));
            h.assertTrue(use(owner), "Creative without ammo could not cast");
            owner.advance(BombGlovePose.WINDUP_TICKS);
            var blocked = decoys(world, owner).getLast();
            h.assertTrue(blocked.phase() == Rac1Decoy.Phase.WALL, "Obstructed palm did not enter the wall phase");
            h.assertBlockPresent(Blocks.STONE, wall);
            h.setBlock(new BlockPos(9, 2, 9), Blocks.WATER);
            var wet = deploy(h, owner, at(h, 9, 2, 9).add(0, .5, 0));
            wet.tick();
            h.assertTrue(wet.isRemoved(), "Fluid contact did not pop the decoy");

            owner.setGameMode(GameType.SPECTATOR);
            blocked.tick();
            h.assertTrue(blocked.isRemoved(), "Invalid spectator owner left a decoy");
            h.succeed();
        } finally {
            playerIndex(world).remove(owner.getUUID());
        }
    }

    private static Probe player(GameTestHelper h, GameType mode) throws ReflectiveOperationException {
        var world = h.getLevel();
        UUID id = UUID.randomUUID();
        var player = new Probe(world, new GameProfile(id, "decoy-" + id.toString().substring(0, 6)));
        player.setPos(at(h, 3, 2, 4));
        player.setYRot(0);
        player.setXRot(0);
        player.setGameMode(mode);
        playerIndex(world).put(id, player);
        return player;
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, ServerPlayer> playerIndex(ServerLevel level) throws ReflectiveOperationException {
        var field = PlayerList.class.getDeclaredField("playersByUUID");
        field.setAccessible(true);
        return (Map<UUID, ServerPlayer>) field.get(level.getServer().getPlayerList());
    }

    private static final class Probe extends ServerPlayer {
        Probe(ServerLevel level, GameProfile profile) {
            super(level.getServer(), level, profile, ClientInformation.createDefault());
            connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                    this, CommonListenerCookie.createInitial(profile, false)) {
                @Override public void send(Packet<?> packet) {}
            };
        }

        void advance(int count) {
            for (int tick = 0; tick < count && isUsingItem(); tick++) updateUsingItem(getUseItem());
        }
    }

    private static boolean use(Probe player) {
        return player.getMainHandItem().use(player.level(), player, InteractionHand.MAIN_HAND)
                .getResult().consumesAction();
    }

    private static Vec3 at(GameTestHelper h, int x, int y, int z) {
        return Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(x, y, z)));
    }

    private static void floor(GameTestHelper h) {
        for (int x = 1; x <= 10; x++) for (int z = 1; z <= 10; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
    }

    private static Mob mob(GameTestHelper h, EntityType<? extends Mob> type, int x, int z) {
        var mob = type.create(h.getLevel());
        mob.setPersistenceRequired();
        mob.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).setBaseValue(0);
        mob.setPos(at(h, x, 2, z));
        h.getLevel().addFreshEntity(mob);
        return mob;
    }

    private static Rac1Decoy deploy(GameTestHelper h, Probe owner, Vec3 point) {
        var world = h.getLevel();
        var decoy = (Rac1Decoy) BuiltInRegistries.ENTITY_TYPE.get(key("decoy")).create(world);
        decoy.release(owner, point, Vec3.ZERO);
        h.assertTrue(world.addFreshEntity(decoy), "Fixture decoy was rejected");
        decoy.commit(world);
        return decoy;
    }

    private static List<Rac1Decoy> decoys(ServerLevel level, ServerPlayer player) {
        var result = new ArrayList<Rac1Decoy>();
        for (var entity : level.getAllEntities()) {
            if (entity instanceof Rac1Decoy decoy && !decoy.isRemoved() && decoy.distanceToSqr(player) < 144)
                result.add(decoy);
        }
        result.sort(java.util.Comparator.comparingInt(Rac1Decoy::getId));
        return result;
    }

    private static int count(ServerLevel level, ServerPlayer player) {
        return decoys(level, player).size();
    }

    private static net.minecraft.world.item.Item item(String key) { return BuiltInRegistries.ITEM.get(key(key)); }
    private static ResourceLocation key(String path) { return ResourceLocation.fromNamespaceAndPath("racmc", path); }
}
