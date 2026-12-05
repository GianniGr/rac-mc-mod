package com.github.giannigr.racmc.gameplay.gold;

import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork.SpendableSnapshot;
import static com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon.BLASTER;
import static com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon.BOMB_GLOVE;
import static com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponCommerce.Status.*;

import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponCommerce;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponNetwork;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponNetwork.Hands;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponNetwork.Self;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.content.item.RacMcCreativeTabs;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltNetwork.Balance;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** Native accounts, inventories, Gold Bolt collection and tracking with embedded play listeners. */
@GameTestHolder("racmc_gold_commerce")
@PrefixGameTestTemplate(false)
public final class Rac1GoldWeaponCommerceGameTests {
    private static final GameProfile PAID = new GameProfile(
            UUID.fromString("6262dce4-478e-4728-8540-ca33c7cb8da1"), "gold_paid");
    private static final GameProfile LEGACY = new GameProfile(
            UUID.fromString("f954658b-88e8-47d1-9875-2d888b7209e9"), "gold_legacy");

    private Rac1GoldWeaponCommerceGameTests() {}

    @GameTest(template = "empty", batch = "gold_creative")
    public static void creativeTabStacksWorkWithoutPurchasing(GameTestHelper h) {
        var level = h.getLevel();
        var site = h.absolutePos(new BlockPos(2, 2, 2));
        try (var actor = new Actor(level, new GameProfile(UUID.randomUUID(), "gold_creative"), site)) {
            var player = actor.player;
            player.setGameMode(GameType.CREATIVE);
            var tab = RacMcCreativeTabs.RACMC.get();
            tab.buildContents(new CreativeModeTab.ItemDisplayParameters(FeatureFlags.DEFAULT_FLAGS, false,
                    level.registryAccess()));
            var entries = tab.getDisplayItems().stream().filter(Rac1GoldWeaponVariants::isCreativeGold).toList();
            h.assertTrue(entries.size() == 10, "Creative tab is missing Gold entries");
            for (var entry : entries) {
                var family = Rac1GoldWeaponVariants.family(entry);
                player.connection.handleSetCreativeModeSlot(new ServerboundSetCreativeModeSlotPacket(36, entry.copy()));
                var held = player.getMainHandItem();
                h.assertTrue(ItemStack.isSameItemSameComponents(entry, held)
                                && Rac1GoldWeaponVariants.isGoldForUse(player, family, held)
                                && !Rac1GoldWeaponVariants.isGoldForUse(player, family, held.copy()),
                        "Creative slot did not equip the exact playable Gold " + family);
                player.getInventory().setItem(40, new ItemStack(held.getItem()));
                h.assertTrue(!Rac1GoldWeaponVariants.isGoldForUse(player, family, player.getOffhandItem()),
                        "A normal Creative stack unexpectedly became Gold");
            }
            var ledger = Rac1BoltLedger.get(level);
            h.assertTrue(ledger.goldWeaponMask(player.getUUID()) == 0 && ledger.balance(player.getUUID()) == 0,
                    "Creative stacks altered the paid account");
            var held = player.getMainHandItem();
            player.setGameMode(GameType.SURVIVAL);
            h.assertTrue(!Rac1GoldWeaponVariants.isGoldForUse(player, Rac1GoldWeaponVariants.family(held), held),
                    "Creative stack bypassed the Survival purchase requirement");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "gold_transaction", timeoutTicks = 300)
    public static void liveFundsPossessionReplayAndPrivacy(GameTestHelper h) {
        var level = h.getLevel();
        level.getServer().getPlayerList().setViewDistance(2);
        var site = h.absolutePos(new BlockPos(2, 2, 2));
        var alice = new Actor(level, new GameProfile(UUID.randomUUID(), "gold_alice"), site);
        var bob = new Actor(level, new GameProfile(UUID.randomUUID(), "gold_bob"), site.east(4));
        var ledger = Rac1BoltLedger.get(level);
        h.startSequence()
                .thenWaitUntil(() -> {
                    alice.pump();
                    bob.pump();
                    var chunkMap = level.getChunkSource().chunkMap;
                    h.assertTrue(chunkMap.getPlayersWatching(alice.player).contains(bob.player)
                                    && chunkMap.getPlayersWatching(bob.player).contains(alice.player),
                            "Expected the buyers to track each other natively before purchase");
                })
                .thenExecute(() -> {
                    try {
                        exercisePurchase(h, alice, bob, ledger, site);
                    } finally {
                        alice.close();
                        bob.close();
                    }
                })
                .thenSucceed();
    }

    private static void exercisePurchase(GameTestHelper h, Actor alice, Actor bob, Rac1BoltLedger ledger, BlockPos site) {
        var a = alice.player;
        var b = bob.player;
        var inventory = a.getInventory();
        inventory.selected = 0;
        for (int slot = 0; slot < inventory.items.size(); slot++) {
            inventory.setItem(slot, new ItemStack(Items.STONE, 64));
        }
        var base = new ItemStack(RacMcItems.BLASTER.get());
        var second = new ItemStack(RacMcItems.BLASTER.get());
        inventory.setItem(0, base);
        inventory.setItem(12, second);
        inventory.setItem(13, new ItemStack(RacMcItems.BOMB_GLOVE.get()));
        inventory.setItem(40, new ItemStack(RacMcItems.BLASTER_AMMO.get(), 3));
        b.setGameMode(GameType.CREATIVE);
        b.getInventory().setItem(40, new ItemStack(RacMcItems.BLASTER.get()));
        fund(a, BLASTER.normalBoltPrice() - 1);
        fund(b, BLASTER.normalBoltPrice());
        collect(h, alice, site, 3);
        var shortQuote = Rac1GoldWeaponCommerce.quote(a, BLASTER);
        h.assertTrue(shortQuote.hasBase() && !shortQuote.owned() && shortQuote.goldAvailable() == 3
                        && shortQuote.normalBalance() == shortQuote.normalPrice() - 1,
                "Both-short quote did not report live personal balances");
        fund(a, 1);
        long before = ledger.revision(a.getUUID());
        h.assertTrue(Rac1GoldWeaponCommerce.confirmAuthorized(a, BLASTER) == SHORT_GOLD
                        && ledger.revision(a.getUUID()) == before,
                "Three Gold Bolts granted an entitlement or changed revision");
        collect(h, alice, site, 1);
        var exact = Rac1GoldWeaponCommerce.quote(a, BLASTER);
        h.assertTrue(exact.goldAvailable() == exact.goldPrice() && exact.normalBalance() == exact.normalPrice(),
                "Exact funds missing after the native fourth pickup");
        ledger.tryDebit(a, 1);
        before = ledger.revision(a.getUUID());
        h.assertTrue(Rac1GoldWeaponCommerce.confirmAuthorized(a, BLASTER) == SHORT_NORMAL
                        && ledger.revision(a.getUUID()) == before,
                "A prior quote failed to recheck the new normal shortfall");
        fund(a, 1);
        inventory.setItem(0, new ItemStack(Items.STONE, 64));
        inventory.setItem(12, new ItemStack(Items.STONE, 64));
        h.assertTrue(Rac1GoldWeaponCommerce.confirmAuthorized(a, BLASTER) == MISSING_BASE,
                "A prior quote or another weapon family bypassed lost base possession");
        inventory.setItem(12, second);
        h.assertTrue(Rac1GoldWeaponCommerce.quote(a, BLASTER).hasBase(),
                "Normal inventory outside the hotbar did not follow ammo ownership parity");
        inventory.setItem(0, base);
        h.assertTrue(Rac1GoldWeaponCommerce.confirmAuthorized(b, BLASTER) == SHORT_GOLD
                        && !ledger.ownsGoldWeapon(b.getUUID(), BLASTER),
                "Creative possession or the neighboring buyer's Gold Bolts granted Gold");

        var priorInventory = inventory.save(new ListTag());
        var pickupRange = a.getBoundingBox().inflate(2);
        var drops = h.getLevel().getEntitiesOfClass(ItemEntity.class, pickupRange).size();
        var progress = Rac1GoldBoltProgress.get(h.getLevel());
        var priorPickups = progress.save(new CompoundTag(), h.getLevel().registryAccess());
        before = ledger.revision(a.getUUID());
        alice.drain();
        bob.drain();
        h.assertTrue(h.getLevel().getChunkSource().chunkMap.getPlayersWatching(a).contains(b),
                "Bob must still track Alice at the pickup/commerce fixture site");
        h.assertTrue(Rac1GoldWeaponCommerce.confirmAuthorized(a, BLASTER) == PURCHASED
                        && ledger.balance(a.getUUID()) == 0 && ledger.revision(a.getUUID()) == before + 1
                        && ledger.ownsGoldWeapon(a.getUUID(), BLASTER)
                        && Rac1GoldWeaponCommerce.quote(a, BLASTER).goldAvailable() == 0,
                "Exact cost did not debit the real wallet and commit one Gold entitlement");
        h.assertTrue(priorInventory.equals(inventory.save(new ListTag()))
                        && inventory.getItem(0) == base && inventory.getItem(12) == second
                        && h.getLevel().getEntitiesOfClass(ItemEntity.class, pickupRange).size() == drops
                        && priorPickups.equals(progress.save(new CompoundTag(), h.getLevel().registryAccess())),
                "Full inventory, base stack object, ammo or Gold Bolt pickup Owners changed during purchase");
        var self = alice.drain();
        var observed = bob.drain();
        h.assertTrue(only(h, self, Self.class).owns(BLASTER) && !only(h, self, Balance.class).pickup()
                        && self.stream().noneMatch(Hands.class::isInstance)
                        && self.stream().noneMatch(Rac1GoldBoltNetwork.PickupFeedback.class::isInstance),
                "Owner purchase lacked a private entitlement/balance snapshot or replayed public/pickup FX");
        var hands = only(h, observed, Hands.class, "Alice's purchase");
        h.assertTrue(hands.actor().equals(a.getUUID()) && hands.mainHand() == BLASTER && hands.offHand() == null
                        && observed.stream().noneMatch(Self.class::isInstance)
                        && observed.stream().noneMatch(Balance.class::isInstance),
                "Observer missed the displayed family or received private account data");

        h.assertTrue(Rac1GoldWeaponCommerce.confirmAuthorized(a, BLASTER) == ALREADY_OWNED
                        && ledger.revision(a.getUUID()) == before + 1
                        && alice.drain().isEmpty() && bob.drain().isEmpty(),
                "Replayed purchase reissued a debit or presentation");
        inventory.setItem(0, new ItemStack(Items.STONE, 64));
        Rac1GoldWeaponNetwork.Sync.tick(new PlayerTickEvent.Post(a));
        h.assertTrue(only(h, bob.drain(), Hands.class, "Alice put away the displayed copy").mainHand() == null
                        && ledger.ownsGoldWeapon(a.getUUID(), BLASTER),
                "Removing the displayed base did not clear public state, or lost the private entitlement");
        inventory.setItem(40, inventory.removeItemNoUpdate(12));
        Rac1GoldWeaponNetwork.Sync.tick(new PlayerTickEvent.Post(a));
        h.assertTrue(only(h, bob.drain(), Hands.class, "Alice equipped the second copy offhand").offHand() == BLASTER,
                "A different copy in the offhand did not use the paid family");
        collect(h, alice, site, 1);
        h.assertTrue(progress.count(a.getUUID()) == 5 && Rac1GoldWeaponCommerce.quote(a, BLASTER).goldAvailable() == 1
                        && only(h, alice.drain(), Rac1GoldBoltNetwork.PickupFeedback.class).revision() == 5,
                "First pickup after spending did not continue pickup revision or spendable Gold correctly");
        collect(h, bob, site.east(4), 4);
        alice.drain();
        bob.drain();
        h.assertTrue(Rac1GoldWeaponCommerce.confirmAuthorized(b, BLASTER) == PURCHASED
                        && ledger.ownsGoldWeapon(b.getUUID(), BLASTER) && ledger.balance(b.getUUID()) == 0
                        && ledger.revision(a.getUUID()) == before + 1 && progress.count(a.getUUID()) == 5,
                "Creative offhand owner could not pay independently for the same family");
        h.assertTrue(only(h, bob.drain(), Self.class).owns(BLASTER)
                        && only(h, alice.drain(), Hands.class, "Bob's offhand purchase").offHand() == BLASTER,
                "Second buyer's success was sent to the wrong entity or audience");
        fund(a, BOMB_GLOVE.normalBoltPrice());
        h.assertTrue(Rac1GoldWeaponCommerce.confirmAuthorized(a, BOMB_GLOVE) == SHORT_GOLD
                        && ledger.balance(a.getUUID()) == BOMB_GLOVE.normalBoltPrice()
                        && !ledger.ownsGoldWeapon(a.getUUID(), BOMB_GLOVE),
                "Another offer treated the collected total as spendable");
        var stalePlayer = new ServerPlayer(a.server, a.serverLevel(), a.getGameProfile(), ClientInformation.createDefault());
        h.assertTrue(Rac1GoldWeaponCommerce.confirmAuthorized(stalePlayer, BOMB_GLOVE) == INVALID_BUYER,
                "A detached server player with the same UUID acquired purchase authority");
    }

    @GameTest(template = "empty", batch = "gold_restart")
    public static void paidAndLegacyAccountsSurviveNativeRestart(GameTestHelper h) {
        var level = h.getLevel();
        var site = h.absolutePos(new BlockPos(2, 2, 2));
        var players = level.getServer().getWorldPath(LevelResource.PLAYER_DATA_DIR);
        boolean reader = "read".equals(System.getProperty("racmc.goldWeaponStage"));
        h.assertTrue(Files.isRegularFile(players.resolve(PAID.getId() + ".dat")) == reader
                        && Files.isRegularFile(players.resolve(LEGACY.getId() + ".dat")) == reader,
                "Writer needs a fresh world and reader must load the actual copied world");
        var ledger = Rac1BoltLedger.get(level);
        try (var paid = new Actor(level, PAID, site); var legacy = new Actor(level, LEGACY, site.east(4))) {
            if (reader) {
                var quote = Rac1GoldWeaponCommerce.quote(paid.player, BOMB_GLOVE);
                var oldAccount = Rac1GoldWeaponCommerce.quote(legacy.player, BOMB_GLOVE);
                h.assertTrue(quote.owned() && quote.hasBase() && quote.normalBalance() == 1 && quote.goldAvailable() == 1
                                && ledger.revision(PAID.getId()) == 2 && Rac1GoldBoltProgress.collected(level, PAID.getId()) == 1
                                && only(h, paid.loginTraffic, SpendableSnapshot.class).balance() == 1
                                && only(h, paid.loginTraffic, Self.class).owns(BOMB_GLOVE),
                        "Restart lost the durable owner mask, normal debit, Gold grant or untouched collection");
                h.assertTrue(!oldAccount.owned() && oldAccount.hasBase() && oldAccount.normalBalance() == 7
                                && oldAccount.goldAvailable() == 0
                                && only(h, legacy.loginTraffic, SpendableSnapshot.class).balance() == 0
                                && only(h, legacy.loginTraffic, Self.class).ownedMask() == 0,
                        "Legacy account without paid flags failed to load empty");
                h.assertTrue(Rac1GoldWeaponCommerce.confirmAuthorized(paid.player, BOMB_GLOVE) == ALREADY_OWNED
                                && ledger.balance(PAID.getId()) == 1,
                        "Duplicate confirmation after reader restart spent again");
            } else {
                paid.player.getInventory().setItem(40, new ItemStack(RacMcItems.BOMB_GLOVE.get()));
                legacy.player.getInventory().setItem(18, new ItemStack(RacMcItems.BOMB_GLOVE.get()));
                fund(paid.player, BOMB_GLOVE.normalBoltPrice() + 1);
                fund(legacy.player, 7);
                var server = level.getServer();
                var commands = server.getCommands();
                var source = paid.player.createCommandSourceStack().withSuppressedOutput();
                var id = paid.player.getUUID();
                commands.performPrefixedCommand(source.withPermission(0), "goldbolts 4");
                commands.performPrefixedCommand(source.withPermission(2), "goldbolts 0");
                h.assertTrue(ledger.availableGoldBolts(id, 0) == 0
                                && paid.drain().stream().noneMatch(SpendableSnapshot.class::isInstance),
                        "Invalid command granted Gold Bolts or sent a wallet update");
                commands.performPrefixedCommand(source.withPermission(2), "goldbolts 2");
                var selfGrant = paid.drain();
                h.assertTrue(ledger.availableGoldBolts(id, 0) == 2
                                && only(h, selfGrant, SpendableSnapshot.class).balance() == 2
                                && selfGrant.stream().noneMatch(Rac1GoldBoltNetwork.PickupFeedback.class::isInstance),
                        "Self command did not quietly sync exactly two Gold Bolts");
                commands.performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                        "goldbolts " + PAID.getName() + " 2");
                var targetGrant = paid.drain();
                h.assertTrue(ledger.availableGoldBolts(id, 0) == 4
                                && ledger.availableGoldBolts(LEGACY.getId(), 0) == 0
                                && Rac1GoldBoltProgress.collected(level, id) == 0 && ledger.revision(id) == 1
                                && only(h, targetGrant, SpendableSnapshot.class).balance() == 4
                                && targetGrant.stream().noneMatch(Rac1GoldBoltNetwork.PickupFeedback.class::isInstance)
                                && legacy.drain().stream().noneMatch(SpendableSnapshot.class::isInstance),
                        "Targeted grant was not private spendable currency independent of pickup progress");
                collect(h, paid, site, 1);
                var pickup = paid.drain();
                h.assertTrue(only(h, pickup, SpendableSnapshot.class).balance() == 5
                                && only(h, pickup, Rac1GoldBoltNetwork.PickupFeedback.class).count() == 1,
                        "World pickup did not sync both the wallet and collectible progress");
                h.assertTrue(Rac1GoldWeaponCommerce.confirmAuthorized(paid.player, BOMB_GLOVE) == PURCHASED,
                         "Writer failed to purchase with granted Gold Bolts");
                h.assertTrue(only(h, paid.drain(), SpendableSnapshot.class).balance() == 1,
                        "Purchase did not refresh the wallet after spending four Gold Bolts");
            }
        }
        System.out.println("P135 NATIVE RESTART " + (reader ? "READ" : "WRITE") + " PASS");
        h.succeed();
    }

