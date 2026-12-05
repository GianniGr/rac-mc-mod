package com.github.giannigr.racmc.gameplay.weapons.morph;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import net.neoforged.neoforge.network.registration.NetworkChannel;
import net.neoforged.neoforge.network.registration.NetworkPayloadSetup;

@GameTestHolder("p85_morph")
@PrefixGameTestTemplate(false)
public final class MorphORayContactGameTests {
    private enum Motion { STILL, SCRIPTED, CHASE }

    private MorphORayContactGameTests() {}

    @GameTest(template = "empty", batch = "p92_morph")
    public static void stationarySurvivalControl(GameTestHelper h) {
        timeline(h, GameType.SURVIVAL, HumanoidArm.RIGHT, EntityType.HUSK, 2, Motion.STILL);
    }

    @GameTest(template = "empty", batch = "p92_morph")
    public static void movingCloseSurvivalConvertsAndTracks(GameTestHelper h) {
        timeline(h, GameType.SURVIVAL, HumanoidArm.RIGHT, EntityType.HUSK, .64, Motion.SCRIPTED);
    }

    @GameTest(template = "empty", batch = "p92_morph")
    public static void farLeftCreativeConvertsAndTracks(GameTestHelper h) {
        timeline(h, GameType.CREATIVE, HumanoidArm.LEFT, EntityType.CAVE_SPIDER, 7.9, Motion.STILL);
    }

    @GameTest(template = "empty", batch = "p92_morph")
    public static void nativeChasingHuskConvertsInSurvival(GameTestHelper h) {
        timeline(h, GameType.SURVIVAL, HumanoidArm.LEFT, EntityType.HUSK, 5, Motion.CHASE);
    }

    @GameTest(template = "empty", batch = "p92_morph")
    public static void rangeIsMeasuredAtTheSurfaceAndCratesStillBlock(GameTestHelper h) {
        floor(h);
        Vec3 origin = h.absolutePos(new BlockPos(4, 1, 1)).getBottomCenter();
        var viewer = new Viewer(h, origin, GameType.CREATIVE, HumanoidArm.LEFT);
        var owner = viewer.player;
        var mob = spawn(h, EntityType.HUSK, origin.add(0, 0, 8.29), Motion.STILL);
        try {
            owner.absRotateTo(0, 0);
            h.assertTrue(MorphORayAim.resolve(owner, null).target() == mob, "Surface below eight blocks missed");
            mob.setPos(origin.add(0, 0, 8.34));
            h.assertTrue(MorphORayAim.resolve(owner, mob).target() == null, "Held lock exceeded eight blocks");
            mob.setPos(origin.add(0, 0, 7));
            var level = h.getLevel();
            var cratePos = h.absolutePos(new BlockPos(4, 2, 5));
            for (var definition : List.of(Rac1Crates.BOLT, Rac1Crates.EXPLOSIVE)) {
                var crate = RacMcBlocks.crate(definition).get().defaultBlockState();
                level.setBlockAndUpdate(cratePos, crate);
                h.assertTrue(MorphORayAim.resolve(owner, mob).target() == null
                        && level.getBlockState(cratePos) == crate, "Grounded crate did not block");
                var carrier = FallingBlockEntity.fall(level, cratePos, crate);
                h.assertTrue(MorphORayAim.resolve(owner, mob).target() == null
                        && carrier.isAlive(), "Falling crate did not block");
                carrier.discard();
            }
            h.assertTrue(MorphORayAim.resolve(owner, null).target() == mob && mob.isAlive(),
                    "Unblocked creature did not regain contact");
            h.succeed();
        } finally {
            viewer.close();
        }
    }

