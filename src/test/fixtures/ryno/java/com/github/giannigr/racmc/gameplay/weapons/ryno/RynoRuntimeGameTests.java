package com.github.giannigr.racmc.gameplay.weapons.ryno;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.weapons.Rac1AmmoPolicy;
import com.mojang.authlib.GameProfile;
import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Real item, projectile and crate hooks; a private synthetic owner entry replaces client login. */
@GameTestHolder("p82ryno")
@PrefixGameTestTemplate(false)
public final class RynoRuntimeGameTests {
    private RynoRuntimeGameTests() {}

    @GameTest(template = "empty", timeoutTicks = 75)
    public static void oneRoundLaunchesSevenAfterRelease(GameTestHelper h) throws Exception {
        var fixture = new Fixture(h, GameType.SURVIVAL);
        fixture.player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(fixture.ammo, 1));
        fixture.player.getInventory().setItem(3, new ItemStack(fixture.ammo, 4));
        var starts = new ArrayList<Long>();
        var missiles = new ArrayList<RynoMissile>();
        Consumer<EntityJoinLevelEvent> join = event -> {
            if (event.getEntity() instanceof RynoMissile missile && missile.getOwner() == fixture.player) {
                starts.add(h.getLevel().getGameTime());
                missiles.add(missile);
            }
        };
        NeoForge.EVENT_BUS.addListener(join);
        for (int tick = 1; tick <= 52; tick++) {
            int now = tick;
            h.runAtTickTime(tick, () -> {
                fixture.tick();
                if (now == 9) fixture.press();
                if (now == 10) fixture.player.releaseUsingItem();
                if (now == 30) fixture.press(); // Recovery still running; this press cannot buy another salvo.
                if (now == 52) {
                    try {
                        h.assertTrue(starts.size() == 7, "Exactly seven missiles from one press: " + starts.size());
                        for (int shot = 0; shot < 7; shot++) {
                            h.assertTrue(starts.get(shot) - starts.getFirst() == 3L * shot, "Wrong missile interval");
                            h.assertTrue(missiles.get(shot).accepted() && missiles.get(shot).barrel() == shot + 1,
                                    "Unaccepted or wrong native barrel");
                        }
                        h.assertTrue(fixture.player.getOffhandItem().isEmpty() && fixture.ammoCount() == 4,
                                "One dedicated round, offhand first");
                        h.succeed();
                    } finally {
                        NeoForge.EVENT_BUS.unregister(join);
                        missiles.forEach(RynoMissile::discard);
                        fixture.close();
                    }
                }
            });
        }
    }

    @GameTest(template = "empty", timeoutTicks = 45)
    public static void dryAndFirstJoinVetoPayNothingThenHolsterStopsThePaidRemainder(GameTestHelper h) throws Exception {
        var fixture = new Fixture(h, GameType.SURVIVAL);
        var wrong = new ItemStack(Items.ARROW, 5);
        fixture.player.setItemInHand(InteractionHand.OFF_HAND, wrong);
        var missiles = new ArrayList<RynoMissile>();
        Consumer<EntityJoinLevelEvent> join = event -> {
            if (event.getEntity() instanceof RynoMissile missile && missile.getOwner() == fixture.player) {
                missiles.add(missile);
                if (missiles.size() == 1) event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(join);
        for (int tick = 1; tick <= 34; tick++) {
            int now = tick;
            h.runAtTickTime(tick, () -> {
                fixture.tick();
                if (now == 9) {
                    fixture.press();
                    fixture.player.releaseUsingItem();
                    h.assertTrue(missiles.isEmpty() && wrong.getCount() == 5, "Wrong ammo permitted dry launch");
                    fixture.player.getInventory().setItem(1, new ItemStack(fixture.ammo, 3));
                }
                if (now == 12) {
                    fixture.press();
                    fixture.player.releaseUsingItem();
                    h.assertTrue(fixture.ammoCount() == 3 && missiles.size() == 1 && !missiles.getFirst().accepted(),
                            "Vetoed first entity should refund exactly one round");
                }
                if (now == 16) fixture.press();
                if (now == 17) fixture.player.getInventory().selected = 2;
                if (now == 34) {
                    try {
                        h.assertTrue(missiles.size() == 2 && missiles.getLast().accepted() && fixture.ammoCount() == 2,
                                "Holster should end only the remainder and never refund an accepted shot");
                        h.succeed();
                    } finally {
                        NeoForge.EVENT_BUS.unregister(join);
                        missiles.forEach(RynoMissile::discard);
                        fixture.close();
                    }
                }
            });
        }
    }

    @GameTest(template = "empty", timeoutTicks = 45)
    public static void missileDamagesTheDirectCreatureWithoutSplash(GameTestHelper h) throws Exception {
        var fixture = new Fixture(h, GameType.CREATIVE);
        var muzzle = RynoAim.muzzle(fixture.player, 1);
        var level = h.getLevel();
        var muzzleCell = BlockPos.containing(muzzle);
        var originalState = level.getBlockState(muzzleCell);
        Zombie direct = target(h, muzzle.x, muzzle.y - .9, muzzle.z + 2.25);
        Zombie nearby = target(h, muzzle.x + .9, muzzle.y - .9, muzzle.z + 2.25);
        for (int tick = 1; tick <= 25; tick++) {
            int now = tick;
            h.runAtTickTime(tick, () -> {
                fixture.tick();
                if (now == 9) {
                    h.assertTrue(RynoAim.search(fixture.player, muzzle, false, java.util.Set.of()) == direct,
                            "Nearest visible living target should win lock");
                    fixture.press();
                    fixture.player.releaseUsingItem();
                }
                if (now == 10) fixture.player.getInventory().selected = 2;
                if (now == 25) {
                    try {
                        h.assertTrue(direct.getHealth() < 100 && direct.getLastDamageSource() != null
                                        && direct.getLastDamageSource().getDirectEntity() instanceof RynoMissile,
                                "The tracked projectile never hit its selected direct target");
                        h.assertTrue(nearby.getHealth() == 100, "Contact must not apply area damage");
                        h.assertTrue(level.getBlockState(muzzleCell) == originalState, "Contact must not alter terrain");
                        h.succeed();
                    } finally {
                        fixture.close();
                        direct.discard();
                        nearby.discard();
                    }
                }
            });
        }
    }

    private static Zombie target(GameTestHelper h, double x, double y, double z) {
        var mob = EntityType.ZOMBIE.create(h.getLevel());
        mob.setPos(x, y, z);
        mob.setNoGravity(true);
        mob.setNoAi(true);
        mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.NETHERITE_HELMET));
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(100);
        mob.setHealth(100);
        h.assertTrue(h.getLevel().addFreshEntity(mob), "Synthetic target could not enter test level");
        return mob;
    }

    @GameTest(template = "empty", timeoutTicks = 45)
    public static void nearOrdinaryCrateUsesProtectionAndLeavesNeighborTerrain(GameTestHelper h) throws Exception {
        var fixture = new Fixture(h, GameType.CREATIVE);
        var pos = h.absolutePos(new BlockPos(4, 5, 5));
        var terrain = pos.east();
        var level = h.getLevel();
        var box = RacMcBlocks.crate(Rac1Crates.BOLT).get();
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
        level.setBlock(pos, box.defaultBlockState(), 3);
        level.setBlock(terrain, Blocks.STONE.defaultBlockState(), 3);
        int[] contacts = {0};
        Consumer<BlockEvent.BreakEvent> protection = event -> {
            if (event.getPlayer() == fixture.player && event.getPos().equals(pos) && ++contacts[0] == 1) {
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(protection);
        for (int tick = 1; tick <= 27; tick++) {
            int now = tick;
            h.runAtTickTime(tick, () -> {
                fixture.tick();
                if (now == 9) {
                    fixture.press();
                    h.assertTrue(level.getBlockState(pos).is(box) && contacts[0] == 1,
                            "Immediate blocked missile did not honor crate protection");
                    fixture.player.releaseUsingItem();
                }
                if (now == 27) {
                    try {
                        h.assertTrue(contacts[0] == 2 && level.getBlockState(pos).isAir(),
                                "Only a later physically contacting missile can break the ordinary crate");
                        h.assertTrue(level.getBlockState(terrain).is(Blocks.STONE) && fixture.ammoCount() == 0,
                                "Terrain changed or Creative ammunition was fabricated");
                        h.succeed();
                    } finally {
                        NeoForge.EVENT_BUS.unregister(protection);
                        fixture.close();
                    }
                }
            });
        }
    }

    private static final class Fixture {
        final ServerPlayer player;
        final Item ammo = item("ryno_ammo");
        final Map<UUID, ServerPlayer> index;
        final EmbeddedChannel transport = new EmbeddedChannel();

        Fixture(GameTestHelper h, GameType mode) throws ReflectiveOperationException {
            var level = h.getLevel();
            var profile = new GameProfile(UUID.randomUUID(), "P82-ryno-probe");
            player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
            var link = new Connection(PacketFlow.SERVERBOUND) {
                @Override public Channel channel() { return transport; }
            };
            player.connection = new ServerGamePacketListenerImpl(level.getServer(), link,
                    player, CommonListenerCookie.createInitial(profile, false)) {
                @Override public boolean isAcceptingMessages() { return true; }
                @Override public void send(Packet<?> packet) {}
            };
            index = playerIndex(level.getServer().getPlayerList());
            index.put(player.getUUID(), player);
            player.setGameMode(mode);
            var at = h.absolutePos(new BlockPos(4, 4, 4));
            player.setPos(at.getX() + .80, at.getY(), at.getZ() + .62);
            player.setYRot(0);
            player.setXRot(0);
            player.xo = player.getX();
            player.yo = player.getY();
            player.zo = player.getZ();
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item("ryno")));
        }

        void tick() { RynoItem.playerTick(new PlayerTickEvent.Post(player)); }
        void press() { player.getMainHandItem().use(player.level(), player, InteractionHand.MAIN_HAND); }
        int ammoCount() { return Rac1AmmoPolicy.count(player.getInventory(), ammo); }
        void close() {
            RynoItem.logout(new PlayerEvent.PlayerLoggedOutEvent(player));
            index.remove(player.getUUID(), player);
            transport.finishAndReleaseAll();
        }

        private static Item item(String name) {
            return BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath("racmc", name)).orElseThrow();
        }

        @SuppressWarnings("unchecked")
        private static Map<UUID, ServerPlayer> playerIndex(PlayerList list) throws ReflectiveOperationException {
            var field = PlayerList.class.getDeclaredField("playersByUUID");
            field.setAccessible(true);
            return (Map<UUID, ServerPlayer>) field.get(list);
        }
    }
}