    private static void collect(GameTestHelper h, Actor owner, BlockPos site, int amount) {
        var level = h.getLevel();
        int before = Rac1GoldBoltProgress.collected(level, owner.player.getUUID());
        owner.at(site);
        owner.player.setOnGround(false);
        for (int i = 0; i < amount; i++) {
            var state = RacMcBlocks.GOLD_BOLT.get().defaultBlockState();
            level.setBlockAndUpdate(site, state);
            var bolt = (Rac1GoldBoltBlockEntity) level.getBlockEntity(site);
            Rac1GoldBoltBlockEntity.tick(level, site, state, bolt);
            h.assertTrue(level.getBlockState(site).isAir(), "Native Gold Bolt was not collected");
        }
        h.assertTrue(Rac1GoldBoltProgress.collected(level, owner.player.getUUID()) == before + amount,
                "Native Gold Bolt count did not increase for the intended player");
    }

    private static void fund(ServerPlayer player, long amount) {
        player.server.getCommands().performPrefixedCommand(
                player.createCommandSourceStack().withPermission(2).withSuppressedOutput(), "bolts " + amount);
    }

    private static <T> T only(GameTestHelper h, List<Object> traffic, Class<T> type) {
        return only(h, traffic, type, "private packet delivery");
    }

    private static <T> T only(GameTestHelper h, List<Object> traffic, Class<T> type, String step) {
        var found = traffic.stream().filter(type::isInstance).map(type::cast).toList();
        h.assertTrue(found.size() == 1, step + ": expected one " + type.getSimpleName() + ", traffic " + traffic);
        return found.getFirst();
    }

