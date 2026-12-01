package com.github.giannigr.racmc.item.weapon.morph;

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
            var end = kind == MorphORayAction.Kind.STOP ? Vec3.ZERO : new Vec3(0, 0, 6);
            int charge = kind == MorphORayAction.Kind.BEAM ? 40 : 0;
            var expected = new MorphORayAction(17, OWNER, LEVEL, 41, kind, Vec3.ZERO, end, charge);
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
    }

    private static MorphORayAction beam(long pull, Vec3 end, int charge) {
        return new MorphORayAction(17, OWNER, LEVEL, pull, MorphORayAction.Kind.BEAM, Vec3.ZERO, end, charge);
    }
}
