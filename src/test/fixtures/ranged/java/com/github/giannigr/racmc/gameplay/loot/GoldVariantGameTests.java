package com.github.giannigr.racmc.gameplay.loot;

import com.github.giannigr.racmc.gameplay.effect.EffectSignal;
import com.github.giannigr.racmc.gameplay.effect.EffectSignalCodec;
import com.github.giannigr.racmc.gameplay.effect.EffectTriggeredEvent;
import com.github.giannigr.racmc.gameplay.effect.Rac1EffectNetwork;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponCommerce;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.content.item.Rac1BlasterArrow;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.ArsenalCrateGameTests;
import com.github.giannigr.racmc.gameplay.weapons.bomb.BombGloveActionEvent;
import com.github.giannigr.racmc.gameplay.weapons.bomb.Rac1Bomb;
import com.github.giannigr.racmc.gameplay.weapons.devastator.DevastatorActionEvent;
import com.github.giannigr.racmc.gameplay.weapons.devastator.DevastatorPresentationSignal;
import com.github.giannigr.racmc.gameplay.weapons.devastator.Rac1DevastatorMissile;
import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorSignal;
import com.github.giannigr.racmc.gameplay.weapons.tesla.TeslaClawNetwork;
import com.mojang.authlib.GameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("racmc_ranged")
@PrefixGameTestTemplate(false)
public final class GoldVariantGameTests {
    private GoldVariantGameTests() {}

    @GameTest(template = "empty", batch = "gold_variant_blaster", timeoutTicks = 35)
    public static void blasterBouncesThenSurvivesNativeRoundTripAndTrackingSnapshot(GameTestHelper h) {
        var owner = new Owner(h, RacMcItems.BLASTER.get(), RacMcItems.BLASTER_AMMO.get());
        var level = h.getLevel();
        owner.entitle(h, Rac1GoldWeapon.BLASTER);
        var watcher = new Owner(h, RacMcItems.BLASTER.get(), RacMcItems.BLASTER_AMMO.get());
        watcher.player.setPos(owner.player.position().add(3, 0, 0));
        wall(h, 8);
        owner.use();
        owner.player.releaseUsingItem();
        var arrow = level.getEntitiesOfClass(Rac1BlasterArrow.class, owner.player.getBoundingBox().inflate(4))
                .stream().filter(shot -> shot.getOwner() == owner.player).findFirst().orElseThrow();
        var impacts = new ArrayList<EffectSignal>();
        Consumer<EffectTriggeredEvent> observe = event -> {
            if (event.signal().lifecycle().equals(arrow.getUUID())) impacts.add(event.signal());
        };
        NeoForge.EVENT_BUS.addListener(observe);
        h.runAtTickTime(5, () -> {
            try {
                h.assertTrue(arrow.isGold() && arrow.visualFlying() && arrow.getDeltaMovement().z < 0,
                        "Gold Blaster did not leave the admitted stone face reflected");
                h.assertTrue(owner.player.getOffhandItem().isEmpty() && impacts.size() == 1
                                && impacts.getFirst().semantic() == EffectSignal.Semantic.BLASTER_RICOCHET
                                && impacts.getFirst().gold(),
                        "Ricochet must publish, remain nonterminal, and use only the shot's one round");
                var saved = new CompoundTag();
                h.assertTrue(arrow.save(saved), "Gold Blaster did not save");
                var read = new Rac1BlasterArrow(RacMcEntities.BLASTER_ARROW.get(), level);
                read.load(saved);
                h.assertTrue(read.isGold() && read.visualFlying() && read.nextVisualSequence() == 2,
                        "Loaded Blaster lost its immutable Gold flag or ricochet count");
                var witness = new Rac1BlasterArrow(RacMcEntities.BLASTER_ARROW.get(), level);
                witness.getEntityData().assignValues(arrow.getEntityData().getNonDefaultValues());
                h.assertTrue(witness.isGold()
                                && !Rac1GoldWeaponVariants.isGoldForUse(watcher.player, Rac1GoldWeapon.BLASTER, watcher.stack)
                                && watcher.packets.stream().anyMatch(packet -> packet instanceof Rac1EffectNetwork.GoldWeaponPacket effect
                                        && effect.signal().equals(impacts.getFirst())),
                        "A nearby observer must receive the projectile's Gold impact without owning Gold");
                try {
                    h.assertTrue(EffectSignalCodec.read(EffectSignalCodec.write(impacts.getFirst())).equals(impacts.getFirst()),
                            "Ricochet wire round trip changed its variant or impact");
                } catch (java.io.IOException failure) {
                    throw new AssertionError(failure);
                }
                h.succeed();
            } finally {
                NeoForge.EVENT_BUS.unregister(observe);
                arrow.discard();
                watcher.close();
                owner.close();
            }
        });
    }

