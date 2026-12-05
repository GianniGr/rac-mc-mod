package com.github.giannigr.racmc.gameplay.weapons.taunter;

import com.github.giannigr.racmc.games.rac1.asset.Rac1CrateDefinition;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.content.block.Rac1ExplosiveFuse;
import com.github.giannigr.racmc.content.block.Rac1FallingExplosive;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.loot.Rac1BoltLedger;
import com.mojang.authlib.GameProfile;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Opt-in dedicated server tests through native GameMode Use with local authoritative account fixtures. */
@GameTestHolder("racmc_taunter")
@PrefixGameTestTemplate(false)
public final class TaunterGameTests {
    private TaunterGameTests() {}

    @GameTest(template = "empty", batch = "taunter_mobs")
    public static void coneModeTargetEventAndRelease(GameTestHelper h) {
        var player = equipped(h, GameType.SURVIVAL);
        var creative = equipped(h, GameType.CREATIVE);
        var level = h.getLevel();
        var front = h.spawn(EntityType.ZOMBIE, new BlockPos(4, 2, 8));
        var behind = h.spawn(EntityType.ZOMBIE, new BlockPos(4, 2, 2));
        var animal = h.spawn(EntityType.PIG, new BlockPos(4, 2, 9));
        var denied = h.spawn(EntityType.ZOMBIE, new BlockPos(5, 2, 8));
        var allied = h.spawn(EntityType.ZOMBIE, new BlockPos(3, 2, 8));
        var board = level.getScoreboard();
        var team = board.addPlayerTeam("p84-" + player.getId());
        board.addPlayerToTeam(player.getScoreboardName(), team);
        board.addPlayerToTeam(allied.getScoreboardName(), team);
        front.setTarget(animal);
        Consumer<LivingChangeTargetEvent> veto = event -> {
            if (event.getEntity() == denied && event.getNewAboutToBeSetTarget() == player) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            use(h, creative);
            h.assertTrue(front.getTarget() == animal, "Creative must not become a monster target");
            var stack = player.getMainHandItem();
            h.assertTrue(player.gameMode.useItem(player, level, stack, InteractionHand.MAIN_HAND).consumesAction(),
                    "Native main-hand use rejected");
            h.assertTrue(front.getTarget() == player && behind.getTarget() == null
                    && denied.getTarget() == null && allied.getTarget() == null, "Eligibility or veto not respected");
            h.assertTrue(front.getHealth() == front.getMaxHealth() && animal.getHealth() == animal.getMaxHealth(),
                    "Whistle caused damage");
            player.releaseUsingItem();
            h.assertTrue(!player.isUsingItem() && player.getMainHandItem() == stack && stack.getCount() == 1,
                    "Release or ammo-less item identity failed");
            var destination = h.absolutePos(new BlockPos(4, 2, 10));
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            TaunterContacts.expire(level);
            h.assertTrue(front.getTarget() == animal, "Holster did not restore the previous native target");
            h.assertTrue(level.getBlockState(destination).isAir(), "Taunt changed ordinary terrain");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
            board.removePlayerTeam(team);
            remove(player);
            remove(creative);
        }
    }

    @GameTest(template = "empty", batch = "taunter_crate")
    public static void allowedGroundedOrdinaryAndBlockedTerrain(GameTestHelper h) {
        var player = equipped(h, GameType.SURVIVAL);
        try {
            var crate = place(h, Rac1Crates.BOLT, new BlockPos(4, 2, 8));
            var covered = place(h, Rac1Crates.HEALTH, new BlockPos(7, 2, 8));
            h.setBlock(new BlockPos(6, 3, 6), Blocks.STONE);
            h.setBlock(new BlockPos(6, 2, 6), Blocks.STONE);
            h.setBlock(new BlockPos(5, 3, 6), Blocks.STONE);
            h.setBlock(new BlockPos(5, 2, 6), Blocks.STONE);
            h.setBlock(new BlockPos(3, 2, 7), RacMcBlocks.VENDOR.get());
            use(h, player);
            h.assertTrue(crate.isRemoved() && paid(h, crate.rewardId()), "Ordinary crate missed its normal reward");
            h.assertTrue(!covered.isRemoved() && !paid(h, covered.rewardId()), "Whistle reached through a wall");
            h.assertBlockPresent(Blocks.STONE, new BlockPos(6, 2, 6));
            h.assertBlockPresent(RacMcBlocks.VENDOR.get(), new BlockPos(3, 2, 7));
            h.succeed();
        } finally {
            remove(player);
        }
    }

    @GameTest(template = "empty", batch = "taunter_crate")
    public static void redCrateProtectionAndShortFuseWithoutContactReward(GameTestHelper h) {
        var denied = equipped(h, GameType.SURVIVAL);
        var allowed = equipped(h, GameType.SURVIVAL);
        var crate = place(h, Rac1Crates.EXPLOSIVE, new BlockPos(4, 2, 8));
        Consumer<BlockEvent.BreakEvent> veto = event -> {
            if (event.getPlayer() == denied && event.getPos().equals(crate.getBlockPos())) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            use(h, denied);
            h.assertTrue(crate.fuse.remaining() == Rac1ExplosiveFuse.IDLE && !paid(h, crate.rewardId()),
                    "Protection veto armed or rewarded the red crate");
            use(h, allowed);
            h.assertTrue(crate.fuse.remaining() >= 2 && crate.fuse.remaining() <= 5 && !crate.isRemoved()
                    && !paid(h, crate.rewardId()), "Ordinary red-crate hit did not use only the trusted short fuse");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
            for (var player : new ServerPlayer[]{denied, allowed}) remove(player);
        }
    }

