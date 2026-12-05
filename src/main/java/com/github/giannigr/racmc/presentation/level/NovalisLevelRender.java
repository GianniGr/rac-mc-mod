package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.gameplay.collision.rac1.NovalisCaveWall;

import com.github.giannigr.racmc.games.rac1.asset.level.NovalisCrankArt;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Alpha;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Material;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.TextureKey;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelFog;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelVisibility;
import com.github.giannigr.racmc.presentation.level.NovalisLevelScene.Page;
import com.github.giannigr.racmc.presentation.level.NovalisLevelScene.Part;
import com.github.giannigr.racmc.presentation.level.NovalisLevelScene.Span;
import com.github.giannigr.racmc.presentation.level.NovalisLevelScene.Texture;
import com.github.giannigr.racmc.gameplay.hoverboard.Rac1Hoverboard;
import com.github.giannigr.racmc.games.rac1.audio.NovalisCrankAudio;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTargets;
import com.github.giannigr.racmc.gameplay.water.AuthoredWater;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisChairmanBridge;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import com.github.giannigr.racmc.presentation.client.swingshot.SwingshotTargetGlint;
import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4dc;
import org.joml.Matrix4f;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryUtil;

/** Render-thread owner of one visit. Upload and drawing never access disc data. */
final class NovalisLevelRender implements AutoCloseable {
    private static final int UPLOAD_BYTES = 6 * 1024 * 1024;
    private static final int UPLOADS_PER_FRAME = 12;
    private static final Matrix4f IDENTITY = new Matrix4f();
    private static final Comparator<SpanDraw> BLEND_ORDER =
            Comparator.comparingDouble((SpanDraw draw) -> draw.depth).reversed()
                    .thenComparingInt(draw -> draw.span.part().ordinal());
    private final Matrix4dc worldToSource;
    private final Vec3 origin;
    private final double blocksPerUnit;
    private final Rac1LevelVisibility visibility;
    private final Rac1LevelFog fog;
    private final AABB originalPadBounds;
    private final NovalisLevelWaterRender water;
    private final NovalisLevelLiquidGridRender liquidGrid;
    private final double sourceFramesPerTick;
    private final List<Part> parts;
    private final int caveWallPart;
    private final boolean[] visible;
    private final Map<Integer, SwingshotTargetGlint.Anchor> swingGlints;
    private final Map<Integer, AuthoredSwingTargetPose> swingTargets = new HashMap<>();
    private final NovalisDryMotionDraw dryMotion;
    private final NovalisPlatformRenderPose platforms;
    private final NovalisCrankRenderPose cranks;
    private final NovalisCrankRenderPose.Draw[] rigidDraws;
    private final Map<Integer, ChairmanBridgeRenderPose.Binding> bridgeParts;
    private final NovalisCrankArt crankArt;
    private final NovalisCrankAudio crankAudio;
    private final Rac1LevelPresentation.Hooks hooks;
    private final ArrayDeque<Page> pendingPages;
    private final ArrayDeque<Texture> pendingTextures;
    private final Map<TextureKey, NovalisLevelTexture> textures = new HashMap<>();
    private final List<GpuPage> pages = new ArrayList<>();
    private final List<SpanDraw> movingOpaque = new ArrayList<>();
    private final List<SpanDraw> blended = new ArrayList<>();
    private final List<SpanDraw> visibleBlended = new ArrayList<>();
    private ByteBuffer staging;
    private PointerBuffer offsets;
    private IntBuffer count;
    private long waterStarted = Long.MIN_VALUE;

