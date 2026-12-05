package com.github.giannigr.racmc.gameplay.shop;

import static com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Action.*;
import static com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Status.*;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.content.item.RacMcCreativeTabs;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Command;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Opened;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Quote;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Reply;
import com.github.giannigr.racmc.content.shifty.ShiftySaleNetwork.Status;
import com.github.giannigr.racmc.content.shifty.ShiftySalesman;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import net.neoforged.neoforge.network.registration.NetworkChannel;
import net.neoforged.neoforge.network.registration.NetworkPayloadSetup;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** Real registries, saves and dispatched payloads on a dedicated GameTestServer without any ISO. */
@GameTestHolder("p104shifty")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class ShiftySaleGameTests {
    private static final long PRICE = 150_000;
    private static final GameProfile RESTART = new GameProfile(
            UUID.fromString("ce15ccfd-fa4e-4587-8fd1-9c55043dfed1"), "shifty-restart");
    private static final BlockPos RESTART_PAD = new BlockPos(80, 80, 80);

    @GameTest(template = "empty")
    public static void nativePlacementAndIndependentBuyers(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        Item egg = RacMcItems.SHIFTY_SALESMAN_PLACEMENT.get();
        CreativeModeTabs.tryRebuildTabContents(level.enabledFeatures(), false, level.registryAccess());
        var vanillaTab = BuiltInRegistries.CREATIVE_MODE_TAB.get(CreativeModeTabs.SPAWN_EGGS);
        h.assertTrue(vanillaTab.getDisplayItems().stream().anyMatch(stack -> stack.is(egg))
                        && RacMcCreativeTabs.RACMC.get().getDisplayItems().stream().anyMatch(stack -> stack.is(egg))
                        && !(egg instanceof SpawnEggItem),
                "Shifty egg missing from a Creative tab or acquired vanilla spawning behavior");
        try (var first = new Buyer(h); var second = new Buyer(h)) {
            var support = pad(h);
            first.near(support);
            h.assertTrue(placement(first.player, support) == InteractionResult.FAIL, "Survival placed a seller");
            h.assertTrue(actors(h, support).isEmpty(), "Rejected placement still spawned a seller");
            var actor = place(h, first, support);
            var otherSide = Vec3.atBottomCenterOf(support.above().south(2));
            second.player.teleportTo(otherSide.x, otherSide.y, otherSide.z);
            h.assertTrue(!actor.hurt(second.player.damageSources().playerAttack(second.player), 20)
                    && !actor.isRemoved(), "Survival combat could remove the persistent seller");
            h.assertTrue(actor.getType() == RacMcEntities.SHIFTY_SALESMAN.get()
                    && actor.interact(second.player, InteractionHand.OFF_HAND) == InteractionResult.PASS,
                    "Wrong actor type or offhand started a sale");
            first.fund(PRICE * 2);
            second.fund(PRICE);
            // First buyer fills the offhand stack exactly to cap, while still receiving all 25 new rounds.
            first.player.getInventory().offhand.set(0, new ItemStack(RacMcItems.RYNO_AMMO.get(), 25));
            first.open(actor);
            second.open(actor);
            var firstQuote = first.quote();
            var secondQuote = second.quote();
            h.assertTrue(firstQuote.price() == PRICE && firstQuote.rounds() == 25
                    && firstQuote.expiresAtGameTick() == h.getLevel().getGameTime() + ShiftySaleNetwork.QUOTE_TICKS
                    && first.balance() == PRICE * 2 && second.balance() == PRICE && actor.isConversing(),
                    "Quote mutated funds or published the wrong terms");
            h.assertTrue(Math.abs(actor.visualLookYaw(1)) < .01F && actor.visualLookPitch(1) < 0,
                    "Shared pose did not track the first buyer's eyes");
            h.assertTrue(second.wire(new Command(first.token, 2, CONFIRM, firstQuote.id())).status() == INVALID_SESSION,
                    "A different authenticated player used the first buyer's nonce");
            var confirm = new Command(first.token, 2, CONFIRM, firstQuote.id());
            h.assertTrue(first.act(CONFIRM, firstQuote.id()).status() == PURCHASED
                    && first.wire(confirm).status() == STALE_REQUEST, "First sale or exact duplicate handling failed");
            h.assertTrue(first.act(CONFIRM, firstQuote.id()).status() == STALE_QUOTE, "A new sequence re-used a quote");
            first.assertStock(1, 50, PRICE);
            h.assertTrue(first.act(CLOSE, null).status() == CLOSED && actor.isConversing(),
                    "Closing one buyer affected the other conversation");
            h.assertTrue(Math.abs(actor.visualLookYaw(1) - 90) < .01F,
                    "Shared pose did not retarget clockwise relative to the native body");
            h.assertTrue(second.act(CONFIRM, secondQuote.id()).status() == PURCHASED,
                    "The first sale blocked another buyer's independent quote");
            second.assertStock(1, 25, 0);
            h.assertTrue(second.act(CLOSE, null).status() == CLOSED && !actor.isConversing()
                    && actor.visualLookYaw(1) == 0 && actor.visualLookPitch(1) == 0
                    && h.getLevel().getEntity(actor.getUUID()) == actor, "Sale removed the seller or left a stale pose");
            h.assertTrue(noDrops(h, support), "Sale ejected items into the world");
            first.player.setGameMode(GameType.CREATIVE);
            h.assertTrue(actor.skipAttackInteraction(first.player) && actor.isRemoved(),
                    "Creative could not remove a placed seller");
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void inventoryAndFundsAreRecheckedWithoutPartialDelivery(GameTestHelper h) throws Exception {
        try (var buyer = new Buyer(h)) {
            var support = pad(h);
            var actor = place(h, buyer, support);
            buyer.open(actor);
            h.assertTrue(buyer.status(QUOTE, null) == INSUFFICIENT, "Unfunded quote issued");
            buyer.fund(PRICE);
            var inventory = buyer.player.getInventory();
            for (int i = 1; i < 36; i++) inventory.setItem(i, new ItemStack(Items.STONE, 64));
            h.assertTrue(buyer.status(QUOTE, null) == FULL, "One slot accepted launcher and ammo");
            inventory.setItem(1, ItemStack.EMPTY);
            var q = buyer.quote();
            inventory.setItem(1, new ItemStack(Items.STONE, 64));
            h.assertTrue(buyer.status(CONFIRM, q.id()) == FULL && inventory.getItem(0).isEmpty(),
                    "Live capacity change partially granted");
            inventory.clearContent();
            q = buyer.quote();
            inventory.offhand.set(0, new ItemStack(RacMcItems.RYNO_AMMO.get(), 26));
            h.assertTrue(buyer.status(CONFIRM, q.id()) == STOCK_CAP && buyer.status(QUOTE, null) == STOCK_CAP,
                    "Over-cap grant accepted");
            buyer.assertStock(0, 26, PRICE);
            inventory.clearContent();
            var launcher = new ItemStack(RacMcItems.RYNO.get());
            inventory.setItem(0, launcher);
            h.assertTrue(buyer.status(QUOTE, null) == ALREADY_OWNED, "Hotbar launcher ignored");
            inventory.setItem(0, ItemStack.EMPTY);
            inventory.setItem(35, launcher);
            h.assertTrue(buyer.status(QUOTE, null) == ALREADY_OWNED, "Main inventory launcher ignored");
            inventory.setItem(35, ItemStack.EMPTY);
            q = buyer.quote();
            inventory.offhand.set(0, launcher);
            h.assertTrue(buyer.status(CONFIRM, q.id()) == ALREADY_OWNED && buyer.status(QUOTE, null) == ALREADY_OWNED,
                    "Offhand launcher ignored");
            buyer.assertStock(1, 0, PRICE);
            inventory.clearContent();
            q = buyer.quote();
            buyer.fund(1);
            h.assertTrue(buyer.status(CONFIRM, q.id()) == STALE_BALANCE, "Outdated account revision accepted");
            q = buyer.quote();
            h.assertTrue(Rac1BoltLedger.get(h.getLevel()).tryDebit(buyer.player, 2)
                    && buyer.status(CONFIRM, q.id()) == INSUFFICIENT, "Balance loss after quote ignored");
            buyer.assertStock(0, 0, PRICE - 1);
            h.assertTrue(noDrops(h, support), "Failed bundle spawned items into the world");
            actor.discard();
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void creativeNativeUsePaysAndRebuyRejectsSameTickReplay(GameTestHelper h) throws Exception {
        try (var buyer = new Buyer(h)) {
            var support = pad(h);
            var actor = place(h, buyer, support);
            var inventory = buyer.player.getInventory();
            var helmet = new ItemStack(Items.IRON_HELMET);
            inventory.armor.set(3, helmet);
            buyer.player.setGameMode(GameType.CREATIVE);
            buyer.openFromNativePacket(actor);
            h.assertTrue(buyer.status(QUOTE, null) == INSUFFICIENT, "Unfunded Creative buyer was quoted");
            buyer.fund(PRICE * 3);
            var quote = buyer.quote();
            h.assertTrue(quote.price() == PRICE && quote.rounds() == 25, "Creative quote changed the terms");
            long tick = h.getLevel().getGameTime();
            h.assertTrue(buyer.status(CONFIRM, quote.id()) == PURCHASED
                    && buyer.wire(new Command(buyer.token, buyer.sequence, CONFIRM, quote.id())).status() == STALE_REQUEST
                    && h.getLevel().getGameTime() == tick, "Rapid Creative confirmations were not deduplicated");
            buyer.assertStock(1, 25, PRICE * 2);
            h.assertTrue(buyer.status(QUOTE, null) == ALREADY_OWNED, "A carried Creative launcher did not block buying");

            inventory.setItem(0, ItemStack.EMPTY);
            quote = buyer.quote();
            h.assertTrue(buyer.status(CONFIRM, quote.id()) == PURCHASED, "Creative rebuy failed after removing the launcher");
            buyer.assertStock(1, 50, PRICE);
            h.assertTrue(inventory.armor.get(3) == helmet && inventory.offhand.getFirst().isEmpty(),
                    "Purchase touched armor or equipped into an empty offhand");

            // Stock and funds are eligible again, so stale nonce/sequence must stop payment on their own.
            inventory.setItem(0, ItemStack.EMPTY);
            inventory.getItem(1).shrink(25);
            h.assertTrue(buyer.wire(new Command(buyer.token, buyer.sequence, CONFIRM, quote.id())).status() == STALE_REQUEST
                    && buyer.status(CONFIRM, quote.id()) == STALE_QUOTE, "Replayed rebuy charged after the launcher was removed");
            buyer.assertStock(0, 25, PRICE);

            quote = buyer.quote();
            buyer.player.setGameMode(GameType.ADVENTURE);
            h.assertTrue(buyer.status(CONFIRM, quote.id()) == INVALID_SESSION, "Adventure confirmed a Creative quote");
            for (var mode : List.of(GameType.ADVENTURE, GameType.SPECTATOR)) {
                buyer.player.setGameMode(mode);
                buyer.useNativePacket(actor);
                h.assertFalse(actor.isConversing(), mode + " opened a sale");
            }
            buyer.assertStock(0, 25, PRICE);
            actor.discard();
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void cancelledStaleAndUnreachableRequestsCannotBuy(GameTestHelper h) throws Exception {
        try (var buyer = new Buyer(h)) {
            var support = pad(h);
            var actor = place(h, buyer, support);
            buyer.fund(PRICE);
            buyer.open(actor);
            var q = buyer.quote();
            h.assertTrue(buyer.wire(new Command(buyer.token, 3, CONFIRM, q.id())).status() == STALE_REQUEST,
                    "Future sequence confirmed an offer");
            h.assertTrue(buyer.status(CONFIRM, UUID.randomUUID()) == STALE_QUOTE,
                    "Forged quote ID confirmed a sale");
            h.assertTrue(buyer.status(CANCEL_QUOTE, q.id()) == CANCELLED
                    && buyer.status(CONFIRM, q.id()) == STALE_QUOTE, "Canceled quote could buy");
            q = buyer.quote();
            h.assertTrue(buyer.status(CLOSE, null) == CLOSED
                    && buyer.status(CONFIRM, q.id()) == INVALID_SESSION, "Closed session could buy");
            buyer.open(actor);
            q = buyer.quote();
            buyer.player.teleportTo(support.getX() + 10, support.getY() + 1, support.getZ() + .5);
            h.assertTrue(buyer.status(CONFIRM, q.id()) == INVALID_SESSION, "Moved-out-of-range buyer could buy");
            buyer.near(support);
            buyer.open(actor);
            q = buyer.quote();
            var obstruction = support.above(2).east();
            h.getLevel().setBlock(obstruction, Blocks.STONE.defaultBlockState(), 3);
            h.assertTrue(buyer.status(CONFIRM, q.id()) == INVALID_SESSION, "Obstructed buyer could buy");
            h.getLevel().removeBlock(obstruction, false);
            buyer.open(actor);
            q = buyer.quote();
            buyer.player.setGameMode(GameType.SPECTATOR);
            h.assertTrue(buyer.status(CONFIRM, q.id()) == INVALID_SESSION, "Spectator could buy");
            buyer.player.setGameMode(GameType.SURVIVAL);
            buyer.open(actor);
            q = buyer.quote();
            actor.discard();
            var replacement = place(h, buyer, support);
            h.assertTrue(buyer.status(CONFIRM, q.id()) == INVALID_SESSION && !replacement.isConversing(),
                    "Replacement seller inherited the prior session");
            buyer.assertStock(0, 0, PRICE);
            replacement.discard();
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void serverGameTickExpiryPreventsDebit(GameTestHelper h) throws Exception {
        var buyer = new Buyer(h);
        var support = pad(h);
        for (int x = 1; x <= 2; x++) h.getLevel().setBlock(support.east(x), Blocks.STONE.defaultBlockState(), 3);
        var actor = place(h, buyer, support);
        buyer.fund(PRICE);
        buyer.open(actor);
        var q = buyer.quote();
        h.runAfterDelay(ShiftySaleNetwork.QUOTE_TICKS, () -> {
            try (buyer) {
                h.assertTrue(h.getLevel().getGameTime() == q.expiresAtGameTick(), "Fixture did not hit expiry boundary");
                h.assertTrue(buyer.status(CONFIRM, q.id()) == STALE_QUOTE, "Expired quote committed");
                buyer.assertStock(0, 0, PRICE);
                actor.discard();
                h.succeed();
            }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void legacyMarkedBuyerCanRebuyAfterDedicatedRestart(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var root = server.getWorldPath(LevelResource.ROOT);
        var proof = root.resolve("shifty-fixture-actor.txt");
        var save = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(RESTART.getId() + ".dat");
        String stage = System.getProperty("racmc.shiftyStage");
        var chunk = new ChunkPos(RESTART_PAD);
        level.setChunkForced(chunk.x, chunk.z, true);
        // Wait for the forced chunk, including asynchronous entities, before testing either stage.
        h.runAfterDelay(40, () -> {
            try (var buyer = new Buyer(h, RESTART)) {
                var ledger = Rac1BoltLedger.get(level);
                if ("read".equals(stage)) {
                    h.assertTrue(Files.isRegularFile(proof) && Files.isRegularFile(save), "Reader did not get saved files");
                    h.assertTrue(savedRestartAccount(NbtIo.readCompressed(ledgerFile(server), NbtAccounter.unlimitedHeap()))
                            .getBoolean("shiftyPurchase"), "Reader did not get a legacy-marked ledger");
                    var stored = Files.readString(proof).split("\\s+");
                    var id = UUID.fromString(stored[0]);
                    h.assertTrue(level.getEntity(id) instanceof ShiftySalesman, "Placed seller was not loaded from the save");
                    var actor = (ShiftySalesman) level.getEntity(id);
                    h.assertTrue(!actor.isConversing() && actor.visualLookYaw(1) == 0 && actor.visualLookPitch(1) == 0
                            && actor.position().equals(Vec3.atBottomCenterOf(RESTART_PAD.above()))
                            && actor.getYRot() == Float.parseFloat(stored[1]), "Saved pose or transient state was incorrect");
                    buyer.assertStock(0, 25, PRICE);
                    h.assertTrue(ledger.revision(RESTART.getId()) == 2, "Legacy account revision was lost");
                    buyer.near(RESTART_PAD);
                    buyer.open(actor);
                    h.assertTrue(buyer.wire(new Command(UUID.fromString(stored[2]), 2, CONFIRM,
                            UUID.fromString(stored[3]))).status() == INVALID_SESSION, "Restart restored old authority");
                    var quote = buyer.quote();
                    h.assertTrue(buyer.status(CONFIRM, quote.id()) == PURCHASED
                            && buyer.status(CONFIRM, quote.id()) == STALE_QUOTE, "Legacy-marked buyer could not rebuy exactly once");
                    buyer.assertStock(1, 50, 0);
                    h.assertTrue(ledger.revision(RESTART.getId()) == 3, "Legacy account did not receive exactly one new debit");
                } else {
                    h.assertTrue("write".equals(stage) && !Files.exists(proof) && ledger.revision(RESTART.getId()) == 0,
                            "Writer needs a fresh world");
                    level.setBlock(RESTART_PAD, Blocks.STONE.defaultBlockState(), 3);
                    var actor = place(h, buyer, RESTART_PAD);
                    buyer.fund(PRICE * 2);
                    buyer.open(actor);
                    var quote = buyer.quote();
                    h.assertTrue(buyer.status(CONFIRM, quote.id()) == PURCHASED, "Writer could not buy");
                    buyer.assertStock(1, 25, PRICE);
                    buyer.player.getInventory().setItem(0, ItemStack.EMPTY);
                    buyer.assertStock(0, 25, PRICE);
                    Files.writeString(proof, actor.getUUID() + " " + actor.getYRot() + " " + buyer.token + " " + quote.id());
                }
            } catch (Exception failure) {
                throw new IllegalStateException("Shifty restart fixture failed", failure);
            }
            h.assertTrue(Files.isRegularFile(save), "PlayerList did not save buyer");
            System.out.println("P104 SHIFTY RESTART " + stage + " PASS");
            h.succeed();
        });
    }

    @SubscribeEvent
    public static void addLegacyMarkerAfterWriterSave(ServerStoppedEvent event) throws IOException {
        var server = event.getServer();
        if (!(server instanceof GameTestServer) || !"write".equals(System.getProperty("racmc.shiftyStage"))
                || !Files.isRegularFile(server.getWorldPath(LevelResource.ROOT).resolve("shifty-fixture-actor.txt"))) return;
        // Simulate an older release's on-disk field without adding a production migration or test hook.
        var file = ledgerFile(server);
        var saved = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        var account = savedRestartAccount(saved);
        if (account.getLong("balance") != PRICE || account.getLong("revision") != 2 || account.contains("shiftyPurchase")) {
            throw new IllegalStateException("Writer did not produce the expected canonical account");
        }
        account.putBoolean("shiftyPurchase", true);
        NbtIo.writeCompressed(saved, file);
        System.out.println("P104 SHIFTY LEGACY MARKER WRITTEN");
    }

    private static Path ledgerFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("data/racmc_bolts.dat");
    }

    private static CompoundTag savedRestartAccount(CompoundTag saved) {
        return saved.getCompound("data").getList("accounts", Tag.TAG_COMPOUND).stream()
                .map(CompoundTag.class::cast).filter(account -> RESTART.getId().equals(account.getUUID("id")))
                .findFirst().orElseThrow();
    }

    private static BlockPos pad(GameTestHelper h) {
        var support = h.absolutePos(new BlockPos(3, 2, 3));
        h.getLevel().setBlock(support, Blocks.STONE.defaultBlockState(), 3);
        return support;
    }

    private static InteractionResult placement(ServerPlayer player, BlockPos support) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RacMcItems.SHIFTY_SALESMAN_PLACEMENT.get()));
        try {
            var hit = new BlockHitResult(Vec3.atBottomCenterOf(support.above()), Direction.UP, support, false);
            return player.getMainHandItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
    }

    private static ShiftySalesman place(GameTestHelper h, Buyer buyer, BlockPos support) {
        buyer.near(support);
        buyer.player.setGameMode(GameType.CREATIVE);
        h.assertTrue(placement(buyer.player, support) == InteractionResult.CONSUME, "Native Creative placement failed");
        buyer.player.setGameMode(GameType.SURVIVAL);
        return actors(h, support).getFirst();
    }

    private static List<ShiftySalesman> actors(GameTestHelper h, BlockPos support) {
        return h.getLevel().getEntitiesOfClass(ShiftySalesman.class, new AABB(support.above()).expandTowards(0, 1, 0));
    }

    private static boolean noDrops(GameTestHelper h, BlockPos support) {
        return h.getLevel().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                new AABB(support).inflate(4)).isEmpty();
    }

    private static final class Buyer implements AutoCloseable {
        final GameTestHelper h;
        final ServerPlayer player;
        final EmbeddedChannel channel;
        UUID token;
        long sequence;

        Buyer(GameTestHelper h) {
            this(h, new GameProfile(UUID.randomUUID(), "shifty-probe"));
        }

        Buyer(GameTestHelper h, GameProfile profile) {
            this.h = h;
            player = Rac1ShopTransactionGameTests.player(h, profile);
            var connection = player.connection.getConnection();
            channel = (EmbeddedChannel) connection.channel();
            // This synthetic login skips negotiation; declare the real registered payloads in the test transport.
            var play = ConnectionProtocol.PLAY;
            var channels = new HashMap<>(ChannelAttributes.getPayloadSetup(connection).getChannels(play));
            for (var type : List.of(Opened.TYPE, Reply.TYPE, Command.TYPE)) {
                channels.put(type.id(), new NetworkChannel(type.id(), "shifty-sale-1"));
            }
            ChannelAttributes.setPayloadSetup(connection, new NetworkPayloadSetup(Map.of(play, channels)));
        }

        void near(BlockPos support) {
            var at = Vec3.atBottomCenterOf(support.above().east(2));
            player.teleportTo(at.x, at.y, at.z);
            player.setYRot(90);
        }

        void fund(long amount) throws Exception {
            var source = player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            h.assertTrue(player.server.getCommands().getDispatcher().execute("bolts " + amount, source) == 1,
                    "Canonical fixture command failed");
        }

        void open(ShiftySalesman actor) {
            h.assertTrue(actor.interact(player, InteractionHand.MAIN_HAND) == InteractionResult.CONSUME,
                    "Native Survival interaction did not open conversation");
            readOpened(actor);
        }

        void useNativePacket(ShiftySalesman actor) {
            player.connection.handleInteract(ServerboundInteractPacket.createInteractionPacket(actor, false, InteractionHand.MAIN_HAND));
        }

        void openFromNativePacket(ShiftySalesman actor) {
            useNativePacket(actor);
            readOpened(actor);
        }

        private void readOpened(ShiftySalesman actor) {
            var packet = outbound(Opened.class, opened -> true);
            h.assertTrue(packet.entityId() == actor.getId() && packet.entityUuid().equals(actor.getUUID()),
                    "Opening did not bind the actual actor");
            token = packet.token();
            sequence = 0;
        }

        Quote quote() {
            var result = act(QUOTE, null);
            h.assertTrue(result.status() == QUOTED, "Expected quote, got " + result.status());
            return result.quote();
        }

        Status status(ShiftySaleNetwork.Action action, UUID quoteId) { return act(action, quoteId).status(); }

        Reply act(ShiftySaleNetwork.Action action, UUID quoteId) {
            return wire(new Command(token, ++sequence, action, quoteId));
        }

        Reply wire(Command command) {
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                Command.CODEC.encode(buffer, command);
                var decoded = Command.CODEC.decode(buffer);
                h.assertTrue(!buffer.isReadable(), "Command codec left unread bytes");
                NetworkRegistry.handleModdedPayload(player.connection, new ServerboundCustomPayloadPacket(decoded));
                var reply = outbound(Reply.class,
                        value -> value.sequence() == command.sequence() && value.token().equals(command.token()));
                Reply.CODEC.encode(buffer, reply);
                var decodedReply = Reply.CODEC.decode(buffer);
                h.assertTrue(!buffer.isReadable() && decodedReply.equals(reply), "Reply codec lost wire data");
                return decodedReply;
            } finally {
                buffer.release();
            }
        }

        <T> T outbound(Class<T> type, Predicate<T> matches) {
            channel.runPendingTasks();
            channel.flushOutbound();
            channel.runPendingTasks();
            for (Object next; (next = channel.readOutbound()) != null;) {
                if (next instanceof ClientboundCustomPayloadPacket packet && type.isInstance(packet.payload())) {
                    T payload = type.cast(packet.payload());
                    if (matches.test(payload)) return payload;
                }
            }
            throw new IllegalStateException("Missing Shifty fixture packet: " + type.getSimpleName());
        }

        long balance() { return Rac1BoltLedger.get(h.getLevel()).balance(player.getUUID()); }

        void assertStock(int launchers, int rounds, long bolts) {
            var inventory = player.getInventory();
            h.assertTrue(Rac1AmmoPolicy.count(inventory, RacMcItems.RYNO.get()) == launchers
                            && Rac1AmmoPolicy.RYNO.count(inventory) == rounds && balance() == bolts,
                    "Launcher, ammo or bolt totals did not match the transaction");
        }

        @Override public void close() {
            player.server.getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
    }
}
