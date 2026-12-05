package com.github.giannigr.racmc.presentation.client.render;

import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1CrankRig;
import com.github.giannigr.racmc.games.rac1.cache.Rac1CacheContent;
import com.github.giannigr.racmc.presentation.client.Rac1ImportedItemPose;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.EntityModelSet;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import com.github.giannigr.racmc.presentation.client.actions.WrenchActionClient;
import com.github.giannigr.racmc.presentation.client.actions.WrenchPlayerPoseHook;
import com.github.giannigr.racmc.presentation.client.actions.WrenchGroundRendering;
import com.github.giannigr.racmc.presentation.client.crank.CrankClient;
import com.github.giannigr.racmc.presentation.client.crank.CrankActorPose;
import com.github.giannigr.racmc.gameplay.actions.WrenchActionPresentation;
import net.minecraft.world.entity.HumanoidArm;
import com.github.giannigr.racmc.gameplay.actions.WrenchActionGeometry;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.level.block.Blocks;

/** One accepted action snapshot drives held and detached imported sequence sampling. */
public final class Rac1WrenchItemRenderer extends BlockEntityWithoutLevelRenderer {
    private static final Rac1ItemTextureLease<ResourceLocation> CRANK_TEXTURES =
            Rac1ImportedItemDrawing.textures("crank_omniwrench_item");
    private final Rac1ItemTextureLease<ResourceLocation> textures =
            Rac1ImportedItemDrawing.textures("omniwrench_item");
    private Object sampledSource;
    private Rac1ImportedItemPose.Sample held;
    private int sampledSequence = -1;
    private float sampledSeconds = -1;