    NovalisLevelRender(NovalisLevelScene scene, Rac1LevelPresentation.Hooks hooks) {
        worldToSource = scene.worldToSource();
        origin = scene.origin();
        blocksPerUnit = scene.blocksPerUnit();
        visibility = scene.visibility();
        fog = scene.fog();
        originalPadBounds = scene.originalPadBounds();
        caveWallPart = scene.caveWallPart();
        water = new NovalisLevelWaterRender(scene.waterSurfaces());
        liquidGrid = scene.liquidGrids().isEmpty() ? null
                : new NovalisLevelLiquidGridRender(scene.liquidGrids(), worldToSource, origin, blocksPerUnit);
        sourceFramesPerTick = scene.sourceFramesPerTick();
        parts = scene.parts();
        visible = new boolean[parts.size()];
        swingGlints = scene.swingGlints();
        scene.swingTargets().forEach((ordinal, binding) -> swingTargets.put(ordinal, new AuthoredSwingTargetPose(binding)));
        dryMotion = new NovalisDryMotionDraw(parts.size(), scene.dryMotion(), blocksPerUnit);
        platforms = new NovalisPlatformRenderPose(parts.size(), scene.movingAnchors());
        cranks = new NovalisCrankRenderPose(scene.staticCranks(), scene.crankParts(), origin);
        rigidDraws = new NovalisCrankRenderPose.Draw[parts.size()];
        bridgeParts = scene.bridgeParts();
        crankArt = scene.crankArt();
        crankAudio = scene.crankAudio();
        this.hooks = hooks;
        pendingPages = new ArrayDeque<>(scene.pages());
        pendingTextures = new ArrayDeque<>(scene.textures());
    }

    boolean ready() {
        return pendingTextures.isEmpty() && pendingPages.isEmpty();
    }

    AABB originalPadBounds() {
        return originalPadBounds;
    }

    Set<Integer> originalMovingPlacements() {
        return platforms.originalPlacements();
    }

    NovalisCrankArt crankArt() { return crankArt; }

    boolean hasAcceptedRigidPart(int placement) { return cranks.hasAcceptedRigidPart(placement); }

    NovalisCrankAudio crankAudio() { return crankAudio; }

    void upload() {
        if (ready()) {
            return;
        }
        int activeTexture = GlStateManager._getActiveTexture();
        int budget = UPLOAD_BYTES;
        int uploads = 0;
        try {
            while (!pendingTextures.isEmpty() && uploads < UPLOADS_PER_FRAME) {
                Texture texture = pendingTextures.peekFirst();
                if (texture.bytes() > budget) {
                    return;
                }
                textures.put(texture.key(), new NovalisLevelTexture(texture.chain()));
                pendingTextures.removeFirst();
                budget -= texture.bytes();
                uploads++;
            }
            while (!pendingPages.isEmpty() && uploads < UPLOADS_PER_FRAME) {
                Page page = pendingPages.peekFirst();
                if (page.bytes() > budget) {
                    return;
                }
                if (staging == null) {
                    staging = MemoryUtil.memAlloc(NovalisLevelScene.PAGE_BYTES);
                }
                staging.clear().put(page.vertices()).put(page.indices()).flip();
                var vertexBytes = staging.slice(0, page.vertices().length);
                var indexBytes = staging.slice(page.vertices().length, page.indices().length);
                var resident = new GpuPage(page.material(), page.spans(), new NovalisLevelGpuPage(vertexBytes, indexBytes));
                pages.add(resident);
                if (resident.material().alpha() == Alpha.BLEND) {
                    resident.spans().forEach(span -> blended.add(new SpanDraw(resident, span)));
                } else {
                    for (Span span : resident.spans()) {
                        if (platforms.moves(span.part()) || cranks.moves(span.part())
                                || bridgeParts.containsKey(span.part().ordinal())
                                || swingTargets.containsKey(span.part().ordinal())) {
                            movingOpaque.add(new SpanDraw(resident, span));
                        }
                    }
                }
                pendingPages.removeFirst();
                budget -= page.bytes();
                uploads++;
            }
            if (ready()) {
                MemoryUtil.memFree(staging);
                staging = null;
                offsets = MemoryUtil.memAllocPointer(parts.size());
                count = MemoryUtil.memAllocInt(parts.size());
            }
        } finally {
            RenderSystem.activeTexture(activeTexture);
        }
    }

