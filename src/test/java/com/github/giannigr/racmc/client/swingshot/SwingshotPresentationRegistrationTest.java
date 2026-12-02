package com.github.giannigr.racmc.client.swingshot;

import com.github.giannigr.racmc.swingshot.SwingshotFrame;
import com.github.giannigr.racmc.swingshot.SwingshotTarget;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SwingshotPresentationRegistrationTest {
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
