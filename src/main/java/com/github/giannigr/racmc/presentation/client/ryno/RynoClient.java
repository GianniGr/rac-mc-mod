package com.github.giannigr.racmc.presentation.client.ryno;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.ryno.RynoArt;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.content.item.Rac1BlasterMovement;
import com.github.giannigr.racmc.gameplay.weapons.RangedCrateHits;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoAim;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoBallistics;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoItem;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoMissile;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoPayload;
import com.github.giannigr.racmc.gameplay.weapons.ryno.RynoPayload.Kind;
import com.github.giannigr.racmc.games.rac1.audio.Rac1AudioCatalog;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

/** Accepted transient edges; native entity tracking remains the only source of flight. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class RynoClient {
    private record Edge(Kind kind, UUID actor, UUID missile, long tick) {}
    private record Equip(Player actor, ItemStack stack, long since) {}
    private record Palm(Matrix4fc matrix, RynoView.Pose pose) {}
    private record Deferred(RynoMissile missile, RynoView.Flight tracked, int light, double age) {}
    private record Voice(RynoSound sound, long tick) {}
    private record Emission(long tick, Vec3 exhaust) {}

    private static final Map<Edge, Long> SEEN = new LinkedHashMap<>();
    private static final Map<UUID, RynoPayload> LAUNCHES = new LinkedHashMap<>();
    private static final Map<UUID, Emission> TRAILS = new HashMap<>();
    private static final Map<UUID, Long> AIM = new HashMap<>();
    private static final Map<UUID, Equip> EQUIPPED = new HashMap<>();
    private static final Map<UUID, Palm> PALMS = new HashMap<>();
    private static final List<Deferred> DEFERRED = new ArrayList<>();
    private static final List<Voice> AUDIO = new ArrayList<>();

    private static ClientLevel world;
    private static RynoArt.Media media;
    private static RynoEffects fx;
    private static Vec3 frameCamera;
    private static long tick;
    private static RynoPayload lock;
    private static long lockReceived;

    private RynoClient() {}

    public static void accept(RynoPayload edge) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.level.dimension().location().equals(edge.dimension())) return;
        refresh(mc);
        long age = world.getGameTime() - edge.tick();
        if (age < -10 || age > 30) return;
        var identity = new Edge(edge.kind(), edge.owner(), edge.missile(), edge.tick());
        if (SEEN.containsKey(identity) || SEEN.size() >= 512) return;
        SEEN.put(identity, tick);
        if (edge.kind() == Kind.LAUNCH) {
            if (LAUNCHES.size() < 128) LAUNCHES.putIfAbsent(edge.missile(), edge);
            AIM.put(edge.owner(), tick);
            if (media != null) play(media.audio().launch(), edge.point(), 1, 0);
            return;
        }
        if (edge.kind() == Kind.IMPACT) {
            LAUNCHES.remove(edge.missile());
            if (fx != null) {
                fx.impact(edge, tick);
                double bend = 2 * RandomSource.create(edge.missile().getMostSignificantBits()).nextDouble() - 1;
                for (var layer : media.audio().impact()) {
                    play(layer.clip(), edge.point(), layer.pitch(bend), layer.delay240());
                }
            }
            return;
        }
        if (!edge.owner().equals(mc.player.getUUID()) || !holding(mc.player)) return;
        switch (edge.kind()) {
            case DRAW -> EQUIPPED.put(edge.owner(), new Equip(mc.player, mc.player.getMainHandItem(), tick));
            case DRAW_FIRST -> { if (media != null) play(media.audio().drawFirst(), edge.point(), 1, 0); }
            case DRAW_SECOND -> { if (media != null) play(media.audio().drawSecond(), edge.point(), 1, 0); }
            case LOCK -> {
                lock = edge;
                lockReceived = tick;
            }
            default -> { }
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.isPaused()) return;
        tick++;
        if (mc.level == null && world == null) return;
        refresh(mc);
        if (world == null) return;
        SEEN.values().removeIf(received -> tick - received >= 40);
        LAUNCHES.values().removeIf(edge -> world.getGameTime() - edge.tick() >= RynoView.JOIN_TICKS + 3);
        AIM.values().removeIf(received -> tick - received >= 4);
        TRAILS.values().removeIf(last -> tick - last.tick() >= 2);
        EQUIPPED.entrySet().removeIf(entry -> {
            var equip = entry.getValue();
            return !holding(equip.actor()) || world.getPlayerByUUID(entry.getKey()) != equip.actor();
        });
        for (var player : world.players()) {
            if (!holding(player)) continue;
            var old = EQUIPPED.get(player.getUUID());
            if (old == null || old.stack() != player.getMainHandItem()) {
                EQUIPPED.put(player.getUUID(), new Equip(player, player.getMainHandItem(), tick));
            }
        }
        if (fx != null) fx.prune(tick);
        if (lock != null && (tick - lockReceived > 3 || mc.player == null || !holding(mc.player)
                || AIM.containsKey(mc.player.getUUID()))) lock = null;
        var manager = mc.getSoundManager();
        AUDIO.removeIf(voice -> {
            if (tick - voice.tick() < 5 || manager.isActive(voice.sound())) return false;
            voice.sound().close();
            return true;
        });
    }

    @SubscribeEvent public static void movement(MovementInputUpdateEvent event) {
        var player = Minecraft.getInstance().player;
        if (player == null || player != event.getEntity() || player.isPassenger()
                || !player.isUsingItem() || player.getUsedItemHand() != InteractionHand.MAIN_HAND
                || !holding(player) || player.getUseItem() != player.getMainHandItem()) return;
        var input = event.getInput();
        input.leftImpulse = Rac1BlasterMovement.compensate(input.leftImpulse);
        input.forwardImpulse = Rac1BlasterMovement.compensate(input.forwardImpulse);
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (world == null || world != Minecraft.getInstance().level || media == null || media != RynoMedia.get()) return;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            PALMS.clear();
            DEFERRED.clear();
            frameCamera = LAUNCHES.isEmpty() ? null : event.getCamera().getPosition();
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            drawDeferred(event);
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            fx.render(event, tick, lock);
        }
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clearState(Minecraft.getInstance());
        world = null;
        media = null;
    }

    private static void refresh(Minecraft mc) {
        var current = mc.level == null ? null : RynoMedia.get();
        if (world == mc.level && media == current) return;
        clearState(mc);
        world = mc.level;
        media = current;
        fx = current == null ? null : new RynoEffects(current);
    }

    private static void clearState(Minecraft mc) {
        SEEN.clear();
        LAUNCHES.clear();
        TRAILS.clear();
        AIM.clear();
        EQUIPPED.clear();
        PALMS.clear();
        DEFERRED.clear();
        frameCamera = null;
        lock = null;
        if (fx != null) fx.clear();
        fx = null;
        RynoRendering.clear();
        var manager = mc.getSoundManager();
        for (var voice : AUDIO) {
            manager.stop(voice.sound());
            voice.sound().close();
        }
        AUDIO.clear();
    }

    private static void play(Rac1AudioCatalog.Clip clip, Vec3 point, float pitch, int delay240) {
        if (AUDIO.size() >= 32) return;
        var sound = new RynoSound(clip, point, pitch, delay240);
        AUDIO.add(new Voice(sound, tick));
        Minecraft.getInstance().getSoundManager().play(sound);
    }

    private static boolean holding(Player player) { return player.getMainHandItem().getItem() instanceof RynoItem; }

    static boolean aiming(Player player) {
        return holding(player) && (AIM.containsKey(player.getUUID()) || player.isUsingItem()
                && player.getUsedItemHand() == InteractionHand.MAIN_HAND);
    }

    static float drawAge(Player player, float partial) {
        var equip = EQUIPPED.get(player.getUUID());
        return equip == null || equip.actor() != player || equip.stack() != player.getMainHandItem()
                ? Float.POSITIVE_INFINITY : (tick - equip.since() + partial) / 20f;
    }

    static void capturePalm(Player player, Matrix4fc matrix, RynoView.Pose pose) {
        if (frameCamera != null && AIM.containsKey(player.getUUID())) {
            PALMS.put(player.getUUID(), new Palm(new Matrix4f(matrix), pose));
        }
    }

    static RynoView.Flight nativeFlight(RynoMissile missile, float partial) {
        var origin = new Vec3(Mth.lerp(partial, missile.xOld, missile.getX()),
                Mth.lerp(partial, missile.yOld, missile.getY()), Mth.lerp(partial, missile.zOld, missile.getZ()));
        var yaw = Math.toRadians(Mth.rotLerp(partial, missile.yRotO, missile.getYRot()));
        var pitch = Math.toRadians(Mth.rotLerp(partial, missile.xRotO, missile.getXRot()));
        var heading = new Vec3(Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
        double age = missile.level().getGameTime() + (double) partial - missile.launchTick();
        float scale = RynoBallistics.modelScale((float) age);
        return new RynoView.Flight(origin, heading, origin.subtract(heading.scale(RynoView.TAIL * scale)), scale);
    }

    static boolean defer(RynoMissile missile, float partial, int light) {
        if (frameCamera == null || world != missile.level() || DEFERRED.size() >= 128) return false;
        var launch = LAUNCHES.get(missile.getUUID());
        if (launch == null || launch.barrel() != missile.barrel() || launch.tick() != missile.launchTick()) return false;
        double age = Math.max(0, world.getGameTime() - launch.tick() + partial);
        if (age >= RynoView.JOIN_TICKS) return false;
        DEFERRED.add(new Deferred(missile, nativeFlight(missile, partial), light, age));
        return true;
    }

    static boolean unobstructed(RynoMissile missile, RynoView.Flight flight) {
        return open(missile, RynoView.bounds(flight.center(), flight.heading(), flight.scale()));
    }

    private static boolean open(RynoMissile missile, AABB bounds) {
        var level = missile.level();
        if (!level.hasChunksAt(BlockPos.containing(bounds.minX, bounds.minY, bounds.minZ),
                BlockPos.containing(bounds.maxX, bounds.maxY, bounds.maxZ))) return false;
        if (level.getBlockCollisions(missile, bounds).iterator().hasNext()) return false;
        return level.getEntitiesOfClass(FallingBlockEntity.class, bounds,
                falling -> RangedCrateHits.eligible(falling.getBlockState())).isEmpty();
    }

    static void trail(RynoMissile missile, RynoView.Flight flight) {
        if (fx == null || TRAILS.size() >= 128 && !TRAILS.containsKey(missile.getUUID())) return;
        var id = missile.getUUID();
        var last = TRAILS.get(id);
        if (last != null && last.tick() == tick) return;
        var tail = flight.exhaust();
        TRAILS.put(id, new Emission(tick, tail));
        long seed = id.getLeastSignificantBits();
        if (last != null && tail.distanceToSqr(last.exhaust()) < 4
                && RynoAim.visible(missile.level(), missile, last.exhaust(), tail)) {
            fx.trail(last.exhaust().lerp(tail, 1d / 3), flight.heading(), tick, seed + 1);
            fx.trail(last.exhaust().lerp(tail, 2d / 3), flight.heading(), tick, seed + 2);
        }
        fx.trail(tail, flight.heading(), tick, seed);
    }

    private static void drawDeferred(RenderLevelStageEvent event) {
        Vec3 camera = frameCamera;
        frameCamera = null;
        if (camera == null) return;
        var mc = Minecraft.getInstance();
        var buffers = mc.renderBuffers().bufferSource();
        var poses = new PoseStack();
        for (var draw : DEFERRED) {
            var missile = draw.missile();
            if (missile.isRemoved() || missile.level() != world) continue;
            var edge = LAUNCHES.get(missile.getUUID());
            if (edge == null) continue;
            var actor = world.getPlayerByUUID(edge.owner());
            var flight = draw.tracked();
            if (actor != null && holding(actor) && (missile.getOwner() == null || missile.getOwner() == actor)) {
                boolean local = actor == mc.player && actor == event.getCamera().getEntity()
                        && mc.options.getCameraType().isFirstPerson();
                var socket = local ? firstPersonSocket(mc, event, edge) : palmSocket(actor, edge.barrel(), camera);
                var eye = local ? camera : actor.getEyePosition(event.getPartialTick().getGameTimeDeltaPartialTick(false));
                if (socket != null && RynoAim.visible(world, actor, eye, socket.lip())) {
                    flight = RynoView.join(edge.point(), edge.direction(), flight, socket, draw.age(),
                            (from, to) -> RynoAim.visible(world, actor, from, to), bounds -> open(missile, bounds));
                }
            }
            if (!unobstructed(missile, flight)) continue;
            var center = flight.center().subtract(camera);
            poses.pushPose();
            poses.translate(center.x, center.y, center.z);
            RynoRendering.drawMissile(media, flight, poses, buffers, draw.light(), true);
            poses.popPose();
            trail(missile, flight);
        }
        DEFERRED.clear();
        PALMS.clear();
    }

    private static RynoView.Socket palmSocket(Player player, int barrel, Vec3 camera) {
        var palm = PALMS.get(player.getUUID());
        return palm == null ? null : RynoView.worldSocket(palm.matrix(), palm.pose(), barrel, camera, 1);
    }

    private static RynoView.Socket firstPersonSocket(Minecraft mc, RenderLevelStageEvent event, RynoPayload edge) {
        var player = mc.player;
        if (mc.options.hideGui || player.isSleeping() || player.isScoping()) return null;
        var use = player.getUseItem();
        if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND
                && (use.is(Items.BOW) || use.is(Items.CROSSBOW))) return null;
        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (!renderer.racmc$rendersHand()) return null;
        var stack = ((BlasterHandRendererAccess) renderer.racmc$handRenderer()).racmc$renderedMainHand();
        if (!(stack.getItem() instanceof RynoItem)) return null;
        var camera = event.getCamera();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        var projection = mc.gameRenderer.getProjectionMatrix(renderer.racmc$handFov(camera, partial, false));
        var pose = new PoseStack();
        renderer.racmc$bobHurt(pose, partial);
        if (mc.options.bobView().get()) renderer.racmc$bobView(pose, partial);
        pose.mulPose(Axis.XP.rotationDegrees((player.getViewXRot(partial) - Mth.lerp(partial, player.xBobO, player.xBob)) * .1f));
        pose.mulPose(Axis.YP.rotationDegrees((player.getViewYRot(partial) - Mth.lerp(partial, player.yBobO, player.yBob)) * .1f));
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        var context = left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        var model = mc.getItemRenderer().getModel(stack, world, player, player.getId() + context.ordinal());
        if (!model.isCustomRenderer()) return null;
        model.getTransforms().getTransform(context).apply(left, pose);
        var sample = RynoRendering.firstPerson(media, projection, player, left, partial, pose);
        if (sample == null) return null;
        var inverseWorld = new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        var forward = RynoView.vec(new Vector3f(0, 0, -1).rotate(camera.rotation()));
        return RynoView.liftSocket(projection, inverseWorld, pose.last().pose(), sample, edge.barrel(),
                camera.getPosition(), forward, edge.point());
    }
}