    boolean draw(RenderLevelStageEvent event, ShaderInstance shader, boolean alphaPass) {
        var client = Minecraft.getInstance();
        Vec3 eye = event.getCamera().getPosition();
        var modelView = event.getModelViewMatrix();
        var projection = event.getProjectionMatrix();
        var view = NovalisLevelView.from(eye, client.options.getEffectiveRenderDistance(),
                worldToSource, visibility, modelView, projection);
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        long worldTick = client.level.getGameTime();
        var player = client.player;
        Vec3 playerPosition = player != null && player.level() == client.level && player.isAlive() && !player.isSpectator()
                ? player.position() : null;
        double displacement = playerPosition == null ? 0 : playerPosition.distanceToSqr(player.xo, player.yo, player.zo);
        dryMotion.sample(worldTick + (double) partial, playerPosition == null ? null : player, playerPosition, displacement);
        if (!platforms.originalPlacements().isEmpty()) {
            platforms.sample(hooks.trackedPoses(client.level, partial),
                    placement -> hooks.requiresTrackedPose(client.level, placement));
        }
        var authoredTargets = SwingshotTargets.authoredIn(client.level);
        boolean hideCaveWall = caveWallPart >= 0 && NovalisCaveWall.opened(client.level);
        var bridge = NovalisChairmanBridge.frame(client.level);
        for (Part part : parts) {
            var target = part.versaTarget();
            if (target != null && (!authoredTargets.contains(target) || !client.level.hasChunkAt(target.identity().pos()))) {
                visible[part.ordinal()] = false;
                continue;
            }
            Part tracked;
            var bridgePart = bridgeParts.get(part.ordinal());
            var swing = target == null ? null : swingTargets.get(part.ordinal());
            if (swing != null) {
                var draw = swing.sample(part, playerPosition, worldToSource, origin, worldTick, partial);
                rigidDraws[part.ordinal()] = draw;
                tracked = draw.part();
            } else if (bridgePart != null) {
                // The flat import pose would show a crossing before there is an accepted collider.
                var draw = bridgePart.draw(part, bridge, origin);
                rigidDraws[part.ordinal()] = draw;
                tracked = draw == null ? null : draw.part();
            } else if (cranks.moves(part)) {
                var draw = cranks.sample(part, client.level, partial, hooks);
                rigidDraws[part.ordinal()] = draw;
                tracked = draw == null ? null : draw.part();
            } else {
                rigidDraws[part.ordinal()] = null;
                tracked = cranks.hiddenStatic(part, client.level) ? null : platforms.atTrackedPose(part);
            }
            visible[part.ordinal()] = tracked != null && view.sees(tracked)
                    && !(hideCaveWall && part.ordinal() == caveWallPart);
        }
        shader.setDefaultUniforms(VertexFormat.Mode.TRIANGLES, modelView, projection, client.getWindow());
        Vec3 sceneOffset = origin.subtract(eye);
        setSceneOffset(shader, sceneOffset);
        shader.safeGetUniform("SceneTransform").set(IDENTITY);
        shader.safeGetUniform("SourceUnitsPerBlock").set((float) (1 / blocksPerUnit));
        boolean submerged = AuthoredWater.contains(client.level, event.getCamera().getEntity(), eye);
        shader.safeGetUniform("LevelFogDistance").set(submerged ? 0 : fog.near(),
                submerged ? (float) (18 / blocksPerUnit) : fog.far());
        shader.safeGetUniform("LevelFogIntensity").set(submerged ? 0 : fog.nearIntensity() / 255,
                submerged ? 1 : fog.farIntensity() / 255);
        int rgb = submerged ? client.level.getBiome(BlockPos.containing(eye)).value().getWaterFogColor() : fog.rgb();
        shader.safeGetUniform("LevelFogColor").set((rgb >>> 16 & 255) / 255f, (rgb >>> 8 & 255) / 255f, (rgb & 255) / 255f);
        int departureTiles = 0;
        var departure = hooks.departureMarker();
        if (departure != null && departure.appliesInPass(alphaPass)) {
            var firstTile = departure.firstTile();
            shader.safeGetUniform("DepartureSurface").set((float) (firstTile.getX() - origin.x),
                    (float) (firstTile.getY() + 1 - origin.y), (float) (firstTile.getZ() - origin.z));
            departureTiles = departure.presentTiles(client.level::hasChunkAt,
                    pos -> client.level.getBlockState(pos).is(Blocks.CHISELED_STONE_BRICKS));
        }

        int activeTexture = GlStateManager._getActiveTexture();
        RenderSystem.disableCull();
        boolean levelDrawn;
        try {
            if (alphaPass) {
                RenderSystem.enableBlend();
                // Accumulate alpha in Fabulous's current particles target as well as color.
                RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA,
                        GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE,
                        GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
                RenderSystem.depthMask(false);
                drawBlended(shader, view, departureTiles, sceneOffset);
                setSceneOffset(shader, sceneOffset); // water shares the program but uses the stationary origin
                shader.safeGetUniform("SceneTransform").set(IDENTITY);
                long tick = client.level.getGameTime();
                if (waterStarted == Long.MIN_VALUE) {
                    waterStarted = tick;
                }
                double elapsed = Math.max(0, tick - waterStarted)
                        + event.getPartialTick().getGameTimeDeltaPartialTick(false);
                var renderer = event.getLevelRenderer();
                boolean separateTargets = Minecraft.useShaderTransparency();
                water.draw(view, sceneOffset.scale(-1), elapsed * sourceFramesPerTick,
                        separateTargets ? renderer.getTranslucentTarget() : null,
                        separateTargets ? renderer.getParticlesTarget() : null,
                        (material, opacity) -> apply(shader, material, opacity, 0));
                return false;
            }
            levelDrawn = drawOpaque(shader, departureTiles, sceneOffset);
        } finally {
            shader.clear();
            NovalisLevelGpuPage.unbind();
            RenderSystem.activeTexture(activeTexture);
            RenderSystem.enableCull();
            if (alphaPass) {
                RenderSystem.depthMask(true);
                RenderSystem.disableBlend();
                RenderSystem.defaultBlendFunc();
            }
        }
        if (liquidGrid != null) {
            boolean hoverboard = player != null && player.level() == client.level && player.isAlive()
                    && !player.isSpectator() && player.getVehicle() instanceof Rac1Hoverboard ride && !ride.isRemoved();
            liquidGrid.draw(event, shader, view, client.level.getGameTime(), partial, sourceFramesPerTick, hoverboard);
        }
        // A visible grid alone does not publish terrain coverage or unhide original scenery.
        return levelDrawn;
    }