    public Rac1WrenchItemRenderer(BlockEntityRenderDispatcher dispatcher, EntityModelSet models) {
        super(dispatcher, models);
    }

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack poses,
                             MultiBufferSource buffers, int light, int overlay) {
        var actor = WrenchPlayerPoseHook.actor();
        boolean third = context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
        boolean primary = actor != null && (context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)
                == (actor.getMainArm() == HumanoidArm.RIGHT);
        if (third && primary) {
            var crank = WrenchPlayerPoseHook.crankItem();
            if (crank != null && buffers instanceof MultiBufferSource.BufferSource source) {
                var asset = crank.wrench();
                if (asset == null) {
                    renderCrankFallback(context, poses, buffers, light, crank.adjustment());
                    return;
                }
                var mesh = WrenchActionGeometry.mesh(asset, Rac1CrankRig.WRENCH_LATCH, crank.seconds());
                var locations = CRANK_TEXTURES.get(asset, Rac1ImportedItemDrawing.epoch(), asset.textures());
                Rac1ImportedItemDrawing.draw(poses, source, asset, mesh.positions(), mesh.normals(),
                        locations.toArray(ResourceLocation[]::new), context, light, false,
                        frame -> applyItemSocket(frame, context, crank.adjustment()));
                return;
            }
            float partial = WrenchPlayerPoseHook.actorPartialTick();
            var view = WrenchActionClient.presentation(actor, partial);
            if (view.phase() == WrenchActionPresentation.Phase.NORMAL) {
                var item = WrenchPlayerPoseHook.groundItem();
                if (item != null) {
                    drawGrounded(context, poses, buffers, light, WrenchGroundRendering.mesh(actor, partial), item);
                } else {
                    renderSequence(context, poses, buffers, light, 1, 0);
                }
                return;
            }
            if (view.phase() != WrenchActionPresentation.Phase.IDLE) {
                if (view.heldVisible()) {
                    draw(context, poses, buffers, light, view.wrenchSequence(),
                            (float) view.wrenchClipSeconds(), true, (float) view.wrenchBlendWeight(), 1,
                            com.github.giannigr.racmc.presentation.client.actions.WrenchActionRendering
                                    .itemAdjustment(actor, view));
                }
                return;
            }
        }
        if (context.firstPerson() && CrankClient.localOperating()
                && RacMcClient.assets().content().map(Rac1CacheContent::wrench).orElse(null) == null) {
            renderCrankFallback(context, poses, buffers, light, null);
            return;
        }
        renderSequence(context, poses, buffers, light, 1, 0);
    }

    public static void clearCrankTextures() {
        CRANK_TEXTURES.clear();
    }

    private static void renderCrankFallback(ItemDisplayContext context, PoseStack poses,
            MultiBufferSource buffers, int light, Matrix4f adjustment) {
        poses.pushPose();
        try {
            Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
            applyItemSocket(poses, context, adjustment);
            float jaw = CrankActorPose.FALLBACK_JAW;
            fallbackBar(poses, buffers, light, -.16, -.045, -.045, jaw + .08, .09, .09);
            fallbackBar(poses, buffers, light, jaw - .08, -.04, -.16, .08, .08, .32);
            fallbackBar(poses, buffers, light, jaw, -.04, -.16, .14, .08, .065);
            fallbackBar(poses, buffers, light, jaw, -.04, .095, .14, .08, .065);
        } finally {
            poses.popPose();
        }
    }

    private static void fallbackBar(PoseStack poses, MultiBufferSource buffers, int light,
            double x, double y, double z, double width, double height, double depth) {
        poses.pushPose();
        try {
            poses.translate(x, y, z);
            poses.scale((float) width, (float) height, (float) depth);
            Minecraft.getInstance().getBlockRenderer().renderSingleBlock(Blocks.IRON_BLOCK.defaultBlockState(),
                    poses, buffers, light, OverlayTexture.NO_OVERLAY);
        } finally {
            poses.popPose();
        }
    }

    /** Read-only item drawing seam for the one P28 presentation clock after consolidation. */
    public void renderSequence(ItemDisplayContext context, PoseStack poses,
                               MultiBufferSource buffers, int light, int sequence, float seconds) {
        draw(context, poses, buffers, light, sequence, seconds, true, 1, 1);
    }

    /** Draw at an already composed world/socket transform, without vanilla item-cube correction. */
    public void renderDetached(PoseStack poses, MultiBufferSource buffers, int light,
                               int sequence, float seconds) {
        draw(ItemDisplayContext.NONE, poses, buffers, light, sequence, seconds, false, 1, 1);
    }

    public void renderAction(PoseStack poses, MultiBufferSource buffers, int light,
            WrenchActionPresentation view, boolean detached) {
        draw(ItemDisplayContext.NONE, poses, buffers, light, view.wrenchSequence(),
                (float) view.wrenchClipSeconds(), false, (float) view.wrenchBlendWeight(),
                detached && view.wrenchSequence() == 1 ? 6 : 1);
    }

    public void renderGrounded(PoseStack poses, MultiBufferSource buffers, int light,
            Rac1ImportedItemPose.Sample sample) {
        var content = RacMcClient.assets().content().orElse(null);
        if (content == null || content.wrench() == null) {
            textures.clear();
            return;
        }
        submit(content, ItemDisplayContext.NONE, poses, buffers, light, false, null, sample);
    }

    private void drawGrounded(ItemDisplayContext context, PoseStack poses, MultiBufferSource buffers, int light,
            WrenchGroundRendering.Mesh mesh, WrenchPlayerPoseHook.GroundItem item) {
        var content = RacMcClient.assets().content().orElse(null);
        if (content == null || content.wrench() == null) {
            textures.clear();
            return;
        }
        if (!(buffers instanceof MultiBufferSource.BufferSource source)) return;
        poses.pushPose();
        try {
            var sample = placeGroundedThirdPerson(content.wrench(), mesh, poses, context, item).sample();
            if (sample.positions().length == 0) return;
            var asset = content.wrench();
            var locations = textures.get(content, Rac1ImportedItemDrawing.epoch(), asset.textures());
            Rac1MeshRenderer.render(poses, source, asset.mesh(), sample.positions(), sample.normals(),
                    locations.toArray(ResourceLocation[]::new), light);
        } finally {
            poses.popPose();
        }
    }

    /** Final third-person submission transform, including the native item display/cube and wrist. */
    public static GroundedGeometry placeGroundedThirdPerson(Rac1AnimatedAsset asset,
            WrenchGroundRendering.Mesh mesh, PoseStack poses, ItemDisplayContext context,
            WrenchPlayerPoseHook.GroundItem item) {
        Rac1ImportedItemDrawing.restoreSocketOrigin(poses);
        applyItemSocket(poses, context, item.wrist());
        var head = new Matrix4f(poses.last().pose()).invert()
                .transformPosition(item.renderHead(), new Vector3f());
        return fitGrounded(asset, mesh, head, item.weight());
    }

    /** Fit in the unscaled local mesh frame (the draw socket supplies the scale once). */
    public static GroundedGeometry fitGrounded(Rac1AnimatedAsset asset, WrenchGroundRendering.Mesh mesh,
            Vector3f head, float weight) {
        return WrenchGroundMesh.fit(asset, mesh, head, null, weight);
    }

    /** First person adds a camera-facing head direction without changing the imported clip sample. */
    public static GroundedGeometry fitGroundedViewmodel(Rac1AnimatedAsset asset, WrenchGroundRendering.Mesh mesh,
            Vector3f head, Vector3f across, float weight) {
        return WrenchGroundMesh.fit(asset, mesh, head, across, weight);
    }

    public record GroundedGeometry(Rac1ImportedItemPose.Sample sample, Vector3f head) {}

    public static Rac1ImportedItemPose.Sample groundedMesh(Rac1AnimatedAsset asset, WrenchGroundRendering.Mesh mesh) {
        if (mesh.currentWeight() == 1) {
            return Rac1ImportedItemPose.sample(asset, mesh.current().sequence(), (float) mesh.current().seconds());
        }
        var idle = Rac1ImportedItemPose.sample(asset, 1, 0);
        var sample = idle;
        if (mesh.currentWeight() > 0) {
            sample = addPose(idle, sample, Rac1ImportedItemPose.sample(asset, mesh.current().sequence(),
                    (float) mesh.current().seconds()), mesh.currentWeight());
        }
        if (mesh.outgoingWeight() > 0) {
            sample = addPose(idle, sample, Rac1ImportedItemPose.sample(asset, mesh.outgoing().sequence(),
                    (float) mesh.outgoing().seconds()), mesh.outgoingWeight());
        }
        return sample;
    }

    private static Rac1ImportedItemPose.Sample addPose(Rac1ImportedItemPose.Sample base,
            Rac1ImportedItemPose.Sample result, Rac1ImportedItemPose.Sample source, float weight) {
        if (source.positions().length != base.positions().length) return result;
        float[] positions = result.positions().clone();
        float[] normals = result.normals().clone();
        for (int i = 0; i < positions.length; i++) {
            positions[i] += (source.positions()[i] - base.positions()[i]) * weight;
            normals[i] += (source.normals()[i] - base.normals()[i]) * weight;
        }
        return new Rac1ImportedItemPose.Sample(positions, normals);
    }

    private void draw(ItemDisplayContext context, PoseStack poses, MultiBufferSource buffers,
                       int light, int sequence, float seconds, boolean itemCube,
                       float blend, int fromSequence) {
        draw(context, poses, buffers, light, sequence, seconds, itemCube, blend, fromSequence, null);
    }

    private void draw(ItemDisplayContext context, PoseStack poses, MultiBufferSource buffers,
                       int light, int sequence, float seconds, boolean itemCube,
                       float blend, int fromSequence, org.joml.Matrix4f adjustment) {
        var content = RacMcClient.assets().content().orElse(null);
        var asset = content == null ? null : content.wrench();
        if (asset == null) {
            textures.clear();
            sampledSource = null;
            held = null;
            return;
        }
        if (sampledSource != asset || sampledSequence != sequence || sampledSeconds != seconds) {
            var sampled = WrenchActionGeometry.mesh(asset, sequence, seconds);
            held = new Rac1ImportedItemPose.Sample(sampled.positions(), sampled.normals());
            sampledSource = asset;
            sampledSequence = sequence;
            sampledSeconds = seconds;
        }
        var sample = held;
        if (blend < 1 && fromSequence != sequence) {
            var from = Rac1ImportedItemPose.sample(asset, fromSequence, 0);
            if (from.positions().length == held.positions().length) {
                float[] positions = held.positions().clone();
                float[] normals = held.normals().clone();
                for (int i = 0; i < positions.length; i++) {
                    positions[i] = from.positions()[i] * (1 - blend) + positions[i] * blend;
                    normals[i] = from.normals()[i] * (1 - blend) + normals[i] * blend;
                }
                sample = new Rac1ImportedItemPose.Sample(positions, normals);
            }
        }
        submit(content, context, poses, buffers, light, itemCube, adjustment, sample);
    }

    private void submit(Rac1CacheContent content, ItemDisplayContext context,
            PoseStack poses, MultiBufferSource buffers, int light, boolean itemCube,
            org.joml.Matrix4f adjustment, Rac1ImportedItemPose.Sample sample) {
        if (sample.positions().length == 0 || !(buffers instanceof MultiBufferSource.BufferSource source)) return;
        var asset = content.wrench();
        var locations = textures.get(content, Rac1ImportedItemDrawing.epoch(), asset.textures());
        if (itemCube) {
            Rac1ImportedItemDrawing.draw(poses, source, asset, sample.positions(), sample.normals(),
                    locations.toArray(ResourceLocation[]::new), context, light, true,
                    frame -> applyItemSocket(frame, context, adjustment));
        } else {
            poses.pushPose();
            try {
                // Both managed held viewmodel and the detached proxy receive this after
                // composing the same unscaled grip/release/catch socket.
                scaleSteveMesh(poses);
                Rac1MeshRenderer.render(poses, source, asset.mesh(), sample.positions(), sample.normals(),
                        locations.toArray(ResourceLocation[]::new), light);
            } finally {
                poses.popPose();
            }
        }
    }

    static void applyItemSocket(PoseStack frame, ItemDisplayContext context, org.joml.Matrix4f adjustment) {
        if (adjustment != null) frame.mulPose(adjustment);
        switch (context) {
            case FIRST_PERSON_LEFT_HAND, FIRST_PERSON_RIGHT_HAND,
                    THIRD_PERSON_LEFT_HAND, THIRD_PERSON_RIGHT_HAND -> scaleSteveMesh(frame);
            default -> { } // Inventory, ground, fixed, head and other displays keep the source scale.
        }
    }

    static void scaleSteveMesh(PoseStack poses) {
        float scale = WrenchActionGeometry.STEVE_MESH_SCALE;
        poses.scale(scale, scale, scale);
    }
}
