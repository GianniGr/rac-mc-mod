package com.github.giannigr.racmc.gameplay.shop;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveItem;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveMine;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveStock;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopPurchases.Status.*;
import static com.github.giannigr.racmc.gameplay.shop.Rac1ShopTransactionGameTests.*;

/** ISO-free native-world contracts for the Mine Glove and its shared integration seams. */
@GameTestHolder("p76mine")
@PrefixGameTestTemplate(false)
public final class MineGloveGameTests {
    private static final Rac1ShopOffer STOCK = Rac1ShopOffer.valueOf("MINE_GLOVE");
    private MineGloveGameTests() {}

    @GameTest(template = "empty", batch = "p76_input")
    public static void nativeCastCommitsExactlyOneDedicatedRound(GameTestHelper h) {
        var owner = player(h);
        place(h, owner, 2.5, 2, 1.5);
        var item = equip(owner);
        var inv = owner.getInventory();
        inv.setItem(1, new ItemStack(Items.ARROW, 64));
        try {
            h.assertTrue(item.use(h.getLevel(), owner, InteractionHand.OFF_HAND).getResult() == InteractionResult.PASS,
                    "Offhand accepted");
            h.assertTrue(item.use(h.getLevel(), owner, InteractionHand.MAIN_HAND).getResult() == InteractionResult.FAIL,
                    "Vanilla arrows loaded the Mine Glove");
            owner.getCooldowns().removeCooldown(item);
            owner.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(RacMcItems.MINE_GLOVE_AMMO.get(), 2));
            inv.setItem(2, new ItemStack(RacMcItems.MINE_GLOVE_AMMO.get(), 5));
            begin(h, owner, item);
            owner.releaseUsingItem();
            marker(owner, item);
            h.assertTrue(mines(h, owner).isEmpty() && count(owner) == 7, "Aborted windup charged or spawned");

            var rejected = new ArrayList<MineGloveMine>();
            Consumer<EntityJoinLevelEvent> refuse = e -> {
                if (e.getEntity() instanceof MineGloveMine mine && mine.getOwner() == owner) {
                    rejected.add(mine);
                    e.setCanceled(true);
                }
            };
            NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, refuse);
            try {
                begin(h, owner, item);
                marker(owner, item);
                owner.releaseUsingItem();
            } finally {
                NeoForge.EVENT_BUS.unregister(refuse);
            }
            h.assertTrue(rejected.size() == 1 && count(owner) == 7 && mines(h, owner).isEmpty(),
                    "Rejected native spawn did not refund");
            begin(h, owner, item);
            marker(owner, item);
            marker(owner, item);
            h.assertTrue(mines(h, owner).size() == 1 && owner.getOffhandItem().getCount() == 1
                    && inv.getItem(2).getCount() == 5 && inv.getItem(1).getCount() == 64,
                    "Admitted cast did not spend exactly one offhand mine");
            owner.releaseUsingItem();
            owner.getCooldowns().removeCooldown(item);
            inv.setItem(2, ItemStack.EMPTY);
            owner.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
            owner.setGameMode(GameType.CREATIVE);
            begin(h, owner, item);
            marker(owner, item);
            h.assertTrue(mines(h, owner).size() == 2 && count(owner) == 0, "Creative cast required or added ammo");
        } finally {
            owner.server.getPlayerList().remove(owner);
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "p76_life", timeoutTicks = 120)
    public static void mineSettlesArmsAndSeeksFromNativeTicks(GameTestHelper h) {
        floor(h);
        var owner = player(h);
        place(h, owner, .5, 2, .5);
        var item = equip(owner);
        owner.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(RacMcItems.MINE_GLOVE_AMMO.get(), 1));
        begin(h, owner, item);
        marker(owner, item);
        var mine = mines(h, owner).getFirst();
        mine.setPos(h.absoluteVec(new Vec3(2.5, 2.5, 1.5)));
        mine.setDeltaMovement(Vec3.ZERO);
        var target = h.spawnWithNoFreeWill(EntityType.PIG, new BlockPos(2, 2, 4));
        var sequence = h.startSequence();
        sequence.thenWaitUntil(() -> h.assertTrue(mine.phase() == MineGloveMine.Phase.ARMED
                || mine.phase() == MineGloveMine.Phase.SEEKING, "Mine hasn't landed and armed"));
        sequence.thenWaitUntil(() -> h.assertTrue(mine.phase() == MineGloveMine.Phase.SEEKING && !mine.isRemoved(),
                "Mine hasn't started seeking; phase=" + mine.phase() + ", removed=" + mine.isRemoved()
                        + ", target distance=" + mine.distanceTo(target) + ", target alive=" + target.isAlive()
                        + ", owner alive=" + owner.isAlive() + ", attached=" + !owner.hasDisconnected()));
        sequence.thenWaitUntil(() -> h.assertTrue(mine.isRemoved() && target.getHealth() < target.getMaxHealth(),
                "Mine hasn't detonated at the target"));
        sequence.thenExecute(() -> owner.server.getPlayerList().remove(owner)).thenSucceed();
    }

    @GameTest(template = "empty", batch = "p76_crate", timeoutTicks = 45)
    public static void flightUsesNativeCrateProtectionAndSinglePickup(GameTestHelper h) {
        var owner = player(h);
        place(h, owner, .5, 1, .5);
        var item = equip(owner);
        owner.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(RacMcItems.MINE_GLOVE_AMMO.get(), 2));
        var position = h.absolutePos(new BlockPos(2, 2, 3));
        var crate = RacMcBlocks.crate(Rac1Crates.AMMO).get().defaultBlockState();
        h.getLevel().setBlock(position.below(), Blocks.STONE.defaultBlockState(), 3);
        h.getLevel().setBlock(position, crate, 3);
        var attempts = new ArrayList<ServerPlayer>();
        Consumer<BlockEvent.BreakEvent> veto = event -> {
            if (event.getPos().equals(position) && event.getPlayer() == owner) {
                attempts.add(owner);
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(BlockEvent.BreakEvent.class, veto);
        var pickup = new ArrayList<ItemStack>();
        Consumer<EntityJoinLevelEvent> collect = event -> {
            if (event.getLevel() == h.getLevel() && event.getEntity() instanceof ItemEntity entity
                    && entity.position().equals(Vec3.atBottomCenterOf(position))) pickup.add(entity.getItem().copy());
        };
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent.class, collect);
        var first = impact(h, owner, item, position);
        h.runAtTickTime(5, () -> {
            NeoForge.EVENT_BUS.unregister(veto);
            h.assertTrue(first.isRemoved() && attempts.size() == 1 && pickup.isEmpty()
                    && h.getLevel().getBlockState(position) == crate, "Protected ammo crate was changed, or contact repeated");
            owner.getCooldowns().removeCooldown(item);
            impact(h, owner, item, position);
        });
        h.runAtTickTime(10, () -> {
            NeoForge.EVENT_BUS.unregister(collect);
            try {
                h.assertTrue(h.getLevel().getBlockState(position).isAir() && pickup.size() == 1
                        && pickup.getFirst().is(RacMcItems.MINE_GLOVE_AMMO.get()),
                        "A permitted direct hit didn't route the native Mine Glove pickup");
                int units = pickup.getFirst().getCount();
                h.assertTrue(units == MineGloveStock.PICKUP || units == 2 * MineGloveStock.PICKUP,
                        "Ordinary crate did not pay a single or double Mine Glove bundle");
                h.assertTrue(h.getLevel().getBlockState(position.below()).is(Blocks.STONE),
                        "Blast damaged generic terrain");
            } finally {
                owner.server.getPlayerList().remove(owner);
            }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "p76_shop")
    public static void nativeKioskAndOwnedPdaUseSourceStock(GameTestHelper h) {
        var owner = player(h);
        try {
            h.assertTrue(STOCK.wireId() == 6 && STOCK.previewAvailability(), "Wrong Mine Glove stock identity");
            var pos = vendor(h, owner);
            fund(h, owner, 8000);
            owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(RacMcItems.PDA.get()));
            var pda = Rac1PdaServer.get(owner.server);
            h.assertTrue(pda.open(owner, InteractionHand.MAIN_HAND), "Owned-PDA fixture failed to open");
            var portable = pdaToken(owner);
            h.assertTrue(pda.quote(owner, portable, 1, STOCK, 1).status() == STALE_OFFER,
                    "PDA offered unowned stock");
            var kiosk = Rac1ShopTransactionServer.get(owner.server).open(owner, pos).orElseThrow().token();
            var buy = quote(owner, kiosk, 1, 1);
            h.assertTrue(buy != null && buy.price() == 7500 && buy.deliveredAmmo() == 25, "Wrong first fill or price");
            h.assertTrue(wire(owner, new Rac1ShopNetwork.Command(kiosk, 2, Rac1ShopNetwork.Action.BUY, 0,
                    buy.id())).result().status() == PURCHASED && count(owner) == 25, "Native kiosk purchase did not commit");
            owner.getInventory().setItem(40, new ItemStack(RacMcItems.MINE_GLOVE_AMMO.get(), 24));
            h.assertTrue(pda.quote(owner, portable, 2, STOCK, 2).status() == STOCK_CAP, "PDA has the wrong cap");
            var refill = quote(owner, kiosk, 3, 1);
            h.assertTrue(refill != null && refill.price() == 5 && refill.currentAmmo() == 49, "Kiosk refill mismatch");
            var remote = pda.quote(owner, portable, 3, STOCK, 1).quote();
            h.assertTrue(remote != null && remote.price() == 15 && remote.currentAmmo() == 49, "PDA refill mismatch");
            h.assertTrue(pda.buy(owner, portable, 4, remote.id()).status() == PURCHASED && count(owner) == 50,
                    "PDA did not commit exact cap");
            h.assertTrue(pda.quote(owner, portable, 5, STOCK, 1).status() == STOCK_CAP
                    && Rac1BoltLedger.get(h.getLevel()).balance(owner.getUUID()) == 485, "Cap or native debit mismatch");
        } finally {
            owner.server.getPlayerList().remove(owner);
        }
        h.succeed();
    }

    private static void floor(GameTestHelper h) {
        for (int x = -2; x <= 8; x++) for (int z = -2; z <= 8; z++)
            h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
    }

    private static MineGloveItem equip(ServerPlayer owner) {
        var item = RacMcItems.MINE_GLOVE.get();
        owner.getInventory().clearContent();
        owner.getInventory().selected = 0;
        owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        return item;
    }

    private static void place(GameTestHelper h, ServerPlayer owner, double x, double y, double z) {
        var pos = h.absoluteVec(new Vec3(x, y, z));
        owner.teleportTo(pos.x, pos.y, pos.z);
        owner.setYRot(0);
        owner.setXRot(0);
    }

    private static int count(ServerPlayer owner) { return STOCK.stock().count(owner.getInventory()); }

    private static void begin(GameTestHelper h, ServerPlayer owner, MineGloveItem item) {
        h.assertTrue(item.use(h.getLevel(), owner, InteractionHand.MAIN_HAND).getResult() == InteractionResult.CONSUME
                && owner.isUsingItem(), "Native main hand did not start");
    }

    private static void marker(ServerPlayer owner, MineGloveItem item) {
        item.onUseTick(owner.level(), owner, owner.getMainHandItem(),
                MineGloveItem.USE_DURATION - MineGloveItem.WINDUP_TICKS + 1);
    }

    private static List<MineGloveMine> mines(GameTestHelper h, ServerPlayer owner) {
        var at = owner.position();
        return h.getLevel().getEntitiesOfClass(MineGloveMine.class, new AABB(at, at).inflate(16),
                mine -> mine.getOwner() == owner);
    }

    private static MineGloveMine impact(GameTestHelper h, ServerPlayer owner, MineGloveItem item, BlockPos pos) {
        begin(h, owner, item);
        marker(owner, item);
        owner.releaseUsingItem();
        var mine = mines(h, owner).getFirst();
        mine.setPos(pos.getX() + .5, pos.getY() + .45, pos.getZ() - .22);
        mine.setDeltaMovement(new Vec3(0, 0, .35));
        return mine;
    }

    private static Rac1ShopPurchases.Quote quote(ServerPlayer owner, UUID token, int sequence, int amount) {
        return wire(owner, new Rac1ShopNetwork.Command(token, sequence, Rac1ShopNetwork.Action.QUOTE,
                amount, null, STOCK)).result().quote();
    }

    private static UUID pdaToken(ServerPlayer owner) {
        var channel = (EmbeddedChannel) owner.connection.getConnection().channel();
        channel.runPendingTasks();
        for (Object value; (value = channel.readOutbound()) != null;)
            if (value instanceof ClientboundCustomPayloadPacket packet
                    && packet.payload() instanceof Rac1PdaNetwork.Opened opened) return opened.token();
        throw new IllegalStateException("Missing native PDA token");
    }
}
