package com.github.giannigr.racmc.item.weapon.pyrocitor;

import com.github.giannigr.racmc.item.PyrocitorItem;
import com.github.giannigr.racmc.item.weapon.pyrocitor.PyrocitorSignal.Kind;
import io.netty.buffer.Unpooled;
import java.util.UUID;
import java.util.stream.LongStream;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PyrocitorGameplayTest {
    @Test void registrationUsesTheOneArgumentShippingItemAndDedicatedAmmoIdentity() throws Exception {
        assertNotNull(PyrocitorItem.class.getConstructor(Item.Properties.class));
        assertEquals("racmc:pyrocitor_ammo", PyrocitorAmmo.ITEM_ID.toString());
        assertFalse(PyrocitorAmmo.matches(ItemStack.EMPTY));
        assertFalse(PyrocitorAmmo.matches(new ItemStack(Items.AIR)));
        assertFalse(PyrocitorAmmo.matches(new ItemStack(Items.COAL, 64)));
    }

    @Test void sixtyHertzFuelWindowsAtTwentyHertzSpendOneRoundEach() {
        assertArrayEquals(new long[]{0, 4, 7, 10, 14, 17, 20},
                LongStream.rangeClosed(0, 20).filter(PyrocitorServer::chargeDue).toArray());
        assertFalse(PyrocitorServer.chargeDue(-1));
        assertEquals(PyrocitorAmmo.INITIAL,
                LongStream.range(0, 400).filter(PyrocitorServer::chargeDue).count());
        assertEquals(PyrocitorAmmo.CAPACITY,
                LongStream.range(0, 800).filter(PyrocitorServer::chargeDue).count());
        assertEquals(20, PyrocitorAmmo.PICKUP);
        assertEquals(7.5f, PyrocitorFlame.DAMAGE);
    }

    @Test void contactIsForwardNarrowAndEndsAtTheSolidCutoff() {
        var target = new AABB(.14, -.1, 2.2, .4, .1, 2.45);
        var terminal = new Vec3(0, 0, 2.5);
        assertNotNull(PyrocitorFlame.contact(Vec3.ZERO, terminal, target));
        assertNull(PyrocitorFlame.contact(Vec3.ZERO, terminal, target.move(.2, 0, 0)));
        assertNull(PyrocitorFlame.contact(Vec3.ZERO, terminal, target.move(0, 0, .35)));
        assertNull(PyrocitorFlame.contact(Vec3.ZERO, terminal, target.move(0, 0, -3)));
        assertNull(PyrocitorFlame.contact(Vec3.ZERO, Vec3.ZERO, target));
    }

    @Test void wireCarriesAcceptedSessionAndClippedEndpointsWithoutMedia() {
        var owner = new UUID(1, 7);
        var dimension = ResourceLocation.withDefaultNamespace("overworld");
        var to = new Vec3(0, 0, 3.5);
        var sample = new PyrocitorSignal(Kind.SAMPLE, owner, dimension, 12, 42, 40, Vec3.ZERO, to);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            PyrocitorSignal.CODEC.encode(buffer, sample);
            assertEquals(sample, PyrocitorSignal.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
        } finally {
            buffer.release();
        }
        assertThrows(IllegalArgumentException.class,
                () -> new PyrocitorSignal(Kind.SAMPLE, owner, dimension, 12, 42, 0, Vec3.ZERO, to));
        assertThrows(IllegalArgumentException.class,
                () -> new PyrocitorSignal(Kind.DRY, owner, dimension, 12, 42, 40, Vec3.ZERO, to));
        assertThrows(IllegalArgumentException.class,
                () -> new PyrocitorSignal(Kind.SAMPLE, owner, dimension, 12, 42, 40,
                        Vec3.ZERO, new Vec3(0, 0, 4.1)));
    }
}
