package com.github.giannigr.racmc.gameplay.actions;

import static org.junit.jupiter.api.Assertions.*;

import io.netty.buffer.Unpooled;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class WrenchGroundTest {
    @Test void activeWindowsAreInclusiveAndEarlyChainPrecedesTheLastBContacts() {
        int[][] active = {{7, 19}, {9, 19}, {27, 35}};
        for (var swing : WrenchGroundSwing.values()) {
            int[] range = active[swing.ordinal()];
            for (int age = 0; age <= swing.recoveryEnd(); age++) {
                assertEquals(age >= range[0] && age <= range[1], swing.active(age), swing + " " + age);
            }
        }
        assertFalse(WrenchGroundSwing.A.canChain(24, 0));
        assertTrue(WrenchGroundSwing.A.canChain(25, 13));
        assertFalse(WrenchGroundSwing.A.canChain(25, 14));
        assertFalse(WrenchGroundSwing.B.canChain(16, 0));
        assertTrue(WrenchGroundSwing.B.active(17));
        assertTrue(WrenchGroundSwing.B.canChain(17, 9));
        assertFalse(WrenchGroundSwing.B.canChain(17, 10));
        assertFalse(WrenchGroundSwing.B.canChain(17, -1));
        assertFalse(WrenchGroundSwing.C.canChain(45, 0));
        assertFalse(WrenchGroundSwing.A.canChain(36, 0));
    }

    @Test void ordinaryBlocksKeepMiningAndLegacyActionsKeepTheirPrecedence() {
        for (var target : WrenchActionInput.Target.values()) {
            assertEquals(target == WrenchActionInput.Target.BLOCK || target == WrenchActionInput.Target.UTILITY_ENTITY
                            ? WrenchActionInput.Route.NATIVE : WrenchActionInput.Route.GROUND,
                    WrenchActionInput.route(false, true, true, false, 0, false, 0, target));
            assertEquals(WrenchActionInput.Route.THROW,
                    WrenchActionInput.route(true, true, true, true, 0, false, 0, target));
            assertEquals(WrenchActionInput.Route.SLAM,
                    WrenchActionInput.route(true, true, false, false, 4, true, .57, target));
            assertEquals(WrenchActionInput.Route.NATIVE,
                    WrenchActionInput.route(false, true, false, false, 4, true, .57, target));
            assertEquals(WrenchActionInput.Route.NATIVE,
                    WrenchActionInput.route(false, false, true, false, 0, false, 0, target));
        }
    }

    @Test void groundWireCarriesJustAPressAndBoundedRecoveryState() {
        var press = new WrenchGroundNetwork.Press(23);
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            WrenchGroundNetwork.Press.CODEC.encode(buffer, press);
            assertEquals(Long.BYTES, buffer.readableBytes());
            assertEquals(press, WrenchGroundNetwork.Press.CODEC.decode(buffer));
            var state = state(100, 1, WrenchGroundSwing.B, 2, 24);
            WrenchGroundNetwork.Snapshot.CODEC.encode(buffer, state);
            assertEquals(state, WrenchGroundNetwork.Snapshot.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
        assertThrows(IllegalArgumentException.class, () -> state(100, 1, WrenchGroundSwing.A, 36, 0));
        assertThrows(IllegalArgumentException.class, () -> state(100, 1, WrenchGroundSwing.B, 1, 23));
        assertThrows(IllegalArgumentException.class, () -> state(100, 1, null, 1, 0));
    }

    @Test void staleDuplicateAndReverseSnapshotsCannotRestartAnAction() {
        var a = state(20, 1, WrenchGroundSwing.A, 24, 0);
        var b = state(21, 1, WrenchGroundSwing.B, 2, 24);
        var end = state(22, 1, null, 0, 0);
        assertTrue(b.supersedes(a));
        assertFalse(a.supersedes(b));
        assertFalse(b.supersedes(b));
        assertFalse(state(22, 1, WrenchGroundSwing.A, 27, 0).supersedes(b));
        assertTrue(end.supersedes(b));
        assertFalse(state(23, 1, WrenchGroundSwing.B, 5, 24).supersedes(end));
        assertTrue(state(23, 2, WrenchGroundSwing.A, 0, 0).supersedes(end));
        assertTrue(state(27, 1, WrenchGroundSwing.C, 0, 16).supersedes(a)); // Lost B packets.
    }

    private static WrenchGroundNetwork.Snapshot state(long tick, long action, WrenchGroundSwing swing,
            int age, int outgoingAge) {
        return new WrenchGroundNetwork.Snapshot(ResourceLocation.withDefaultNamespace("overworld"),
                new UUID(0, 1), 42, tick, action, swing, age, outgoingAge, -179, 179, true);
    }
}
