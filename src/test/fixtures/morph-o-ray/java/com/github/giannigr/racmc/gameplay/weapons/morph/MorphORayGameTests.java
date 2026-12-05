package com.github.giannigr.racmc.gameplay.weapons.morph;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("p85_morph")
@PrefixGameTestTemplate(false)
public final class MorphORayGameTests {
    private MorphORayGameTests() {}

    @GameTest(template = "empty", batch = "p85_morph")
    public static void nativeConversionIsOnceOnlyAndSaves(GameTestHelper h) {
        floor(h);
        var first = player(h);
        var second = player(h);
        var source = creature(h, EntityType.SILVERFISH);
        var pos = source.position();
        int[] events = {0, 0};
        Consumer<LivingConversionEvent.Pre> pre = event -> {
            if (event.getEntity() != source) return;
            h.assertTrue(event.getOutcome() == MorphORayChicken.registeredType(), "Pre must report real replacement type");
            events[0]++;
            fire(second);
        };
        Consumer<LivingConversionEvent.Post> post = event -> {
            if (event.getEntity() != source) return;
            h.assertTrue(source.isRemoved() && event.getOutcome() instanceof MorphORayChicken, "Post before commit");
            events[1]++;
        };
        NeoForge.EVENT_BUS.addListener(pre);
        NeoForge.EVENT_BUS.addListener(post);
        try {
            fire(first);
            first.releaseUsingItem();
            second.releaseUsingItem();
            h.assertTrue(source.isRemoved() && h.getLevel().getEntity(source.getUUID()) == null, "Source still tracked");
            h.assertTrue(events[0] == 1 && events[1] == 1, "Overlapping pulls repeated conversion");
            var chicken = onlyChicken(h, pos);
            h.assertTrue(chicken.isPersistenceRequired() && !chicken.isBaby() && !chicken.isNoAi(),
                    "Replacement is not a native persistent adult");
            h.assertTrue(Math.abs(chicken.getBbWidth() - .4) < .001 && Math.abs(chicken.getBbHeight() - .7) < .001,
                    "Replacement collision dimensions differ from a chicken");
            h.assertTrue(!chicken.isFood(new ItemStack(Items.WHEAT_SEEDS)) && !chicken.canMate(chicken),
                    "Replacement can breed");
            h.assertTrue(chicken.getBreedOffspring(h.getLevel(), chicken).getType() == EntityType.CHICKEN,
                    "Native offspring factory can multiply the converted type");
            var fence = new BlockPos(4, 1, 5);
            h.setBlock(fence, Blocks.OAK_FENCE);
            chicken.move(MoverType.SELF, new Vec3(0, 0, 1.5));
            h.assertTrue(chicken.getZ() < h.absolutePos(fence).getZ() + .5, "Chicken crossed a native pen");
            chicken.eggTime = 1;
            chicken.aiStep();
            h.assertTrue(drops(h, pos).isEmpty(), "Conversion, source removal or egg created extra items");
            var data = new CompoundTag();
            h.assertTrue(chicken.save(data), "Replacement was not savable");
            var copy = EntityType.loadEntityRecursive(data, h.getLevel(), entity -> entity);
            h.assertTrue(copy instanceof MorphORayChicken reloaded && reloaded.isPersistenceRequired()
                    && reloaded.getUUID().equals(chicken.getUUID()) && reloaded.position().equals(chicken.position()),
                    "Native save/load lost the conversion");
            h.assertTrue(chicken.hurt(h.getLevel().damageSources().playerAttack(first), 8), "Native chicken rejected attack");
            long meat = drops(h, pos).stream().filter(drop -> drop.getItem().is(Items.CHICKEN))
                    .mapToInt(drop -> drop.getItem().getCount()).sum();
            h.assertTrue(meat == 1, "Replacement did not drop exactly one native chicken");
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(pre);
            NeoForge.EVENT_BUS.unregister(post);
        }
    }