    private static final class Actor implements AutoCloseable {
        final ServerPlayer player;
        final EmbeddedChannel channel;
        final List<Object> loginTraffic;

        Actor(ServerLevel level, GameProfile profile, BlockPos position) {
            var client = ClientInformation.createDefault();
            player = new ServerPlayer(level.getServer(), level, profile, client);
            var connection = new Connection(PacketFlow.SERVERBOUND);
            channel = new EmbeddedChannel(connection);
            NetworkRegistry.configureMockConnection(connection);
            level.getServer().getPlayerList().placeNewPlayer(connection, player,
                    new CommonListenerCookie(profile, 0, client, false, ConnectionType.NEOFORGE));
            // Acknowledging the initial vanilla teleport after moving would restore the spawn position.
            loginTraffic = drain();
            at(position);
        }

        void at(BlockPos position) {
            player.serverLevel().setBlockAndUpdate(position.below(), Blocks.STONE.defaultBlockState());
            player.setPos(Vec3.atBottomCenterOf(position));
            player.setDeltaMovement(Vec3.ZERO);
            player.serverLevel().getChunkSource().move(player);
        }

        void pump() {
            player.connection.chunkSender.sendNextChunks(player);
            player.serverLevel().getChunkSource().move(player);
            drain();
        }

        List<Object> drain() {
            channel.flushOutbound();
            channel.runPendingTasks();
            var traffic = new ArrayList<>();
            Object packet;
            while ((packet = channel.readOutbound()) != null) {
                if (packet instanceof ClientboundChunkBatchFinishedPacket) {
                    player.connection.chunkSender.onChunkBatchReceivedByClient(64);
                } else if (packet instanceof ClientboundPlayerPositionPacket position) {
                    player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(position.getId()));
                } else if (packet instanceof ClientboundCustomPayloadPacket custom) {
                    traffic.add(custom.payload());
                }
            }
            return traffic;
        }

        @Override public void close() {
            player.server.getPlayerList().remove(player);
            channel.finishAndReleaseAll();
        }
    }
}
