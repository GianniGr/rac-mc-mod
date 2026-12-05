package com.github.giannigr.racmc.presentation.client.swingshot;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.content.block.RacMcBlockEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotFrame;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTargetBlockEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/** Bridges the native accepted state to the client-only art and audio paths. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class SwingshotPresentationRegistration {
    private SwingshotPresentationRegistration() {}

    @SubscribeEvent public static void item(RegisterClientExtensionsEvent event) {
        SwingshotPresentation.registerItem(event, RacMcItems.SWINGSHOT.get(),
                player -> presentationFrame(SwingshotView.latest(player)));
        SwingshotItemRendering.registerTargetItems(event, RacMcItems.SWINGSHOT_PULL_TARGET.get(),
                RacMcItems.SWINGSHOT_SWING_TARGET.get());
    }

    @SubscribeEvent public static void targets(EntityRenderersEvent.RegisterRenderers event) {
        SwingshotPresentation.registerTargets(event, RacMcBlockEntities.SWINGSHOT_TARGET.get(),
                SwingshotPresentationRegistration::target);
    }

    private static SwingshotPresentation.Target target(SwingshotTargetBlockEntity block) {
        return new SwingshotPresentation.Target(block.kind().classId(), block.anchor());
    }

    /** Called at the accepted tail, after the native view has applied its motion checkpoint. */
    public static void onAcceptedFrame(SwingshotFrame frame) {
        SwingshotPresentation.accept(presentationFrame(frame));
    }

    static SwingshotPresentationFrame presentationFrame(SwingshotFrame frame) {
        if (frame == null) return null;
        var phase = switch (frame.phase()) {
            case FIRE -> SwingshotPresentationFrame.Phase.FIRE;
            case LATCH -> SwingshotPresentationFrame.Phase.LATCH;
            case PULL -> SwingshotPresentationFrame.Phase.PULL;
            case SWING -> SwingshotPresentationFrame.Phase.SWING;
            case RETRACT -> SwingshotPresentationFrame.Phase.RETRACT;
            case RESET -> SwingshotPresentationFrame.Phase.RESET;
        };
        return new SwingshotPresentationFrame(frame.actor(), frame.serial(), frame.phaseTick(), frame.serverTick(),
                phase, frame.hand(), frame.kind() == SwingshotTarget.Kind.SWING,
                frame.origin(), frame.hook(), frame.anchor(), frame.cue());
    }
}
