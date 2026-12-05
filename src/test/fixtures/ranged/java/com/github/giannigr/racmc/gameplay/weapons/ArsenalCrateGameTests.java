package com.github.giannigr.racmc.gameplay.weapons;

import com.github.giannigr.racmc.games.rac1.asset.Rac1CrateDefinition;
import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.Rac1CrateBlockEntity;
import com.github.giannigr.racmc.content.block.Rac1ExplosiveFuse;
import com.github.giannigr.racmc.content.block.Rac1FallingExplosive;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.effect.EffectTriggeredEvent;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomBot;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonMagazine;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateRewards;
import com.github.giannigr.racmc.gameplay.loot.Rac1NanotechLedger;
import com.mojang.authlib.GameProfile;
import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Registered weapons and native simulation without an ISO, client process, or network listener. */
@GameTestHolder("racmc_ranged")
@PrefixGameTestTemplate(false)
public final class ArsenalCrateGameTests {
    private ArsenalCrateGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void pyrocitorPaidFlameArmsGroundedRed(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.PYROCITOR.get(), RacMcItems.PYROCITOR_AMMO.get(), Rac1Crates.EXPLOSIVE, false, false, 1);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void teslaPaidBeamArmsFallingRed(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.TESLA_CLAW.get(), RacMcItems.TESLA_CLAW_AMMO.get(), Rac1Crates.EXPLOSIVE, true, false, 1);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void teslaPaidBeamReleasesFallingNanotech(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.TESLA_CLAW.get(), RacMcItems.TESLA_CLAW_AMMO.get(), Rac1Crates.HEALTH, true, false, 0);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void suckCannonSpentCreatureArmsFallingRed(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.SUCK_CANNON.get(), null, Rac1Crates.EXPLOSIVE, true, false, 1);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void rynoInitialObstructionArmsTheDirectGroundedRed(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.RYNO.get(), RacMcItems.RYNO_AMMO.get(), Rac1Crates.EXPLOSIVE, false, false, 1);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void dronePhysicallyInterceptsGroundedAmmo(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.DRONE_DEVICE.get(), RacMcItems.DRONE_DEVICE_AMMO.get(), Rac1Crates.AMMO, false, false, 0);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void dronePhysicallyInterceptsFallingRed(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.DRONE_DEVICE.get(), RacMcItems.DRONE_DEVICE_AMMO.get(), Rac1Crates.EXPLOSIVE, true, false, 1);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void paidThrownDecoyHitsGroundedBolts(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.DECOY_GLOVE.get(), RacMcItems.DECOY_GLOVE_AMMO.get(), Rac1Crates.BOLT, false, false, 0);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void paidThrownDecoyArmsFallingRed(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.DECOY_GLOVE.get(), RacMcItems.DECOY_GLOVE_AMMO.get(), Rac1Crates.EXPLOSIVE, true, false, 1);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void morphHeldBeamBreaksGroundedBoltsWithoutAChicken(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.MORPH_O_RAY.get(), null, Rac1Crates.BOLT, false, false, 0);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void morphHeldBeamArmsFallingRedWithoutAChicken(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.MORPH_O_RAY.get(), null, Rac1Crates.EXPLOSIVE, true, false, 1);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void nativeAdventureProtectionDeniesGroundedDrone(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.DRONE_DEVICE.get(), RacMcItems.DRONE_DEVICE_AMMO.get(), Rac1Crates.AMMO, false, true, 0);
    }

    @GameTest(template = "empty", timeoutTicks = 55)
    public static void nativeAdventureProtectionDeniesFallingBeam(GameTestHelper h) throws Exception {
        exercise(h, RacMcItems.TESLA_CLAW.get(), RacMcItems.TESLA_CLAW_AMMO.get(), Rac1Crates.EXPLOSIVE, true, true, 1);
    }

    @GameTest(template = "empty")
    public static void oneAmmoStackAndBreakBurstAcrossNativeAndFallingCopies(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4, 5, 6));
        var crate = place(level, pos, Rac1Crates.AMMO);
        var state = crate.getBlockState();
        var saved = crate.saveWithoutMetadata(level.registryAccess());
        var id = crate.rewardId();
        var breaks = new int[1];
        Consumer<EffectTriggeredEvent> observe = event -> {
            if (event.signal().lifecycle().equals(id)) breaks[0]++;
        };
        NeoForge.EVENT_BUS.addListener(observe);
        try {
            var carrier = FallingBlockEntity.fall(level, pos, state);
            carrier.blockData = saved.copy();
            h.assertTrue(Rac1CrateRewards.destroy(level, carrier, null), "Original falling crate failed");
            var copy = place(level, pos, Rac1Crates.AMMO);
            copy.loadWithComponents(saved, level.registryAccess());
            h.assertTrue(!Rac1CrateRewards.destroy(level, pos, state, null), "Stale native representation paid again");
            h.assertTrue(breaks[0] == 1, "Stale representation produced a duplicate break effect");
            var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1.5));
            h.assertTrue(drops.size() == 1 && drops.getFirst().hasPickUpDelay()
                    && drops.getFirst().getDeltaMovement().y > 0, "One source-motion pickup with default delay");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(observe);
        }
    }

    @GameTest(template = "empty")
    public static void rejectedOrReplacedIncarnationGetsNoContact(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4, 5, 6));
        var crate = place(level, pos, Rac1Crates.EXPLOSIVE);
        var held = RangedCrateHits.capture(level, pos);
        var fixture = new Owner(level, GameType.SURVIVAL);
        var player = fixture.player;
        var replacements = new int[1];
        Consumer<BlockEvent.BreakEvent> replace = event -> {
            if (event.getPlayer() != player || !event.getPos().equals(pos)) return;
            replacements[0]++;
            level.removeBlock(pos, false);
            place(level, pos, Rac1Crates.EXPLOSIVE);
        };
        NeoForge.EVENT_BUS.addListener(replace);
        try {
            h.assertTrue(!held.commit(player, RangedCrateHits.Fuse.IMPACT, () -> true)
                    && !held.commit(player, RangedCrateHits.Fuse.SHORT, () -> true)
                    && replacements[0] == 1, "Original collision was reinterpreted as a new crate");
            h.assertTrue(level.getBlockEntity(pos) instanceof Rac1CrateBlockEntity other && other != crate
                    && other.fuse.remaining() == Rac1ExplosiveFuse.IDLE && crate.fuse.remaining() == Rac1ExplosiveFuse.IDLE,
                    "A replaced target armed or paid");
            h.succeed();
        } finally {
            fixture.close();
            NeoForge.EVENT_BUS.unregister(replace);
        }
    }

    @GameTest(template = "empty", timeoutTicks = 12)
    public static void attributedRedBlastRechecksTheNativeActorAndProtectedNeighbors(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(4, 5, 6));
        var emitter = place(level, pos, Rac1Crates.EXPLOSIVE);
        var ordinary = place(level, pos.north(), Rac1Crates.AMMO);
        var chain = place(level, pos.south(), Rac1Crates.EXPLOSIVE);
        var fixture = new Owner(level, GameType.SURVIVAL);
        var player = fixture.player;
        Consumer<BlockEvent.BreakEvent> protect = event -> {
            if (event.getPlayer() == player && (event.getPos().equals(pos.north()) || event.getPos().equals(pos.south())))
                event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(protect);
        h.assertTrue(RangedCrateHits.capture(level, pos).commit(player, RangedCrateHits.Fuse.IMPACT, () -> true)
                && emitter.fuse.remaining() == 1 && !emitter.isRemoved(),
                "The contact must only arm its own deferred fuse");
        h.runAtTickTime(5, () -> {
            try {
                h.assertTrue(emitter.isRemoved() && level.getBlockEntity(pos.north()) == ordinary
                        && level.getBlockEntity(pos.south()) == chain && chain.fuse.remaining() == Rac1ExplosiveFuse.IDLE,
                        "A weapon's delayed blast bypassed neighbor protection");
                h.succeed();
            } finally {
                fixture.close();
                NeoForge.EVENT_BUS.unregister(protect);
            }
        });
    }

    @GameTest(template = "empty", timeoutTicks = 95)
    public static void paidDoomCanisterDeploysAnAgentThatContactsFallingRed(GameTestHelper h) {
        var level = h.getLevel();
        var base = h.absolutePos(new BlockPos(4, 4, 4));
        for (var pos : BlockPos.betweenClosed(base.offset(-2, -1, -2), base.offset(4, -1, 6))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        }
        var fixture = new Owner(level, GameType.SURVIVAL);
        var owner = fixture.player;
        var feet = Vec3.atBottomCenterOf(base);
        owner.setPos(feet);
        owner.setNoGravity(true);
        owner.setYRot(0);
        owner.setXRot(0);
        var held = new ItemStack(RacMcItems.GLOVE_OF_DOOM.get());
        owner.setItemInHand(InteractionHand.MAIN_HAND, held);
        owner.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(RacMcItems.GLOVE_OF_DOOM_AMMO.get()));
        var falling = new Rac1FallingExplosive[1];
        var sawShort = new boolean[1];
        for (int tick = 1; tick <= 75; tick++) {
            int now = tick;
            h.runAtTickTime(tick, () -> {
                if (now == 9) held.use(level, owner, InteractionHand.MAIN_HAND);
                owner.doTick();
                if (falling[0] == null) {
                    var agents = level.getEntitiesOfClass(DoomBot.class, new AABB(base).inflate(9));
                    if (!agents.isEmpty()) {
                        // Put a falling receiver in the path of a normally deployed and moving agent.
                        var agent = agents.getFirst();
                        var at = agent.position().add(.65, 0, 0);
                        var staging = BlockPos.containing(at).above(2);
                        var crate = place(level, staging, Rac1Crates.EXPLOSIVE);
                        Rac1FallingExplosive.fall(level, staging, crate.getBlockState());
                        falling[0] = level.getEntitiesOfClass(Rac1FallingExplosive.class, new AABB(staging)).getFirst();
                        falling[0].setPos(at);
                        falling[0].setNoGravity(true);
                    }
                } else {
                    var remaining = falling[0].fuse.remaining();
                    if (remaining >= 2 && remaining <= 5 && owner.getUUID().equals(falling[0].fuse.weaponOwner()))
                        sawShort[0] = true;
                }
                if (now == 75) {
                    try {
                        h.assertTrue(sawShort[0] && falling[0] != null && falling[0].isRemoved(),
                                "The native deployed agent did not arm a visible red crate with its short fuse");
                        h.assertTrue(owner.getOffhandItem().isEmpty(), "Deploying one canister did not spend one round");
                        h.succeed();
                    } finally {
                        fixture.close();
                    }
                }
            });
        }
    }

    private static void exercise(GameTestHelper h, Item weapon, Item ammo, Rac1CrateDefinition definition,
                                 boolean falling, boolean restricted, int redFuseMinimum) throws Exception {
        var level = h.getLevel();
        boolean nearLaunch = weapon == RacMcItems.RYNO.get();
        boolean firedCreature = weapon == RacMcItems.SUCK_CANNON.get();
        boolean morph = weapon == RacMcItems.MORPH_O_RAY.get();
        var position = h.absolutePos(new BlockPos(4, 5, nearLaunch ? 5 : 7));
        var base = h.absolutePos(new BlockPos(4, 4, 4));
        var crate = place(level, position, definition);
        var reward = crate.rewardId();
        var tnt = position.east();
        var terrain = position.west();
        level.setBlock(tnt, Blocks.TNT.defaultBlockState(), 3);
        level.setBlock(terrain, Blocks.STONE.defaultBlockState(), 3);
        final FallingBlockEntity carrier;
        if (falling && definition == Rac1Crates.EXPLOSIVE) {
            Rac1FallingExplosive.fall(level, position, crate.getBlockState());
            carrier = level.getEntitiesOfClass(Rac1FallingExplosive.class, new AABB(position)).getFirst();
        } else if (falling) {
            var data = crate.saveWithoutMetadata(level.registryAccess());
            carrier = FallingBlockEntity.fall(level, position, crate.getBlockState());
            carrier.blockData = data;
        } else {
            carrier = null;
        }
        if (carrier != null) {
            carrier.setNoGravity(true);
            carrier.dropItem = false;
        }
        var fixture = new Owner(level, restricted ? GameType.ADVENTURE : GameType.SURVIVAL);
        var owner = fixture.player;
        var feet = Vec3.atBottomCenterOf(base).add(nearLaunch ? .3 : 0, 0, nearLaunch ? .12 : 0);
        owner.setPos(feet);
        owner.setNoGravity(true);
        owner.setYRot(0);
        owner.setXRot(weapon == RacMcItems.DECOY_GLOVE.get() ? 10 : 0);
        var held = new ItemStack(weapon);
        owner.setItemInHand(InteractionHand.MAIN_HAND, held);
        if (ammo != null) owner.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(ammo, 1));
        else if (firedCreature) held.set(RacMcItems.SUCK_CANNON_MAGAZINE.get(),
                new SuckCannonMagazine(List.of(SuckCannonMagazine.Creature.CHICKEN)));
        var observedFuse = new int[]{Rac1ExplosiveFuse.IDLE};
        for (int tick = 1; tick <= 35; tick++) {
            int now = tick;
            h.runAtTickTime(tick, () -> {
                if (now == 9) {
                    h.assertTrue(!restricted || owner.blockActionRestricted(level, position, GameType.ADVENTURE),
                            "Fixture must actually exercise native Adventure protection");
                    held.use(level, owner, InteractionHand.MAIN_HAND);
                }
                owner.doTick();
                int fuse = carrier instanceof Rac1FallingExplosive explosive
                        ? explosive.fuse.remaining() : crate.fuse.remaining();
                if (morph && now == 10) {
                    h.assertTrue(fuse == Rac1ExplosiveFuse.IDLE && (carrier == null
                            ? level.getBlockEntity(position) == crate : !carrier.isRemoved()),
                            "Morph crate contact skipped the held sample gate");
                }
                if (observedFuse[0] == Rac1ExplosiveFuse.IDLE && fuse >= redFuseMinimum)
                    observedFuse[0] = fuse;
                if (now != 35) return;
                try {
                    boolean gone = carrier == null ? level.getBlockEntity(position) != crate : carrier.isRemoved();
                    h.assertTrue(gone != restricted, weapon + " unexpected destruction: " + gone + ", fuse=" + fuse);
                    if (definition == Rac1Crates.EXPLOSIVE) {
                        int first = observedFuse[0];
                        boolean expectedFuse = nearLaunch || firedCreature ? first == 1 : first >= 2 && first <= 5;
                        h.assertTrue(restricted ? first == Rac1ExplosiveFuse.IDLE : expectedFuse,
                                "Red contact skipped or changed the fuse: " + first);
                    }
                    if (firedCreature) {
                        h.assertTrue(!held.has(RacMcItems.SUCK_CANNON_MAGAZINE.get()), "Use must spend one stored creature");
                    } else {
                        h.assertTrue(owner.getOffhandItem().isEmpty(), "Use must spend exactly its one available round");
                    }
                    h.assertTrue(level.getBlockState(tnt).is(Blocks.TNT) && level.getBlockState(terrain).is(Blocks.STONE),
                            "Weapon-triggered crate effects modified non-RaC terrain");
                    if (definition == Rac1Crates.AMMO && !restricted) {
                        var drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(position).inflate(6));
                        h.assertTrue(drops.size() == 1 && drops.getFirst().getItem().is(ammo)
                                && drops.getFirst().getItem().getCount() >= 1
                                && drops.getFirst().getItem().getCount() <= 2, "Owned stock must route to one stack");
                    } else if (definition == Rac1Crates.HEALTH) {
                        h.assertTrue(Rac1NanotechLedger.get(level).released(reward) != restricted,
                                "Native health crate did not use the single cluster ledger");
                    }
                    if (morph) {
                        h.assertTrue(level.getEntitiesOfClass(net.minecraft.world.entity.animal.Chicken.class,
                                new AABB(position).inflate(8)).isEmpty(), "A crate became a chicken");
                    }
                } finally {
                    fixture.close();
                }
                h.succeed();
            });
        }
    }

    private static Rac1CrateBlockEntity place(ServerLevel level, BlockPos pos, Rac1CrateDefinition definition) {
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pos, RacMcBlocks.crate(definition).get().defaultBlockState(), 3);
        var crate = (Rac1CrateBlockEntity) level.getBlockEntity(pos);
        crate.initializeReward();
        return crate;
    }

    public static void registerOwner(ServerPlayer player) {
        testPlayers(player).put(player.getUUID(), player);
    }

    public static void unregisterOwner(ServerPlayer player) {
        testPlayers(player).remove(player.getUUID(), player);
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, ServerPlayer> testPlayers(ServerPlayer player) {
        try {
            var field = PlayerList.class.getDeclaredField("playersByUUID");
            field.setAccessible(true);
            return (Map<UUID, ServerPlayer>) field.get(player.server.getPlayerList());
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("Fixture cannot index its in-process owner", failure);
        }
    }

    private static final class Owner {
        final ServerPlayer player;
        final EmbeddedChannel channel = new EmbeddedChannel();

        Owner(ServerLevel level, GameType mode) {
            var profile = new GameProfile(UUID.randomUUID(), "p96-crate-probe");
            player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
            var transport = new Connection(PacketFlow.SERVERBOUND) {
                @Override public Channel channel() { return channel; }
            };
            player.connection = new ServerGamePacketListenerImpl(level.getServer(), transport,
                    player, CommonListenerCookie.createInitial(profile, false)) {
                @Override public boolean isAcceptingMessages() { return true; }
                @Override public void send(Packet<?> packet) {}
            };
            registerOwner(player);
            player.setGameMode(mode);
        }

        void close() {
            player.stopUsingItem();
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(player));
            unregisterOwner(player);
            channel.finishAndReleaseAll();
        }
    }
}
