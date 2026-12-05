package com.github.giannigr.racmc.content.bigal;

import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("p109_big_al")
@PrefixGameTestTemplate(false)
public final class BigAlGameTests {
    private static final BlockPos UNTURNED = new BlockPos(8, -56, 8);
    private static final BlockPos TURNED = new BlockPos(8, -56, 13);

    private BigAlGameTests() {}

    @GameTest(template = "empty")
    public static void placementAndLocalGreeting(GameTestHelper h) {
        var level = h.getLevel();
        var support = h.absolutePos(new BlockPos(4, 1, 4));
        var creative = player(level, 1, support, 37f, GameType.CREATIVE);
        var visitor = player(level, 2, support, 0f, GameType.SURVIVAL);
        var egg = new ItemStack(RacMcItems.BIG_AL_SPAWN_EGG.get());
        level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
        h.assertTrue(place(visitor.player(), support, Direction.UP, egg) == InteractionResult.FAIL, "Survival placed");
        h.assertTrue(place(creative.player(), support, Direction.NORTH, egg) == InteractionResult.FAIL, "side placed");
        h.assertTrue(place(creative.player(), support.below(3), Direction.UP, egg) == InteractionResult.FAIL, "air placed");
        level.setBlockAndUpdate(support.above(3).east(), Blocks.DIRT.defaultBlockState());
        h.assertTrue(place(creative.player(), support, Direction.UP, egg) == InteractionResult.FAIL,
                "obstruction outside the central column was missed");
        level.setBlockAndUpdate(support.above(3).east(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(support.above(), Blocks.WATER.defaultBlockState());
        h.assertTrue(place(creative.player(), support, Direction.UP, egg) == InteractionResult.FAIL, "liquid placed");
        level.setBlockAndUpdate(support.above(), Blocks.AIR.defaultBlockState());
        var occupant = EntityType.ARMOR_STAND.create(level);
        occupant.setPos(Vec3.atBottomCenterOf(support.above()));
        level.addFreshEntity(occupant);
        h.assertTrue(place(creative.player(), support, Direction.UP, egg) == InteractionResult.FAIL, "occupied space placed");
        occupant.discard();
        Consumer<PlayerInteractEvent.RightClickBlock> protect = event -> {
            if (event.getEntity() == creative.player() && event.getPos().equals(support)) {
                event.setCancellationResult(InteractionResult.FAIL);
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(protect);
        try {
            h.assertTrue(place(creative.player(), support, Direction.UP, egg) == InteractionResult.FAIL,
                    "protected interaction placed an actor");
        } finally {
            NeoForge.EVENT_BUS.unregister(protect);
        }
        h.assertTrue(place(creative.player(), support, Direction.UP, egg).consumesAction(), "Creative placement rejected");
        h.assertTrue(egg.getCount() == 1, "Creative item count changed");
        h.assertTrue(place(creative.player(), support, Direction.UP, egg) == InteractionResult.FAIL, "duplicate placed");
        var actor = actor(level, support.above());
        h.assertTrue(actor.position().equals(Vec3.atBottomCenterOf(support.above())), "feet are not grounded");
        h.assertTrue(actor.visualFacing(0) == Mth.wrapDegrees(37 + 180), "initial facing was not reversed");
        h.assertTrue(actor.getPickResult().is(egg.getItem()), "pick block did not return the placement egg");

        visitor.player().setPos(actor.position().add(1.5, 0, 1.5));
        h.assertTrue(actor.interact(visitor.player(), InteractionHand.OFF_HAND) == InteractionResult.PASS, "offhand consumed");
        h.assertTrue(visitor.player().interactOn(actor, InteractionHand.MAIN_HAND).consumesAction(),
                "Survival greeting not accepted");
        h.assertTrue(chat(visitor) == 1 && chat(creative) == 0, "greeting did not go only to its visitor");
        var tracking = new BigAl(RacMcEntities.BIG_AL.get(), level);
        tracking.getEntityData().assignValues(actor.getEntityData().getNonDefaultValues());
        h.runAfterDelay(5, () -> {
            h.assertTrue(actor.visualFacing(0) == -94f, "first turn did not advance toward the visitor");
            h.assertTrue(tracking.visualFacing(.5f) == actor.visualFacing(.5f), "tracked metadata changed the turn");
            h.assertTrue(actor.visualLookYaw(0) == 0 && actor.visualLookPitch(0) == 0, "idle watch interrupted the turn");
            h.assertTrue(visitor.player().interactOn(actor, InteractionHand.MAIN_HAND).consumesAction(),
                    "repeat greeting not accepted");
            h.assertTrue(actor.visualFacing(0) == -94f, "repeat restarted the turn");
        });
        h.runAfterDelay(12, () -> {
            h.assertTrue(actor.visualFacing(0) == -45f && actor.getYRot() == -45f, "did not settle facing the visitor");
            h.assertTrue(actor.position().equals(Vec3.atBottomCenterOf(support.above())), "actor moved");
            h.assertTrue(chat(visitor) == 2 && chat(creative) == 0, "repeat message leaked or was lost");
            var nbt = new CompoundTag();
            h.assertTrue(actor.save(nbt), "actor is not saveable");
            var loaded = (BigAl) EntityType.create(nbt, level).orElseThrow();
            h.assertTrue(loaded.visualFacing(0) == -45f && loaded.getUUID().equals(actor.getUUID()), "NBT reload changed the actor");
            tracking.getEntityData().assignValues(actor.getEntityData().getNonDefaultValues());
            h.assertTrue(tracking.visualFacing(.5f) == -45f, "late tracking lost the final facing");

            nbt.remove("GreetingYaw");
            var legacy = (BigAl) EntityType.create(nbt, level).orElseThrow();
            h.assertTrue(legacy.visualFacing(0) == 37f, "legacy greeted actor snapped before interacting");
            h.assertTrue(legacy.interact(visitor.player(), InteractionHand.MAIN_HAND).consumesAction(),
                    "legacy greeted actor cannot correct its facing");
            h.runAfterDelay(10, () -> {
                h.assertTrue(legacy.visualFacing(0) == -45f, "legacy actor did not turn toward the visitor");
                h.succeed();
            });
        });
    }

    @GameTest(template = "empty", timeoutTicks = 100)
    public static void motionWatchIsDeterministicAndSynced(GameTestHelper h) {
        var level = h.getLevel();
        var center = h.absolutePos(new BlockPos(3, 1, 3));
        Vec3 feet = Vec3.atBottomCenterOf(center);
        var actor = new BigAl(RacMcEntities.BIG_AL.get(), level);
        actor.placeAt(feet, 180f);
        var first = player(level, 1, center, 0f, GameType.SURVIVAL).player();
        var second = player(level, 2, center, 0f, GameType.SURVIVAL).player();
        List<Packet<?>> one = new ArrayList<>();
        List<Packet<?>> two = new ArrayList<>();
        var tracker = new ServerEntity(level, actor, 1, false, packet -> {
            one.add(packet);
            two.add(packet);
        });
        // Supply reverse iteration order, exact horizontal distance tie, and height above pitch limit.
        first.setPos(feet.add(-1, 8, 4));
        second.setPos(feet.add(1, -8, 4));
        h.onEachTick(() -> {
            level.players().addAll(List.of(second, first));
            try {
                actor.tick();
                tracker.sendChanges();
            } finally {
                level.players().removeAll(List.of(first, second));
            }
        });
        h.runAfterDelay(2, () -> {
            h.assertTrue(actor.visualLookYaw(0) == 0 && actor.visualLookPitch(0) == 0, "watched without motion");
            first.setPos(feet.add(-1.25, 8, 4));
            second.setPos(feet.add(1.25, -8, 4));
        });
        h.runAfterDelay(15, () -> {
            h.assertTrue(actor.visualLookYaw(0) > 0 && actor.visualLookPitch(0) == -30f,
                    "equal-distance UUID tie or upward clamp failed");
            h.assertTrue(one.equals(two) && one.stream().anyMatch(ClientboundSetEntityDataPacket.class::isInstance),
                    "both trackers did not receive the same native entity metadata");
        });
        h.runAfterDelay(23, () -> {
            first.setPos(feet.add(-1.25, 8, -4));
            second.setPos(feet.add(1.25, -8, -4));
        });
        h.runAfterDelay(31, () -> {
            h.assertTrue(actor.visualLookPitch(0) == 0, "observer behind Big Al was retained");
            first.setPos(feet.add(0, 8, 8));
            second.setPos(feet.add(0, 8, 8));
        });
        h.runAfterDelay(34, () -> first.setPos(feet.add(0, 9, 8)));
        h.runAfterDelay(35, () -> h.assertTrue(actor.visualLookPitch(0) == 0, "observer at exactly eight was watched"));
        h.runAfterDelay(36, () -> second.setPos(feet.add(1, -8, 4)));
        h.runAfterDelay(38, () -> second.setPos(feet.add(1, -9, 4)));
        h.runAfterDelay(75, () -> {
            h.assertTrue(actor.visualLookPitch(0) == 30f, "two-second watch expired early");
        });
        // The helper measures from the last observed movement tick, so allow return-to-neutral travel.
        h.succeedWhen(() -> {
            h.assertTrue(h.getTick() >= 80, "waiting for the stationary observer to time out");
            h.assertTrue(actor.visualLookPitch(0) == 0, "stationary observer never timed out");
        });
    }

    @GameTest(template = "empty", timeoutTicks = 160)
    public static void nativeRestartPersistsBothFacings(GameTestHelper h) {
        var level = h.getLevel();
        level.getChunkAt(UNTURNED);
        if ("write".equals(System.getProperty("racmc.p109NativeStage"))) {
            writeActor(h, UNTURNED, 23f, false);
            writeActor(h, TURNED, -57f, true);
            h.succeed();
        } else {
            h.succeedWhen(() -> {
                var untouched = actor(level, UNTURNED);
                var greeted = actor(level, TURNED);
                h.assertTrue(untouched.visualFacing(0) == -157f && greeted.visualFacing(0) == 0f,
                        "saved facings or first-interaction latch changed across server restart");
                h.assertTrue(untouched.getTags().contains("p109_untouched") && greeted.getTags().contains("p109_greeted"),
                        "restart did not load the saved entities");
            });
        }
    }

    private static void writeActor(GameTestHelper h, BlockPos feet, float yaw, boolean greet) {
        var level = h.getLevel();
        var support = feet.below();
        level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
        var placer = player(level, 100, support, yaw, GameType.CREATIVE);
        var visitor = player(level, 101, support, 0f, GameType.SURVIVAL);
        h.assertTrue(place(placer.player(), support, Direction.UP,
                new ItemStack(RacMcItems.BIG_AL_SPAWN_EGG.get())).consumesAction(), "restart writer could not place actor");
        var actor = actor(level, feet);
        actor.addTag(greet ? "p109_greeted" : "p109_untouched");
        if (greet) h.assertTrue(actor.interact(visitor.player(), InteractionHand.MAIN_HAND).consumesAction(),
                "restart writer could not greet actor");
    }

    private static InteractionResult place(ServerPlayer player, BlockPos pos, Direction face, ItemStack egg) {
        player.setItemInHand(InteractionHand.MAIN_HAND, egg);
        var hit = new BlockHitResult(Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(face.getNormal()).scale(.5)),
                face, pos, false);
        return player.gameMode.useItemOn(player, player.level(), egg, InteractionHand.MAIN_HAND, hit);
    }

    private static BigAl actor(ServerLevel level, BlockPos feet) {
        var actors = level.getEntitiesOfClass(BigAl.class, new AABB(feet).deflate(.25));
        if (actors.size() != 1) throw new net.minecraft.gametest.framework.GameTestAssertException(
                "Expected one Big Al at " + feet + ", found " + actors.size());
        return actors.getFirst();
    }

    private record Probe(ServerPlayer player, List<Packet<?>> packets) {}

    private static long chat(Probe probe) {
        return probe.packets().stream().filter(packet -> packet instanceof ClientboundSystemChatPacket message
                && message.content().getContents() instanceof TranslatableContents text
                && text.getKey().equals("message.racmc.big_al.greeting")).count();
    }

    private static Probe player(ServerLevel level, int id, BlockPos support, float yaw, GameType mode) {
        var profile = new GameProfile(new UUID(0, id), "big-al-probe-" + id);
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(level.getServer(), level, profile, cookie.clientInformation());
        List<Packet<?>> packets = new ArrayList<>();
        player.connection = new ServerGamePacketListenerImpl(level.getServer(),
                new Connection(PacketFlow.SERVERBOUND), player, cookie) {
            @Override public void send(Packet<?> packet, PacketSendListener listener) { packets.add(packet); }
        };
        player.setGameMode(mode);
        Vec3 pos = Vec3.atBottomCenterOf(support.above()).add(0, 0, 2.25);
        player.moveTo(pos.x, pos.y, pos.z, yaw, 0);
        packets.clear();
        return new Probe(player, packets);
    }
}
