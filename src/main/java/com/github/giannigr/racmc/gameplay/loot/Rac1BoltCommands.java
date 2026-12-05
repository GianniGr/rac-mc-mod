package com.github.giannigr.racmc.gameplay.loot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltProgress;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import java.util.Collection;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/** Operator-only grants for testing and administration. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class Rac1BoltCommands {
    private Rac1BoltCommands() {}

    @SubscribeEvent
    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("bolts")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("amount", LongArgumentType.longArg(1))
                        .executes(context -> grant(context.getSource(), LongArgumentType.getLong(context, "amount"),
                                List.of(context.getSource().getPlayerOrException()))))
                .then(Commands.argument("targets", EntityArgument.players())
                        .then(Commands.argument("amount", LongArgumentType.longArg(1))
                                .executes(context -> grant(context.getSource(),
                                        LongArgumentType.getLong(context, "amount"),
                                        EntityArgument.getPlayers(context, "targets"))))));
        event.getDispatcher().register(Commands.literal("goldbolts")
                .requires(source -> source.hasPermission(2))
                .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                        .executes(context -> grantGold(context.getSource(),
                                IntegerArgumentType.getInteger(context, "amount"),
                                List.of(context.getSource().getPlayerOrException()))))
                .then(Commands.argument("targets", EntityArgument.players())
                        .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                                .executes(context -> grantGold(context.getSource(),
                                        IntegerArgumentType.getInteger(context, "amount"),
                                        EntityArgument.getPlayers(context, "targets"))))));
    }

    private static int grant(CommandSourceStack source, long amount, Collection<ServerPlayer> targets) {
        int credited = 0;
        for (var player : targets) {
            var ledger = Rac1BoltLedger.get(player.serverLevel());
            if (!ledger.credit(player.getUUID(), amount)) {
                source.sendFailure(Component.translatable("commands.racmc.bolts.overflow",
                        player.getDisplayName()));
                continue;
            }
            Rac1BoltNetwork.send(player, ledger, false);
            long total = ledger.balance(player.getUUID());
            source.sendSuccess(() -> Component.translatable("commands.racmc.bolts.added",
                    amount, player.getDisplayName(), total), false);
            credited++;
        }
        return credited;
    }

    private static int grantGold(CommandSourceStack source, int amount, Collection<ServerPlayer> targets) {
        int credited = 0;
        for (var player : targets) {
            var level = player.serverLevel();
            var ledger = Rac1BoltLedger.get(level);
            var id = player.getUUID();
            int collected = Rac1GoldBoltProgress.collected(level, id);
            if (!ledger.creditGoldBolts(id, amount, collected)) {
                source.sendFailure(Component.translatable("commands.racmc.goldbolts.overflow",
                        player.getDisplayName()));
                continue;
            }
            int available = ledger.availableGoldBolts(id, collected);
            Rac1GoldBoltNetwork.syncSpendable(player);
            source.sendSuccess(() -> Component.translatable("commands.racmc.goldbolts.added",
                    amount, player.getDisplayName(), available), false);
            credited++;
        }
        return credited;
    }
}
