package com.github.giannigr.racmc.gameplay.shop;

import com.github.giannigr.racmc.gameplay.actions.WrenchActionNetwork;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.weapons.drone.DroneEntity;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateRewards;
import com.mojang.authlib.GameProfile;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import net.neoforged.neoforge.network.registration.NetworkChannel;
import net.neoforged.neoforge.network.registration.NetworkPayloadSetup;

/** Real registries, owner identity, native event callbacks and server ticks with the isolated shared overlay. */
@GameTestHolder("racmc_drone")
@PrefixGameTestTemplate(false)
public final class DroneDeviceGameTests {
    private DroneDeviceGameTests() {}

    @GameTest(template = "empty", batch = "drone_deployment", timeoutTicks = 650)
    public static void oneRoundFillsVacantSlotsAndDronesExpire(GameTestHelper h) {
        var owner = owner(h, "drone-deploy");
        tickPlayer(h, owner, 635);
        var proposed = new AtomicInteger();
        Consumer<EntityJoinLevelEvent> veto = event -> {
            if (event.getEntity() instanceof DroneEntity drone && drone.getOwner() == owner
                    && proposed.incrementAndGet() == 2) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            h.assertTrue(!use(owner) && proposed.get() == 2, "Second-join veto rejects whole deployment");
            h.assertTrue(count(owner) == 3 && drones(owner).isEmpty(), "Veto leaked an entity or a payment");
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
        }
        h.assertTrue(use(owner) && count(owner) == 2 && drones(owner).size() == 6, "One paid use makes six");
        h.assertTrue(!use(owner) && count(owner) == 2, "Same-tick retry spent or spawned again");
        h.runAtTickTime(10, () -> {
            h.assertTrue(!use(owner) && count(owner) == 2, "Full swarm consumed a round");
            drones(owner).getFirst().discard();
            boolean refilled = use(owner);
            h.assertTrue(refilled && count(owner) == 1 && drones(owner).size() == 6,
                    "One paid refill fills only the vacant slot (refilled=" + refilled + ", ammo="
                            + count(owner) + ", active=" + drones(owner).size() + ")");
            owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        });
        h.runAtTickTime(20, () -> h.assertTrue(drones(owner).size() == 6
                && drones(owner).stream().allMatch(drone -> drone.phase() == DroneEntity.Phase.ORBIT),
                "Holstering stopped the autonomous orbit"));
        h.runAtTickTime(635, () -> {
            h.assertTrue(drones(owner).isEmpty() && count(owner) == 1, "Lifetime left entities or changed payment");
            finish(h, owner);
        });
    }

