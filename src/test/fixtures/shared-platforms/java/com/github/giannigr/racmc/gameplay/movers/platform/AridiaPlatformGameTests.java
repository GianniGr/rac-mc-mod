package com.github.giannigr.racmc.gameplay.movers.platform;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaLevel;
import com.github.giannigr.racmc.gameplay.collision.LevelTriangleMeshes;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

@GameTestHolder("racmc_shared_platforms")
@PrefixGameTestTemplate(false)
public final class AridiaPlatformGameTests {
    private static final TicketType<ChunkPos> TICKET =
            TicketType.create("shared_platform_fixture", Comparator.comparingLong(ChunkPos::toLong));

    @GameTest(template = "empty", timeoutTicks = 400)
    public static void aridiaAcceptedCarriageAndRestart(GameTestHelper test) {
        var server = test.getLevel().getServer();
        var aridia = server.getLevel(AridiaLevel.KEY);
        test.assertTrue(aridia != null, "Disposable world preset did not create Aridia");
        if (LevelTriangleMeshes.get(aridia).isEmpty()) {
            test.assertTrue(!Boolean.getBoolean("racmc.novalisMechanismRuntime"), "Original Aridia did not attach");
            test.assertTrue(!NovalisPlatforms.supportsLevel(aridia), "Unadmitted Aridia started moving lifts");
            LevelTriangleMeshes.register(aridia, new TriangleMesh(List.of()));
        }
        test.assertTrue(NovalisPlatforms.supportsLevel(aridia), "Aridia with an installed mesh did not enroll its lifts");
        var route = NovalisPlatforms.route(aridia, 565);
        test.assertTrue(route != null && route.sourceClass() == 651 && NovalisPlatforms.route(aridia, 1) == null,
                "Aridia did not resolve its own tracked placements");
        var bottom = route.stop(false);
        var upper = route.stop(true);
        var course = route.deck(bottom).minmax(route.deck(upper));
        for (ChunkPos chunk : NovalisTerrainSupport.requiredChunks(course)) {
            aridia.getChunkSource().addRegionTicket(TICKET, chunk, 2, chunk);
            aridia.getChunk(chunk.x, chunk.z);
        }
        var deckArea = course.inflate(0, .1, 0);
        test.startSequence().thenWaitUntil(() -> findDeck(test, aridia, deckArea)).thenExecute(() -> {
            var deck = findDeck(test, aridia, deckArea);
            if ("read".equals(System.getProperty("racmc.sharedPlatformStage"))) {
                test.assertTrue(deck.position().equals(bottom), "Restart lost Aridia's exact lower stop: " + deck.position());
                System.out.println("ARIDIA PLATFORM READ PASS " + deck.position());
                test.succeed();
                return;
            }
            test.assertTrue(deck.position().equals(upper), "Fresh Aridia lift did not start at the armed upper stop");
            ride(test, aridia, route, deck);
        });
    }

    private static NovalisPlatformEntity findDeck(GameTestHelper test, ServerLevel aridia, AABB area) {
        var decks = aridia.getEntitiesOfClass(NovalisPlatformEntity.class, area,
                deck -> deck.route() != null && deck.route().placement() == 565 && !deck.isRemoved());
        test.assertTrue(decks.size() == 1, "Expected one authoritative Aridia lift, found " + decks.size());
        return decks.getFirst();
    }

    private static void ride(GameTestHelper test, ServerLevel aridia, PlatformRoute route, NovalisPlatformEntity deck) {
        var server = aridia.getServer();
        var profile = new GameProfile(UUID.randomUUID(), "aridia-platform");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var rider = new ServerPlayer(server, aridia, profile, cookie.clientInformation());
        var sink = new PacketSink();
        new EmbeddedChannel(sink);
        NetworkRegistry.configureMockConnection(sink);
        rider.connection = new ServerGamePacketListenerImpl(server, sink, rider, cookie);
        rider.setGameMode(GameType.SURVIVAL);
        Vec3 upper = route.stop(true);
        Vec3 boarding = upper.add(0, .2, 0);
        rider.setPos(boarding);
        aridia.addNewPlayer(rider);
        rider.move(MoverType.SELF, new Vec3(0, -.3, 0));
        test.assertTrue(rider.onGround() && rider.position().distanceToSqr(upper) < 1E-12,
                "Native movement ended at " + rider.position() + " (grounded=" + rider.onGround()
                        + ") instead of boarding the lift at " + upper);
        rider.connection.resetPosition();

        var obstruction = BlockPos.containing(upper.add(0, -.8, 0));
        test.assertTrue(aridia.isEmptyBlock(obstruction), "Fixture obstruction cell was occupied");
        aridia.setBlockAndUpdate(obstruction, Blocks.STONE.defaultBlockState());
        test.onEachTick(() -> {
            if (rider.isRemoved()) return;
            var movement = (PlatformMovement) rider.connection;
            if (sink.frame != null) {
                var accepted = sink.frame;
                sink.frame = null;
                test.assertTrue(accepted.entityId() == deck.getId() && accepted.top().equals(deck.position())
                                && rider.position().distanceToSqr(accepted.top()) < 1E-10
                                && accepted.displacement().y < 0 && rider.onGround()
                                && rider.fallDistance == 0,
                        "The accepted deck, rider and carry frame did not agree");
                movement.acknowledgePlatformStep(accepted.sequence());
            }
        });

        test.runAfterDelay(55, () -> {
            Vec3 held = deck.position();
            int frames = sink.frames;
            test.assertTrue(held.y < upper.y && held.y > route.stop(false).y && frames > 0,
                    "Factory lift failed to translate before the obstruction: " + held);
            test.runAfterDelay(15, () -> {
                test.assertTrue(deck.position().equals(held) && sink.frames == frames,
                        "Rejected travel published pose, progress or carry");
                aridia.removeBlock(obstruction, false);
            });
        });
        test.runAfterDelay(160, () -> {
            var bottom = route.stop(false);
            test.assertTrue(deck.position().equals(bottom) && rider.position().distanceToSqr(bottom) < 1E-10
                            && NovalisPlatforms.hasCurrentDeckFooting(rider),
                    "Clearing the obstruction did not resume the exact stroke to the lower stop");
            aridia.removePlayerImmediately(rider, Entity.RemovalReason.DISCARDED);
            sink.disconnect(Component.literal("Aridia platform fixture"));
            System.out.printf("ARIDIA PLATFORM WRITE PASS %s (%d carry frames)%n", bottom, sink.frames);
            test.succeed();
        });
    }

    private static final class PacketSink extends Connection {
        private int frames;
        private PlatformCarryNetwork.Carry frame;

        private PacketSink() {
            super(PacketFlow.SERVERBOUND);
        }

        @Override
        public void send(Packet<?> packet, PacketSendListener listener, boolean flush) {
            if (packet instanceof ClientboundCustomPayloadPacket custom
                    && custom.payload() instanceof PlatformCarryNetwork.Carry carry) {
                frame = carry;
                frames++;
            }
            super.send(packet, listener, flush);
        }
    }
}
