package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanLevel;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.jetbrains.annotations.Nullable;

/** Identifies the existing return tile in both the native plaza and the imported city. */
final class KerwanReturnAppearance {
    private static final Component LABEL = Component.translatable("world.racmc.kerwan.return_pad");
    private static final Vec3 ANCHOR = KerwanLevel.DEPARTURE.add(0, 0.875, 0);
    private static final float TEXT_SCALE = 0.01875f;

    private KerwanReturnAppearance() {}

    static void draw(RenderLevelStageEvent event) {
        var client = Minecraft.getInstance();
        var level = client.level;
        if (level == null || event.getLevelRenderer() != client.levelRenderer) return;

        var eye = event.getCamera().getPosition();
        var anchor = anchor(level.dimension(), eye, level::hasChunkAt, level::getBlockState);
        if (anchor == null) return;

        var font = client.font;
        var buffers = client.renderBuffers().bufferSource();
        var poses = event.getPoseStack();
        poses.pushPose();
        try {
            poses.translate(anchor.x - eye.x, anchor.y - eye.y, anchor.z - eye.z);
            poses.mulPose(event.getCamera().rotation());
            poses.scale(TEXT_SCALE, -TEXT_SCALE, TEXT_SCALE);
            float left = -font.width(LABEL) / 2f;
            float top = -font.lineHeight / 2f;
            font.drawInBatch(LABEL, left, top, 0xff181c22, false, poses.last().pose(),
                    buffers, Font.DisplayMode.NORMAL, 0xff181c22, LightTexture.FULL_BRIGHT);
            // Font draws the backing quad in front of its glyphs. Place the visible text above that quad.
            poses.translate(0, 0, 0.1);
            font.drawInBatch(LABEL, left, top, 0xffffe29a, false, poses.last().pose(),
                    buffers, Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
            buffers.endLastBatch();
        } finally {
            poses.popPose();
        }
    }

    // Sample the live block each frame, including before the retail scene uploads and after a reload.
    static @Nullable Vec3 anchor(ResourceKey<Level> dimension, Vec3 eye, Predicate<BlockPos> isLoaded,
                                 Function<BlockPos, BlockState> blockState) {
        var floor = KerwanLevel.DEPARTURE_FLOOR;
        if (!KerwanLevel.LEVEL.equals(dimension) || eye.distanceToSqr(ANCHOR) > 16 * 16
                || !isLoaded.test(floor) || !KerwanLevel.isDeparture(floor, blockState.apply(floor))) {
            return null;
        }
        return ANCHOR;
    }
}
