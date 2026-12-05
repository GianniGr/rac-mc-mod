package com.github.giannigr.racmc.gameplay.weapons.pyrocitor;

import com.github.giannigr.racmc.content.item.PyrocitorItem;
import com.github.giannigr.racmc.gameplay.weapons.FireService;
import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorSignal.Kind;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.LongStream;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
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

    @Test void paidReachEndsAtSixBlocksEvenForAnOffAxisTarget() {
        var target = new AABB(.25, -.1, 5.96, .4, .1, 6.2);
        var end = new Vec3(0, 0, PyrocitorFlame.RANGE);
        assertEquals(6, end.z);
        assertNotNull(PyrocitorFlame.contact(Vec3.ZERO, end, target));
        assertNull(PyrocitorFlame.contact(Vec3.ZERO, end, target.move(0, 0, .05)));
        assertNull(PyrocitorFlame.contact(Vec3.ZERO, new Vec3(0, 0, 5.95), target));
    }

    @Test void ignitionRequiresOneAcceptedNativeDamageSequenceIncludingAbsorption() {
        var denied = new PyrocitorDamage.Acceptance();
        denied.incoming = 1;
        denied.observe(0, 0);
        assertFalse(denied.accepted(false)); // Canceled incoming damage.
        assertFalse(denied.accepted(true));  // A later hook can zero damage despite a true hurt return.
        var applied = new PyrocitorDamage.Acceptance();
        applied.incoming = 1;
        applied.observe(0, 7.5f);
        assertTrue(applied.accepted(true));
        assertFalse(applied.accepted(false));
        applied.incoming++;
        assertFalse(applied.accepted(true)); // Same-target, same-source nested damage is ambiguous.
    }

    @Test void onlyAnAcceptedStillValidLivingContactRequestsFortyNativeFireTicks() {
        var current = new AtomicBoolean(true);
        var valid = new AtomicBoolean(true);
        var eligible = new AtomicBoolean(true);
        var ticks = new AtomicInteger();
        PyrocitorDamage.deliver(current::get, valid::get, () -> false, eligible::get, ticks::set);
        assertEquals(0, ticks.get());
        PyrocitorDamage.deliver(current::get, valid::get, () -> {
            current.set(false);
            return true;
        }, eligible::get, ticks::set);
        assertEquals(0, ticks.get());
        current.set(true);
        PyrocitorDamage.deliver(current::get, valid::get, () -> {
            valid.set(false); // Target dies, leaves the level, or moves behind a wall during hurt.
            return true;
        }, eligible::get, ticks::set);
        assertEquals(0, ticks.get());
        valid.set(true);
        eligible.set(false);
        PyrocitorDamage.deliver(current::get, valid::get, () -> true, eligible::get, ticks::set);
        assertEquals(0, ticks.get());
        PyrocitorDamage.deliver(current::get, valid::get, () -> true, () -> {
            current.set(false); // The native invulnerability query can also call external code.
            return true;
        }, ticks::set);
        assertEquals(0, ticks.get());
        current.set(true);
        eligible.set(true);
        PyrocitorDamage.deliver(current::get, valid::get, () -> true, eligible::get, ticks::set);
        assertEquals(40, ticks.get());
    }

    @Test void acceptedIgnitionFloorsReducedBurnTimeButPreservesDisabledAndLongerNativeFire() {
        var target = new ArmorStand(EntityType.ARMOR_STAND, null);
        var burningTime = target.getAttribute(Attributes.BURNING_TIME);
        assertNotNull(burningTime);
        var modifier = ResourceLocation.withDefaultNamespace("pyrocitor_burn_duration_test");

        burningTime.addTransientModifier(new AttributeModifier(modifier, -.5,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        assertEquals(.5, target.getAttributeValue(Attributes.BURNING_TIME));
        PyrocitorDamage.igniteAtLeast(target, 40);
        assertEquals(40, target.getRemainingFireTicks());

        target.setRemainingFireTicks(90);
        PyrocitorDamage.igniteAtLeast(target, 40);
        assertEquals(90, target.getRemainingFireTicks());

        burningTime.removeModifier(modifier);
        burningTime.addTransientModifier(new AttributeModifier(modifier, -1,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        assertEquals(0, target.getAttributeValue(Attributes.BURNING_TIME));
        PyrocitorDamage.igniteAtLeast(target, 40);
        assertEquals(90, target.getRemainingFireTicks());
        target.clearFire();
        PyrocitorDamage.igniteAtLeast(target, 40);
        assertEquals(0, target.getRemainingFireTicks());

        burningTime.removeModifier(modifier);
        burningTime.addTransientModifier(new AttributeModifier(modifier, 1,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        PyrocitorDamage.igniteAtLeast(target, 40);
        assertEquals(80, target.getRemainingFireTicks());
    }

    @Test void groundedCallbackThatExchangesThePullCannotDeliverAnotherContact() {
        var current = new AtomicBoolean(true);
        var hits = new ArrayList<String>();
        var contacts = new ArrayList<Consumer<BooleanSupplier>>();
        contacts.add(ignored -> {
            hits.add("grounded crate");
            current.set(false);
            contacts.add(unused -> hits.add("inserted target"));
        });
        contacts.add(ignored -> hits.add("original target"));

        assertFalse(sample(contacts).deliver(current::get));
        assertEquals(List.of("grounded crate"), hits);
    }

    @Test void callbackThatKeepsThePullCanReachAnOriginalContactButNotAnInsertedOne() {
        var hits = new ArrayList<String>();
        var contacts = new ArrayList<Consumer<BooleanSupplier>>();
        contacts.add(ignored -> contacts.add(unused -> hits.add("inserted target")));
        contacts.add(ignored -> hits.add("original target"));

        assertTrue(sample(contacts).deliver(() -> true));
        assertEquals(List.of("original target"), hits);
    }

    @Test void paidCallbackAbortDoesNotRefundFuelOrPublishAnAcceptedSample() {
        var current = new AtomicBoolean(true);
        BooleanSupplier exactPull = current::get;
        var events = new ArrayList<String>();
        var sample = sample(List.of(
                guard -> {
                    assertSame(exactPull, guard);
                    if (guard.getAsBoolean()) events.add("grounded reward");
                },
                guard -> {
                    assertSame(exactPull, guard);
                    events.add("falling callback");
                    current.set(false);
                    if (guard.getAsBoolean()) events.add("stale falling reward");
                },
                ignored -> events.add("living target")));
        assertTrue(FireService.fire(() -> {
            events.add("reserve");
            return new FireService.AmmoReservation() {
                @Override public void commit() { events.add("commit"); }
                @Override public void refund() { events.add("refund"); }
            };
        }, new FireService.ProjectileFactory<PyrocitorFlame.Sample>() {
            @Override public PyrocitorFlame.Sample prepare() { return sample; }
            @Override public boolean admit(PyrocitorFlame.Sample candidate) { return current.get(); }
            @Override public void discard(PyrocitorFlame.Sample discarded) { events.add("discard"); }
        }, admitted -> {
            if (admitted.deliver(exactPull)) events.add("presentation");
        }));
        assertEquals(List.of("reserve", "commit", "grounded reward", "falling callback"), events);
    }

    @Test void staleBeforeDeliveryOrInvalidatedByTheLastHurtSuppressesPresentation() {
        var current = new AtomicBoolean(false);
        var hits = new ArrayList<String>();
        var sample = sample(List.of(ignored -> {
            hits.add("hurt");
            current.set(false);
        }));
        assertFalse(sample.deliver(current::get));
        assertTrue(hits.isEmpty());
        current.set(true);
        assertFalse(sample.deliver(current::get));
        assertEquals(List.of("hurt"), hits);
    }

    private static PyrocitorFlame.Sample sample(List<Consumer<BooleanSupplier>> contacts) {
        var end = new Vec3(0, 0, PyrocitorFlame.RANGE);
        return new PyrocitorFlame.Sample(Vec3.ZERO, Vec3.ZERO, end, new Vec3(0, 0, 1),
                net.minecraft.world.entity.HumanoidArm.RIGHT,
                new AABB(Vec3.ZERO, end), contacts);
    }

    @Test void wireCarriesAcceptedSessionAndClippedEndpointsWithoutMedia() {
        var owner = new UUID(1, 7);
        var dimension = ResourceLocation.withDefaultNamespace("overworld");
        var to = new Vec3(0, 0, 6);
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
                        Vec3.ZERO, new Vec3(0, 0, 6.01)));
    }
}
