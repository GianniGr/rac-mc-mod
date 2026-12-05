package com.github.giannigr.racmc.gameplay.crank;

import static org.junit.jupiter.api.Assertions.*;

import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import io.netty.buffer.Unpooled;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class CrankControlTest {
    @Test
    void originalLinksAndDirectionArePlacementSpecific() {
        var first = NovalisCranks.PLACEMENTS.getFirst();
        var second = NovalisCranks.PLACEMENTS.getLast();
        assertEquals(NovalisCranks.id(296), first.id());
        assertEquals(List.of(NovalisCranks.id(683), NovalisCranks.id(684)), first.targets());
        assertEquals(List.of(NovalisCranks.id(685), NovalisCranks.id(686), NovalisCranks.id(672)), second.targets());
        assertEquals(1, first.turns());
        assertEquals(1, second.turns());
        assertEquals(-1, first.tangent(0).z, 1e-12);
        assertEquals(8.239685, first.anchor().x, 1e-6);
        assertEquals(-39.038347, second.anchor().x, 1e-6);
        assertEquals(1, second.camera().endSlope());
    }

    @Test
    void cameraBasisNormalizesAndRadialOpposedAndNeutralCannotStart() {
        var placement = NovalisCranks.PLACEMENTS.getFirst();
        assertEquals(new Vec3(0, 0, 1), CrankControl.direction(request(1, 0, 1, 0)));
        assertEquals(1, CrankControl.direction(request(1, 1, 1, 90)).length(), 1e-12);
        assertEquals(-1, CrankControl.direction(request(1, 0, 1, 90)).x, 1e-12);
        for (var input : List.of(Vec3.ZERO, placement.radial(0), placement.tangent(0).reverse())) {
            assertEquals(0, CrankControl.turn(placement, 0, 0, 0, input).progress());
        }
        var step = CrankControl.turn(placement, 0, 0, 0, placement.tangent(0));
        assertTrue(step.progress() > 0);
        for (int i = 0; i < 20; i++) {
            step = CrankControl.turn(placement, step.progress(), step.angle(), step.speed(), Vec3.ZERO);
        }
        assertEquals(0, step.speed());
        assertTrue(step.progress() < .1);
    }

    @Test
    void configuredTurnCountSetsPhysicalTravelIncludingAngleWrap() {
        var original = NovalisCranks.PLACEMENTS.getFirst();
        var fixture = new CrankPlacement(original.level(), original.id(), original.anchor(), 15, 1.5,
                new Vec3(0, 0, 1), new Vec3(1, 0, 0), .9, original.targets(), original.camera());
        var step = new CrankControl.Step(0, 2.8, 0);
        double turned = 0;
        int ticks = 0;
        while (step.progress() < 1 && ticks++ < 250) {
            var next = CrankControl.turn(fixture, step.progress(), step.angle(), step.speed(), fixture.tangent(step.angle()));
            turned += Math.IEEEremainder(next.angle() - step.angle(), Math.TAU);
            step = next;
        }
        assertEquals(1, step.progress());
        assertEquals(1.5 * Math.TAU, turned, 1e-10);
    }

    @Test
    void malformedAndLateInputsAreRejectedAtAuthorityBoundary() {
        assertTrue(CrankServer.wellFormed(request(1, .1f, 1, 180), 20));
        assertFalse(CrankServer.wellFormed(request(1, .1f, 1, 180), 21));
        assertFalse(CrankServer.wellFormed(request(1, Float.NaN, 0, 0), 0));
        assertFalse(CrankServer.wellFormed(request(1, 0, Float.POSITIVE_INFINITY, 0), 0));
        assertFalse(CrankServer.wellFormed(request(1, 0, 0, 181), 0));
        assertFalse(CrankServer.wellFormed(request(0, .1f, 0, 0), 0));
    }

    @Test
    void protocolRoundTripsActorAndSharedProgress() {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            var placement = NovalisCranks.PLACEMENTS.getLast();
            var frame = new CrankSnapshot(placement.level(), placement.id(), UUID.randomUUID(), 5,
                    77, 74, 56, CrankSnapshot.Phase.TURN, .2, .3, UUID.randomUUID(), 8,
                    placement.anchor(), 15, 2.4, 1.1, -65, 20);
            CrankSnapshot.CODEC.encode(buffer, frame);
            assertEquals(frame, CrankSnapshot.CODEC.decode(buffer));
            var input = CrankRequest.from(frame, 12, CrankRequest.Action.MOVE, 1, -.25f, 145);
            CrankRequest.CODEC.encode(buffer, input);
            assertEquals(input, CrankRequest.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }

    @Test
    void durableStateCarriesPartialAndTerminalButNoOperator() {
        var partial = NovalisCranks.id(296);
        var terminal = NovalisCranks.id(297);
        var invalid = ResourceLocation.parse("racmc:invalid");
        var saved = new CrankProgress();
        saved.accept(partial, .375);
        saved.accept(terminal, 1);
        var image = saved.save(new CompoundTag(), null);
        image.getCompound("Progress").putDouble(invalid.toString(), Double.NaN);
        assertEquals(2, image.size());
        var restored = CrankProgress.load(image, null);
        assertEquals(.375, restored.get(partial));
        assertEquals(1, restored.get(terminal));
        assertEquals(0, restored.get(invalid));
        restored.accept(partial, 0);
        assertFalse(restored.save(new CompoundTag(), null).getCompound("Progress").contains(partial.toString()));
    }

    private static CrankRequest request(long sequence, float side, float forward, float yaw) {
        var placement = NovalisCranks.PLACEMENTS.getFirst();
        return new CrankRequest(placement.level(), placement.id(), UUID.randomUUID(), 1, 0,
                sequence, CrankRequest.Action.MOVE, side, forward, yaw);
    }
}
