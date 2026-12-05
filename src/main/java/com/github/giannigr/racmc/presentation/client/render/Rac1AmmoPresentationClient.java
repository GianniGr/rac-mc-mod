package com.github.giannigr.racmc.presentation.client.render;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.effect.EffectMeshAsset;
import com.github.giannigr.racmc.gameplay.loot.Rac1AmmoPresentationNetwork;
import com.github.giannigr.racmc.gameplay.loot.Rac1AmmoPresentationNetwork.Take;
import com.github.giannigr.racmc.gameplay.loot.Rac1CrateAmmoDrop;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
@SuppressWarnings("removal")
public final class Rac1AmmoPresentationClient {
    private Rac1AmmoPresentationClient() {}

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        Rac1AmmoPresentationNetwork.receiveOrigin = Rac1AmmoPresentationClient::origin;
        Rac1AmmoPresentationNetwork.receiveTake = Rac1AmmoPresentationClient::take;
    }

    private static void origin(Rac1AmmoPresentationNetwork.CrateOrigin message) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && level.getEntity(message.itemId()) instanceof ItemEntity item) {
            ((Rac1CrateAmmoDrop) item).racmc$setCrateAmmo(true);
        }
    }

    private static void take(Take message) {
        Minecraft minecraft = Minecraft.getInstance();
        ClientLevel level = minecraft.level;
        if (level == null || !level.dimension().location().equals(message.dimension())
                || !validPoint(message.origin()) || !validPoint(message.endpoint())) return;
        var drawing = Rac1AmmoDrawing.forArt(message.art());
        var media = drawing.currentMedia();
        if (media != null) {
            minecraft.particleEngine.add(new TakeParticle(level, message, drawing, media));
        }
    }

    private static boolean validPoint(Vec3 point) {
        return Math.abs(point.x) <= 30_000_000 && Math.abs(point.y) <= 30_000_000
                && Math.abs(point.z) <= 30_000_000;
    }

    static Vec3 endpoint(Take message, Player collector) {
        if (collector != null && !collector.isRemoved() && collector.getUUID().equals(message.collectorUuid())) {
            Vec3 body = new Vec3(collector.getX(), collector.getY(0.5), collector.getZ());
            if (body.distanceToSqr(message.endpoint()) <= 16) return body;
        }
        // An observer tracking the item may never have received the collector's entity.
        return message.endpoint();
    }

    private static final class TakeParticle extends Particle {
        private final Take message;
        private final Rac1AmmoDrawing drawing;
        private final EffectMeshAsset media;
        private final Rac1AmmoTakeMotion motion;
        private Rac1AmmoTakeMotion.Sample previous;

        private TakeParticle(ClientLevel level, Take message, Rac1AmmoDrawing drawing, EffectMeshAsset media) {
            super(level, message.origin().x, message.origin().y, message.origin().z);
            this.message = message;
            this.drawing = drawing;
            this.media = media;
            motion = new Rac1AmmoTakeMotion(message.origin());
            previous = motion.sample();
            lifetime = 20;
        }

        @Override public ParticleRenderType getRenderType() { return ParticleRenderType.CUSTOM; }

        @Override
        public void tick() {
            if (age++ >= lifetime || motion.arrived() || drawing.currentMedia() != media) {
                remove();
                return;
            }
            previous = motion.sample();
            var tracked = level.getEntity(message.collectorId());
            motion.tick(endpoint(message, tracked instanceof Player player ? player : null));
        }

        @Override
        public AABB getRenderBoundingBox(float partialTick) {
            return new AABB(previous.point(), motion.sample().point()).inflate(0.9);
        }

        @Override
        public void render(VertexConsumer unused, Camera camera, float partialTick) {
            if (drawing.currentMedia() != media) return;
            var sample = previous.lerp(motion.sample(), partialTick);
            if (sample.scale() <= 0f) return;
            var pose = new PoseStack();
            Vec3 relative = sample.point().subtract(camera.getPosition());
            pose.translate(relative.x, relative.y, relative.z);
            var pos = BlockPos.containing(sample.point());
            int light = level.hasChunkAt(pos) ? LevelRenderer.getLightColor(level, pos) : 0;
            var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
            drawing.drawWorld(pose, buffers, media, light, sample.scale());
            buffers.endBatch();
        }
    }
}