    @GameTest(template = "empty", batch = "p85_morph")
    public static void nativeConversionAndJoinVetoesKeepTheSource(GameTestHelper h) {
        floor(h);
        var owner = player(h);
        var source = creature(h, EntityType.SILVERFISH);
        var pos = source.position();
        Consumer<LivingConversionEvent.Pre> pre = event -> {
            if (event.getEntity() == source) event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(pre);
        try {
            fire(owner);
            assertUnchanged(h, source, pos);
        } finally {
            owner.releaseUsingItem();
            NeoForge.EVENT_BUS.unregister(pre);
        }
        Consumer<EntityJoinLevelEvent> join = event -> {
            if (event.getEntity() instanceof MorphORayChicken && event.getEntity().position().equals(pos)) {
                event.setCanceled(true);
            }
        };
        NeoForge.EVENT_BUS.addListener(join);
        try {
            fire(owner);
            assertUnchanged(h, source, pos);
        } finally {
            owner.releaseUsingItem();
            NeoForge.EVENT_BUS.unregister(join);
        }
        fire(owner);
        owner.releaseUsingItem();
        h.assertTrue(source.isRemoved(), "A veto poisoned a later valid pull");
        onlyChicken(h, pos);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "p85_morph")
    public static void interveningWallAndProtectedEntitiesAreUntouched(GameTestHelper h) {
        floor(h);
        var owner = player(h);
        var source = creature(h, EntityType.SILVERFISH);
        var pos = source.position();
        h.setBlock(new BlockPos(4, 1, 3), Blocks.STONE);
        h.setBlock(new BlockPos(4, 2, 3), Blocks.STONE);
        fire(owner);
        assertUnchanged(h, source, pos);
        owner.releaseUsingItem();
        h.setBlock(new BlockPos(4, 1, 3), Blocks.AIR);
        h.setBlock(new BlockPos(4, 2, 3), Blocks.AIR);
        source.setCustomName(Component.literal("protected fixture"));
        fire(owner);
        assertUnchanged(h, source, pos);
        owner.releaseUsingItem();
        var pet = EntityType.WOLF.create(h.getLevel());
        pet.setTame(true, false);
        pet.setOwnerUUID(owner.getUUID());
        h.assertTrue(!MorphORayConversion.eligible(owner, pet), "Tamed mob admitted");
        h.assertTrue(!MorphORayConversion.eligible(owner, EntityType.WITHER.create(h.getLevel())), "Boss admitted");
        h.assertTrue(!MorphORayConversion.eligible(owner, EntityType.VILLAGER.create(h.getLevel())), "Friendly mob admitted");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "p85_morph")
    public static void joinCallbackDimensionChangeRollsBackReplacement(GameTestHelper h) {
        floor(h);
        var owner = player(h);
        var source = creature(h, EntityType.SILVERFISH);
        var pos = source.position();
        var nether = h.getLevel().getServer().getLevel(Level.NETHER);
        h.assertTrue(nether != null, "Missing test dimension");
        var transition = new DimensionTransition(nether, new Vec3(0, 90, 0), Vec3.ZERO,
                0, 0, DimensionTransition.DO_NOTHING);
        Entity[] moved = {null};
        Consumer<EntityJoinLevelEvent> listener = event -> {
            if (!(event.getEntity() instanceof MorphORayChicken chicken) || !chicken.position().equals(pos)) return;
            h.assertTrue(chicken.changeDimension(transition) == null, "Staged replacement left the source dimension");
            moved[0] = source.changeDimension(transition);
        };
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            fire(owner);
            owner.releaseUsingItem();
            h.assertTrue(moved[0] != null && moved[0].level() == nether && moved[0].isAddedToLevel()
                    && moved[0].getUUID().equals(source.getUUID()) && moved[0].isAlive(),
                    "Native source dimension transition did not preserve the source");
            h.assertTrue(chickens(h, pos).isEmpty(), "Moved source left a staged chicken behind");
            moved[0].discard();
            h.succeed();
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }
    }

