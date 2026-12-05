package com.github.giannigr.racmc.gameplay.weapons.mine;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MineGloveContractsTest {
    @Test void perOwnerCapIsInsertionOrderedAndSurvivesPersistence() {
        var roster = new MineGloveRoster();
        UUID firstOwner = UUID.randomUUID(), secondOwner = UUID.randomUUID(), other = UUID.randomUUID();
        roster.add(secondOwner, other);
        var mines = new ArrayList<UUID>();
        for (int i = 0; i < MineGloveRoster.CAP; i++) {
            UUID mine = UUID.randomUUID();
            mines.add(mine);
            assertNull(roster.add(firstOwner, mine));
        }
        var saved = roster.save(new CompoundTag(), RegistryAccess.EMPTY);
        var restored = MineGloveRoster.load(saved, RegistryAccess.EMPTY);
        UUID ninth = UUID.randomUUID();
        assertEquals(mines.getFirst(), restored.add(firstOwner, ninth));
        assertFalse(restored.contains(firstOwner, mines.getFirst()));
        assertTrue(restored.contains(firstOwner, mines.getLast()));
        assertTrue(restored.contains(secondOwner, other));
        restored.remove(firstOwner, ninth);
        assertFalse(restored.contains(firstOwner, ninth));
        assertNull(restored.add(firstOwner, UUID.randomUUID()));
    }

    @Test void aimingIsALobWithRetailRangeLimitAndFiniteVerticalFallback() {
        var line = MineGloveCast.velocity(Vec3.ZERO, new Vec3(0, 0, 6), new Vec3(0, 0, 1));
        assertEquals(Math.sqrt(MineGloveCast.GRAVITY * 3), line.y, .0001);
        assertEquals(line.y, line.horizontalDistance(), .0001);
        var up = MineGloveCast.velocity(Vec3.ZERO, new Vec3(0, 80, 0), new Vec3(1, 0, 0));
        assertEquals(line.y, up.x, .0001);
        assertEquals(up.x, up.y);
        var down = MineGloveCast.velocity(Vec3.ZERO, new Vec3(3, -4, 0), new Vec3(0, 0, 1));
        assertTrue(down.x > 0 && down.y > 0 && down.y < line.y);
    }

    @Test void wallAndCornerCanRejectTheSweptGloveOriginEvenIfItsCenterRayIsOpen() {
        var box = new AABB(.12, -.1, .2, .40, .1, .4);
        assertTrue(box.clip(Vec3.ZERO, new Vec3(0, 0, 1)).isEmpty());
        assertTrue(MineGloveCast.obstructs(box, Vec3.ZERO, new Vec3(0, 0, 1)));
        assertFalse(MineGloveCast.obstructs(box.move(.2, 0, 0), Vec3.ZERO, new Vec3(0, 0, 1)));
    }

    @Test void actionCodecKeepsWorldAndFlightIdentityAndRejectsBadPosition() {
        var dimension = ResourceLocation.withDefaultNamespace("overworld");
        var actor = UUID.randomUUID();
        var payload = new MineGloveAction(MineGloveAction.Kind.RELEASE, dimension, actor,
                new Vec3(-2, 1.25, 4), UUID.randomUUID(), true, true);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            MineGloveAction.CODEC.encode(buffer, payload);
            assertEquals(payload, MineGloveAction.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
        assertThrows(IllegalArgumentException.class, () -> new MineGloveAction(MineGloveAction.Kind.BLAST,
                dimension, actor, new Vec3(0, Double.NaN, 0), null, false));
        assertThrows(IllegalArgumentException.class, () -> new MineGloveAction(MineGloveAction.Kind.RELEASE,
                dimension, actor, Vec3.ZERO, null, false));
    }
}
