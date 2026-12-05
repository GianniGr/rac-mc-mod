package com.github.giannigr.racmc.gameplay.weapons.morph;

import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MorphORayActionTest {
    private static final UUID OWNER = new UUID(3, 5);
    private static final ResourceLocation LEVEL = ResourceLocation.withDefaultNamespace("overworld");

    @Test void serverSnapshotsPreservePullActorAndAcceptedEndpoint() {
        for (var kind : MorphORayAction.Kind.values()) {
            boolean burst = kind == MorphORayAction.Kind.CHICKEN_BURST;
            var start = burst ? new Vec3(5, 6, 7) : Vec3.ZERO;
            var end = kind == MorphORayAction.Kind.STOP || burst ? start : new Vec3(0, 0, 6);
            int charge = kind == MorphORayAction.Kind.BEAM ? 40 : 0;
            var expected = new MorphORayAction(17, OWNER, LEVEL, burst ? 17 : 41, kind, start, end, charge, true);
            var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
            try {
                MorphORayAction.CODEC.encode(buffer, expected);
                assertEquals(expected, MorphORayAction.CODEC.decode(buffer));
                assertFalse(buffer.isReadable());
            } finally {
                buffer.release();
            }
        }
    }

    @Test void packetsRejectOutOfRangeGeometryAndCharge() {
        assertThrows(IllegalArgumentException.class, () -> beam(1, new Vec3(0, 0, 8.1), 0));
        assertThrows(IllegalArgumentException.class, () -> beam(1, new Vec3(Double.NaN, 0, 0), 0));
        assertThrows(IllegalArgumentException.class, () -> beam(1, Vec3.ZERO, 101));
        assertThrows(IllegalArgumentException.class, () -> beam(0, Vec3.ZERO, 0));
        assertThrows(IllegalArgumentException.class, () -> new MorphORayAction(17, OWNER, LEVEL, 17,
                MorphORayAction.Kind.CHICKEN_BURST, Vec3.ZERO, Vec3.ZERO, 0));
        assertThrows(IllegalArgumentException.class, () -> new MorphORayAction(17, OWNER, LEVEL, 17,
                MorphORayAction.Kind.CHICKEN_BURST, Vec3.ZERO, new Vec3(1, 0, 0), 0, true));
    }

    private static MorphORayAction beam(long pull, Vec3 end, int charge) {
        return new MorphORayAction(17, OWNER, LEVEL, pull, MorphORayAction.Kind.BEAM, Vec3.ZERO, end, charge);
    }
}
