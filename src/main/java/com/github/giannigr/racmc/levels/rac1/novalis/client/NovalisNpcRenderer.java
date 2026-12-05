package com.github.giannigr.racmc.levels.rac1.novalis.client;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.RacMcMod;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimationEvaluator;
import com.github.giannigr.racmc.games.rac1.asset.novalis.NovalisNpcArt;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.presentation.client.render.Rac1ItemTextureLease;
import com.github.giannigr.racmc.presentation.client.render.Rac1MeshRenderer;
import com.github.giannigr.racmc.presentation.client.render.Rac1VendorDrawing;
import com.github.giannigr.racmc.presentation.client.shifty.ShiftyMediaSlot;
import com.github.giannigr.racmc.presentation.client.shop.Rac1ShopObserverClient;
import com.github.giannigr.racmc.presentation.client.shop.Rac1ShopPreviewScreen;
import com.github.giannigr.racmc.content.item.RacMcEntities;
import com.github.giannigr.racmc.content.item.RacMcItems;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpc;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisNpcSite;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class NovalisNpcRenderer extends EntityRenderer<NovalisNpc> {
    private static final ResourceLocation FALLBACK =
            ResourceLocation.withDefaultNamespace("textures/entity/villager/villager.png");
    private static final float SCALE = (float) NovalisLevel.BLOCKS_PER_SOURCE_UNIT;
    private static final Map<NovalisNpcSite, Rac1ItemTextureLease<ResourceLocation>> TEXTURES = Map.of(
            NovalisNpcSite.PLUMBER, Rac1ImportedItemDrawing.textures("novalis_plumber"),
            NovalisNpcSite.CHAIRMAN, Rac1ImportedItemDrawing.textures("novalis_chairman"));
    private static final ShiftyMediaSlot<Map<NovalisNpcSite, NovalisNpcArt>, Map<NovalisNpcSite, NovalisNpcArt>> ART =
            new ShiftyMediaSlot<>(Executors.newSingleThreadExecutor(action -> {
                var thread = new Thread(action, "racmc-novalis-npcs");
                thread.setDaemon(true);
                return thread;
            }), NovalisNpcRenderer::read, art -> art, ignored -> TEXTURES.values().forEach(Rac1ItemTextureLease::clear),
                    failure -> RacMcMod.LOGGER.warn("Original Novalis NPC media unavailable", failure));

    private final VillagerModel<NovalisNpc> fallback;
    private float[] positions = new float[0], normals = new float[0];

    private NovalisNpcRenderer(EntityRendererProvider.Context context) {
        super(context);
        fallback = new VillagerModel<>(context.bakeLayer(ModelLayers.VILLAGER));
        fallback.hatVisible(false);
    }

    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(RacMcEntities.NOVALIS_NPC.get(), NovalisNpcRenderer::new);
    }

    @SubscribeEvent public static void registerEggColors(RegisterColorHandlersEvent.Item event) {
        event.register((stack, index) -> index == 0 ? 0xFF365978 : 0xFFE5934B,
                RacMcItems.PLUMBER_SPAWN_EGG.get());
        event.register((stack, index) -> index == 0 ? 0xFF56643D : 0xFFE5BA98,
                RacMcItems.CHAIRMAN_SPAWN_EGG.get());
    }

    @Override public void render(NovalisNpc npc, float yaw, float partialTick, PoseStack poses,
                                 MultiBufferSource buffers, int light) {
        if (npc.isInvisible() || Rac1ShopPreviewScreen.suppressesWorld(npc)) return;
        poses.pushPose();
        try {
            if (npc.site() == NovalisNpcSite.GADGETRON) drawVendor(npc, partialTick, poses, buffers, light);
            else drawResident(npc, partialTick, poses, buffers, light);
        } finally {
            poses.popPose();
        }
        super.render(npc, yaw, partialTick, poses, buffers, light);
    }

    private static void drawVendor(NovalisNpc npc, float partialTick, PoseStack poses,
                                   MultiBufferSource buffers, int light) {
        var mc = Minecraft.getInstance();
        var content = RacMcClient.assets().content().orElse(null);
        if (content == null || content.vendor() == null) {
            poses.translate(-.5, 0, -.5);
            mc.getBlockRenderer().renderSingleBlock(Blocks.IRON_BLOCK.defaultBlockState(), poses, buffers,
                    light, OverlayTexture.NO_OVERLAY);
            return;
        }
        var current = Rac1ShopObserverClient.pose(npc, content.vendor(), partialTick);
        poses.mulPose(Axis.YP.rotationDegrees(-90 - npc.getYRot()));
        if (current != null) poses.mulPose(Axis.YP.rotation(current.yaw()));
        float seconds = (float) (((npc.level().getGameTime() + (double) partialTick) / 20) % (2 * Math.PI / .6));
        Rac1VendorDrawing.drawPlaced(content, poses, buffers, light, SCALE,
                current == null ? npc.vendorLogoGrowth(partialTick) : 0,
                seconds, current == null ? null : current.mesh());
    }

    private void drawResident(NovalisNpc npc, float partialTick, PoseStack poses, MultiBufferSource buffers, int light) {
        var selection = selection();
        var all = ART.update(selection, true);
        if (all == null) {
            poses.mulPose(Axis.YP.rotationDegrees(180 - npc.getYRot()));
            poses.scale(-1, -1, 1);
            poses.translate(0, -1.501, 0);
            fallback.setupAnim(npc, 0, 0, 0, 0, 0);
            fallback.renderToBuffer(poses, buffers.getBuffer(fallback.renderType(FALLBACK)),
                    light, OverlayTexture.NO_OVERLAY);
            return;
        }
        var art = all.get(npc.site());
        var mesh = art.actor().mesh();
        if (positions.length != mesh.positions().length) {
            positions = new float[mesh.positions().length];
            normals = new float[positions.length];
        }
        var idle = art.idle();
        double duration = idle.times()[idle.keyCount() - 1];
        float time = idle.loop() && duration > 0
                ? (float) (((npc.level().getGameTime() + (double) partialTick) / 20) % duration) : 0;
        Rac1AnimationEvaluator.pose(mesh, Rac1AnimationEvaluator.evaluate(art.actor().skeleton(), idle, time, 1),
                positions, normals);
        poses.mulPose(Axis.YP.rotationDegrees(-90 - npc.getYRot()));
        poses.scale(SCALE, SCALE, SCALE);
        var textures = TEXTURES.get(npc.site()).get(art, selection.resourceGeneration(), art.actor().textures());
        Rac1MeshRenderer.render(poses, buffers, mesh, positions, normals, textures.toArray(ResourceLocation[]::new),
                light, false);
    }

    private static ShiftyMediaSlot.Selection selection() {
        var media = RacMcClient.media();
        var content = RacMcClient.assets().isReady() ? RacMcClient.assets().content().orElse(null) : null;
        var path = media.configuredPath().orElse(null);
        return media.isReady() && !media.isChecking() && path != null && content != null
                ? new ShiftyMediaSlot.Selection(path, content.discKey(), media.generation(),
                        Rac1ImportedItemDrawing.epoch()) : null;
    }

    private static Map<NovalisNpcSite, NovalisNpcArt> read(ShiftyMediaSlot.Selection selection) {
        try (var lease = RacMcClient.media().lease(selection.path(), selection.discKey())) {
            if (lease.generation() != selection.mediaGeneration()) throw new IllegalStateException("Stale actor media");
            return NovalisNpcArt.read(lease);
        } catch (Exception failure) {
            throw new CompletionException(failure);
        }
    }

    @Override protected boolean shouldShowName(NovalisNpc npc) {
        return npc.hasCustomName() && super.shouldShowName(npc);
    }

    @Override public ResourceLocation getTextureLocation(NovalisNpc npc) { return FALLBACK; }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
    public static final class Lifecycle {
        @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
            ART.update(selection(), false);
        }
        @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
            ART.update(null, false);
        }
    }
}
