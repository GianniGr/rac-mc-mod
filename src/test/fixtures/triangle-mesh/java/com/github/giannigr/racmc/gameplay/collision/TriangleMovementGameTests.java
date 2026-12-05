package com.github.giannigr.racmc.gameplay.collision;

import com.github.giannigr.racmc.RacMcConstants;
import com.mojang.authlib.GameProfile;
import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

/** Runs the production hooks with synthetic geometry and a packet sink; no network client. */
@GameTestHolder("racmc_triangle_mesh")
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class TriangleMovementGameTests {
    private static Item multiPlace;

    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.ITEM, helper -> {
            multiPlace = new Item(new Item.Properties()) {
                @Override
                public InteractionResult useOn(UseOnContext context) {
                    BlockPos base = context.getClickedPos().above();
                    context.getLevel().setBlockAndUpdate(base, Blocks.STONE.defaultBlockState());
                    context.getLevel().setBlockAndUpdate(base.offset(1, 1, 0), Blocks.STONE.defaultBlockState());
                    return InteractionResult.SUCCESS;
                }
            };
            helper.register(ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, "triangle_fixture_multi_place"), multiPlace);
        });
    }

    @GameTest(template = "empty")
    public static void composedMovement(GameTestHelper helper) throws ReflectiveOperationException {
        run(helper.getLevel(), helper.absolutePos(new BlockPos(1, 1, 1)).atY(180));
        helper.succeed();
    }

    static void run(ServerLevel level, BlockPos origin) throws ReflectiveOperationException {
        Course course = new Course(level, origin);
        course.quad(new Vec3(0, 0, 0), new Vec3(6, 3, 0), new Vec3(6, 3, 5), new Vec3(0, 0, 5));
        course.floor(8, 24, 0, 0, 6);
        course.wall(10, 0, 3, 0, 1.4);
        course.floor(13, 16, 1.6, 0, 3);
        course.wall(20, .8, 3, 2, 4);
        course.wall(31.5, 0, 3, 0, 3);
        course.floor(34, 36, .75, 0, 2);
        course.wall(38.5, 1.05, 2, 0, 1);
        course.floor(40, 41, 1.3, 0, 1);
        course.floor(42, 43, .5, 0, 1);
        course.wall(48, 0, 3, 0, 2);
        course.floor(54, 60, 0, 0, 3);
        course.floor(64, 71, 0, 0, 3);
        // A Z-facing obstacle met only on vanilla's last leg of the X-then-Z route.
        course.quad(new Vec3(73, 0, 2), new Vec3(74, 0, 2), new Vec3(74, 3, 2), new Vec3(73, 3, 2));
        course.floor(80, 83, 0, 0, 3);
        course.floor(80, 81.5, 1.85, 0, 3);
        course.quad(new Vec3(83, 0, 0), new Vec3(87, 2, 0), new Vec3(87, 2, 3), new Vec3(83, 0, 3));
        course.floor(92, 100, .125, 0, 3);
        TriangleMesh mesh = new TriangleMesh(course.triangles);
        Probe probe = course.player(46.5, 0, 1);
        course.move(probe, 2, 0, 0);
        course.expect(probe, 48.5, 0, 1);
        check(LevelTriangleMeshes.get(level).isEmpty(), "Synthetic level unexpectedly active by default");

        LevelTriangleMeshes.register(level, mesh);
        try {
            check(LevelTriangleMeshes.get(level).orElseThrow() == mesh, "Registry did not return this level's mesh");
            for (ServerLevel other : level.getServer().getAllLevels()) {
                if (other != level) {
                    check(LevelTriangleMeshes.get(other).isEmpty(), "Mesh leaked to another level");
                }
            }
            movement(course, mesh);
            vanillaComposition(course, mesh);
            placement(course);
            packets(course);
            vehiclePackets(course);
        } finally {
            NeoForge.EVENT_BUS.post(new LevelEvent.Unload(level));
        }
        check(LevelTriangleMeshes.get(level).isEmpty(), "Unload did not remove the exact level binding");
        course.reset(probe, 46.5, 0, 1);
        course.move(probe, 2, 0, 0);
        course.expect(probe, 48.5, 0, 1);
        System.out.println("P138 SCOPE PASS: default, level identity, unload, and vanilla afterward");
    }

    private static void movement(Course c, TriangleMesh mesh) {
        Probe p = c.player(1.5, .9, 2);
        c.move(p, .4, -.08, .3);
        c.expect(p, 1.9, 1.1, 2.3);
        check(p.onGround() && p.verticalCollisionBelow && !p.horizontalCollision, "Uphill did not report footing");
        c.move(p, -.4, -.08, -.3);
        c.expect(p, 1.5, .9, 2);
        check(p.onGround(), "Downhill lost footing");
        p.jumpFromGround();
        c.move(p, 0, p.getDeltaMovement().y, 0);
        check(!p.onGround() && c.local(p).y > 1.2, "Jump failed to leave ramp");
        c.move(p, 0, -4, 0);
        c.expect(p, 1.5, .9, 2);
        check(p.onGround(), "Fall failed to land");
        c.reset(p, 9.3, 0, 1);
        c.move(p, 3, -.08, 0);
        c.expect(p, 10 - p.getBbWidth() / 2, 0, 1);
        check(p.horizontalCollision && !mesh.overlaps(p.getBoundingBox()), "Skinny wall did not stop movement");

        c.reset(p, 12, 0, 1.5);
        c.move(p, 2, -.08, 0);
        c.expect(p, 13 - p.getBbWidth() / 2, 0, 1.5);
        p.setShiftKeyDown(true);
        p.refreshPose();
        check(p.getPose() == Pose.CROUCHING, "Player did not crouch");
        c.move(p, 1.2, -.08, 0);
        check(c.local(p).x > 13.8, "Crouched move did not fit under ceiling");
        p.setShiftKeyDown(false);
        p.refreshPose();
        check(p.getPose() == Pose.CROUCHING && !mesh.overlaps(p.getBoundingBox()), "Pose expanded into overhead");
        c.move(p, 0, 2, 0);
        c.expect(p, 13.9, 1.6 - p.getBbHeight(), 1.5);
        check(p.verticalCollision && !p.onGround(), "Ceiling contact was treated as ground");

        c.reset(p, 23.8, 0, 5);
        p.setShiftKeyDown(true);
        c.move(p, 1, -.08, 0);
        check(c.local(p).x < 24.3 && p.onGround(), "Sneak walked off a mesh edge");
        p.setShiftKeyDown(false);
        c.move(p, 1, -.08, 0);
        check(c.local(p).x > 24.8 && !p.onGround(), "Normal move failed to leave mesh edge");
        c.reset(p, 10, .3, 1);
        c.move(p, 1, 1, 0);
        c.expect(p, 10, .3, 1);
        check(mesh.overlaps(p.getBoundingBox()), "Embedded start was not held for recovery");
        c.block(96, -1, 1, Blocks.SOUL_SAND.defaultBlockState());
        c.reset(p, 96.5, .125, 1.5);
        c.move(p, 0, -.08, 0);
        check(p.onGround() && p.blockSpeed() == 1, "Nonsupporting soul sand altered mesh ground speed");
        c.block(98, -1, 1, Blocks.SLIME_BLOCK.defaultBlockState());
        c.reset(p, 98.5, .125, 1.5);
        c.move(p, 0, -.08, 0);
        p.setDeltaMovement(.1, 0, 0);
        p.travel(Vec3.ZERO);
        check(Math.abs(p.getDeltaMovement().x - .0546) < 1e-6, "Nonsupporting slime altered mesh travel friction");
        System.out.println("P138 MOVEMENT PASS: uphill/downhill, footing, jump/fall, thin wall, overhead, pose, sneak, embedded hold");
    }

    private static void vanillaComposition(Course c, TriangleMesh mesh) {
        Probe p = c.player(17, 0, 1);
        c.block(18, 0, 1, Blocks.STONE_SLAB.defaultBlockState());
        c.move(p, 2, -.08, 0);
        c.expect(p, 19, .5, 1);
        c.block(18, 0, 2, Blocks.STONE_SLAB.defaultBlockState());
        c.block(19, 0, 2, Blocks.STONE_SLAB.defaultBlockState());
        c.reset(p, 17, 0, 2.5);
        c.move(p, 4, -.08, 0);
        c.expect(p, 20 - p.getBbWidth() / 2, .5, 2.5);
        check(!mesh.overlaps(p.getBoundingBox()), "Vanilla step route crossed wall");

        c.reset(p, 70, 0, .5);
        c.move(p, 3.5, 0, 3);
        c.expect(p, 73.5, 0, 2 - p.getBbWidth() / 2);
        c.block(56, 0, 1, Blocks.STONE.defaultBlockState());
        c.reset(p, 55, 0, 1.5);
        c.move(p, 3, -.08, 0);
        c.expect(p, 56 - p.getBbWidth() / 2, 0, 1.5);
        c.block(56, 0, 1, Blocks.AIR.defaultBlockState());

        var boat = EntityType.BOAT.create(c.level);
        boat.setPos(c.world(57, .4, 1.5));
        check(c.level.addFreshEntity(boat), "Could not add collision entity");
        c.reset(p, 55, 0, 1.5);
        c.move(p, 3, -.08, 0);
        c.expect(p, 57 - (p.getBbWidth() + boat.getBbWidth()) / 2, 0, 1.5);
        boat.discard();

        var border = c.level.getWorldBorder();
        double centerX = border.getCenterX(), centerZ = border.getCenterZ(), size = border.getSize();
        try {
            border.setCenter(c.origin.getX() + 62, c.origin.getZ() + 1);
            border.setSize(12);
            c.reset(p, 67, 0, 1.5);
            c.move(p, 1.5, -.08, 0);
            c.expect(p, 68 - p.getBbWidth() * .5, 0, 1.5);
        } finally {
            border.setCenter(centerX, centerZ);
            border.setSize(size);
        }
        System.out.println("P138 COMPOSITION PASS: vanilla step, blocked step, actual axis order, block, entity, border");
    }

    private static void placement(Course c) {
        Probe p = c.player(28, 0, 1.5);
        check(c.place(p, Items.STONE, 31, 0, 0) == InteractionResult.FAIL, "Solid volume crossing wall was placed");
        check(c.place(p, Items.STONE, 30, 0, 0).consumesAction(), "Unobstructed solid placement failed");
        check(c.place(p, Items.STONE, 34, 0, 0) == InteractionResult.FAIL, "Full block crossing raised floor was placed");
        check(c.place(p, Items.STONE_SLAB, 34, 0, 0).consumesAction(), "Bottom slab clear of mesh rejected as full cube");
        ItemStack upperSlab = new ItemStack(Items.STONE_SLAB);
        upperSlab.set(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY.with(SlabBlock.TYPE, SlabType.TOP));
        check(c.place(p, upperSlab, 35, 0, 0) == InteractionResult.FAIL && upperSlab.getCount() == 1,
                "Item state properties put a slab through the floor");
        check(c.place(p, Items.DANDELION, 31, 0, 1).consumesAction(), "Noncolliding placement was rejected");
        check(c.place(p, Items.STONE, 54, 0, 0).consumesAction(), "Face contact placed against mesh was rejected");
        check(c.place(p, Items.OAK_DOOR, 40, 0, 0) == InteractionResult.FAIL
                        && c.level.isEmptyBlock(c.origin.offset(40, 0, 0)) && c.level.isEmptyBlock(c.origin.offset(40, 1, 0)),
                "Door preflight missed its upper collision shape");
        check(c.place(p, Items.STONE_STAIRS, 42, 0, 0) == InteractionResult.FAIL,
                "The internal seam of a stair shape was treated as exposed contact");
        check(c.place(p, multiPlace, 37, 0, 0) == InteractionResult.FAIL, "Server transaction accepted overlapping secondary block");
        check(c.level.isEmptyBlock(c.origin.offset(37, 0, 0)) && c.level.isEmptyBlock(c.origin.offset(38, 1, 0)),
                "Placement transaction did not roll back both blocks");
        System.out.println("P138 PLACEMENT PASS: solid rejection, clear placement, exact slab/empty shapes, compound rollback");
    }

    private static void packets(Course c) throws ReflectiveOperationException {
        Probe prediction = c.player(1.5, .9, 2), remote = c.player(1.5, .9, 2);
        Probe floor = c.player(55, .35, 2.5);
        Probe wall = c.player(47.65, 0, 1);
        Probe airborne = c.player(55, 2, 2.5);
        c.block(94, -1, 1, Blocks.HAY_BLOCK.defaultBlockState());
        Probe falling = c.player(94.5, 2, 1.5);
        List<Probe> tracked = List.of(remote, floor, wall, airborne, falling);
        tracked.forEach(c.level::addNewPlayer);
        try {
            for (double dx : new double[] { .4, -.4, .00025 }) {
                c.move(prediction, dx, -.08, 0);
                remote.packet(prediction.position(), false);
                check(remote.position().distanceTo(prediction.position()) < 2e-6 && remote.sink.corrections == 0,
                        "Packet disagreed with shared SELF prediction: " + c.local(remote) + " vs " + c.local(prediction));
                check(remote.onGround() && !remote.floating(), "Server lost real ramp footing or flagged floating");
            }
            c.reset(prediction, 81.1, 0, 1.5);
            c.reset(remote, 81.1, 0, 1.5);
            c.move(prediction, 2.4, -.08, 0);
            c.expect(prediction, 83.5, .4, 1.5);
            remote.packet(prediction.position(), true);
            c.expect(remote, 83.5, .4, 1.5);
            check(remote.sink.corrections == 0 && remote.onGround(), "Valid uphill path after overhead was not accepted");

            Vec3 preTrialVelocity = new Vec3(0, -.3, 0);
            floor.setDeltaMovement(preTrialVelocity);
            floor.fallDistance = 2;
            floor.packet(c.world(55, -.1, 2.5), false);
            c.expect(floor, 55, .35, 2.5);
            check(floor.sink.corrections == 1 && !floor.onGround() && !floor.verticalCollisionBelow
                            && floor.getDeltaMovement().equals(preTrialVelocity) && floor.fallDistance == 2,
                    "Vertical packet rollback retained trial position, footing, fall distance, or velocity");

            wall.packet(c.world(47.8, 0, 1), false);
            c.expect(wall, 47.65, 0, 1);
            check(wall.sink.corrections == 1, "Packet bypassed thin-wall clipping within vanilla tolerance");

            airborne.packet(c.world(55.2, 2, 2.5), true);
            check(!airborne.onGround() && airborne.floating() && airborne.sink.corrections == 0,
                    "Client ground bit granted unsupported footing or suppressed floating");

            falling.fallDistance = 8;
            Field spawnProtection = ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
            spawnProtection.setAccessible(true);
            spawnProtection.setInt(falling, 0);
            falling.packet(c.world(94.5, .125, 1.5), false);
            c.expect(falling, 94.5, .125, 1.5);
            check(falling.onGround() && falling.fallDistance == 0 && falling.getHealth() <= 15,
                    "Mesh fall damage: ground=" + falling.onGround() + ", fall=" + falling.fallDistance + ", hp=" + falling.getHealth());
        } finally {
            tracked.forEach(p -> c.level.removePlayerImmediately(p, Entity.RemovalReason.DISCARDED));
        }
        System.out.println("P138 PACKET PASS: predicted slope/microstep accepted, floor and thin-wall corrections, grounded and airborne floating");
    }

    private static void vehiclePackets(Course c) {
        Probe driver = c.player(46.6, .1, 1);
        var boat = EntityType.BOAT.create(c.level);
        var report = EntityType.BOAT.create(c.level);
        boat.setPos(c.world(46.6, .1, 1));
        c.level.addNewPlayer(driver);
        check(c.level.addFreshEntity(boat), "Could not add vehicle packet fixture");
        try {
            check(driver.startRiding(boat, true), "Cannot mount packet fixture boat");
            driver.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(driver.sink.teleportId));
            driver.connection.tick();
            report.setPos(c.world(46.8, .1, 1));
            driver.connection.handleMoveVehicle(new ServerboundMoveVehiclePacket(report));
            Vec3 accepted = boat.position();
            check(accepted.distanceTo(report.position()) < 2e-6 && driver.sink.vehicleCorrections == 0,
                    "Valid vehicle move was not accepted: " + accepted);
            report.setPos(c.world(47.5, .1, 1));
            driver.connection.handleMoveVehicle(new ServerboundMoveVehiclePacket(report));
            check(boat.position().equals(accepted) && driver.sink.vehicleCorrections == 1,
                    "Vehicle bypassed the mesh within native movement tolerance");
        } finally {
            driver.stopRiding();
            boat.discard();
            c.level.removePlayerImmediately(driver, Entity.RemovalReason.DISCARDED);
        }
        System.out.println("P138 VEHICLE PACKET PASS: accepted endpoint and native correction");
    }

    private static void check(boolean passed, String detail) {
        if (!passed) {
            throw new AssertionError(detail);
        }
    }

    private record Course(ServerLevel level, BlockPos origin, List<TriangleMesh.Triangle> triangles) {
        Course(ServerLevel level, BlockPos origin) {
            this(level, origin, new ArrayList<>());
        }

        Vec3 world(double x, double y, double z) {
            return new Vec3(origin.getX() + x, origin.getY() + y, origin.getZ() + z);
        }

        Vec3 local(Probe player) {
            return player.position().subtract(Vec3.atLowerCornerOf(origin));
        }

        void expect(Probe player, double x, double y, double z) {
            check(player.position().distanceTo(world(x, y, z)) < 2e-6,
                    "Expected " + new Vec3(x, y, z) + ", got " + local(player));
        }

        void quad(Vec3 a, Vec3 b, Vec3 c, Vec3 d) {
            Vec3 offset = Vec3.atLowerCornerOf(origin);
            triangles.add(new TriangleMesh.Triangle(a.add(offset), b.add(offset), c.add(offset)));
            triangles.add(new TriangleMesh.Triangle(a.add(offset), c.add(offset), d.add(offset)));
        }

        void floor(double x0, double x1, double y, double z0, double z1) {
            quad(new Vec3(x0, y, z0), new Vec3(x1, y, z0), new Vec3(x1, y, z1), new Vec3(x0, y, z1));
        }

        void wall(double x, double y0, double y1, double z0, double z1) {
            quad(new Vec3(x, y0, z0), new Vec3(x, y0, z1), new Vec3(x, y1, z1), new Vec3(x, y1, z0));
        }

        Probe player(double x, double y, double z) {
            Probe player = new Probe(level);
            reset(player, x, y, z);
            return player;
        }

        void reset(Probe player, double x, double y, double z) {
            player.setPose(Pose.STANDING);
            player.setPos(world(x, y, z));
            player.setOnGround(false);
            player.verticalCollisionBelow = false;
            player.connection.resetPosition();
        }

        void move(Probe player, double x, double y, double z) {
            player.move(MoverType.SELF, new Vec3(x, y, z));
        }

        void block(int x, int y, int z, BlockState state) {
            level.setBlockAndUpdate(origin.offset(x, y, z), state);
        }

        InteractionResult place(Probe player, Item item, int x, int y, int z) {
            return place(player, new ItemStack(item), x, y, z);
        }

        InteractionResult place(Probe player, ItemStack stack, int x, int y, int z) {
            BlockPos pos = origin.offset(x, y, z);
            block(x, y - 1, z, Blocks.DIRT.defaultBlockState());
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            return stack.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos.below()), Direction.UP, pos.below(), false)));
        }
    }

    private static final class Probe extends ServerPlayer {
        private final Sink sink;

        Probe(ServerLevel level) {
            super(level.getServer(), level, new GameProfile(UUID.randomUUID(), "triangle_probe"), ClientInformation.createDefault());
            sink = new Sink(this, level);
            connection = sink;
        }

        void refreshPose() {
            updatePlayerPose();
        }

        float blockSpeed() {
            return getBlockSpeedFactor();
        }

        void packet(Vec3 target, boolean ground) {
            connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(target.x, target.y, target.z, ground));
        }

        boolean floating() throws ReflectiveOperationException {
            Field field = ServerGamePacketListenerImpl.class.getDeclaredField("clientIsFloating");
            field.setAccessible(true);
            return field.getBoolean(connection);
        }
    }

    private static final class Sink extends ServerGamePacketListenerImpl {
        private int corrections;
        private int teleportId;
        private int vehicleCorrections;

        Sink(ServerPlayer player, ServerLevel level) {
            super(level.getServer(), new Connection(PacketFlow.SERVERBOUND) {
                private final EmbeddedChannel channel = new EmbeddedChannel();

                @Override public Channel channel() {
                    return channel;
                }
            }, player, CommonListenerCookie.createInitial(player.getGameProfile(), false));
        }

        @Override public void send(Packet<?> packet) {
            if (packet instanceof ClientboundPlayerPositionPacket teleport) {
                corrections++;
                teleportId = teleport.getId();
            } else if (packet instanceof ClientboundMoveVehiclePacket) {
                vehicleCorrections++;
            }
        }
    }
}