    @GameTest(template = "empty", batch = "gold_variant_bomb")
    public static void bombRetainsGoldInFlightWithoutPuttingVariantOnItsBaseStack(GameTestHelper h) {
        var owner = new Owner(h, RacMcItems.BOMB_GLOVE.get(), RacMcItems.BOMB_GLOVE_AMMO.get());
        owner.entitle(h, Rac1GoldWeapon.BOMB_GLOVE);
        var level = h.getLevel();
        var launched = new ArrayList<Rac1Bomb>();
        Consumer<BombGloveActionEvent> observe = event -> {
            if (event.kind() == BombGloveActionEvent.Kind.RELEASE && event.bomb().getOwner() == owner.player)
                launched.add(event.bomb());
        };
        NeoForge.EVENT_BUS.addListener(observe);
        owner.use();
        owner.tickThrough(h, 9);
        h.runAtTickTime(10, () -> {
            try {
                h.assertTrue(launched.size() == 1 && owner.player.getOffhandItem().isEmpty(),
                        "Paid Gold throw did not release exactly one bomb");
                var bomb = launched.getFirst();
                var saved = new CompoundTag();
                h.assertTrue(bomb.isGold() && bomb.save(saved), "Admitted Gold bomb lost its variant before save");
                var read = new Rac1Bomb(RacMcEntities.BOMB.get(), level);
                read.load(saved);
                var witness = new Rac1Bomb(RacMcEntities.BOMB.get(), level);
                witness.getEntityData().assignValues(bomb.getEntityData().getNonDefaultValues());
                h.assertTrue(read.isGold() && witness.isGold() && read.committedThrow() != null
                                && owner.player.getMainHandItem() == owner.stack,
                        "Gold did not carry across native reload/tracking or modified the held identity");
                h.succeed();
            } finally {
                NeoForge.EVENT_BUS.unregister(observe);
                launched.forEach(Rac1Bomb::discard);
                owner.close();
            }
        });
    }

    @GameTest(template = "empty", batch = "gold_variant_devastator", timeoutTicks = 60)
    public static void devastatorOnePaidMissilePublishesUpToThreeDistinctBlasts(GameTestHelper h) {
        var owner = new Owner(h, RacMcItems.DEVASTATOR.get(), RacMcItems.DEVASTATOR_AMMO.get());
        owner.entitle(h, Rac1GoldWeapon.DEVASTATOR);
        wall(h, 8);
        wall(h, 1);
        var actions = new ArrayList<DevastatorActionEvent>();
        Consumer<DevastatorActionEvent> observe = event -> {
            if (event.ownerId().equals(owner.player.getUUID()) && event.missileId() != null) actions.add(event);
        };
        NeoForge.EVENT_BUS.addListener(observe);
        owner.use();
        owner.tickThrough(h, 38);
        h.runAtTickTime(40, () -> {
            try {
                h.assertTrue(actions.size() == 4 && actions.stream().allMatch(DevastatorActionEvent::gold)
                                && actions.stream().map(DevastatorActionEvent::missileId).distinct().count() == 1
                                && actions.stream().map(DevastatorActionEvent::blastIndex).toList().equals(List.of(0, 1, 2, 3))
                                && actions.stream().map(DevastatorActionEvent::continuing).toList()
                                        .equals(List.of(false, true, true, false))
                                && owner.packets.stream().filter(DevastatorPresentationSignal.class::isInstance)
                                        .map(DevastatorPresentationSignal.class::cast)
                                        .filter(DevastatorPresentationSignal::gold)
                                        .map(DevastatorPresentationSignal::blastIndex)
                                        .toList().equals(List.of(0, 1, 2, 3))
                                && actions.get(1).position().distanceTo(actions.get(2).position()) > 1
                                && owner.player.getOffhandItem().isEmpty(),
                        "Expected paid launch followed by three indexed Gold blasts: "
                                + actions.stream().map(DevastatorActionEvent::kind).toList());
                h.assertTrue(h.getLevel().getEntitiesOfClass(Rac1DevastatorMissile.class,
                        owner.player.getBoundingBox().inflate(12)).stream().noneMatch(m -> m.getOwner() == owner.player),
                        "Third blast didn't end the transient missile");
                h.succeed();
            } finally {
                NeoForge.EVENT_BUS.unregister(observe);
                owner.close();
            }
        });
    }