    @GameTest(template = "empty", batch = "drone_contact", timeoutTicks = 95)
    public static void wallsAndNativeVetoBlockGuardHits(GameTestHelper h) {
        var owner = owner(h, "drone-guard");
        tickPlayer(h, owner, 63);
        var level = h.getLevel();
        // A husk cannot take daylight damage and confound the protection assertions.
        var enemy = h.spawnWithNoFreeWill(EntityType.HUSK, new BlockPos(5, 2, 7));
        var sheep = h.spawnWithNoFreeWill(EntityType.SHEEP, new BlockPos(4, 2, 5));
        for (int x = 3; x <= 7; x++) for (int y = 2; y <= 4; y++) h.setBlock(new BlockPos(x, y, 6), Blocks.STONE);
        var health = enemy.getHealth();
        var sheepHealth = sheep.getHealth();
        var vetoes = new AtomicInteger();
        Consumer<ProjectileImpactEvent> veto = event -> {
            if (event.getProjectile() instanceof DroneEntity drone && drone.getOwner() == owner && h.getTick() < 33
                    && event.getRayTraceResult() instanceof EntityHitResult hit && hit.getEntity() == enemy) {
                vetoes.incrementAndGet();
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(veto);
        h.assertTrue(use(owner), "Guard fixture could not deploy");
        h.runAtTickTime(15, () -> {
            h.assertTrue(enemy.getHealth() == health && vetoes.get() == 0,
                    "Guard acquired through a solid wall (attempts=" + vetoes.get() + ", health=" + enemy.getHealth() + ")");
            for (int x = 3; x <= 7; x++) for (int y = 2; y <= 4; y++) h.setBlock(new BlockPos(x, y, 6), Blocks.AIR);
        });
        h.runAtTickTime(33, () -> {
            h.assertTrue(vetoes.get() > 0 && enemy.getHealth() == health,
                    "Native impact veto did not protect (attempts=" + vetoes.get() + ", health=" + enemy.getHealth() + ")");
            NeoForge.EVENT_BUS.unregister(veto);
        });
        h.runAtTickTime(58, () -> {
            h.assertTrue(enemy.getHealth() < health, "Open eligible creature did not take native damage");
            h.assertTrue(sheep.getHealth() == sheepHealth, "Neutral sheep received a guard hit");
            h.assertTrue(level.getBlockState(h.absolutePos(new BlockPos(5, 1, 6))).is(Blocks.STONE),
                    "Contact modified terrain");
            owner.teleportTo(owner.getX() + 16, owner.getY(), owner.getZ());
        });
        h.runAtTickTime(63, () -> {
            h.assertTrue(drones(owner).isEmpty(), "Guard followed a discontinuous owner teleport");
            finish(h, owner);
        });
    }

    @GameTest(template = "empty", batch = "drone_intercept", timeoutTicks = 50)
    public static void movingHostileProjectileIsInterceptedThroughNativeContact(GameTestHelper h) {
        var owner = owner(h, "drone-intercept");
        tickPlayer(h, owner, 35);
        var shooter = h.spawnWithNoFreeWill(EntityType.SKELETON, new BlockPos(5, 2, 10));
        var arrow = EntityType.ARROW.create(h.getLevel());
        var allowed = new AtomicInteger();
        Consumer<ProjectileImpactEvent> contact = event -> {
            if (event.getProjectile() instanceof DroneEntity drone && drone.getOwner() == owner
                    && event.getRayTraceResult() instanceof EntityHitResult hit && hit.getEntity() == arrow)
                allowed.incrementAndGet();
        };
        NeoForge.EVENT_BUS.addListener(contact);
        h.assertTrue(use(owner), "Intercept fixture could not deploy");
        h.runAtTickTime(10, () -> {
            var start = owner.getEyePosition().add(0, -.26, 4.5);
            arrow.setPos(start);
            arrow.setOwner(shooter);
            arrow.setNoGravity(true);
            arrow.setDeltaMovement(0, 0, -.38);
            h.assertTrue(h.getLevel().addFreshEntity(arrow), "Fixture could not add an incoming arrow");
        });
        h.runAtTickTime(31, () -> {
            NeoForge.EVENT_BUS.unregister(contact);
            h.assertTrue(allowed.get() == 1 && arrow.isRemoved(), "A single native intercept should remove the arrow"
                    + " (contacts=" + allowed.get() + ", removed=" + arrow.isRemoved() + ")");
            h.assertTrue(count(owner) == 2, "Intercept consumed an extra round");
            finish(h, owner);
        });
    }

    @GameTest(template = "empty", batch = "drone_pvp", timeoutTicks = 55)
    public static void recentlyHostilePlayerStillRequiresPvpAndTeamPermission(GameTestHelper h) {
        var owner = owner(h, "drone-pvp-owner");
        var other = owner(h, "drone-pvp-other");
        other.teleportTo(owner.getX(), owner.getY(), owner.getZ() + 2.8);
        tickPlayer(h, owner, 42);
        tickPlayer(h, other, 42);
        var server = owner.server;
        var board = server.getScoreboard();
        var team = board.addPlayerTeam("p79-drone-allies");
        team.setAllowFriendlyFire(false);
        boolean originalPvp = server.isPvpAllowed();
        var attempts = new AtomicInteger();
        Consumer<ProjectileImpactEvent> contact = event -> {
            if (event.getProjectile() instanceof DroneEntity drone && drone.getOwner() == owner
                    && event.getRayTraceResult() instanceof EntityHitResult hit && hit.getEntity() == other)
                attempts.incrementAndGet();
        };
        NeoForge.EVENT_BUS.addListener(contact);
        server.setPvpAllowed(false);
        owner.setLastHurtByMob(other); // Make the protection gate, rather than recency, deny the target.
        h.assertTrue(use(owner), "PvP fixture could not deploy");
        h.runAtTickTime(18, () -> {
            h.assertTrue(attempts.get() == 0, "Guard ignored server PvP disable");
            board.addPlayerToTeam(owner.getScoreboardName(), team);
            board.addPlayerToTeam(other.getScoreboardName(), team);
            server.setPvpAllowed(true);
        });
        h.runAtTickTime(40, () -> {
            try {
                h.assertTrue(attempts.get() == 0 && drones(owner).size() == 6,
                        "A protected player was contacted or consumed a drone");
            } finally {
                NeoForge.EVENT_BUS.unregister(contact);
                board.removePlayerTeam(team);
                server.setPvpAllowed(originalPvp);
                server.getPlayerList().remove(other);
                server.getPlayerList().remove(owner);
            }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "drone_economy")
    public static void gadgetronOwnedPdaAndOrdinaryCrateUseDedicatedStock(GameTestHelper h) {
        var owner = owner(h, "drone-shop");
        var pos = Rac1ShopTransactionGameTests.vendor(h, owner);
        Rac1ShopTransactionGameTests.fund(h, owner, 9_000);
        var offer = Rac1ShopOffer.valueOf("DRONE_DEVICE");
        var inventory = owner.getInventory();
        h.assertTrue(Rac1ShopDelivery.stageSelected(inventory, offer, 1, true).failure()
                == Rac1ShopDelivery.Failure.STALE_OFFER, "PDA quoted unowned ammo");
        var shop = Rac1ShopTransactionServer.get(owner.server);
        var token = shop.open(owner, pos).orElseThrow().token();
        var quote = shop.quote(owner, token, 1, offer, 1).quote();
        h.assertTrue(quote != null && quote.price() == 7500 && quote.deliveredAmmo() == 3,
                "Kiosk purchase quote differs from retail");
        h.assertTrue(shop.buy(owner, token, 2, quote.id()).status() == Rac1ShopPurchases.Status.PURCHASED
                && count(owner) == 3 && offer.stock().owns(inventory), "Kiosk did not commit typed stock");
        shop.close(owner, token);
        var pda = Rac1ShopDelivery.stageSelected(inventory, offer, 7, true);
        h.assertTrue(pda.failure() == null && pda.delivery().price() == 700
                && pda.delivery().grantedArrows() == 7, "Owned PDA refill price or delivery differs");
        h.assertTrue(Rac1ShopDelivery.stageSelected(inventory, offer, 8, true).failure()
                == Rac1ShopDelivery.Failure.STOCK_CAP, "PDA crossed ten-round cap");
        var crate = h.absolutePos(new BlockPos(3, 2, 4));
        var state = RacMcBlocks.crate(Rac1Crates.AMMO).get().defaultBlockState();
        h.getLevel().setBlock(crate, state, 3);
        Rac1CrateRewards.destroy(h.getLevel(), crate, state, owner);
        var pickups = h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(crate).inflate(1.5));
        h.assertTrue(pickups.size() == 1 && pickups.getFirst().getItem().is(item("drone_device_ammo")),
                "Ordinary crate did not emit one Drone Device ammo stack");
        int units = pickups.getFirst().getItem().getCount();
        h.assertTrue(units == 1 || units == 2, "Ordinary crate did not pay a single or double Drone Device bundle");
        finish(h, owner);
    }

    private static ServerPlayer owner(GameTestHelper h, String name) {
        var owner = Rac1ShopTransactionGameTests.player(h, new GameProfile(UUID.randomUUID(), name));
        var connection = owner.connection.getConnection();
        var play = ConnectionProtocol.PLAY;
        var channels = new HashMap<>(ChannelAttributes.getPayloadSetup(connection).getChannels(play));
        var wrench = WrenchActionNetwork.Snapshot.TYPE.id();
        channels.put(wrench, new NetworkChannel(wrench, "wrench-actions-3"));
        ChannelAttributes.setPayloadSetup(connection, new NetworkPayloadSetup(Map.of(play, channels)));
        for (int x = 1; x <= 10; x++) for (int z = 1; z <= 10; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
        var feet = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(5, 2, 4)));
        owner.teleportTo(feet.x, feet.y, feet.z);
        owner.setYRot(0);
        owner.setXRot(0);
        owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("drone_device")));
        owner.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(item("drone_device_ammo"), 3));
        return owner;
    }

    private static void tickPlayer(GameTestHelper h, ServerPlayer player, int lastTick) {
        // EmbeddedChannel has no ServerConnectionListener tick. Advance the normal Player tick explicitly.
        for (int tick = 1; tick <= lastTick; tick++) h.runAtTickTime(tick, player::doTick);
    }

    private static net.minecraft.world.item.Item item(String key) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath("racmc", key)).orElseThrow();
    }

    private static boolean use(ServerPlayer owner) {
        return owner.getMainHandItem().use(owner.level(), owner, InteractionHand.MAIN_HAND).getResult().consumesAction();
    }

    private static int count(ServerPlayer owner) {
        return com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy.count(owner.getInventory(), item("drone_device_ammo"));
    }

    private static List<DroneEntity> drones(ServerPlayer owner) {
        return owner.serverLevel().getEntitiesOfClass(DroneEntity.class,
                new AABB(owner.position(), owner.position()).inflate(32), drone -> drone.getOwner() == owner);
    }

    private static void finish(GameTestHelper h, ServerPlayer owner) {
        owner.server.getPlayerList().remove(owner);
        h.succeed();
    }
}