    void drawSwingGlints(RenderLevelStageEvent event, Minecraft client) {
        if (swingGlints.isEmpty()) return;
        var material = SwingshotTargetGlint.material();
        if (material == null) return;
        var camera = event.getCamera();
        var buffers = client.renderBuffers().bufferSource();
        double tick = client.level.getGameTime() + (double) event.getPartialTick().getGameTimeDeltaPartialTick(false);
        var pose = new PoseStack();
        // AFTER_PARTICLES already has the camera view matrix; submit camera-relative world positions.
        swingGlints.forEach((ordinal, anchor) -> {
            if (!visible[ordinal]) return;
            var offset = anchor.center().subtract(camera.getPosition());
            pose.pushPose();
            try {
                pose.translate(offset.x, offset.y, offset.z);
                var facing = swingTargets.containsKey(ordinal) ? rigidDraws[ordinal] : null;
                SwingshotTargetGlint.render(pose, buffers, camera, material,
                        facing == null ? anchor : anchor.turned(facing.transform()), blocksPerUnit, tick);
            } finally {
                pose.popPose();
            }
        });
        buffers.endBatch(material.type());
    }

    private boolean drawOpaque(ShaderInstance shader, int departureTiles, Vec3 sceneOffset) {
        Material current = null;
        for (GpuPage page : pages) {
            if (page.material().alpha() == Alpha.BLEND) {
                break;
            }
            offsets.clear();
            count.clear();
            for (Span span : page.spans()) {
                if (visible[span.part().ordinal()] && dryMotion.selects(span)
                        && !moves(span.part())) {
                    offsets.put((long) span.first() * Short.BYTES);
                    count.put(span.count());
                }
            }
            if (offsets.position() > 0) {
                if (!page.material().equals(current)) {
                    current = page.material();
                    apply(shader, current, -1, departureTiles);
                }
                page.buffer().draw(offsets.flip(), count.flip());
            }
        }
        boolean drawn = current != null;
        for (SpanDraw draw : movingOpaque) {
            Part part = draw.span.part();
            if (!visible[part.ordinal()] || !moves(part)) continue;
            setSceneOffset(shader, sceneOffset.add(platforms.offset(part)));
            shader.safeGetUniform("SceneTransform").set(transform(part));
            apply(shader, draw.page.material(), -1, departureTiles);
            draw.page.buffer().bind();
            draw.page.buffer().draw(draw.span.first(), draw.span.count());
            drawn = true;
        }
        setSceneOffset(shader, sceneOffset);
        return drawn;
    }