    @GameTest(template = "empty", batch = "gold_variant_pyrocitor")
    public static void pyrocitorGoldRangeAndDamageUseTheSamePaidFlame(GameTestHelper h) {
        var owner = new Owner(h, RacMcItems.PYROCITOR.get(), RacMcItems.PYROCITOR_AMMO.get());
        var target = golem(h, owner.player.position().add(0, 0, 7.6));
        float health = target.getHealth();
        owner.use();
        owner.player.releaseUsingItem();
        h.assertTrue(target.getHealth() == health && owner.player.getOffhandItem().isEmpty(),
                "Normal flame unexpectedly reached the Gold-only receiver");
        owner.entitle(h, Rac1GoldWeapon.PYROCITOR);
        owner.refill();
        h.runAtTickTime(2, () -> {
            try {
                owner.use();
                h.assertTrue(target.getHealth() == health - 15 && owner.player.getOffhandItem().isEmpty()
                                && owner.packets.stream().anyMatch(packet -> packet instanceof PyrocitorSignal signal
                                        && signal.kind() == PyrocitorSignal.Kind.SAMPLE && signal.gold()),
                        "Gold flame did not apply one longer, doubled, observed sample");
                h.succeed();
            } finally {
                target.discard();
                owner.close();
            }
        });
    }

    @GameTest(template = "empty", batch = "gold_variant_tesla")
    public static void teslaChainsToOneVisibleDistinctReceiverWithOneDebit(GameTestHelper h) {
        var owner = new Owner(h, RacMcItems.TESLA_CLAW.get(), RacMcItems.TESLA_CLAW_AMMO.get());
        owner.entitle(h, Rac1GoldWeapon.TESLA_CLAW);
        var feet = owner.player.position();
        var first = golem(h, feet.add(0, 0, 2.5));
        var next = golem(h, feet.add(2, 0, 4.5));
        float health = first.getHealth();
        owner.use();
        owner.tickThrough(h, 9);
        h.runAtTickTime(10, () -> {
            try {
                h.assertTrue(first.getHealth() == health - 22.5f && next.getHealth() == health - 22.5f
                                && owner.player.getOffhandItem().isEmpty()
                                && owner.packets.stream().anyMatch(packet -> packet instanceof TeslaClawNetwork.Frame frame
                                        && frame.gold() && frame.chainedEnd() != null),
                        "Gold chain did not damage two distinct visible receivers with one admitted beam sample");
                h.succeed();
            } finally {
                first.discard();
                next.discard();
                owner.close();
            }
        });
    }

    private static void wall(GameTestHelper h, int z) {
        for (int x = 2; x <= 6; x++) {
            for (int y = 4; y <= 7; y++) {
                h.getLevel().setBlockAndUpdate(h.absolutePos(new BlockPos(x, y, z)), Blocks.STONE.defaultBlockState());
            }
        }
    }

    private static IronGolem golem(GameTestHelper h, Vec3 point) {
        var target = EntityType.IRON_GOLEM.create(h.getLevel());
        target.setPos(point);
        target.setNoAi(true);
        target.setNoGravity(true);
        h.getLevel().addFreshEntity(target);
        return target;
    }

    private static final class Owner {
        final ServerPlayer player;
        final ItemStack stack;
        final Item ammo;
        final List<Object> packets = new ArrayList<>();

        Owner(GameTestHelper h, Item weapon, Item ammo) {
            ServerLevel level = h.getLevel();
            var profile = new GameProfile(UUID.randomUUID(), "gold-variant");
            player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
            player.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                    player, CommonListenerCookie.createInitial(profile, false)) {
                @Override public boolean isAcceptingMessages() { return true; }
                @Override public boolean hasChannel(ResourceLocation id) { return true; }
                @Override public void send(Packet<?> packet) {
                    if (packet instanceof ClientboundCustomPayloadPacket custom) packets.add(custom.payload());
                }
            };
            player.setGameMode(GameType.SURVIVAL);
            player.setNoGravity(true);
            player.setPos(Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(4, 4, 4))));
            player.setYRot(0);
            player.setXRot(0);
            stack = new ItemStack(weapon);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            this.ammo = ammo;
            refill();
            level.addNewPlayer(player);
            ArsenalCrateGameTests.registerOwner(player);
        }

        void refill() {
            player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(ammo));
        }

        void entitle(GameTestHelper h, Rac1GoldWeapon weapon) {
            var ledger = Rac1BoltLedger.get(h.getLevel());
            h.assertTrue(ledger.credit(player.getUUID(), weapon.normalBoltPrice())
                            && ledger.commitGoldWeapon(player.getUUID(), weapon, 4) == Rac1GoldWeaponCommerce.Status.PURCHASED
                            && Rac1GoldWeaponVariants.isGoldForUse(player, weapon, stack)
                            && !Rac1GoldWeaponVariants.isGoldForUse(player, weapon, stack.copy()),
                    "Fixture Gold entitlement must account for the exact native held stack");
        }

        void use() {
            stack.use(player.level(), player, InteractionHand.MAIN_HAND);
        }

        void tickThrough(GameTestHelper h, int lastTick) {
            for (int tick = 1; tick <= lastTick; tick++) h.runAtTickTime(tick, player::doTick);
        }

        void close() {
            player.releaseUsingItem();
            player.serverLevel().removePlayerImmediately(player, Entity.RemovalReason.DISCARDED);
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(player));
            ArsenalCrateGameTests.unregisterOwner(player);
        }
    }
}
