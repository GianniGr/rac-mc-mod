package com.github.giannigr.racmc.gameplay.shop;

import static com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Status.*;

import com.github.giannigr.racmc.content.helga.Helga;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Decision;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Offer;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Result;
import com.github.giannigr.racmc.content.helga.HelgaSaleNetwork.Status;
import com.github.giannigr.racmc.content.helga.HelgaSaleServer;
import com.github.giannigr.racmc.content.item.RacMcCreativeTabs;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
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
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** ISO-free native actor interaction, real player inventory and ledger, and production payload handlers. */
@GameTestHolder("p130helga")
@PrefixGameTestTemplate(false)
public final class HelgaSaleGameTests {
    private static final long PRICE = 1_000;
    private static final GameProfile RESTART = new GameProfile(
            UUID.fromString("68c64d43-f0eb-4bc8-9d6c-36b097456631"), "helga-restart");
    private static final BlockPos RESTART_PAD = new BlockPos(80, 80, 80);

    @GameTest(template = "empty")
    public static void thresholdsAndIndependentNativeBuyers(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var egg = RacMcItems.HELGA_SPAWN_EGG.get();
        CreativeModeTabs.tryRebuildTabContents(level.enabledFeatures(), false, level.registryAccess());
        var spawnEggs = BuiltInRegistries.CREATIVE_MODE_TAB.get(CreativeModeTabs.SPAWN_EGGS);
        h.assertTrue(spawnEggs.getDisplayItems().stream().anyMatch(stack -> stack.is(egg))
                && RacMcCreativeTabs.RACMC.get().getDisplayItems().stream().anyMatch(stack -> stack.is(egg)),
                "Missing standalone Creative egg");
        try (var survival = new Buyer(h); var creative = new Buyer(h)) {
            var pad = pad(h);
            survival.near(pad);
            h.assertTrue(placement(survival.player, pad) == InteractionResult.FAIL, "Survival placed Helga");
            var actor = place(h, creative, pad);
            creative.player.setGameMode(GameType.CREATIVE);
            h.assertTrue(placement(creative.player, pad) == InteractionResult.FAIL, "Occupied pad placed another Helga");
            h.assertTrue(actor.getPickResult().is(egg), "Pick block did not identify Helga's egg");

            survival.fund(999);
            var denied = survival.open(actor, INSUFFICIENT);
            survival.check(denied, true, INSUFFICIENT);
            survival.stock(0, 999, 1);
            survival.fund(1);
            creative.fund(1001);
            var exact = survival.open(actor, OFFERED);
            var extra = creative.open(actor, OFFERED);
            survival.stock(0, 1000, 2);
            creative.stock(0, 1001, 1);
            creative.check(exact, true, INVALID_SESSION);
            survival.check(exact, true, PURCHASED);
            survival.check(exact, true, INVALID_SESSION);
            creative.check(extra, true, PURCHASED);
            survival.stock(1, 0, 3);
            creative.stock(1, 1, 2);
            h.assertTrue(level.getEntity(actor.getUUID()) == actor && noDrops(h, pad), "Sale removed Helga or dropped an item");
            h.assertTrue(actor.skipAttackInteraction(creative.player), "Creative could not remove Helga");
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void livePossessionCapacityRevisionAndRebuy(GameTestHelper h) throws Exception {
        try (var buyer = new Buyer(h)) {
            var pad = pad(h);
            var actor = place(h, buyer, pad);
            buyer.fund(3000);
            var inventory = buyer.player.getInventory();
            for (int slot : List.of(0, 35, 40)) {
                inventory.setItem(slot, gadget());
                buyer.check(buyer.open(actor, ALREADY_CARRYING), false, CANCELLED);
                inventory.setItem(slot, ItemStack.EMPTY);
            }
            var menu = buyer.player.inventoryMenu;
            menu.setCarried(gadget());
            buyer.check(buyer.open(actor, ALREADY_CARRYING), true, ALREADY_CARRYING);
            menu.setCarried(ItemStack.EMPTY);
            var offer = buyer.open(actor, OFFERED);
            menu.setCarried(gadget());
            buyer.check(offer, true, ALREADY_CARRYING);
            menu.setCarried(ItemStack.EMPTY);
            var storedGadget = new ItemStack(Items.SHULKER_BOX);
            storedGadget.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(gadget())));
            inventory.setItem(2, storedGadget);
            offer = buyer.open(actor, OFFERED);
            h.assertTrue(storedGadget.get(DataComponents.CONTAINER).nonEmptyItems().iterator().next()
                    .is(RacMcItems.SWINGSHOT.get()), "Nested storage did not retain the existing gadget");
            for (int slot = 0; slot < 36; slot++) inventory.setItem(slot, new ItemStack(Items.STONE, 64));
            buyer.check(offer, true, FULL);
            buyer.check(buyer.open(actor, FULL), false, CANCELLED);
            buyer.stock(0, 3000, 1);
            inventory.setItem(35, ItemStack.EMPTY);
            offer = buyer.open(actor, OFFERED);
            buyer.fund(1);
            buyer.check(offer, true, STALE_BALANCE);
            offer = buyer.open(actor, OFFERED);
            buyer.check(offer, true, PURCHASED);
            buyer.stock(1, 2001, 3);
            h.assertTrue(inventory.getItem(35).is(RacMcItems.SWINGSHOT.get())
                    && inventory.offhand.getFirst().isEmpty(), "Stock did not go to the last legal ordinary slot");
            inventory.setItem(35, ItemStack.EMPTY);
            buyer.check(offer, true, INVALID_SESSION);
            buyer.check(buyer.open(actor, OFFERED), true, PURCHASED);
            buyer.stock(1, 1001, 4);
            inventory.setItem(35, ItemStack.EMPTY);
            offer = buyer.open(actor, OFFERED);
            h.assertTrue(Rac1BoltLedger.get(h.getLevel()).tryDebit(buyer.player, 2), "Fixture could not change live funds");
            buyer.check(offer, true, INSUFFICIENT);
            buyer.stock(0, 999, 5);
            h.assertTrue(noDrops(h, pad), "Failed delivery dropped an item");
            actor.discard();
        }
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void cancelledOutOfRangeBlockedAndReplacementOffers(GameTestHelper h) throws Exception {
        try (var buyer = new Buyer(h)) {
            var pad = pad(h);
            var actor = place(h, buyer, pad);
            buyer.fund(1000);
            var cancelled = buyer.open(actor, OFFERED);
            buyer.check(cancelled, false, CANCELLED);
            var current = buyer.open(actor, OFFERED);
            buyer.check(cancelled, true, INVALID_SESSION);
            buyer.player.teleportTo(pad.getX() + 10, pad.getY() + 1, pad.getZ() + .5);
            buyer.check(current, true, INVALID_SESSION);
            buyer.near(pad);
            current = buyer.open(actor, OFFERED);
            var wall = pad.above(2).east();
            h.getLevel().setBlock(wall, Blocks.STONE.defaultBlockState(), 3);
            buyer.check(current, true, INVALID_SESSION);
            h.getLevel().removeBlock(wall, false);
            current = buyer.open(actor, OFFERED);
            buyer.player.setGameMode(GameType.ADVENTURE);
            buyer.check(current, true, INVALID_SESSION);
            for (var mode : List.of(GameType.ADVENTURE, GameType.SPECTATOR)) {
                buyer.player.setGameMode(mode);
                buyer.use(actor, InteractionHand.MAIN_HAND);
                h.assertTrue(buyer.poll(Offer.class, packet -> true) == null, mode + " opened a sale");
            }
            buyer.player.setGameMode(GameType.SURVIVAL);
            buyer.use(actor, InteractionHand.OFF_HAND);
            h.assertTrue(buyer.poll(Offer.class, packet -> true) == null, "Offhand opened a sale");
            current = buyer.open(actor, OFFERED);
            actor.discard();
            var replacement = place(h, buyer, pad);
            buyer.check(current, true, INVALID_SESSION);
            buyer.stock(0, 1000, 1);
            buyer.check(buyer.open(replacement, OFFERED), true, PURCHASED);
            buyer.stock(1, 0, 2);
            replacement.discard();
        }
        h.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void exactExpiryAndFaceBuyer(GameTestHelper h) throws Exception {
        var buyer = new Buyer(h);
        var pad = pad(h);
        for (int x = 1; x <= 2; x++) h.getLevel().setBlock(pad.east(x), Blocks.STONE.defaultBlockState(), 3);
        var actor = place(h, buyer, pad);
        actor.setYRot(0);
        buyer.fund(PRICE);
        var offer = buyer.open(actor, OFFERED);
        h.runAfterDelay(12, () -> h.assertTrue(Math.abs(actor.getYRot() + 90) < 1f
                && Math.abs(actor.visualLookYaw(1)) < 1f, "Helga did not face the buyer"));
        h.runAfterDelay(HelgaSaleServer.OFFER_TICKS, () -> {
            try (buyer) {
                h.assertTrue(h.getLevel().getGameTime() == offer.expiresAt(), "Did not hit exact expiry");
                buyer.check(offer, true, EXPIRED);
                buyer.stock(0, PRICE, 1);
                actor.discard();
                h.succeed();
            }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 300)
    public static void orderlyRestartKeepsSaleButInvalidatesOpenOffer(GameTestHelper h) {
        var level = h.getLevel();
        var server = level.getServer();
        var root = server.getWorldPath(LevelResource.ROOT);
        var proof = root.resolve("helga-fixture-actor.txt");
        var save = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(RESTART.getId() + ".dat");
        var stage = System.getProperty("racmc.helgaStage");
        var chunk = new ChunkPos(RESTART_PAD);
        level.setChunkForced(chunk.x, chunk.z, true);
        h.startSequence().thenWaitUntil(() -> {
            h.assertTrue(level.isPositionEntityTicking(RESTART_PAD) && level.areEntitiesLoaded(chunk.toLong()),
                    "Restart pad is waiting for its forced chunk and entity data");
        }).thenExecute(() -> {
            try (var buyer = new Buyer(h, RESTART)) {
                if ("read".equals(stage)) {
                    h.assertTrue(Files.isRegularFile(proof) && Files.isRegularFile(save), "Reader did not get saved files");
                    var stored = Files.readString(proof).split("\\s+");
                    var actor = (Helga) level.getEntity(UUID.fromString(stored[0]));
                    h.assertTrue(actor != null && actor.position().equals(Vec3.atBottomCenterOf(RESTART_PAD.above()))
                            && actor.getYRot() == Float.parseFloat(stored[1]) && actor.visualLookYaw(1) == 0
                            && actor.visualLookPitch(1) == 0, "Helga's saved pose or transient state was wrong");
                    buyer.stock(1, PRICE, 2);
                    buyer.player.getInventory().clearContent();
                    buyer.near(RESTART_PAD);
                    buyer.check(UUID.fromString(stored[2]), true, INVALID_SESSION);
                    buyer.check(buyer.open(actor, OFFERED), true, PURCHASED);
                    buyer.stock(1, 0, 3);
                } else {
                    h.assertTrue("write".equals(stage) && !Files.exists(proof), "Writer needs a fresh world");
                    level.setBlock(RESTART_PAD, Blocks.STONE.defaultBlockState(), 3);
                    var actor = place(h, buyer, RESTART_PAD);
                    buyer.fund(PRICE * 2);
                    buyer.check(buyer.open(actor, OFFERED), true, PURCHASED);
                    buyer.stock(1, PRICE, 2);
                    var inventory = buyer.player.getInventory();
                    var purchased = inventory.removeItemNoUpdate(0);
                    var outstanding = buyer.open(actor, OFFERED);
                    inventory.setItem(0, purchased);
                    Files.writeString(proof, actor.getUUID() + " " + actor.getYRot() + " " + outstanding.token());
                }
            } catch (Exception failure) {
                throw new IllegalStateException("Helga restart fixture failed", failure);
            }
            h.assertTrue(Files.isRegularFile(save), "PlayerList did not save buyer");
            System.out.println("P130 HELGA RESTART " + stage + " PASS");
        }).thenSucceed();
    }

    private static BlockPos pad(GameTestHelper h) {
        var pad = h.absolutePos(new BlockPos(3, 2, 3));
        h.getLevel().setBlock(pad, Blocks.STONE.defaultBlockState(), 3);
        return pad;
    }

    private static Helga place(GameTestHelper h, Buyer buyer, BlockPos pad) {
        buyer.near(pad);
        buyer.player.setGameMode(GameType.CREATIVE);
        h.assertTrue(placement(buyer.player, pad) == InteractionResult.CONSUME, "Native Creative placement failed");
        buyer.player.setGameMode(GameType.SURVIVAL);
        var actors = h.getLevel().getEntitiesOfClass(Helga.class, new AABB(pad.above()));
        h.assertTrue(actors.size() == 1, "Expected exactly one Helga indexed at " + pad + ", got " + actors.size());
        var actor = actors.getFirst();
        h.assertTrue(actor.getType() == RacMcEntities.HELGA.get(), "Placed wrong actor");
        return actor;
    }

    private static InteractionResult placement(ServerPlayer player, BlockPos pad) {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RacMcItems.HELGA_SPAWN_EGG.get()));
        try {
            var hit = new BlockHitResult(Vec3.atBottomCenterOf(pad.above()), Direction.UP, pad, false);
            return player.getMainHandItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit));
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
    }

    private static boolean noDrops(GameTestHelper h, BlockPos pad) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pad).inflate(4)).isEmpty();
    }

    private static ItemStack gadget() { return new ItemStack(RacMcItems.SWINGSHOT.get()); }

    private static final class Buyer implements AutoCloseable {
        final GameTestHelper h;
        final ServerPlayer player;
        final EmbeddedChannel channel;

        Buyer(GameTestHelper h) { this(h, new GameProfile(UUID.randomUUID(), "helga-probe")); }

        Buyer(GameTestHelper h, GameProfile profile) {
            this.h = h;
            player = Rac1ShopTransactionGameTests.player(h, profile);
            var connection = player.connection.getConnection();
            channel = (EmbeddedChannel) connection.channel();
            var play = ConnectionProtocol.PLAY;
            var setup = new HashMap<>(ChannelAttributes.getPayloadSetup(connection).getChannels(play));
            for (var type : List.of(Offer.TYPE, Decision.TYPE, Result.TYPE)) {
                setup.put(type.id(), new NetworkChannel(type.id(), HelgaSaleNetwork.VERSION));
            }
            ChannelAttributes.setPayloadSetup(connection, new NetworkPayloadSetup(Map.of(play, setup)));
        }

        void near(BlockPos pad) {
            var at = Vec3.atBottomCenterOf(pad.above().east(2));
            player.teleportTo(at.x, at.y, at.z);
            player.setYRot(90);
        }

        void fund(long amount) throws Exception {
            var source = player.createCommandSourceStack().withPermission(4).withSuppressedOutput();
            h.assertTrue(player.server.getCommands().getDispatcher().execute("bolts " + amount, source) == 1,
                    "Canonical fixture command failed");
        }

        void use(Helga actor, InteractionHand hand) {
            player.connection.handleInteract(ServerboundInteractPacket.createInteractionPacket(actor, false, hand));
        }

        Offer open(Helga actor, Status expected) {
            use(actor, InteractionHand.MAIN_HAND);
            h.assertTrue(poll(ClientboundSystemChatPacket.class, packet ->
                    packet.content().getContents() instanceof TranslatableContents text
                            && text.getKey().equals("message.racmc.helga.greeting")) != null, "No native greeting");
            var wire = poll(Offer.class, packet -> true);
            h.assertTrue(wire != null, "No Helga offer packet");
            var offer = roundTrip(Offer.CODEC, wire);
            h.assertTrue(offer.actorId() == actor.getId() && offer.actorUuid().equals(actor.getUUID())
                    && offer.price() == PRICE && offer.quantity() == 1 && offer.status() == expected
                    && offer.expiresAt() == h.getLevel().getGameTime() + HelgaSaleServer.OFFER_TICKS,
                    "Wrong actor, terms, expiry or review status: " + offer);
            return offer;
        }

        void check(Offer offer, boolean confirm, Status expected) { check(offer.token(), confirm, expected); }

        void check(UUID token, boolean confirm, Status expected) {
            var decision = roundTrip(Decision.CODEC, new Decision(token, confirm));
            NetworkRegistry.handleModdedPayload(player.connection, new ServerboundCustomPayloadPacket(decision));
            var wire = poll(Result.class, packet -> packet.token().equals(token));
            h.assertTrue(wire != null && roundTrip(Result.CODEC, wire).status() == expected,
                    "Expected " + expected + ", got " + wire);
        }

        <T> T poll(Class<T> type, Predicate<T> matches) {
            channel.runPendingTasks();
            channel.flushOutbound();
            channel.runPendingTasks();
            for (Object next; (next = channel.readOutbound()) != null;) {
                Object value = next instanceof ClientboundCustomPayloadPacket packet ? packet.payload() : next;
                if (type.isInstance(value) && matches.test(type.cast(value))) return type.cast(value);
            }
            return null;
        }

        private <T> T roundTrip(StreamCodec<FriendlyByteBuf, T> codec, T packet) {
            var buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                codec.encode(buffer, packet);
                var decoded = codec.decode(buffer);
                h.assertTrue(!buffer.isReadable() && decoded.equals(packet), "Helga codec lost data");
                return decoded;
            } finally {
                buffer.release();
            }
        }

        void stock(int gadgets, long bolts, long revision) {
            var ledger = Rac1BoltLedger.get(h.getLevel());
            var count = Rac1AmmoPolicy.count(player.getInventory(), RacMcItems.SWINGSHOT.get());
            h.assertTrue(count == gadgets && ledger.balance(player.getUUID()) == bolts
                    && ledger.revision(player.getUUID()) == revision, "Unexpected Swingshot count or bolt account");
        }

        @Override public void close() {
            player.server.getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
    }
}
