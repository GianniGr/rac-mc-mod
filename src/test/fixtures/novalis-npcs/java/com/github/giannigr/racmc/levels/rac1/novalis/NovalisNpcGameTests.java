package com.github.giannigr.racmc.levels.rac1.novalis;

import com.github.giannigr.racmc.games.rac1.iso.Rac1DiscValidator;
import com.github.giannigr.racmc.games.rac1.iso.Rac1MediaManager;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltNetwork;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisExteriorProfile;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainGenerator;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopNetwork;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopOffer;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases.Status;
import com.github.giannigr.racmc.gameplay.shop.Rac1ShopTransactionServer;
import com.github.giannigr.racmc.gameplay.story.StoryServer;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import net.neoforged.neoforge.network.registration.NetworkChannel;
import net.neoforged.neoforge.network.registration.NetworkPayloadSetup;

@GameTestHolder("racmc_novalis_npc_fixture")
@PrefixGameTestTemplate(false)
public final class NovalisNpcGameTests {
    @GameTest(template = "empty")
    public static void creativeNpcEggs(GameTestHelper test) throws Exception {
        var level = test.getLevel();
        var origin = test.absolutePos(BlockPos.ZERO);
        var chunk = new ChunkPos(origin);
        // Keep the placement and collision halo inside the fixture's loaded chunk.
        var pos = new BlockPos(chunk.getMiddleBlockX(), origin.getY(), chunk.getMiddleBlockZ());
        level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        var feet = Vec3.atBottomCenterOf(pos.above());
        var hit = new BlockHitResult(feet, Direction.UP, pos, false);
        try (var creative = new Profile(level, "NpcEggCreative", GameType.CREATIVE);
             var survival = new Profile(level, "NpcEggSurvival", GameType.SURVIVAL)) {
            creative.player.setPos(feet.add(-2, 0, 0));
            survival.player.setPos(feet.add(2, 0, 0));
            test.assertTrue(NovalisNpc.create(level, NovalisNpcSite.GADGETRON).getPickResult()
                    .is(RacMcItems.VENDOR.get()), "Gadgetron pick-block did not reuse the vendor item");
            for (var site : List.of(NovalisNpcSite.PLUMBER, NovalisNpcSite.CHAIRMAN)) {
                var egg = site == NovalisNpcSite.PLUMBER
                        ? RacMcItems.PLUMBER_SPAWN_EGG.get() : RacMcItems.CHAIRMAN_SPAWN_EGG.get();
                for (var profile : List.of(creative, survival)) {
                    profile.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(egg));
                }
                var survivalUse = new UseOnContext(survival.player, InteractionHand.MAIN_HAND, hit);
                var creativeUse = new UseOnContext(creative.player, InteractionHand.MAIN_HAND, hit);
                test.assertFalse(egg.useOn(survivalUse).consumesAction(), "Survival placed " + site);
                test.assertTrue(egg.useOn(creativeUse).consumesAction(), "Creative did not place " + site);
                test.assertFalse(egg.useOn(creativeUse).consumesAction(), "Placed an overlapping " + site);
                var actors = level.getEntitiesOfClass(NovalisNpc.class, new AABB(feet, feet).inflate(1.7));
                test.assertTrue(actors.size() == 1, "Incorrect number of actors for " + site);
                var actor = actors.getFirst();
                test.assertTrue(actor.site() == site && actor.position().equals(feet)
                        && actor.getPickResult().is(egg), "Incorrect spawn or pick result for " + site);
                test.assertFalse(actor.interact(survival.player, InteractionHand.MAIN_HAND).consumesAction(),
                        "Placed actor activated a story encounter: " + site);
                var saved = new CompoundTag();
                test.assertTrue(actor.shouldBeSaved() && actor.save(saved), "Placed " + site + " could not save");
                var loaded = new NovalisNpc(RacMcEntities.NOVALIS_NPC.get(), level);
                loaded.load(saved);
                test.assertTrue(loaded.shouldBeSaved() && loaded.site() == site && loaded.position().equals(feet),
                        "Placed " + site + " lost role or pose on load");
                test.assertFalse(actor.skipAttackInteraction(survival.player), "Survival removed " + site);
                test.assertTrue(actor.skipAttackInteraction(creative.player) && actor.isRemoved(),
                        "Creative could not remove " + site);
                var authored = NovalisNpc.create(level, site);
                test.assertFalse(authored.shouldBeSaved() || authored.saveAsPassenger(new CompoundTag()),
                        "Authored " + site + " became persistent");
            }
        }
        test.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 1600)
    public static void authoredActorsAndPersonalReceipts(GameTestHelper test) throws Exception {
        var server = test.getLevel().getServer();
        var level = server.getLevel(NovalisLevel.LEVEL);
        var mode = System.getProperty("racmc.novalisNpcFixtureMode");
        var reading = "read".equals(System.getProperty("racmc.novalisNpcFixtureStage"));
        var marker = server.getWorldPath(LevelResource.ROOT).resolve("novalis-npc-witness.txt");
        if (!"native".equals(mode)) {
            String selection = System.getenv(mode.startsWith("NTSC") ? "RACMC_P159_NTSC" : "RACMC_P159_PAL");
            try (var manager = new Rac1MediaManager(new Rac1DiscValidator(), Path.of("unused-selection.properties"))) {
                manager.verifyTemporarily(Path.of(selection)).get();
                try (var lease = manager.leaseCurrent()) {
                    test.assertTrue(lease.revision().name().equals(mode), "Wrong admitted edition");
                }
                var profile = NovalisExteriorProfile.MARKERS_ONLY;
                var identity = new NovalisCollisionIdentity(profile.version(), profile.digests().iterator().next());
                var media = NovalisCollisionMedia.loadMatching(manager::leaseCurrent,
                        Map.of(NovalisLevel.LEVEL, identity)).get(NovalisLevel.LEVEL);
                var generator = (NovalisTerrainGenerator) level.getChunkSource().getGenerator();
                generator.enableOriginal(media.profile(), media.identity());
                media.attach(level);
            }
        }

        var actors = new EnumMap<NovalisNpcSite, NovalisNpc>(NovalisNpcSite.class);
        var supportChunks = new HashSet<ChunkPos>();
        for (var site : NovalisNpcSite.values()) {
            var search = new AABB(site.anchor(), site.anchor()).inflate(5);
            supportChunks.addAll(NovalisTerrainSupport.requiredChunks(search));
        }
        for (var chunk : supportChunks) level.setChunkForced(chunk.x, chunk.z, true);
        test.startSequence().thenWaitUntil(() -> {
            for (var site : NovalisNpcSite.values()) {
                test.assertTrue(level.isPositionEntityTicking(BlockPos.containing(site.anchor())),
                        "Authored actor ticket not ticking: " + site);
            }
            test.assertTrue(supportChunks.stream().allMatch(chunk -> level.getChunkSource().getChunkNow(chunk.x, chunk.z) != null),
                    "Waiting for the local dry support checks' chunk halo");
        }).thenExecute(() -> {
            try (var survival = new Profile(level, "P159-survival", GameType.SURVIVAL);
                 var creative = new Profile(level, "P159-creative", GameType.CREATIVE)) {
                // Bring a local visitor near each site and exercise the real enrollment handler.
                for (var site : NovalisNpcSite.values()) {
                    survival.player.setPos(site.anchor().add(0, 3, 0));
                    NovalisNpcWorld.refresh(level);
                    NovalisNpcWorld.refresh(level);
                    var active = level.getEntitiesOfClass(NovalisNpc.class,
                            new AABB(site.anchor(), site.anchor()).inflate(1.75), actor -> actor.site() == site);
                    test.assertTrue(active.size() == 1, "Expected exactly one " + site + " at " + site.anchor());
                    var actor = active.getFirst();
                    actors.put(site, actor);
                    System.out.printf("P159 %s %s actor %s %s%n", mode, reading ? "read" : "write", site, actor.position());
                }
                var story = StoryServer.get(server);
                var ledger = Rac1BoltLedger.get(level);
                var plumber = actors.get(NovalisNpcSite.PLUMBER);
                var chairman = actors.get(NovalisNpcSite.CHAIRMAN);
                var gadgetron = actors.get(NovalisNpcSite.GADGETRON);
                if (reading) {
                    var previous = Files.readAllLines(marker);
                    for (var profile : List.of(survival, creative)) {
                        test.assertTrue(NovalisNpcProgress.hasAridiaCoordinates(profile.player), "Lost Aridia receipt");
                        long before = ledger.balance(profile.player.getUUID());
                        profile.near(test, plumber);
                        profile.use(plumber, true);
                        test.assertTrue(before == ledger.balance(profile.player.getUUID()), "Charged again on restart");
                        profile.near(test, chairman);
                        profile.use(chairman, false);
                        var receipt = story.receipts(profile.player).get(NovalisNpcProgress.CHAIRMAN.id());
                        test.assertTrue(receipt.run().toString().equals(previous.get(profile == survival ? 0 : 1)),
                                "Chairman changed the saved receipt on restart");
                    }
                    test.assertTrue(ledger.balance(survival.player.getUUID()) == 600
                            && ledger.balance(creative.player.getUUID()) == 100, "Wrong persisted account");
                    test.assertTrue(!gadgetron.getUUID().toString().equals(previous.get(2)),
                            "Disposable actor returned from entity storage");
                } else {
                    survival.fund(test, 499);
                    creative.near(test, plumber);
                    long before = ledger.balance(creative.player.getUUID());
                    creative.use(plumber, true);
                    test.assertTrue(before == ledger.balance(creative.player.getUUID())
                            && !NovalisNpcProgress.hasAridiaCoordinates(creative.player), "Creative bypassed sale terms");
                    survival.near(test, plumber);
                    survival.use(plumber, true);
                    test.assertTrue(!NovalisNpcProgress.hasAridiaCoordinates(survival.player)
                            && ledger.balance(survival.player.getUUID()) == 499, "499 paid or granted the Infobot");
                    survival.fund(test, 3101);
                    creative.fund(test, 600);
                    for (var profile : List.of(survival, creative)) {
                        profile.near(test, plumber);
                        long balance = ledger.balance(profile.player.getUUID());
                        profile.use(plumber, false);
                        test.assertTrue(!NovalisNpcProgress.hasAridiaCoordinates(profile.player)
                                && ledger.balance(profile.player.getUUID()) == balance, "Opening preview committed a sale");
                        profile.use(plumber, true);
                        profile.use(plumber, true);
                        test.assertTrue(NovalisNpcProgress.hasAridiaCoordinates(profile.player)
                                && ledger.balance(profile.player.getUUID()) == balance - 500, "Infobot was not paid once");
                        test.assertTrue(story.receipts(profile.player).isEmpty(), "Infobot minted a Chairman receipt");
                        profile.near(test, chairman);
                        profile.use(chairman, false);
                        var receipts = story.receipts(profile.player);
                        var receipt = receipts.get(NovalisNpcProgress.CHAIRMAN.id());
                        test.assertTrue(receipt != null && receipt.unlocks().equals(NovalisNpcProgress.CHAIRMAN.unlocks())
                                && receipt.rewards().equals(NovalisNpcProgress.CHAIRMAN.rewards()), "Wrong Chairman outputs");
                        profile.use(chairman, false);
                        test.assertTrue(receipts.equals(story.receipts(profile.player)), "Chairman issued repeat credit");
                        if (profile == survival) test.assertTrue(story.receipts(creative.player).isEmpty(),
                                "Proximity/shared level earned unagreed party credit");
                    }
                    verifyVendor(test, survival, creative, gadgetron);
                    Files.write(marker, List.of(
                            story.receipts(survival.player).get(NovalisNpcProgress.CHAIRMAN.id()).run().toString(),
                            story.receipts(creative.player).get(NovalisNpcProgress.CHAIRMAN.id()).run().toString(),
                            gadgetron.getUUID().toString()));
                }
            } catch (Exception failure) {
                throw new IllegalStateException("Novalis NPC fixture failed", failure);
            }
            System.out.printf("P159 NATIVE NPC %s %s PASS%n", mode, reading ? "read" : "write");
        }).thenSucceed();
    }

    private static void verifyVendor(GameTestHelper test, Profile survival, Profile creative, NovalisNpc vendor) {
        var service = Rac1ShopTransactionServer.get(survival.player.server);
        survival.near(test, vendor);
        survival.use(vendor, false);
        test.assertTrue(survival.connection.opened != null
                && survival.connection.opened.position().equals(vendor.blockPosition()), "Native vendor use did not open");
        UUID token = survival.connection.opened.token();
        test.assertTrue(service.quote(survival.player, token, 1, Rac1ShopOffer.BLASTER, 1).status() == Status.STALE_OFFER,
                "Landing Gadgetron sold the wrong stock");
        test.assertTrue(service.quote(survival.player, token, 2, Rac1ShopOffer.BOMB_AMMO, 1).status() == Status.STALE_OFFER,
                "Landing Gadgetron offered a Bomb Glove instead of ammo");
        var price = service.quote(survival.player, token, 3, Rac1ShopOffer.PYROCITOR, 1);
        test.assertTrue(price.status() == Status.QUOTED && price.quote().price() == 2500, "Wrong Pyrocitor terms");
        var sale = service.buy(survival.player, token, 4, price.quote().id());
        var replay = service.buy(survival.player, token, 4, price.quote().id());
        test.assertTrue(sale.status() == Status.PURCHASED && replay.replay()
                && Rac1ShopOffer.PYROCITOR.stock().owns(survival.player.getInventory()), "Shop retry changed delivery");

        creative.near(test, vendor);
        creative.use(vendor, false);
        test.assertTrue(creative.connection.opened != null, "Creative actor interaction did not open the shop");
        test.assertTrue(service.quote(creative.player, creative.connection.opened.token(), 1,
                Rac1ShopOffer.PYROCITOR, 1).status() == Status.INSUFFICIENT, "Creative bypassed shop quote terms");
        survival.player.setPos(vendor.position().add(10, 0, 0));
        test.assertTrue(service.quote(survival.player, token, 5, Rac1ShopOffer.PYROCITOR, 1).status()
                == Status.INVALID_SESSION, "Distant player reused a vendor session");
    }

    private static final class Profile implements AutoCloseable {
        final ServerPlayer player;
        final Probe connection;
        final Map<UUID, ServerPlayer> index;

        @SuppressWarnings("unchecked")
        Profile(ServerLevel level, String name, GameType mode) throws ReflectiveOperationException {
            var profile = new GameProfile(UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8)), name);
            player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
            connection = new Probe(player, profile);
            player.connection = connection;
            player.setGameMode(mode);
            var byUuid = PlayerList.class.getDeclaredField("playersByUUID");
            byUuid.setAccessible(true);
            index = (Map<UUID, ServerPlayer>) byUuid.get(player.server.getPlayerList());
            index.put(player.getUUID(), player);
            level.players().add(player);
        }

        void fund(GameTestHelper test, long amount) throws Exception {
            var source = player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            test.assertTrue(player.server.getCommands().getDispatcher().execute("bolts " + amount, source) == 1,
                    "Canonical fixture command failed");
        }

        void near(GameTestHelper test, NovalisNpc actor) {
            for (Vec3 offset : List.of(new Vec3(-2, 0, 0), new Vec3(0, 0, -2),
                    new Vec3(0, 0, 2), new Vec3(2, 0, 0), new Vec3(1, 0, 1))) {
                player.setPos(actor.position().add(offset).add(0, .75, 0));
                player.setOnGround(false);
                player.move(MoverType.SELF, new Vec3(0, -1.5, 0));
                if (actor.canUse(player) && NovalisTerrainSupport.hasSafeSupport(player.serverLevel(), player,
                        player.getDimensions(Pose.STANDING).makeBoundingBox(player.position()))) {
                    player.setYRot((float) Math.toDegrees(Math.atan2(-offset.x, offset.z)) + 180);
                    return;
                }
            }
            test.fail("No supported visitor stance beside " + actor.site() + " at " + actor.position());
        }

        void use(NovalisNpc actor, boolean sneaking) {
            connection.handleInteract(ServerboundInteractPacket.createInteractionPacket(actor, sneaking,
                    InteractionHand.MAIN_HAND));
        }

        @Override public void close() {
            player.serverLevel().players().remove(player);
            index.remove(player.getUUID(), player);
            ((EmbeddedChannel) connection.getConnection().channel()).finishAndReleaseAll();
        }
    }

    private static final class Probe extends ServerGamePacketListenerImpl {
        Rac1ShopNetwork.Opened opened;

        Probe(ServerPlayer player, GameProfile profile) {
            super(player.server, fixtureConnection(), player, CommonListenerCookie.createInitial(profile, false));
        }

        private static Connection fixtureConnection() {
            Connection connection = new Connection(PacketFlow.SERVERBOUND) {
                private final EmbeddedChannel channel = new EmbeddedChannel();
                @Override public io.netty.channel.Channel channel() { return channel; }
            };
            var channels = new HashMap<net.minecraft.resources.ResourceLocation, NetworkChannel>();
            for (var type : List.of(Rac1ShopNetwork.Opened.TYPE, Rac1ShopNetwork.Reply.TYPE)) {
                channels.put(type.id(), new NetworkChannel(type.id(), Rac1ShopNetwork.VERSION));
            }
            var balance = Rac1BoltNetwork.Balance.TYPE.id();
            channels.put(balance, new NetworkChannel(balance, "1"));
            ChannelAttributes.setPayloadSetup(connection, new NetworkPayloadSetup(Map.of(ConnectionProtocol.PLAY, channels)));
            return connection;
        }

        @Override public boolean isAcceptingMessages() { return true; }
        @Override public void send(Packet<?> packet) {
            if (packet instanceof ClientboundCustomPayloadPacket payload
                    && payload.payload() instanceof Rac1ShopNetwork.Opened menu) opened = menu;
        }
    }
}
