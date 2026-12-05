package com.github.giannigr.racmc.gameplay.weapons.visibomb;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombNetwork.Control;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import net.neoforged.neoforge.network.registration.NetworkChannel;
import net.neoforged.neoforge.network.registration.NetworkPayloadSetup;

/** Disposable headless world, real item use, synthetic NeoForge channel declarations. */
@GameTestHolder("racmc_visibomb")
@PrefixGameTestTemplate(false)
public final class VisibombGameTests {
    private VisibombGameTests() {}

    @GameTest(template = "empty", batch = "visibomb_paid", timeoutTicks = 45)
    public static void onePaidMissileAndTokenCannotBeUsedByAnotherOwner(GameTestHelper h) {
        var owner = player(h, 4, 3);
        var other = player(h, 1, 2);
        launch(h, owner);
        var missile = single(h, owner);
        h.assertTrue(owner.getOffhandItem().isEmpty() && owner.getInventory().getItem(7).getCount() == 2,
                "Exactly one matching offhand round pays");
        h.assertTrue(!use(owner) && single(h, owner) == missile, "A second use cannot open a second missile");
        h.assertTrue(owner.getCamera() == owner && missile.flight().camera && missile.committed(),
                "Only a committed flight opens the view lease, without changing the server camera");
        VisibombServer.control(other, new Control(missile.getUUID(), 1, 1, VisibombNetwork.CANCEL));
        h.assertTrue(!missile.isRemoved(), "A different player cannot cancel the owner's missile");
        Vec3 body = owner.position();
        Vec3 muzzle = missile.position();
        h.runAfterDelay(3, () -> {
            VisibombServer.control(owner, new Control(UUID.randomUUID(), -1, 0, VisibombNetwork.CANCEL));
            VisibombServer.control(owner, new Control(missile.getUUID(), 120, -120, VisibombNetwork.BOOST));
            VisibombServer.control(owner, new Control(missile.getUUID(), -120, 120, 0));
            var input = missile.flight().input;
            h.assertTrue(input != null && input.yawDelta() == 120 && input.pitchDelta() == -120,
                    "Only the first steer per tick applies");
        });
        h.runAfterDelay(6, () -> {
            h.assertTrue(missile.getYRot() == 7.5F && missile.getXRot() == -7.5F && !missile.isRemoved(),
                    "One accepted mouse sample turns exactly once, with no drift");
            h.assertTrue(missile.getX() < muzzle.x && missile.getY() > muzzle.y && missile.getZ() > muzzle.z,
                    "Server steps along the new heading and pitch");
            h.assertTrue(owner.position().distanceTo(body) < .02, "Server must not move the pilot to its missile");
            owner.getInventory().selected = 2;
            VisibombServer.playerTick(new PlayerTickEvent.Post(owner));
            h.assertTrue(missile.isRemoved() && !missile.flight().camera && owner.getCamera() == owner,
                    "Slot invalidation closes the owner view and discards immediately");
            end(h, owner, other);
        });
    }