    private void drawBlended(ShaderInstance shader, NovalisLevelView view, int departureTiles, Vec3 sceneOffset) {
        visibleBlended.clear();
        for (SpanDraw draw : blended) {
            if (visible[draw.span.part().ordinal()] && dryMotion.selects(draw.span)) {
                var rigid = rigidDraws[draw.span.part().ordinal()];
                draw.depth = view.depth((rigid == null ? platforms.atTrackedPose(draw.span.part()) : rigid.part()).bounds());
                visibleBlended.add(draw);
            }
        }
        visibleBlended.sort(BLEND_ORDER);
        GpuPage current = null;
        Vec3 previousOffset = Vec3.ZERO;
        Matrix4f previousTransform = IDENTITY;
        for (SpanDraw draw : visibleBlended) {
            Vec3 offset = platforms.offset(draw.span.part());
            Matrix4f transform = transform(draw.span.part());
            if (current == null || !draw.page.material().equals(current.material()) || !offset.equals(previousOffset)
                    || transform != previousTransform) {
                setSceneOffset(shader, sceneOffset.add(offset));
                shader.safeGetUniform("SceneTransform").set(transform);
                apply(shader, draw.page.material(), -1, departureTiles);
                previousOffset = offset;
                previousTransform = transform;
            }
            if (draw.page != current) {
                current = draw.page;
                current.buffer().bind();
            }
            current.buffer().draw(draw.span.first(), draw.span.count());
        }
    }

    private Matrix4f transform(Part part) {
        var draw = rigidDraws[part.ordinal()];
        return draw == null ? IDENTITY : draw.transform();
    }

    private boolean moves(Part part) {
        return platforms.moves(part) || cranks.moves(part) || rigidDraws[part.ordinal()] != null;
    }

    private static void setSceneOffset(ShaderInstance shader, Vec3 offset) {
        shader.safeGetUniform("SceneOffset").set((float) offset.x, (float) offset.y, (float) offset.z);
    }

    private void apply(ShaderInstance shader, Material material, float waterOpacity, int departureTiles) {
        var texture = textures.get(material.texture());
        texture.bind(material);
        shader.setSampler("Sampler0", texture.getId());
        shader.safeGetUniform("AlphaMode").set(switch (material.alpha()) {
            case OPAQUE -> 0;
            case CUTOUT -> 1;
            case BLEND -> 2;
            case ENTITY_CUTOUT -> 3;
        });
        shader.safeGetUniform("Chrome").set(material.chrome() ? 1 : 0);
        shader.safeGetUniform("MipBias").set(texture.mipBias(material));
        shader.safeGetUniform("WaterOpacity").set(waterOpacity);
        shader.safeGetUniform("DepartureTiles").set(NovalisLevelDepartureAppearance.terrainTiles(material, departureTiles));
        shader.apply();
    }

    @Override public void close() {
        RenderSystem.assertOnRenderThread();
        try {
            hooks.release(this);
        } finally {
            try {
                if (liquidGrid != null) liquidGrid.close();
            } finally {
                MemoryUtil.memFree(staging);
                MemoryUtil.memFree(offsets);
                MemoryUtil.memFree(count);
                staging = null;
                offsets = null;
                count = null;
                textures.values().forEach(NovalisLevelTexture::close);
                pages.forEach(page -> page.buffer().close());
                textures.clear();
                pages.clear();
                movingOpaque.clear();
                blended.clear();
                visibleBlended.clear();
                pendingPages.clear();
                pendingTextures.clear();
                water.close();
            }
        }
    }

    private record GpuPage(Material material, List<Span> spans, NovalisLevelGpuPage buffer) {}

    private static final class SpanDraw {
        private final GpuPage page;
        private final Span span;
        private double depth;

        SpanDraw(GpuPage page, Span span) {
            this.page = page;
            this.span = span;
        }
    }
}
