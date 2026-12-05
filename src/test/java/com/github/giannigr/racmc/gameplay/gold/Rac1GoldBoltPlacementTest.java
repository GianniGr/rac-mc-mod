package com.github.giannigr.racmc.gameplay.gold;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.content.block.RacMcBlocks;
import com.github.giannigr.racmc.content.item.RacMcCreativeTabs;
import com.github.giannigr.racmc.content.item.RacMcItems;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class Rac1GoldBoltPlacementTest {
    private static final ResourceLocation OVERWORLD = ResourceLocation.withDefaultNamespace("overworld");
    private static final ResourceLocation NETHER = ResourceLocation.withDefaultNamespace("the_nether");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void preservesOwnIdentityAndReseedsCopiesAndReplacement() {
        BlockPos site = new BlockPos(-17, 81, 19);
        var original = Rac1GoldBoltPlacement.fresh(OVERWORLD, site);
        var loaded = Rac1GoldBoltPlacement.read(original.write());
        assertEquals(original, loaded);
        assertSame(loaded, loaded.hereOrFresh(OVERWORLD, site));

        var shifted = loaded.hereOrFresh(OVERWORLD, site.east());
        var otherLevel = loaded.hereOrFresh(NETHER, site);
        var replacement = Rac1GoldBoltPlacement.fresh(OVERWORLD, site);
        assertTrue(shifted.at(OVERWORLD, site.east()));
        assertTrue(otherLevel.at(NETHER, site));
        assertEquals(4, Set.of(original.id(), shifted.id(), otherLevel.id(), replacement.id()).size());
        assertEquals(original, Rac1GoldBoltPlacement.read(original.write()));
    }

    @Test
    void nativeBlockPickIsPlainAndItsWorldOutlineIsNotCollision() {
        var block = RacMcBlocks.GOLD_BOLT.get();
        var state = block.defaultBlockState();
        BlockPos site = BlockPos.ZERO;
        var world = EmptyBlockGetter.INSTANCE;
        assertTrue(state.getCollisionShape(world, site).isEmpty());
        assertFalse(state.getShape(world, site).isEmpty());
        var hit = new BlockHitResult(Vec3.atCenterOf(site), Direction.UP, site, false);
        var pickStack = state.getCloneItemStack(hit, null, site, null);
        assertTrue(pickStack.is(RacMcItems.GOLD_BOLT.get()));
        assertEquals("block.racmc.gold_bolt", pickStack.getDescriptionId());
        assertFalse(pickStack.has(DataComponents.BLOCK_ENTITY_DATA));
    }

    @Test
    void creativeTabOffersOnePlainGoldBoltWithoutOperatorVisibility() {
        var tab = RacMcCreativeTabs.RACMC.get();
        tab.buildContents(new CreativeModeTab.ItemDisplayParameters(FeatureFlags.DEFAULT_FLAGS, false,
                HolderLookup.Provider.create(Stream.empty())));
        var entries = tab.getDisplayItems().stream().filter(stack -> stack.is(RacMcItems.GOLD_BOLT.get())).toList();
        assertEquals(1, entries.size());
        assertFalse(entries.getFirst().has(DataComponents.BLOCK_ENTITY_DATA));
    }

    @Test
    void nativeBlockEntityDiskTagRetainsCanonicalIdentityButDoesNotRepackClientIdentity() {
        var block = RacMcBlocks.GOLD_BOLT.get();
        var state = block.defaultBlockState();
        var site = new BlockPos(-1, 94, 2);
        var identity = Rac1GoldBoltPlacement.fresh(OVERWORLD, site);
        var serverTag = new CompoundTag();
        serverTag.putString("id", "racmc:gold_bolt");
        serverTag.put("GoldBoltPlacement", identity.write());
        var lookup = HolderLookup.Provider.create(List.<HolderLookup.RegistryLookup<?>>of().stream());
        var loaded = assertInstanceOf(Rac1GoldBoltBlockEntity.class,
                BlockEntity.loadStatic(site, state, serverTag, lookup));
        assertEquals(identity, Rac1GoldBoltPlacement.read(
                loaded.saveWithoutMetadata(lookup).getCompound("GoldBoltPlacement")));
        var savedToStack = new ItemStack(RacMcItems.GOLD_BOLT.get());
        loaded.saveToItem(savedToStack, lookup);
        assertFalse(savedToStack.has(DataComponents.BLOCK_ENTITY_DATA));

        var client = (Rac1GoldBoltBlockEntity) block.newBlockEntity(site, state);
        var view = new CompoundTag();
        view.putUUID("Id", identity.id());
        client.handleUpdateTag(view, lookup);
        assertEquals(identity.id(), client.clientId());
        var ctrlPickTag = client.saveCustomAndMetadata(lookup);
        client.removeComponentsFromTag(ctrlPickTag);
        var ctrlPickStack = new ItemStack(RacMcItems.GOLD_BOLT.get());
        BlockItem.setBlockEntityData(ctrlPickStack, client.getType(), ctrlPickTag);
        assertFalse(ctrlPickStack.has(DataComponents.BLOCK_ENTITY_DATA));

        serverTag.putString("GoldBoltPlacement", "bad");
        var invalid = assertInstanceOf(Rac1GoldBoltBlockEntity.class,
                BlockEntity.loadStatic(site, state, serverTag, lookup));
        assertTrue(invalid.saveWithoutMetadata(lookup).getCompound("GoldBoltPlacement").isEmpty());
        assertTrue(invalid.getUpdateTag(lookup).isEmpty());
    }

    @Test
    void malformedIdentityCannotBecomeAnOfficialLoadedPlacement() {
        assertNull(Rac1GoldBoltPlacement.read(new CompoundTag()));
        var original = Rac1GoldBoltPlacement.fresh(OVERWORLD, BlockPos.ZERO);
        var broken = original.write();
        broken.putString("Dimension", "invalid dimension");
        assertNull(Rac1GoldBoltPlacement.read(broken));
        broken = original.write();
        broken.putUUID("Id", new UUID(0, 0));
        assertNull(Rac1GoldBoltPlacement.read(broken));
        broken = original.write();
        broken.putInt("Position", 0);
        assertNull(Rac1GoldBoltPlacement.read(broken));
    }

    @Test
    void eligibilityMeasuresCylindricalReachFromBlockCenterToFeet() {
        Vec3 anchor = Rac1GoldBoltPlacement.anchor(new BlockPos(4, 8, 12));
        assertEquals(new Vec3(4.5, 8.5, 12.5), anchor);
        assertTrue(Rac1GoldBoltPlacement.eligible(true, false, false, anchor, anchor.add(1.5, 1.5, 0)));
        assertTrue(Rac1GoldBoltPlacement.eligible(true, false, false, anchor, anchor.add(0, -1.5, 1.5)));
        assertFalse(Rac1GoldBoltPlacement.inRange(anchor, anchor.add(1.061, 0, 1.061)));
        assertFalse(Rac1GoldBoltPlacement.inRange(anchor, anchor.add(0, 1.5001, 0)));
        assertFalse(Rac1GoldBoltPlacement.eligible(false, false, false, anchor, anchor));
        assertFalse(Rac1GoldBoltPlacement.eligible(true, true, false, anchor, anchor));
        assertFalse(Rac1GoldBoltPlacement.eligible(true, false, true, anchor, anchor));
    }

    @Test
    void onlyThePlacerGateExpiresOrClearsOnExit() {
        Vec3 anchor = Rac1GoldBoltPlacement.anchor(BlockPos.ZERO);
        assertTrue(Rac1GoldBoltPlacement.gateContinues(100, 200, anchor, anchor));
        assertTrue(Rac1GoldBoltPlacement.gateContinues(199, 200, anchor, anchor));
        assertFalse(Rac1GoldBoltPlacement.gateContinues(200, 200, anchor, anchor));
        assertFalse(Rac1GoldBoltPlacement.gateContinues(100, 200, anchor, anchor.add(1.51, 0, 0)));
        assertFalse(Rac1GoldBoltPlacement.gateContinues(100, 200, anchor, null));
        assertFalse(Rac1GoldBoltPlacement.gateContinues(100, 201, anchor, anchor));
        assertTrue(Rac1GoldBoltPlacement.eligible(true, false, false, anchor, anchor));
    }

    @Test
    void rayUsesNativeCollisionRatherThanOpacityOrFluids() {
        BlockPos wall = new BlockPos(1, 0, 0);
        Vec3 eyes = new Vec3(0.75, 0.75, 0.5);
        Vec3 bolt = new Vec3(2.25, 0.75, 0.5);
        CollisionContext context = CollisionContext.empty();
        assertTrue(Rac1GoldBoltPlacement.clearPath(new BlocksAt(Map.of()), eyes, bolt, context));
        assertTrue(Rac1GoldBoltPlacement.clearPath(new BlocksAt(Map.of(wall, Blocks.WATER.defaultBlockState())),
                eyes, bolt, context));
        assertFalse(Rac1GoldBoltPlacement.clearPath(new BlocksAt(Map.of(wall, Blocks.GLASS.defaultBlockState())),
                eyes, bolt, context));
        assertTrue(Rac1GoldBoltPlacement.clearPath(
                new BlocksAt(Map.of(wall, Blocks.STONE_SLAB.defaultBlockState())), eyes, bolt, context));
        assertFalse(Rac1GoldBoltPlacement.clearPath(
                new BlocksAt(Map.of(wall, Blocks.BEDROCK.defaultBlockState())), eyes, bolt, context));
    }

    private record BlocksAt(Map<BlockPos, BlockState> states) implements BlockGetter {
        @Override public BlockState getBlockState(BlockPos pos) {
            return states.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }
        @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
        @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
        @Override public int getHeight() { return 384; }
        @Override public int getMinBuildHeight() { return -64; }
    }
}
