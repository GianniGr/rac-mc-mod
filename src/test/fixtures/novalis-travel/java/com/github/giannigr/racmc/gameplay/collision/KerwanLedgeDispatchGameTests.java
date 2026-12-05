package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionIdentity;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionMedia.Prepared;
import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCollisionWorld;
import com.github.giannigr.racmc.levels.rac1.novalis.terrain.NovalisTerrainSupport;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_novalis_travel")
@PrefixGameTestTemplate(false)
public final class KerwanLedgeDispatchGameTests {
    @GameTest(template = "empty", timeoutTicks = 30)
    public static void acceptedDescentUsesTheNormalMoveHandler(GameTestHelper test) throws Exception {
        if (!"kerwanLedgeDispatch".equals(System.getProperty("racmc.novalisTravelStage"))) {
            test.succeed();
            return;
        }
        var server = test.getLevel().getServer();
        var level = server.getLevel(KerwanLevel.LEVEL);
        test.assertTrue(server instanceof GameTestServer && level != null && LevelTriangleMeshes.get(level).isEmpty()
                        && !NovalisCollisionWorld.identity(server, KerwanLevel.LEVEL).original(),
                "This is an isolated native Kerwan test with no original admission");
        var origin = new Vec3(208, 120, 208.5);
        var shelf = syntheticShelf(origin);
        for (var chunk : NovalisTerrainSupport.requiredChunks(shelf.solidBounds().orElseThrow().inflate(2))) {
            level.getChunk(chunk.x, chunk.z);
        }
        var actor = new Actor(level);
        var transport = new Transport(actor);
        actor.connection = transport;
        actor.setPos(origin.add(-.38, .56, 0)); // Isolate only the last ordinary descending interval.
        actor.setYRot(-90);
        var identity = new NovalisCollisionIdentity(2, shelf.geometrySha256());
        test.assertFalse(Rac1LedgeTraversal.enroll(level, shelf.mesh(), identity, null, KerwanCableTravel::ownsTravel),
                "Native Kerwan unexpectedly enrolled");
        Runnable removeAdmission = admitSynthetic(level, shelf);
        try {
            LevelTriangleMeshes.register(level, shelf.mesh());
            test.assertTrue(Rac1LedgeTraversal.enroll(level, shelf.mesh(), identity, null, KerwanCableTravel::ownsTravel),
                    "The isolated admitted mesh did not enroll");
            level.getChunkSource().addEntity(actor);
        } catch (RuntimeException | AssertionError failure) {
            Rac1LedgeTraversal.unenroll(level);
            removeAdmission.run();
            throw failure;
        }
        Runnable cleanup = () -> {
            Rac1LedgeTraversal.unenroll(level);
            removeAdmission.run();
            level.getChunkSource().removeEntity(actor);
        };
        try {
            actor.travel(Vec3.ZERO);
            test.assertTrue(transport.frame != null && transport.frame.phase() == Rac1LedgeNetwork.Phase.IDLE,
                    "Normal travel did not open a scoped ledge handshake");
            transport.controls(0);
            Vec3 feet = origin.add(-.38, .55, 0);
            transport.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(feet.x, feet.y, feet.z, false));
            test.assertTrue(actor.position().equals(feet) && actor.packetMoves == 1 && !Rac1LedgeTraversal.ownsPacket(actor),
                    "Ordinary descent must commit exactly once and cannot publish an owned frame");
            test.startSequence().thenIdle(1).thenExecute(() -> {
                try {
                    transport.controls(1);
                    actor.travel(Vec3.ZERO);
                    test.assertTrue(transport.frame.phase() == Rac1LedgeNetwork.Phase.HOLD && Rac1LedgeTraversal.ownsPacket(actor),
                            "Checked ledge travel did not own the accepted endpoint");
                    Vec3 applied = actor.position();
                    var box = actor.getBoundingBox();
                    transport.handleMovePlayer(new ServerboundMovePlayerPacket.PosRot(
                            applied.x - .10, applied.y + .10, applied.z, 42, 8, true));
                    test.assertTrue(actor.packetMoves == 1 && actor.position().equals(applied) && actor.getBoundingBox().equals(box)
                                    && !actor.onGround() && actor.getYRot() == 42 && actor.getXRot() == 8,
                            "Owned packet ran ordinary movement/ground writes or lost look");
                    var edit = BlockPos.containing(origin.add(0, 1, 0));
                    level.setBlockAndUpdate(edit, Blocks.STONE.defaultBlockState());
                    try {
                        test.assertFalse(Rac1LedgeTraversal.ownsPacket(actor), "Obstructed lip kept packet authority");
                    } finally {
                        level.removeBlock(edit, false);
                    }
                    removeAdmission.run();
                    test.assertFalse(Rac1LedgeTraversal.ownsPacket(actor), "Revoked admission kept packet authority");
                } finally {
                    cleanup.run();
                }
            }).thenSucceed();
        } catch (RuntimeException | AssertionError failure) {
            cleanup.run();
            throw failure;
        }
    }

    private static Rac1StaticCollision.Result syntheticShelf(Vec3 origin) {
        var near = origin.add(0, 0, -3);
        var far = origin.add(0, 0, 3);
        var nearLip = near.add(0, 1.5, 0);
        var farLip = far.add(0, 1.5, 0);
        var mesh = new TriangleMesh(List.of(
                new TriangleMesh.Triangle(near.add(-6, 0, 0), far.add(-6, 0, 0), far),
                new TriangleMesh.Triangle(near.add(-6, 0, 0), far, near),
                new TriangleMesh.Triangle(near, far, farLip), new TriangleMesh.Triangle(near, farLip, nearLip),
                new TriangleMesh.Triangle(nearLip, farLip, farLip.add(4, 0, 0)),
                new TriangleMesh.Triangle(nearLip, farLip.add(4, 0, 0), nearLip.add(4, 0, 0))));
        return new Rac1StaticCollision.Result(mesh, List.of(31, 31, 31, 31, 31, 31), List.of(), List.of(),
                Optional.of(new AABB(near.add(-6, 0, 0), farLip.add(4, 0, 0))), "b".repeat(64),
                new Rac1StaticCollision.Census(0, 0, 6, 0, 0, 0, Map.of(31, 6)), 6, .75);
    }

    @SuppressWarnings("unchecked")
    private static Runnable admitSynthetic(ServerLevel level, Rac1StaticCollision.Result shelf) throws ReflectiveOperationException {
        var field = NovalisCollisionWorld.class.getDeclaredField("ACTIVE");
        field.setAccessible(true);
        var active = (Map<MinecraftServer, Map<ResourceKey<Level>, Prepared>>) field.get(null);
        var server = level.getServer();
        var before = active.get(server);
        if (before != null && !before.isEmpty()) throw new IllegalStateException("Expected a no-disc startup");
        var admitted = Map.of(level.dimension(), new Prepared(null, new NovalisCollisionIdentity(2, shelf.geometrySha256()),
                shelf, null, List.of()));
        active.put(server, admitted);
        return () -> {
            if (before == null) active.remove(server, admitted);
            else active.replace(server, admitted, before);
        };
    }

    private static final class Actor extends ServerPlayer {
        int packetMoves;

        Actor(ServerLevel level) {
            super(level.getServer(), level, new GameProfile(UUID.randomUUID(), "kerwan_ledge"),
                    ClientInformation.createDefault());
        }

        @Override public void move(MoverType type, Vec3 delta) {
            if (type == MoverType.PLAYER) packetMoves++;
            super.move(type, delta);
        }
    }

    private static final class Transport extends ServerGamePacketListenerImpl {
        Rac1LedgeNetwork.Frame frame;

        Transport(ServerPlayer actor) {
            super(actor.server, new Connection(PacketFlow.SERVERBOUND), actor,
                    CommonListenerCookie.createInitial(actor.getGameProfile(), false));
        }

        @Override public boolean isAcceptingMessages() { return true; }

        @Override public boolean hasChannel(CustomPacketPayload.Type<?> type) {
            return type == Rac1LedgeNetwork.Input.TYPE || type == Rac1LedgeNetwork.Frame.TYPE;
        }

        @Override public void send(Packet<?> packet) {
            if (packet instanceof ClientboundCustomPayloadPacket payload
                    && payload.payload() instanceof Rac1LedgeNetwork.Frame update) frame = update;
        }

        void controls(long serial) {
            Rac1LedgeTraversal.accept(player, new Rac1LedgeNetwork.Input(frame.epoch(), serial, false, false, false));
        }
    }
}
