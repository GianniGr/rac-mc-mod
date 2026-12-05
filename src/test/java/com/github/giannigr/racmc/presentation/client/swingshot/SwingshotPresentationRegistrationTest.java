package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.gameplay.swingshot.SwingshotFrame;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import static org.junit.jupiter.api.Assertions.*;

class SwingshotPresentationRegistrationTest {
    @Test void nativeReceiverTailIsReachableOnlyAfterStoringAnAcceptedFrame() throws Exception {
        var view = new ClassNode();
        try (var bytes = SwingshotView.class.getResourceAsStream("SwingshotView.class")) {
            assertNotNull(bytes);
            new ClassReader(bytes).accept(view, 0);
        }
        var accept = view.methods.stream().filter(method -> method.name.equals("accept")
                && method.desc.equals("(Lcom/github/giannigr/racmc/gameplay/swingshot/SwingshotFrame;)V"))
                .findFirst().orElseThrow();
        var code = accept.instructions;
        int store = -1;
        int tail = -1;
        int rejectedReturns = 0;
        for (int i = 0; i < code.size(); i++) {
            var instruction = code.get(i);
            if (instruction instanceof MethodInsnNode call && call.owner.equals("java/util/Map")
                    && call.name.equals("put")) {
                assertEquals(-1, store, "There must be exactly one acceptance store");
                store = i;
            }
            if (instruction.getOpcode() == Opcodes.RETURN) {
                if (store < 0) rejectedReturns++;
                tail = i;
            }
        }
        assertTrue(store >= 0 && tail > store && rejectedReturns > 0);
        for (int i = 0; i < store; i++) {
            if (code.get(i) instanceof JumpInsnNode jump) {
                assertTrue(code.indexOf(jump.label) <= store, "A rejected frame must not jump to the accepted tail");
            }
        }
    }

    @Test void nativeFramePreservesEndpointHandAndCueWithoutMotionState() {
        var actor = new UUID(0, 7);
        var origin = new Vec3(0, 1, 0);
        var hook = new Vec3(4, 4, 6);
        var anchor = new Vec3(4, 6, 8);
        var dimension = ResourceLocation.withDefaultNamespace("overworld");
        var incoming = new SwingshotFrame(actor, 7, dimension, 12, 14, 15, InteractionHand.OFF_HAND,
                SwingshotFrame.Phase.FIRE, SwingshotTarget.Kind.SWING, true, origin, hook, anchor,
                false, false, Vec3.ZERO, Vec3.ZERO, false);
        var result = SwingshotPresentationRegistration.presentationFrame(incoming);
        assertEquals(actor, result.actor());
        assertEquals(12, result.serial());
        assertEquals(14, result.phaseTick());
        assertEquals(15, result.serverTick());
        assertEquals(InteractionHand.OFF_HAND, result.hand());
        assertEquals(SwingshotPresentationFrame.Phase.FIRE, result.phase());
        assertTrue(result.swing());
        assertSame(origin, result.origin());
        assertSame(hook, result.hook());
        assertSame(anchor, result.anchor());
        assertTrue(result.cue());

        var retract = new SwingshotFrame(actor, 7, dimension, 12, 18, 19, InteractionHand.OFF_HAND,
                SwingshotFrame.Phase.RETRACT, SwingshotTarget.Kind.SWING, false, origin, hook, anchor,
                false, true, Vec3.ZERO, Vec3.ZERO, false);
        var returning = SwingshotPresentationRegistration.presentationFrame(retract);
        assertEquals(SwingshotPresentationFrame.Phase.RETRACT, returning.phase());
        assertFalse(returning.cue());
        var reset = new SwingshotFrame(actor, 7, dimension, 12, 20, 20, InteractionHand.OFF_HAND,
                SwingshotFrame.Phase.RESET, SwingshotTarget.Kind.SWING, false, origin, hook, anchor,
                false, false, Vec3.ZERO, Vec3.ZERO, false);
        var retired = SwingshotPresentationRegistration.presentationFrame(reset);
        assertEquals(SwingshotPresentationFrame.Phase.RESET, retired.phase());
        assertFalse(retired.cue());
        assertNull(SwingshotPresentationRegistration.presentationFrame(null));
    }
}