    @GameTest(template = "empty", batch = "p85_morph")
    public static void nativeHeldTicksDoNotShareProgressAcrossRelease(GameTestHelper h) {
        floor(h);
        var owner = player(h);
        var source = creature(h, EntityType.ZOMBIE);
        var pos = source.position();
        int ticks = MorphORayConversion.contactTicks(source, false);
        h.assertTrue(ticks == 27, "Unexpected full-health zombie contact duration");
        fire(owner);
        h.runAfterDelay(1, () -> {
            var stack = owner.getUseItem();
            stack.getItem().onUseTick(owner.level(), owner, stack, owner.getUseItemRemainingTicks());
            owner.releaseUsingItem();
            assertUnchanged(h, source, pos);
            fire(owner);
        });
        for (int tick = 2; tick <= ticks; tick++) {
            int current = tick;
            h.runAfterDelay(tick, () -> {
                var stack = owner.getUseItem();
                stack.getItem().onUseTick(owner.level(), owner, stack, owner.getUseItemRemainingTicks());
                if (current < ticks) {
                    h.assertTrue(source.isAlive(), "Released progress leaked into the next pull");
                } else {
                    owner.releaseUsingItem();
                    h.assertTrue(source.isRemoved(), "A full uninterrupted hold never converted");
                    onlyChicken(h, pos);
                    h.succeed();
                }
            });
        }
    }

    private static void floor(GameTestHelper h) {
        for (int z = 1; z <= 6; z++) {
            for (int x = 3; x <= 5; x++) h.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        }
    }

    private static ServerPlayer player(GameTestHelper h) {
        ServerLevel level = h.getLevel();
        GameProfile profile = new GameProfile(UUID.randomUUID(), "p85-morph");
        var owner = new ServerPlayer(level.getServer(), level, profile, ClientInformation.createDefault());
        owner.connection = new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND),
                owner, CommonListenerCookie.createInitial(profile, false)) {
            @Override public void send(Packet<?> packet) {}
        };
        owner.setGameMode(GameType.SURVIVAL);
        var ray = BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath("racmc", "morph_o_ray"))
                .orElseThrow();
        owner.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ray));
        Vec3 pos = h.absolutePos(new BlockPos(4, 1, 2)).getBottomCenter();
        owner.moveTo(pos.x, pos.y, pos.z, 0, 26);
        return owner;
    }

    private static <T extends Mob> T creature(GameTestHelper h, EntityType<T> type) {
        var mob = type.create(h.getLevel());
        var pos = h.absolutePos(new BlockPos(4, 1, 4)).getBottomCenter();
        mob.moveTo(pos.x, pos.y, pos.z, 180, 0);
        mob.setNoAi(true);
        h.assertTrue(h.getLevel().addFreshEntity(mob), "Source spawn failed");
        return mob;
    }

    private static void fire(ServerPlayer owner) {
        var stack = owner.getMainHandItem();
        if (!stack.getItem().use(owner.level(), owner, InteractionHand.MAIN_HAND).getResult().consumesAction()) {
            throw new IllegalStateException("Native main-hand use failed");
        }
    }

    private static void assertUnchanged(GameTestHelper h, Mob source, Vec3 pos) {
        h.assertTrue(source.isAlive() && h.getLevel().getEntity(source.getUUID()) == source
                && source.position().equals(pos) && source.getHealth() == source.getMaxHealth()
                && chickens(h, pos).isEmpty() && drops(h, pos).isEmpty(), "Denied contact changed the world");
    }

    private static java.util.List<MorphORayChicken> chickens(GameTestHelper h, Vec3 pos) {
        return h.getLevel().getEntitiesOfClass(MorphORayChicken.class, new AABB(pos, pos).inflate(2));
    }

    private static MorphORayChicken onlyChicken(GameTestHelper h, Vec3 pos) {
        var chickens = chickens(h, pos);
        h.assertTrue(chickens.size() == 1, "Expected exactly one native chicken");
        return chickens.getFirst();
    }

    private static java.util.List<ItemEntity> drops(GameTestHelper h, Vec3 pos) {
        return h.getLevel().getEntitiesOfClass(ItemEntity.class, new AABB(pos, pos).inflate(2));
    }
}
