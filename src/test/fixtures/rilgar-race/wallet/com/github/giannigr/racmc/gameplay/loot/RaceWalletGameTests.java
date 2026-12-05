package com.github.giannigr.racmc.gameplay.loot;

import static com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger.RaceCredit.*;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** Separate write and read launches against a private world. Use a copy of the clean writer save. */
@GameTestHolder("p127wallet")
@PrefixGameTestTemplate(false)
public final class RaceWalletGameTests {
    private static final UUID RACE = UUID.fromString("4196b2d8-c7e4-4c93-81b8-3f680bcb9d0a");
    private static final UUID FIRST = UUID.fromString("1204c4a4-aad3-4635-a4df-ee70163e0e46");
    private static final UUID SECOND = UUID.fromString("9426b2d9-08ac-455b-9fd5-d5568ac93510");
    private static final UUID THIRD = UUID.fromString("18728487-daec-4706-906c-73659cea8e74");
    private static final UUID FOURTH = UUID.fromString("9fe27fb5-6d63-4d34-a1a6-33e9b29efa11");

    @GameTest(template = "empty")
    public static void canonicalRaceReceiptsAfterRestart(GameTestHelper test) {
        var level = test.getLevel();
        var ledger = Rac1BoltLedger.get(level);
        var stage = System.getProperty("racmc.raceWalletStage");
        if ("write".equals(stage)) {
            test.assertTrue(ledger.balance(FIRST) == 0 && ledger.balance(THIRD) == 0, "writer must use a fresh save");
            test.assertTrue(ledger.credit(FIRST, 17) && ledger.credit(THIRD, Long.MAX_VALUE - 499), "fixture seed");
            test.assertTrue(ledger.confirmRaceFinish(RACE, FIRST, 1) == PAID
                    && ledger.confirmRaceFinish(RACE, SECOND, 2) == PAID
                    && ledger.confirmRaceFinish(RACE, THIRD, 3) == PENDING
                    && ledger.confirmRaceFinish(RACE, FOURTH, 4) == NONE, "unexpected award decision");
        } else {
            test.assertTrue("read".equals(stage), "specify a write or read stage");
            test.assertTrue(ledger.confirmRaceFinish(RACE, FIRST, 1) == ALREADY_PAID
                    && ledger.confirmRaceFinish(RACE, SECOND, 2) == ALREADY_PAID
                    && ledger.confirmRaceFinish(RACE, THIRD, 1) == PENDING, "canonical restart lost the receipts");
        }
        test.assertTrue(ledger.balance(FIRST) == 2017 && ledger.revision(FIRST) == 2
                && ledger.balance(SECOND) == 1000 && ledger.revision(SECOND) == 1
                && ledger.balance(THIRD) == Long.MAX_VALUE - 499 && ledger.revision(THIRD) == 1
                && ledger.balance(FOURTH) == 0 && ledger.revision(FOURTH) == 0, "incorrect exact balances or revisions");
        if ("read".equals(stage)) {
            var profile = new GameProfile(THIRD, "P127Wallet");
            var cookie = CommonListenerCookie.createInitial(profile, false);
            var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
            var connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(connection);
            NetworkRegistry.configureMockConnection(connection);
            player.server.getPlayerList().placeNewPlayer(connection, player, cookie);
            test.assertTrue(ledger.tryDebit(player, 1) && ledger.balance(THIRD) == Long.MAX_VALUE
                    && ledger.revision(THIRD) == 3 && ledger.confirmRaceFinish(RACE, THIRD, 3) == ALREADY_PAID,
                    "spending didn't settle the original 500 Bolt award exactly once");
            player.server.getPlayerList().remove(player);
        }
        System.out.printf("P127 NATIVE WALLET %s PASS%n", stage);
        test.succeed();
    }
}