    @GameTest(template = "empty", batch = "taunter_crate")
    public static void protectsAndBreaksFallingOrdinaryThroughSameIncarnation(GameTestHelper h) {
        var denied = equipped(h, GameType.SURVIVAL);
        var allowed = equipped(h, GameType.SURVIVAL);
        var level = h.getLevel();
        var crate = place(h, Rac1Crates.BOLT, new BlockPos(4, 4, 8));
        var data = crate.saveWithoutMetadata(level.registryAccess());
        var carrier = FallingBlockEntity.fall(level, crate.getBlockPos(), crate.getBlockState());
        carrier.blockData = data;
        var id = crate.rewardId();
        Consumer<BlockEvent.BreakEvent> veto = event -> {
            if (event.getPlayer() == denied && event.getPos().equals(carrier.blockPosition())) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            use(h, denied);
            h.assertTrue(!carrier.isRemoved() && !paid(h, id), "Veto bypassed for the falling representation");
            use(h, allowed);
            h.assertTrue(carrier.isRemoved() && paid(h, id) && data.getUUID("BoltRewardId").equals(id),
                    "Falling contact did not preserve the ordinary reward incarnation");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
            for (var player : new ServerPlayer[]{denied, allowed}) remove(player);
        }
    }

    @GameTest(template = "empty", batch = "taunter_crate")
    public static void airborneRedPreservesProtectionFuseAndReward(GameTestHelper h) {
        var denied = equipped(h, GameType.SURVIVAL);
        var allowed = equipped(h, GameType.SURVIVAL);
        var follow = equipped(h, GameType.SURVIVAL);
        var level = h.getLevel();
        var crate = place(h, Rac1Crates.EXPLOSIVE, new BlockPos(4, 4, 8));
        var pos = crate.getBlockPos();
        var id = crate.rewardId();
        Rac1FallingExplosive.fall(level, pos, crate.getBlockState());
        var carrier = level.getEntitiesOfClass(Rac1FallingExplosive.class, new AABB(pos).inflate(1)).stream()
                .filter(entity -> entity.blockData != null && id.equals(entity.blockData.getUUID("BoltRewardId")))
                .findFirst().orElseThrow();
        Consumer<BlockEvent.BreakEvent> veto = event -> {
            if (event.getPlayer() == denied && event.getPos().equals(carrier.blockPosition())) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(veto);
        try {
            use(h, denied);
            h.assertTrue(carrier.fuse.remaining() == Rac1ExplosiveFuse.IDLE && !paid(h, id),
                    "Veto bypassed for the falling red crate");
            use(h, allowed);
            int fuse = carrier.fuse.remaining();
            h.assertTrue(fuse >= 2 && fuse <= 5 && !carrier.isRemoved() && !paid(h, id),
                    "Falling red contact must start a short fuse and preserve the reward");
            use(h, follow);
            h.assertTrue(carrier.fuse.remaining() == fuse && !paid(h, id), "Short fuse rerolled or paid too early");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(veto);
            for (var player : new ServerPlayer[]{denied, allowed, follow}) remove(player);
        }
    }

    private static void use(GameTestHelper h, ServerPlayer player) {
        var result = player.gameMode.useItem(player, h.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND);
        h.assertTrue(result.consumesAction(), "Native Taunter use rejected");
        player.releaseUsingItem();
    }

    private static Rac1CrateBlockEntity place(GameTestHelper h, Rac1CrateDefinition definition, BlockPos relative) {
        h.setBlock(relative.below(), Blocks.STONE);
        h.setBlock(relative, RacMcBlocks.crate(definition).get());
        var crate = (Rac1CrateBlockEntity) h.getLevel().getBlockEntity(h.absolutePos(relative));
        crate.initializeReward();
        return crate;
    }

    private static ServerPlayer equipped(GameTestHelper h, GameType mode) {
        var level = h.getLevel();
        var profile = new GameProfile(UUID.randomUUID(), "taunter-" + UUID.randomUUID().toString().substring(0, 5));
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        player.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                player, cookie) {
            @Override public boolean isAcceptingMessages() { return true; }
            @Override public void send(Packet<?> packet) {}
        };
        player.setGameMode(mode);
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("racmc", "taunter"));
        h.assertTrue(item instanceof TaunterItem, "Apply the separately pinned registration overlay");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        Vec3 at = Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(4, 2, 4)));
        player.setPos(at.x, at.y, at.z);
        player.setYRot(0);
        player.setXRot(0);
        playerIndex(player).put(player.getUUID(), player);
        return player;
    }

    private static void remove(ServerPlayer player) {
        TaunterUse.logout(new PlayerEvent.PlayerLoggedOutEvent(player));
        playerIndex(player).remove(player.getUUID(), player);
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, ServerPlayer> playerIndex(ServerPlayer player) {
        // Match the gear escrow fixture: no fake handshake and no unrelated player-login hooks.
        try {
            var field = PlayerList.class.getDeclaredField("playersByUUID");
            field.setAccessible(true);
            return (Map<UUID, ServerPlayer>) field.get(player.serverLevel().getServer().getPlayerList());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot seed native player identity fixture", failure);
        }
    }

    private static boolean paid(GameTestHelper h, UUID id) {
        var level = h.getLevel();
        return Rac1BoltLedger.get(level).save(new CompoundTag(), level.registryAccess())
                .getList("rewarded", Tag.TAG_COMPOUND).stream().anyMatch(tag -> ((CompoundTag) tag).getUUID("id").equals(id));
    }
}
