package com.github.giannigr.racmc.gameplay.loot;

import com.github.giannigr.racmc.games.rac1.asset.Rac1Crates;
import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeapon;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponCommerce;
import com.github.giannigr.racmc.gameplay.gold.weapon.Rac1GoldWeaponVariants;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.weapons.decoy.DecoySignal;
import com.github.giannigr.racmc.gameplay.weapons.decoy.Rac1Decoy;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomBot;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomCanister;
import com.github.giannigr.racmc.gameplay.weapons.doom.DoomCue;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveAction;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveCast;
import com.github.giannigr.racmc.gameplay.weapons.mine.MineGloveMine;
import com.github.giannigr.racmc.gameplay.weapons.morph.MorphORayAction;
import com.github.giannigr.racmc.gameplay.weapons.morph.MorphORayChicken;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonMagazine;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonNetwork;
import com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonShot;
import com.mojang.authlib.GameProfile;
import io.netty.channel.Channel;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import static com.github.giannigr.racmc.gameplay.weapons.suckcannon.SuckCannonMagazine.Creature.*;

@GameTestHolder("racmc_gold_actors")
@PrefixGameTestTemplate(false)
public final class GoldVariantActorGameTests {
    private GoldVariantActorGameTests() {}

    @GameTest(template = "empty", batch = "gold_mine")
    public static void mineRestoresGoldAndUsesTheLargerOccludedBlast(GameTestHelper h) {
        floor(h);
        var level = h.getLevel();
        try (var fixture = new Owner(h, RacMcItems.MINE_GLOVE.get(), RacMcItems.MINE_GLOVE_AMMO.get())) {
            var owner = fixture.player;
            var baseAim = MineGloveCast.resolve(owner);
            fixture.buy(h, Rac1GoldWeapon.MINE_GLOVE);
            var longAim = MineGloveCast.resolve(owner, true);
            h.assertTrue(longAim.velocity().horizontalDistance() > baseAim.velocity().horizontalDistance(),
                    "Gold must extend the normal aimed cast");
            fixture.castWindup();
            var mine = one(h, MineGloveMine.class);
            h.assertTrue(mine.isGold() && fixture.spentRound(), "Gold Mine was not paid and snapshotted");
            owner.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            mine.setPos(at(h, 6, 2, 6).add(0, .025, 0));
            mine.setDeltaMovement(Vec3.ZERO);
            var state = new CompoundTag();
            h.assertTrue(mine.save(state), "Mine must be saveable");
            state.putInt("MinePhase", MineGloveMine.Phase.ARMED.ordinal());
            mine.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            var restored = RacMcEntities.MINE_GLOVE_MINE.get().create(level);
            restored.load(state);
            h.assertTrue(restored.isGold() && level.addFreshEntity(restored), "Reload lost the Gold actor or its identity");
            var legacy = RacMcEntities.MINE_GLOVE_MINE.get().create(level);
            state.remove("Gold");
            legacy.load(state);
            h.assertTrue(!legacy.isGold(), "Pre-Gold mine saved data must still open as normal");

            var seeker = mob(h, EntityType.COW, at(h, 1, 2, 6), true);
            restored.tick();
            h.assertTrue(restored.phase() == MineGloveMine.Phase.SEEKING, "Gold never entered its extended seek band");
            seeker.discard();
            var clear = mob(h, EntityType.COW, at(h, 9, 2, 6), true);
            var occluded = mob(h, EntityType.COW, at(h, 6, 2, 9), true);
            wall(h, 6, 8);
            checkBurst(h, restored, owner, clear, occluded,
                    () -> restored.hurt(level.damageSources().playerAttack(owner), 1));
            h.assertTrue(fixture.cues(MineGloveAction.class).stream().filter(cue -> cue.gold()
                            && cue.actor().equals(restored.getUUID()) && cue.kind() == MineGloveAction.Kind.BLAST).count() == 1,
                    "Restored mine did not publish exactly one Gold blast cue");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "gold_doom", timeoutTicks = 120)
    public static void doomCanisterPassesGoldToAllFourAgents(GameTestHelper h) {
        floor(h);
        var level = h.getLevel();
        var fixture = new Owner(h, RacMcItems.GLOVE_OF_DOOM.get(), RacMcItems.GLOVE_OF_DOOM_AMMO.get());
        var owner = fixture.player;
        fixture.buy(h, Rac1GoldWeapon.GLOVE_OF_DOOM);
        fixture.castWindup();
        var canister = one(h, DoomCanister.class);
        h.assertTrue(canister.isGold() && fixture.spentRound(), "Gold canister was not paid and snapshotted");
        owner.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        h.runAtTickTime(65, () -> {
            try {
                var agents = level.getEntitiesOfClass(DoomBot.class, bounds(h));
                h.assertTrue(agents.size() == 4 && agents.stream().allMatch(DoomBot::isGold),
                        "Gold canister must keep its four-bot schedule after the glove is put away");
                var bot = agents.getFirst();
                agents.subList(1, agents.size()).forEach(Entity::discard);
                bot.setPos(at(h, 6, 2, 6));
                bot.setDeltaMovement(Vec3.ZERO);
                var recipient = mob(h, EntityType.COW, at(h, 6, 2, 6).add(1.65, 0, 0), true);
                var occluded = mob(h, EntityType.COW, at(h, 6, 2, 6).add(-1.7, 0, 0), true);
                wall(h, 5, 6);
                h.assertTrue(bot.getAttributeValue(Attributes.MOVEMENT_SPEED) > .26,
                        "Gold Doom bot lost its movement variant");
                h.assertTrue(bot.hurt(level.damageSources().mobAttack(recipient), 1), "Accepted hit did not arm bot");
                checkBurst(h, bot, owner, recipient, occluded, bot::tick);
                h.assertTrue(fixture.cues(DoomCue.class).stream().filter(cue -> cue.gold()
                                && cue.owner().equals(owner.getUUID()) && cue.kind() == DoomCue.Kind.BLAST).count() == 1,
                        "Gold Doom blast cue lost its owner or was delivered twice");
            } finally {
                fixture.close();
            }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "gold_decoy")
    public static void decoyBurstKeepsAttributionAndDoesNotTouchNearbyCrates(GameTestHelper h) {
        floor(h);
        var level = h.getLevel();
        try (var fixture = new Owner(h, RacMcItems.DECOY_GLOVE.get(), RacMcItems.DECOY_GLOVE_AMMO.get())) {
            var owner = fixture.player;
            fixture.buy(h, Rac1GoldWeapon.DECOY_GLOVE);
            fixture.castWindup();
            var decoy = one(h, Rac1Decoy.class);
            h.assertTrue(decoy.isGold() && decoy.getHealth() == 40 && fixture.spentRound(),
                    "Gold decoy did not start with the doubled life of a paid actor");
            owner.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            var center = at(h, 6, 2, 6);
            decoy.setPos(center.add(0, .015, 0));
            decoy.setDeltaMovement(new Vec3(0, -.02, 0));
            decoy.tick();
            h.assertTrue(decoy.phase() == Rac1Decoy.Phase.INFLATED, "Decoy failed its normal stand transition");
            var attacker = mob(h, EntityType.ZOMBIE, center.add(0, 0, -1), true);
            attacker.setTarget(decoy);
            var clear = mob(h, EntityType.COW, center.add(2.4, 0, 0), true);
            var occluded = mob(h, EntityType.COW, center.add(0, 0, 2.4), true);
            var protectedTarget = mob(h, EntityType.COW, center.add(0, 0, -2.4), true);
            wall(h, 6, 8);
            var crate = new BlockPos(4, 2, 6);
            h.setBlock(crate, RacMcBlocks.crate(Rac1Crates.BOLT).get());
            h.assertTrue(decoy.hurt(level.damageSources().mobAttack(attacker), 100), "Normal melee could not pop Gold Decoy");
            Consumer<LivingIncomingDamageEvent> veto = event -> {
                if (event.getEntity() == protectedTarget && event.getSource().getDirectEntity() == decoy) {
                    event.setCanceled(true);
                }
            };
            NeoForge.EVENT_BUS.addListener(veto);
            try {
                checkBurst(h, decoy, owner, clear, occluded, decoy::tick);
                h.assertTrue(protectedTarget.getHealth() == protectedTarget.getMaxHealth(),
                        "Gold burst bypassed an ordinary incoming damage veto");
            } finally {
                NeoForge.EVENT_BUS.unregister(veto);
            }
            h.assertBlockPresent(RacMcBlocks.crate(Rac1Crates.BOLT).get(), crate);
            var cues = fixture.cues(DecoySignal.class);
            h.assertTrue(cues.stream().filter(cue -> cue.gold() && cue.kind() == DecoySignal.Kind.RELEASE).count() == 1
                            && cues.stream().filter(cue -> cue.gold() && cue.kind() == DecoySignal.Kind.BURST).count() == 1,
                    "Paid Gold decoy must publish one release and one burst cue");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "gold_suck", timeoutTicks = 100)
    public static void suckCannonKeepsAllTenEntriesWhenTransferredToNormalHolder(GameTestHelper h) {
        floor(h);
        var fixture = new Owner(h, RacMcItems.SUCK_CANNON.get(), null);
        var normal = new Owner(h, RacMcItems.SUCK_CANNON.get(), null);
        var owner = fixture.player;
        fixture.buy(h, Rac1GoldWeapon.SUCK_CANNON);
        var order = List.of(CHICKEN, SMALL_SLIME, BAT, SILVERFISH, RABBIT, ENDERMITE,
                CHICKEN, BAT, SILVERFISH, ENDERMITE);
        Vec3 mouth = owner.getEyePosition().add(-.27, -.30, .74);
        for (int i = 0; i < order.size(); i++) {
            var entry = order.get(i);
            h.runAtTickTime(12 + i * 2, () -> {
                var captured = mob(h, entry.type(), mouth, true);
                if (captured instanceof net.minecraft.world.entity.monster.Slime slime) slime.setSize(1, true);
                captured.setPos(mouth.subtract(0, captured.getBbHeight() / 2, 0));
            });
        }
        fixture.use();
        h.onEachTick(() -> owner.doTick());
        h.runAtTickTime(35, () -> {
            var extra = mob(h, EntityType.CHICKEN, mouth.add(0, -.2, 0), true);
            h.runAtTickTime(39, () -> h.assertTrue(extra.isAlive(), "Gold suction removed an eleventh creature"));
        });
        h.runAtTickTime(40, () -> {
            var loaded = fixture.stack.get(RacMcItems.SUCK_CANNON_MAGAZINE.get());
            h.assertTrue(loaded != null && loaded.creatures().equals(order), "Gold suction must capture ten ordered entries");
            owner.stopUsingItem();
            owner.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            normal.player.setPos(at(h, 6, 4, 2));
            normal.player.setXRot(-25);
            normal.player.setItemInHand(InteractionHand.MAIN_HAND, fixture.stack);
            normal.use();
        });
        for (int tick = 41; tick <= 50; tick++) h.runAtTickTime(tick, normal.player::doTick);
        h.runAtTickTime(50, () -> {
            try {
                var shot = one(h, SuckCannonShot.class);
                var left = fixture.stack.get(RacMcItems.SUCK_CANNON_MAGAZINE.get());
                h.assertTrue(!shot.isGold() && shot.creature() == order.getFirst()
                        && left.creatures().equals(order.subList(1, order.size())),
                        "Normal carrier changed the magazine or applied a prior owner's Gold");
            } finally {
                fixture.close();
                normal.close();
            }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "gold_suck_burst")
    public static void creatureBurstUsesOneGoldShotAndDoesNotDuplicateItsDirectHit(GameTestHelper h) {
        floor(h);
        var fixture = new Owner(h, RacMcItems.SUCK_CANNON.get(), null);
        var owner = fixture.player;
        fixture.buy(h, Rac1GoldWeapon.SUCK_CANNON);
        fixture.stack.set(RacMcItems.SUCK_CANNON_MAGAZINE.get(), new SuckCannonMagazine(List.of(BAT)));
        var direct = mob(h, EntityType.COW, at(h, 3, 2, 7).add(-.24, 0, 0), true);
        var clear = mob(h, EntityType.COW, at(h, 5, 2, 7), true);
        var occluded = mob(h, EntityType.COW, at(h, 1, 2, 7), true);
        wall(h, 2, 7);
        wall(h, 2, 6);
        var crate = new BlockPos(4, 2, 8);
        h.setBlock(crate, RacMcBlocks.crate(Rac1Crates.BOLT).get());
        var hits = new ArrayList<LivingIncomingDamageEvent>();
        Consumer<LivingIncomingDamageEvent> capture = event -> {
            if (event.getSource().getDirectEntity() instanceof SuckCannonShot
                    && (event.getEntity() == direct || event.getEntity() == clear || event.getEntity() == occluded)) {
                hits.add(event);
            }
        };
        NeoForge.EVENT_BUS.addListener(capture);
        fixture.use();
        h.onEachTick(() -> owner.doTick());
        h.runAtTickTime(25, () -> {
            try {
                h.assertTrue(!fixture.stack.has(RacMcItems.SUCK_CANNON_MAGAZINE.get()), "Gold shot did not debit FIFO once");
                assertHits(h, hits, owner, direct, clear);
                h.assertBlockPresent(RacMcBlocks.crate(Rac1Crates.BOLT).get(), crate);
                h.assertTrue(fixture.cues(SuckCannonNetwork.Frame.class).stream().filter(cue -> cue.gold()
                                && cue.owner().equals(owner.getUUID()) && cue.kind() == SuckCannonNetwork.Kind.IMPACT).count() == 1,
                        "Gold Suck Cannon must publish exactly one attributed impact cue");
            } finally {
                NeoForge.EVENT_BUS.unregister(capture);
                fixture.close();
            }
            h.succeed();
        });
    }

    @GameTest(template = "empty", batch = "gold_morph", timeoutTicks = 100)
    public static void morphConvertsEarlierAndRestoredGoldChickenStillLuresAndBursts(GameTestHelper h) {
        floor(h);
        var level = h.getLevel();
        var fixture = new Owner(h, RacMcItems.MORPH_O_RAY.get(), null);
        var owner = fixture.player;
        fixture.buy(h, Rac1GoldWeapon.MORPH_O_RAY);
        var source = mob(h, EntityType.CREEPER, at(h, 3, 2, 7), true);
        fixture.use();
        h.onEachTick(() -> owner.doTick());
        h.runAtTickTime(23, () -> {
            h.assertTrue(source.isRemoved(), "Gold drain must finish 20 HP before the normal 27 samples");
            owner.stopUsingItem();
            owner.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            var chicken = one(h, MorphORayChicken.class);
            h.assertTrue(chicken.isGold() && chicken.getMaxHealth() == 16, "Gold chicken life was not captured");
            var data = new CompoundTag();
            h.assertTrue(chicken.save(data), "Gold chicken must be saveable");
            chicken.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
            var restored = MorphORayChicken.registeredType().create(level);
            restored.load(data);
            var center = at(h, 6, 2, 6);
            restored.setPos(center);
            restored.setNoAi(true);
            h.assertTrue(restored.isGold() && restored.getMaxHealth() == 16 && level.addFreshEntity(restored),
                    "Save/reload did not keep the Gold chicken and its health");
            var receiver = mob(h, EntityType.ZOMBIE, center.add(2.4, 0, 0), false);
            receiver.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0);
            receiver.setTarget(owner);
            var occluded = mob(h, EntityType.COW, center.add(0, 0, 2.4), true);
            wall(h, 6, 8);
            var crate = new BlockPos(4, 2, 6);
            h.setBlock(crate, RacMcBlocks.crate(Rac1Crates.BOLT).get());
            h.runAtTickTime(49, () -> {
                try {
                    h.assertTrue(restored.getScale() > 3.9 && receiver.getTarget() == restored,
                            "Restored Gold chicken did not grow and draw the selected hostile");
                    checkBurst(h, restored, owner, receiver, occluded,
                            () -> restored.hurt(level.damageSources().mobAttack(receiver), 100));
                    h.assertTrue(receiver.getTarget() != restored, "Dead Gold chicken retained a redirected target");
                    h.assertBlockPresent(RacMcBlocks.crate(Rac1Crates.BOLT).get(), crate);
                    h.assertTrue(fixture.cues(MorphORayAction.class).stream().filter(cue -> cue.gold()
                                    && cue.kind() == MorphORayAction.Kind.CHICKEN_BURST
                                    && cue.owner().equals(owner.getUUID()) && cue.actor() == restored.getId()).count() == 1,
                            "Restored Gold chicken must deliver one world cue after the ray is put away");
                } finally {
                    fixture.close();
                }
                h.succeed();
            });
        });
    }

    private static void checkBurst(GameTestHelper h, Entity actor, ServerPlayer owner, LivingEntity clear,
                                   LivingEntity occluded, Runnable action) {
        var hits = new ArrayList<LivingIncomingDamageEvent>();
        Consumer<LivingIncomingDamageEvent> capture = event -> {
            if (event.getSource().getDirectEntity() == actor
                    && (event.getEntity() == clear || event.getEntity() == occluded)) hits.add(event);
        };
        NeoForge.EVENT_BUS.addListener(capture);
        try {
            action.run();
            // A second use of the terminal actor cannot deliver the effect again.
            actor.tick();
            assertHits(h, hits, owner, clear);
        } finally {
            NeoForge.EVENT_BUS.unregister(capture);
        }
    }

    private static void assertHits(GameTestHelper h, List<LivingIncomingDamageEvent> hits, ServerPlayer owner,
                                   LivingEntity... targets) {
        h.assertTrue(hits.size() == targets.length && hits.stream().allMatch(event -> event.getSource().getEntity() == owner)
                        && hits.stream().map(LivingIncomingDamageEvent::getEntity).toList().containsAll(List.of(targets)),
                "Expected one attributed contact per admitted visible target; saw " + hits.stream()
                        .map(event -> event.getEntity().getId() + " via " + event.getSource().getMsgId()).toList());
    }

    private static <T extends Entity> T one(GameTestHelper h, Class<T> type) {
        var actors = h.getLevel().getEntitiesOfClass(type, bounds(h));
        h.assertTrue(actors.size() == 1, "Expected one " + type.getSimpleName() + ", found " + actors.size());
        return actors.getFirst();
    }

    private static AABB bounds(GameTestHelper h) {
        return new AABB(Vec3.atLowerCornerOf(h.absolutePos(BlockPos.ZERO)),
                Vec3.atLowerCornerOf(h.absolutePos(new BlockPos(12, 9, 12))));
    }

    private static Vec3 at(GameTestHelper h, int x, int y, int z) {
        return Vec3.atBottomCenterOf(h.absolutePos(new BlockPos(x, y, z)));
    }

    private static Mob mob(GameTestHelper h, EntityType<? extends Mob> type, Vec3 point, boolean noAi) {
        var mob = type.create(h.getLevel());
        mob.setPos(point);
        mob.setNoGravity(true);
        mob.setNoAi(noAi);
        h.assertTrue(h.getLevel().addFreshEntity(mob), "Fixture target did not spawn");
        return mob;
    }

    private static void floor(GameTestHelper h) {
        for (int x = 1; x <= 10; x++) for (int z = 1; z <= 10; z++) h.setBlock(new BlockPos(x, 1, z), Blocks.STONE);
    }

    private static void wall(GameTestHelper h, int x, int z) {
        h.setBlock(new BlockPos(x, 2, z), Blocks.STONE);
        h.setBlock(new BlockPos(x, 3, z), Blocks.STONE);
    }

    private static final class Owner implements AutoCloseable {
        final ServerPlayer player;
        final ItemStack stack;
        final EmbeddedChannel channel = new EmbeddedChannel();
        final List<CustomPacketPayload> payloads = new ArrayList<>();

        Owner(GameTestHelper h, Item item, Item ammo) {
            var level = h.getLevel();
            var profile = new GameProfile(UUID.randomUUID(), "p133-actor-probe");
            player = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
            var connection = new Connection(PacketFlow.SERVERBOUND) {
                @Override public Channel channel() { return channel; }
            };
            player.connection = new ServerGamePacketListenerImpl(level.getServer(), connection,
                    player, CommonListenerCookie.createInitial(profile, false)) {
                @Override public boolean isAcceptingMessages() { return true; }
                @Override public void send(Packet<?> packet) {
                    if (packet instanceof ClientboundCustomPayloadPacket custom) payloads.add(custom.payload());
                }
            };
            playerIndex().put(player.getUUID(), player);
            broadcastPlayers().add(player);
            player.setGameMode(GameType.SURVIVAL);
            player.setPos(at(h, 3, 2, 2));
            player.setNoGravity(true);
            player.setYRot(0);
            player.setXRot(0);
            stack = new ItemStack(item);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            if (ammo != null) player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(ammo, 2));
        }

        void buy(GameTestHelper h, Rac1GoldWeapon family) {
            var ledger = Rac1BoltLedger.get(h.getLevel());
            h.assertTrue(ledger.credit(player.getUUID(), family.normalBoltPrice())
                            && ledger.commitGoldWeapon(player.getUUID(), family, 4) == Rac1GoldWeaponCommerce.Status.PURCHASED
                            && Rac1GoldWeaponVariants.isGoldForUse(player, family, stack)
                            && !Rac1GoldWeaponVariants.isGoldForUse(player, family, stack.copy()),
                    "Gold admission must use the authoritative ledger and exact held stack");
        }

        void use() { player.getMainHandItem().use(player.level(), player, InteractionHand.MAIN_HAND); }

        void castWindup() {
            use();
            for (int tick = 0; tick < 7; tick++) player.doTick();
            player.stopUsingItem();
        }

        boolean spentRound() { return player.getOffhandItem().getCount() == 1; }

        <T extends CustomPacketPayload> List<T> cues(Class<T> type) {
            return payloads.stream().filter(type::isInstance).map(type::cast).toList();
        }

        @Override public void close() {
            player.stopUsingItem();
            NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedOutEvent(player));
            broadcastPlayers().remove(player);
            playerIndex().remove(player.getUUID(), player);
            channel.finishAndReleaseAll();
        }

        @SuppressWarnings("unchecked")
        private Map<UUID, ServerPlayer> playerIndex() {
            return (Map<UUID, ServerPlayer>) playerListField("playersByUUID");
        }

        @SuppressWarnings("unchecked")
        private List<ServerPlayer> broadcastPlayers() {
            return (List<ServerPlayer>) playerListField("players");
        }

        private Object playerListField(String name) {
            try {
                var field = PlayerList.class.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(player.server.getPlayerList());
            } catch (ReflectiveOperationException error) {
                throw new AssertionError("Fixture cannot index its in-process owner", error);
            }
        }
    }
}