    @GameTest(template = "empty", batch = "p92_morph")
    public static void retainedLockResetsOnOcclusionAndMissedUse(GameTestHelper h) {
        floor(h);
        Vec3 origin = h.absolutePos(new BlockPos(4, 1, 1)).getBottomCenter();
        var viewer = new Viewer(h, origin, GameType.SURVIVAL, HumanoidArm.RIGHT);
        var owner = viewer.player;
        var target = spawn(h, EntityType.HUSK, origin.add(1.45, 0, 5), Motion.STILL);
        var crowd = spawn(h, EntityType.HUSK, origin.add(-1.5, 0, 3), Motion.STILL);
        owner.setItemInHand(InteractionHand.MAIN_HAND, ray());
        int needed = MorphORayConversion.contactTicks(target, false);
        int first = 100 / needed, second = 200 / needed;
        h.assertTrue(needed == 27, "Expected ordinary full-health husk");
        for (int tick = 0; tick <= 7; tick++) {
            int age = tick;
            h.runAfterDelay(3 + age, () -> {
                boolean finished = age == 7;
                try {
                    switch (age) {
                        case 0 -> {
                            look(owner, target, 5);
                            assertStartVeto(h, viewer);
                            viewer.press();
                            owner.connection.tick();
                            assertCharge(h, viewer, first, target);
                        }
                        case 1 -> {
                            crowd.setPos(origin.add(-.23, 0, 3));
                            owner.absRotateTo(0, 0);
                            owner.connection.tick();
                            assertCharge(h, viewer, second, target);
                            h.assertTrue(MorphORayAim.resolve(owner, null).target() == crowd,
                                    "Fixture did not put another mob under the reticle");
                        }
                        case 2 -> {
                            crowd.setPos(origin.add(.60, 0, 3));
                            crowd.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                            owner.connection.tick();
                            assertCharge(h, viewer, 0, null);
                        }
                        case 3 -> {
                            crowd.discard();
                            look(owner, target, 5);
                            owner.connection.tick();
                            assertCharge(h, viewer, first, target);
                            int sent = viewer.actions().size();
                            owner.connection.tick();
                            h.assertTrue(viewer.actions().size() == sent, "Two native callbacks charged within one tick");
                        }
                        case 4 -> {} // No native use sample this tick.
                        case 5 -> {
                            owner.connection.tick();
                            assertCharge(h, viewer, first, target);
                        }
                        case 6 -> {
                            Consumer<LivingEntityUseItemEvent.Tick> stop = event -> {
                                if (event.getEntity() == owner) event.setCanceled(true);
                            };
                            NeoForge.EVENT_BUS.addListener(stop);
                            try {
                                owner.connection.tick();
                                h.assertTrue(viewer.actions().getLast().kind() == MorphORayAction.Kind.STOP,
                                        "Veto of native use tick did not stop the beam");
                            } finally {
                                NeoForge.EVENT_BUS.unregister(stop);
                            }
                        }
                        case 7 -> {
                            viewer.release();
                            target.setCustomName(Component.literal("protected husk"));
                            viewer.press();
                            owner.connection.tick();
                            assertCharge(h, viewer, 0, null);
                            h.assertTrue(target.isAlive() && target.getHealth() == target.getMaxHealth(),
                                    "Interrupted or protected contact changed the target");
                            h.succeed();
                        }
                        default -> throw new AssertionError();
                    }
                } catch (RuntimeException | AssertionError failure) {
                    finished = true;
                    throw failure;
                } finally {
                    if (finished) viewer.close();
                }
            });
        }
    }

    private static void assertStartVeto(GameTestHelper h, Viewer viewer) {
        Consumer<LivingEntityUseItemEvent.Start> stop = event -> {
            if (event.getEntity() == viewer.player) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(stop);
        try {
            viewer.press();
            h.assertTrue(!viewer.player.isUsingItem() && viewer.actions().isEmpty(), "Vetoed press started a pull");
        } finally {
            NeoForge.EVENT_BUS.unregister(stop);
        }
    }

    private static void assertCharge(GameTestHelper h, Viewer viewer, int charge, Mob target) {
        var actions = viewer.actions();
        var beam = actions.isEmpty() ? null : actions.getLast();
        h.assertTrue(beam != null && beam.kind() == MorphORayAction.Kind.BEAM && beam.charge() == charge,
                "Expected server charge " + charge + ", got " + beam);
        if (target != null) {
            h.assertTrue(target.getBoundingBox().inflate(.001).contains(beam.end()),
                    "Charged against a different creature");
        }
    }

    private static void timeline(GameTestHelper h, GameType mode, HumanoidArm side, EntityType<? extends Mob> type,
                                 double distance, Motion motion) {
        floor(h);
        var level = h.getLevel();
        Vec3 origin = h.absolutePos(new BlockPos(4, 1, 1)).getBottomCenter();
        var viewer = new Viewer(h, origin, mode, side);
        var observer = new Viewer(h, origin.add(2, 0, 0), GameType.CREATIVE, HumanoidArm.RIGHT);
        var owner = viewer.player;
        Vec3 start = origin.add(0, 0, distance);
        var chunk = new ChunkPos(BlockPos.containing(start));
        viewer.allowChunk(chunk);
        observer.allowChunk(chunk);
        var source = spawn(h, type, start, motion);
        if (motion == Motion.CHASE) source.setTarget(owner);
        var stack = ray();
        owner.getInventory().setItem(1, stack);
        owner.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.SHIELD));
        float initialHealth = source.getHealth();
        int needed = MorphORayConversion.contactTicks(source, false);
        int draw = 12;
        Vec3[] acquiredAt = {null};
        List<String> events = new ArrayList<>();
        Consumer<LivingConversionEvent.Pre> pre = event -> {
            if (event.getEntity() != source) return;
            h.assertTrue(event.getOutcome() == MorphORayChicken.registeredType() && source.isAlive()
                    && level.getEntity(source.getUUID()) == source, "Pre did not see the tracked original");
            events.add("pre");
        };
        Consumer<EntityJoinLevelEvent> join = event -> {
            if (event.getLevel() == level && event.getEntity() instanceof MorphORayChicken chicken
                    && chicken.position().distanceToSqr(source.position()) < .001) events.add("join");
        };
        Consumer<LivingConversionEvent.Post> post = event -> {
            if (event.getEntity() != source) return;
            h.assertTrue(event.getOutcome() instanceof MorphORayChicken chicken && source.isRemoved()
                    && level.getEntity(chicken.getUUID()) == chicken, "Post did not see the committed replacement");
            events.add("post");
        };
        NeoForge.EVENT_BUS.addListener(pre);
        NeoForge.EVENT_BUS.addListener(join);
        NeoForge.EVENT_BUS.addListener(post);
        owner.connection.tick(); // Observe the old selected slot before native Use.