    @GameTest(template = "empty", batch = "visibomb_legacy_channel", timeoutTicks = 35)
    public static void keyboardChannelAloneCannotLaunch(GameTestHelper h) {
        var legacy = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "visibomb_control");
        var owner = player(h, 4, 3, legacy);
        h.assertTrue(!use(owner) && flights(h, owner).isEmpty() && owner.getOffhandItem().getCount() == 1,
                "The old keyboard channel cannot acquire a mouse-control flight or spend ammo");
        end(h, owner);
    }

    @GameTest(template = "empty", batch = "visibomb_disconnect", timeoutTicks = 35)
    public static void disconnectClosesAnActiveFlight(GameTestHelper h) {
        var owner = player(h, 4, 3);
        launch(h, owner);
        var missile = single(h, owner);
        h.assertTrue(missile.flight().camera, "Flight has the lease before logout");
        h.getLevel().getServer().getPlayerList().remove(owner);
        h.assertTrue(missile.isRemoved() && !missile.flight().camera, "Logout invalidates the live control token");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "visibomb_payment", timeoutTicks = 40)
    public static void rejectedAdmissionRefundsAndCreativeNeverPays(GameTestHelper h) {
        var owner = player(h, 4, 3);
        var at = owner.blockPosition();
        h.getLevel().setBlockAndUpdate(at.above(), Blocks.STONE.defaultBlockState());
        h.assertTrue(!use(owner) && owner.getOffhandItem().getCount() == 1, "Blocked launcher must not charge");
        h.getLevel().setBlockAndUpdate(at.above(), Blocks.AIR.defaultBlockState());
        h.runAfterDelay(1, () -> {
            Consumer<EntityJoinLevelEvent> veto = event -> {
                if (event.getEntity() instanceof VisibombMissile missile && missile.getOwner() == owner) {
                    h.assertTrue(owner.getOffhandItem().isEmpty(), "Admission observes one reserved round");
                    h.assertTrue(!missile.committed(), "A proposed projectile cannot have visible or audible entitlement");
                    event.setCanceled(true);
                }
            };
            NeoForge.EVENT_BUS.addListener(veto);
            try {
                h.assertTrue(!use(owner), "A canceled admission cannot pay/open a lease");
            } finally {
                NeoForge.EVENT_BUS.unregister(veto);
            }
            h.assertTrue(owner.getOffhandItem().getCount() == 1 && flights(h, owner).isEmpty(), "Exact reservation restored");
        });
        h.runAfterDelay(2, () -> {
            owner.setGameMode(GameType.CREATIVE);
            owner.setOnGround(true);
            launch(h, owner);
            var missile = single(h, owner);
            h.assertTrue(owner.getOffhandItem().getCount() == 1 && owner.getInventory().getItem(7).getCount() == 2,
                    "Creative keeps both dedicated stacks");
            VisibombServer.control(owner, new Control(missile.getUUID(), 0, 0, VisibombNetwork.CANCEL));
            h.assertTrue(missile.isRemoved() && !missile.flight().camera, "Owner cancel keeps the real camera");
            end(h, owner);
        });
    }

    @GameTest(template = "empty", batch = "visibomb_impact", timeoutTicks = 45)
    public static void contactAndBreakCallbacksProtectOrdinaryCratesAndTerrain(GameTestHelper h) {
        var owner = player(h, 4, 3);
        var crate = owner.blockPosition().above().south(2);
        var block = RacMcBlocks.crates().get("bolt_crate").get();
        var terrain = crate.east();
        var red = crate.east(2);
        var explosive = RacMcBlocks.crates().get("explosive_crate").get();
        h.getLevel().setBlockAndUpdate(crate.below(), Blocks.STONE.defaultBlockState());
        h.getLevel().setBlockAndUpdate(red.below(), Blocks.STONE.defaultBlockState());
        h.getLevel().setBlockAndUpdate(crate, block.defaultBlockState());
        h.getLevel().setBlockAndUpdate(red, explosive.defaultBlockState());
        h.getLevel().setBlockAndUpdate(terrain, Blocks.STONE.defaultBlockState());
        var seen = new int[2];
        Consumer<ProjectileImpactEvent> impact = event -> {
            if (event.getProjectile() instanceof VisibombMissile missile && missile.getOwner() == owner) seen[0]++;
        };
        Consumer<BlockEvent.BreakEvent> protect = event -> {
            if (event.getPlayer() == owner && event.getPos().equals(crate)) {
                seen[1]++;
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(impact);
        NeoForge.EVENT_BUS.addListener(protect);
        launch(h, owner);
        var missile = single(h, owner);
        for (int tick = 2; tick < 16; tick++) h.runAfterDelay(tick, () ->
                VisibombServer.control(owner, new Control(missile.getUUID(), 0, 0, VisibombNetwork.BOOST)));
        h.runAfterDelay(17, () -> {
            NeoForge.EVENT_BUS.unregister(impact);
            NeoForge.EVENT_BUS.unregister(protect);
            h.assertTrue(seen[0] == 1 && seen[1] == 1, "Expected one real impact and BreakEvent; got " + seen[0] + "/" + seen[1]);
            h.assertTrue(missile.isRemoved() && !missile.flight().camera, "Contact terminates the paid lease immediately");
            h.assertTrue(h.getLevel().getBlockState(crate).is(block) && h.getLevel().getBlockState(terrain).is(Blocks.STONE)
                    && h.getLevel().getBlockState(red).is(explosive), "Veto, generic terrain, and red crate preserved");
            h.assertTrue(owner.getOffhandItem().isEmpty(), "Committed contact does not refund");
            end(h, owner);
        });
    }

    @GameTest(template = "empty", batch = "visibomb_crate_red", timeoutTicks = 45)
    public static void directGroundedRedUsesDeferredImpactFuse(GameTestHelper h) {
        directRed(h, false);
    }

    @GameTest(template = "empty", batch = "visibomb_crate_red", timeoutTicks = 45)
    public static void directFallingRedUsesDeferredImpactFuse(GameTestHelper h) {
        directRed(h, true);
    }

    private static void directRed(GameTestHelper h, boolean falling) {
        var owner = player(h, 4, 3);
        var level = h.getLevel();
        var pos = owner.blockPosition().above().south(3);
        var tnt = pos.east();
        level.setBlockAndUpdate(tnt, Blocks.TNT.defaultBlockState());
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        var red = RacMcBlocks.crates().get("explosive_crate").get();
        level.setBlockAndUpdate(pos, red.defaultBlockState());
        var crate = (com.github.giannigr.racmc.content.block.Rac1CrateBlockEntity) level.getBlockEntity(pos);
        final com.github.giannigr.racmc.content.block.Rac1FallingExplosive carrier;
        if (falling) {
            com.github.giannigr.racmc.content.block.Rac1FallingExplosive.fall(level, pos, crate.getBlockState());
            carrier = level.getEntitiesOfClass(com.github.giannigr.racmc.content.block.Rac1FallingExplosive.class,
                    new AABB(pos)).getFirst();
            carrier.setNoGravity(true);
            level.setBlockAndUpdate(pos.below(), Blocks.AIR.defaultBlockState());
        } else {
            carrier = null;
        }
        var fuse = falling ? carrier.fuse : crate.fuse;
        launch(h, owner);
        var missile = single(h, owner);
        var sawOneTick = new boolean[1];
        for (int tick = 2; tick < 18; tick++) h.runAfterDelay(tick, () -> {
            VisibombServer.control(owner, new Control(missile.getUUID(), 0, 0, VisibombNetwork.BOOST));
            if (fuse.remaining() == 1) sawOneTick[0] = true;
        });
        h.runAfterDelay(19, () -> {
            h.assertTrue(sawOneTick[0] && (falling ? carrier.isRemoved() : level.getBlockState(pos).isAir()),
                    "Paid missile did not arm and defer to the one-tick red lifecycle");
            h.assertTrue(level.getBlockState(tnt).is(Blocks.TNT) && owner.getOffhandItem().isEmpty(),
                    "Terminal contact affected native TNT or refunded payment");
            end(h, owner);
        });
    }

    @GameTest(template = "empty", batch = "visibomb_expiry", timeoutTicks = 35)
    public static void staleInputAndEarlyDetonationDoNotKeepAViewAlive(GameTestHelper h) {
        var owner = player(h, 4, 3);
        launch(h, owner);
        var missile = single(h, owner);
        h.runAfterDelay(2, () -> {
            VisibombServer.control(owner, new Control(missile.getUUID(), 0, 0, VisibombNetwork.DETONATE));
            h.assertTrue(!missile.flight().detonate, "An early press is ignored, not queued for arming");
        });
        h.runAfterDelay(13, () -> {
            h.assertTrue(missile.isRemoved() && !missile.flight().camera && owner.getCamera() == owner,
                    "Missing controls expire without retaining or replaying camera state");
            h.assertTrue(owner.getOffhandItem().isEmpty(), "Expiry does not refund a previously paid shot");
            end(h, owner);
        });
    }

    @GameTest(template = "empty", batch = "visibomb_detonation", timeoutTicks = 48)
    public static void anArmedSecondPressClosesTheMatchingLease(GameTestHelper h) {
        var owner = player(h, 4, 3);
        owner.setXRot(-80); // Keep the entire fixture flight in the owner's ticking column.
        // The GameTest infrastructure surrounds the short template with its own barrier.
        // Clear only the disposable lane above this fixture, including that ceiling.
        var cell = owner.blockPosition();
        for (int height = 2; height <= 16; height++) {
            for (int south = 0; south <= 4; south++) {
                h.getLevel().setBlockAndUpdate(cell.above(height).south(south), Blocks.AIR.defaultBlockState());
            }
        }
        launch(h, owner);
        var missile = single(h, owner);
        owner.stopUsingItem(); // The second trigger follows release of the original launch press.
        var impact = new String[1];
        Consumer<ProjectileImpactEvent> contact = event -> {
            if (event.getProjectile() == missile) impact[0] = event.getRayTraceResult().getType().name();
        };
        NeoForge.EVENT_BUS.addListener(contact);
        for (int tick = 2; tick < 23; tick++) h.runAfterDelay(tick, () ->
                VisibombServer.control(owner, new Control(missile.getUUID(), 0, 0, 0)));
        h.runAfterDelay(23, () -> {
            NeoForge.EVENT_BUS.unregister(contact);
            h.assertTrue(missile.armed() && missile.flight().camera, "Lease must remain active through arming; removed="
                    + missile.isRemoved() + ", entity ticks=" + missile.tickCount + ", impact=" + impact[0]
                    + ", grounded=" + owner.onGround() + ", chunk ticking=" + missile.inTickingChunk());
            VisibombServer.control(owner, new Control(missile.getUUID(), 0, 0, 0));
            VisibombServer.control(owner, new Control(missile.getUUID(), 0, 0, VisibombNetwork.DETONATE));
            h.assertTrue(missile.flight().detonate, "An armed press is preserved behind a same-tick steer sample");
        });
        h.runAfterDelay(25, () -> {
            h.assertTrue(missile.isRemoved() && !missile.flight().camera && owner.getCamera() == owner,
                    "The missile, not the player, receives the terminal action");
            h.assertTrue(owner.getInventory().getItem(7).getCount() == 2, "Detonation is not another purchase");
            end(h, owner);
        });
    }

    @GameTest(template = "empty", batch = "visibomb_stock", timeoutTicks = 35)
    public static void catalogAndOrdinaryAmmoCrateUseDedicatedStock(GameTestHelper h) {
        var owner = player(h, 4, 3);
        var offer = Rac1ShopOffer.registered(false).stream().filter(entry -> entry.wireId() == 10).findFirst().orElseThrow();
        var policy = offer.stock();
        h.assertTrue(offer.previewAvailability() && offer.label().equals("Visibomb Gun")
                && policy.ordinaryCrate() && policy.weapon().orElseThrow() == item("visibomb_gun")
                && policy.ammo().orElseThrow() == item("visibomb_ammo")
                && policy.cap() == 20 && policy.weaponFill() == 10 && policy.pickupUnits() == 1
                && policy.weaponPrice() == 15_000 && policy.unitPrice(false) == 100 && policy.unitPrice(true) == 200,
                "The stable Minecraft offer must point to the source-backed ammunition and pricing");
        var crate = owner.blockPosition().above().south(2);
        var block = RacMcBlocks.crates().get("ammo_crate").get();
        h.getLevel().setBlockAndUpdate(crate.below(), Blocks.STONE.defaultBlockState());
        h.getLevel().setBlockAndUpdate(crate, block.defaultBlockState());
        launch(h, owner);
        var missile = single(h, owner);
        for (int tick = 2; tick < 14; tick++) h.runAfterDelay(tick, () ->
                VisibombServer.control(owner, new Control(missile.getUUID(), 0, 0, VisibombNetwork.BOOST)));
        h.runAfterDelay(15, () -> {
            var drops = h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new AABB(crate).inflate(3), drop -> drop.getItem().is(item("visibomb_ammo")));
            h.assertTrue(!h.getLevel().getBlockState(crate).is(block) && drops.size() == 1,
                    "Expected one dedicated ammo stack; crate intact="
                    + h.getLevel().getBlockState(crate).is(block) + ", matching drops=" + drops.size());
            int units = drops.getFirst().getItem().getCount();
            h.assertTrue(units == 1 || units == 2, "Ordinary crate did not pay a single or double Visibomb bundle");
            end(h, owner);
        });
    }

    private static ServerPlayer player(GameTestHelper h, int x, int z) {
        return player(h, x, z, VisibombNetwork.Control.TYPE.id());
    }

    @GameTest(template = "empty", batch = "visibomb_steered_wall", timeoutTicks = 35)
    public static void steeredFlightStopsAtTerrainAndCannotDamageThroughIt(GameTestHelper h) {
        var owner = player(h, 4, 3);
        var wall = owner.blockPosition().south(2);
        for (int x = -2; x <= 2; x++) {
            for (int y = 0; y <= 2; y++) {
                h.getLevel().setBlockAndUpdate(wall.offset(x, y, 0), Blocks.STONE.defaultBlockState());
            }
        }
        var behind = EntityType.HUSK.create(h.getLevel());
        behind.setNoAi(true);
        behind.setNoGravity(true);
        behind.setPos(wall.getX() - .25, wall.getY(), wall.getZ() + 1.5);
        h.assertTrue(h.getLevel().addFreshEntity(behind), "Fixture target behind the wall must be admitted");
        float health = behind.getHealth();
        launch(h, owner);
        var missile = single(h, owner);
        for (int tick = 2; tick < 15; tick++) {
            int yaw = tick <= 4 ? VisibombMotion.MAX_STEER_UNITS : 0;
            h.runAfterDelay(tick, () -> VisibombServer.control(owner, new Control(missile.getUUID(), yaw, 0, VisibombNetwork.BOOST)));
        }
        h.runAfterDelay(15, () -> {
            h.assertTrue(missile.isRemoved() && !missile.flight().camera && Math.abs(missile.getZ() - (wall.getZ() - .02)) < .001,
                    "Steered flight must terminate at the near wall face, not behind it");
            h.assertTrue(h.getLevel().getBlockState(wall.above()).is(Blocks.STONE) && behind.getHealth() == health,
                    "Stone remains intact and occludes blast damage");
            behind.discard();
            end(h, owner);
        });
    }

    private static ServerPlayer player(GameTestHelper h, int x, int z, ResourceLocation controlChannel) {
        var level = h.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "p81-" + x + "-" + z);
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        var channels = new HashMap<ResourceLocation, NetworkChannel>();
        channel(channels, ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "gold_bolt_count"),
                com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.VERSION);
        channel(channels, com.github.giannigr.racmc.content.block.Rac1CrateKnockbackPayload.TYPE.id(), "1");
        channel(channels, com.github.giannigr.racmc.gameplay.loot.Rac1BoltNetwork.Balance.TYPE.id(), "1");
        channel(channels, com.github.giannigr.racmc.gameplay.gear.Rac1BeltNetwork.Snapshot.TYPE.id(), "belt-1");
        channel(channels, com.github.giannigr.racmc.gameplay.gear.Rac1GearNetwork.Snapshot.TYPE.id(),
                com.github.giannigr.racmc.gameplay.gear.Rac1GearNetwork.VERSION);
        var clank = com.github.giannigr.racmc.gameplay.clank.Rac1ClankNetwork.Snapshot.TYPE.id();
        channels.put(clank, new NetworkChannel(clank, "clank-moveset-2"));
        var correction = com.github.giannigr.racmc.gameplay.clank.Rac1ClankNetwork.Correction.TYPE.id();
        channels.put(correction, new NetworkChannel(correction, "clank-moveset-2"));
        var hydro = com.github.giannigr.racmc.gameplay.clank.Rac1HydroNetwork.Snapshot.TYPE.id();
        channels.put(hydro, new NetworkChannel(hydro, "clank-hydro-test-1"));
        channel(channels, controlChannel, "1");
        channel(channels, VisibombNetwork.Frame.TYPE.id(), "1");
        ChannelAttributes.setPayloadSetup(connection, new NetworkPayloadSetup(Map.of(ConnectionProtocol.PLAY, channels)));
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.SURVIVAL);
        var cell = h.absolutePos(new BlockPos(x, 1, z));
        level.setBlockAndUpdate(cell.below(), Blocks.STONE.defaultBlockState());
        player.teleportTo(cell.getX() + .5, cell.getY(), cell.getZ() + .5);
        player.setYRot(0);
        player.setXRot(0);
        player.setOnGround(true);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("visibomb_gun")));
        player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(item("visibomb_ammo")));
        player.getInventory().setItem(7, new ItemStack(item("visibomb_ammo"), 2));
        player.getInventory().setItem(8, new ItemStack(Items.ARROW, 2));
        return player;
    }

    private static void channel(Map<ResourceLocation, NetworkChannel> channels, ResourceLocation id, String version) {
        channels.put(id, new NetworkChannel(id, version));
    }

    private static Item item(String key) {
        return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key))
                .orElseThrow(() -> new IllegalStateException("Visibomb wiring must be applied before this fixture"));
    }

    private static boolean use(ServerPlayer owner) {
        owner.setOnGround(true);
        return owner.getMainHandItem().use(owner.level(), owner, InteractionHand.MAIN_HAND).getResult().consumesAction();
    }

    private static void launch(GameTestHelper h, ServerPlayer owner) {
        h.assertTrue(use(owner), "Native item use must accept a valid Visibomb launch");
    }

    private static java.util.List<VisibombMissile> flights(GameTestHelper h, ServerPlayer owner) {
        return h.getLevel().getEntitiesOfClass(VisibombMissile.class, new AABB(owner.blockPosition()).inflate(10),
                missile -> missile.getOwner() == owner);
    }

    private static VisibombMissile single(GameTestHelper h, ServerPlayer owner) {
        var flights = flights(h, owner);
        h.assertTrue(flights.size() == 1, "Expected exactly one registered missile");
        return flights.getFirst();
    }

    private static void end(GameTestHelper h, ServerPlayer... players) {
        for (var player : players) h.getLevel().getServer().getPlayerList().remove(player);
        h.succeed();
    }
}
