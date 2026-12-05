package com.github.giannigr.racmc.gameplay.weapons.walloper;

import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WalloperContactsTest {
    @Test void reachIsShortAndFanDoesNotAssistPvp() {
        var sample = WalloperContacts.Sample.at(Vec3.ZERO, new Vec3(0, 0, 1));
        assertNotNull(sample.contact(point(0, 0, 1.599), false));
        assertNull(sample.contact(point(0, 0, 1.601), false));
        assertNull(sample.contact(point(0, 0, -.05), false));
        assertNotNull(sample.contact(point(.95, 0, .60), false));
        assertNull(sample.contact(point(.95, 0, .60), true));
        assertNotNull(sample.contact(new AABB(-.05, -.1, 1.55, .05, .1, 1.7), true));
    }

    @Test void outOfBoundsFrameCannotReachPresentation() {
        var owner = UUID.randomUUID();
        var dimension = ResourceLocation.withDefaultNamespace("overworld");
        assertThrows(IllegalArgumentException.class, () -> new WalloperSignal.Frame(1, owner, dimension,
                WalloperSignal.Kind.PUNCH, 1, Vec3.ZERO, Vec3.ZERO));
        assertThrows(IllegalArgumentException.class, () -> new WalloperSignal.Frame(1, owner, dimension,
                WalloperSignal.Kind.IMPACT, 1, new Vec3(0, 1, 0), new Vec3(Double.NaN, 0, 0)));
    }

    @Test void presentationRoundTripsWithoutOriginalMediaData() {
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (var kind : WalloperSignal.Kind.values()) {
                var frame = new WalloperSignal.Frame(42, UUID.randomUUID(),
                        ResourceLocation.withDefaultNamespace("overworld"), kind, 84702,
                        new Vec3(0, 0, 1), new Vec3(32, 70, -9.27));
                WalloperSignal.CODEC.encode(buffer, frame);
                assertEquals(frame, WalloperSignal.CODEC.decode(buffer));
                assertEquals(0, buffer.readableBytes());
                buffer.clear();
            }
        } finally { buffer.release(); }
    }

    private static AABB point(double x, double y, double z) { return new AABB(x, y, z, x, y, z); }
}