        for (int age = 0; age < draw + needed; age++) {
            int current = age;
            h.runAfterDelay(3 + age, () -> {
                boolean finished = current == draw + needed - 1;
                try {
                    if (motion == Motion.SCRIPTED) {
                        double drift = current < draw ? 0 : (current - draw) * .063;
                        source.setPos(origin.add(Math.sin(drift * 2) * .18, 0, distance + drift));
                    }
                    owner.setPos(origin);
                    owner.setDeltaMovement(Vec3.ZERO);
                    look(owner, source, distance);
                    if (current == 0) {
                        owner.getInventory().selected = 1;
                        viewer.press();
                    }
                    viewer.allowChunk(source.chunkPosition());
                    observer.allowChunk(source.chunkPosition());
                    owner.connection.tick();
                    String at = mode + "/" + side + " distance=" + distance + " use age=" + current;
                    h.assertTrue(owner.isUsingItem() && owner.getUseItem() == stack, "Native use not held: " + at);
                    if (current < draw) {
                        h.assertTrue(viewer.actions().isEmpty(), "Beam before draw ready: " + at);
                        return;
                    }
                    if (!finished) {
                        if (current == draw) acquiredAt[0] = source.position();
                        int expected = 100 * (current - draw + 1) / needed;
                        var actions = viewer.actions();
                        var action = actions.isEmpty() ? null : actions.getLast();
                        h.assertTrue(action != null && action.kind() == MorphORayAction.Kind.BEAM
                                        && action.charge() == expected,
                                "Contact lost: " + at + ", expected charge " + expected + ", got " + action);
                        h.assertTrue(source.isAlive() && source.getHealth() == initialHealth,
                                "Premature or damaging transform: " + at);
                        return;
                    }
                    h.assertTrue(source.isRemoved() && level.getEntity(source.getUUID()) == null
                            && events.equals(List.of("pre", "join", "post")), "Missing committed conversion: " + at + " " + events);
                    if (motion == Motion.CHASE) {
                        h.assertTrue(source.position().distanceToSqr(acquiredAt[0]) > .25,
                                "Native attacker did not move while the beam was charging");
                    }
                    var area = new AABB(source.position(), source.position()).inflate(2);
                    var chickens = level.getEntitiesOfClass(MorphORayChicken.class, area);
                    h.assertTrue(chickens.size() == 1 && chickens.getFirst().isPersistenceRequired()
                            && level.getEntitiesOfClass(ItemEntity.class, area).isEmpty(), "Missing chicken or extra drops: " + at);
                    var chicken = chickens.getFirst();
                    h.assertTrue(viewer.tracks(chicken) && observer.tracks(chicken)
                            && viewer.removed(source) && observer.removed(source),
                            "Native pairing (owner/observer add, then remove): " + viewer.tracks(chicken)
                                    + "/" + observer.tracks(chicken) + ", " + viewer.removed(source)
                                    + "/" + observer.removed(source) + ": " + at);
                    h.assertTrue(viewer.actions().stream().filter(a -> a.kind() == MorphORayAction.Kind.CONVERTED).count() == 1,
                            "Expected one accepted conversion cue: " + at);
                    viewer.release();
                    h.assertTrue(!owner.isUsingItem() && viewer.actions().getLast().kind() == MorphORayAction.Kind.STOP
                            && owner.getMainHandItem() == stack && stack.getCount() == 1
                            && owner.getOffhandItem().is(Items.SHIELD), "Release or inventory changed: " + at);
                    chicken.discard();
                    h.succeed();
                } catch (RuntimeException | AssertionError failure) {
                    finished = true;
                    throw failure;
                } finally {
                    if (finished) {
                        NeoForge.EVENT_BUS.unregister(pre);
                        NeoForge.EVENT_BUS.unregister(join);
                        NeoForge.EVENT_BUS.unregister(post);
                        viewer.close();
                        observer.close();
                    }
                }
            });
        }
    }

    private static Mob spawn(GameTestHelper h, EntityType<? extends Mob> type, Vec3 point, Motion motion) {
        var mob = type.create(h.getLevel());
        mob.setNoAi(motion != Motion.CHASE);
        mob.moveTo(point.x, point.y, point.z, 180, 0);
        h.assertTrue(h.getLevel().addFreshEntity(mob), "Source spawn failed");
        return mob;
    }

    private static ItemStack ray() {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(
                ResourceLocation.fromNamespaceAndPath("racmc", "morph_o_ray")).orElseThrow());
    }

    private static void look(ServerPlayer owner, Mob source, double distance) {
        if (distance < 1) {
            // A standing player looking forwards over an approaching adult husk.
            owner.absRotateTo(0, 0);
            return;
        }
        Vec3 aim = source.getBoundingBox().getCenter().subtract(owner.getEyePosition());
        // Aim along the right edge of a low cave spider. The left-hand bore is on the other side.
        if (distance > 7) aim = aim.add(-.32, .19, 0);
        owner.absRotateTo((float) Math.toDegrees(Math.atan2(-aim.x, aim.z)),
                (float) Math.toDegrees(Math.atan2(-aim.y, aim.horizontalDistance())));
    }

    private static void floor(GameTestHelper h) {
        for (int z = 0; z < 10; z++) {
            for (int x = 2; x <= 7; x++) h.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        }
    }

    private static final class Viewer {
        final ServerPlayer player;
        final EmbeddedChannel channel;
        final List<Packet<?>> packets = new ArrayList<>();

        Viewer(GameTestHelper h, Vec3 point, GameType mode, HumanoidArm side) {
            var level = h.getLevel();
            var profile = new GameProfile(UUID.randomUUID(), "morph-probe");
            player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
            var connection = new Connection(PacketFlow.SERVERBOUND);
            channel = new EmbeddedChannel(connection);
            var id = MorphORayAction.TYPE.id();
            ChannelAttributes.setPayloadSetup(connection, new NetworkPayloadSetup(Map.of(ConnectionProtocol.PLAY,
                    Map.of(id, new NetworkChannel(id, "1")))));
            player.connection = new ServerGamePacketListenerImpl(level.getServer(), connection, player,
                    new CommonListenerCookie(profile, 0, ClientInformation.createDefault(), false, ConnectionType.NEOFORGE)) {
                @Override public void send(Packet<?> packet) {
                    if (packet instanceof ClientboundBundlePacket bundle) bundle.subPackets().forEach(this::send);
                    else packets.add(packet);
                }
            };
            player.setGameMode(mode);
            player.setMainArm(side);
            player.setPos(point);
            level.addNewPlayer(player);
            player.setChunkTrackingView(ChunkTrackingView.of(player.chunkPosition(), 4));
        }

        void press() {
            player.connection.handleUseItem(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, 1,
                    player.getYRot(), player.getXRot()));
        }

        void release() {
            player.connection.handlePlayerAction(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
        }

        List<MorphORayAction> actions() {
            return packets.stream().filter(ClientboundCustomPayloadPacket.class::isInstance)
                    .map(ClientboundCustomPayloadPacket.class::cast).map(ClientboundCustomPayloadPacket::payload)
                    .filter(MorphORayAction.class::isInstance).map(MorphORayAction.class::cast).toList();
        }

        boolean tracks(MorphORayChicken chicken) {
            return packets.stream().anyMatch(packet -> packet instanceof ClientboundAddEntityPacket spawn
                    && spawn.getId() == chicken.getId() && spawn.getType() == chicken.getType());
        }

        boolean removed(Mob source) {
            return packets.stream().anyMatch(packet -> packet instanceof ClientboundRemoveEntitiesPacket removal
                    && removal.getEntityIds().contains(source.getId()));
        }

        void allowChunk(ChunkPos chunk) {
            // This in-memory peer acknowledges no chunk batches. Pair the loaded
            // fixture chunk through the real native entity tracker.
            if (player.connection.chunkSender.isPending(chunk.toLong())) {
                player.connection.chunkSender.dropChunk(player, chunk);
            }
        }

        void close() {
            release();
            player.serverLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            channel.finishAndReleaseAll();
        }
    }
}
