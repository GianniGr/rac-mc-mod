package com.github.giannigr.racmc.novalis;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.loot.Rac1BoltLedger;
import com.github.giannigr.racmc.story.StoryMission;
import com.github.giannigr.racmc.story.StoryServer;
import java.util.List;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** Personal source receipts for downstream travel, ship, checkpoint and mechanism authorities. */
public final class NovalisNpcProgress {
    public static final int INFOBOT_PRICE = 500;
    public static final ResourceLocation ARIDIA_INFOBOT = id("novalis/aridia_infobot");
    public static final ResourceLocation KERWAN = id("planet/kerwan");
    public static final ResourceLocation REPLACEMENT_SHIP = id("novalis/replacement_ship");
    public static final ResourceLocation CHAIRMAN_CHECKPOINT = id("novalis/chairman_checkpoint");
    public static final ResourceLocation BRIDGE = id("novalis/chairman_bridge");
    private static final ResourceLocation SPEAK = id("novalis/speak_to_chairman");
    public static final StoryMission CHAIRMAN = new StoryMission(id("novalis/chairman"), Set.of(),
            List.of(new StoryMission.Objective(SPEAK, 1)), Set.of(KERWAN),
            Set.of(REPLACEMENT_SHIP, CHAIRMAN_CHECKPOINT, BRIDGE));

    private NovalisNpcProgress() {}

    public static boolean hasAridiaCoordinates(ServerPlayer player) {
        return Rac1BoltLedger.get(player.serverLevel()).ownsPaidEntitlement(player.getUUID(), ARIDIA_INFOBOT);
    }

    static void talkToPlumber(ServerPlayer player, NovalisNpc npc) {
        if (npc.site() != NovalisNpcSite.PLUMBER || !npc.available(player)) return;
        if (hasAridiaCoordinates(player)) {
            say(player, "Plumber: You've already bought the Aridia Infobot.");
        } else if (!player.isShiftKeyDown()) {
            say(player, "Plumber: Aridia Infobot, " + INFOBOT_PRICE + " bolts. Sneak and use to buy.");
        } else {
            var ledger = Rac1BoltLedger.get(player.serverLevel());
            switch (ledger.buyEntitlement(player, ARIDIA_INFOBOT, INFOBOT_PRICE)) {
                case PURCHASED -> say(player, "Aridia Infobot acquired.");
                case ALREADY_OWNED -> say(player, "Plumber: You've already bought the Aridia Infobot.");
                case INSUFFICIENT -> say(player, "You need " + INFOBOT_PRICE + " bolts to buy the Infobot.");
            }
        }
    }

    static void talkToChairman(ServerPlayer player, NovalisNpc npc) {
        if (npc.site() != NovalisNpcSite.CHAIRMAN || !npc.available(player)) return;
        var story = StoryServer.get(player.server);
        if (story.receipts(player).containsKey(CHAIRMAN.id())) {
            say(player, "Chairman: You already have the coordinates for Kerwan.");
            return;
        }
        var run = story.open(player, CHAIRMAN).orElse(null);
        if (run == null) {
            say(player, "Chairman: We can talk once your current story activity is finished.");
            return;
        }
        try {
            // This conversation is the non-combat objective. The native use witnesses only its actor.
            if (story.start(player, run)
                    && story.accept(player, run, SPEAK, npc.getUUID(), Set.of(),
                            () -> npc.available(player)) == StoryServer.ActionResult.COMPLETED) {
                NovalisRoomVisit.earnChairmanCheckpoint(player);
                say(player, "Chairman: Thank you. Here are the coordinates for Kerwan.");
            }
        } finally {
            story.leave(player, run);
        }
    }

    private static ResourceLocation id(String key) {
        return ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, key);
    }

    private static void say(ServerPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), false);
    }
}
