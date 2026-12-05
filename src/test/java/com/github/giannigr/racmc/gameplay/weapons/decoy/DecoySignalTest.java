package com.github.giannigr.racmc.gameplay.weapons.decoy;

import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class DecoySignalTest {
    @Test void acceptedReleaseAndBurstCarryTheActorVariant() {
        var world = ResourceLocation.withDefaultNamespace("overworld");
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            for (var kind : new DecoySignal.Kind[]{DecoySignal.Kind.RELEASE, DecoySignal.Kind.BURST}) {
                for (boolean gold : new boolean[]{false, true}) {
                    var signal = new DecoySignal(kind, world, new Vec3(1, 2, 3), gold);
                    DecoySignal.CODEC.encode(buffer, signal);
                    assertEquals(signal, DecoySignal.CODEC.decode(buffer));
                    assertFalse(buffer.isReadable());
                    buffer.clear();
                }
            }
        } finally {
            buffer.release();
        }
    }
}
