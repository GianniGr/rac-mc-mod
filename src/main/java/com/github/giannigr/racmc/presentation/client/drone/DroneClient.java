package com.github.giannigr.racmc.presentation.client.drone;

import com.github.giannigr.racmc.gameplay.collision.TriangleRays;
import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.games.rac1.asset.drone.DroneArt;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterGameRendererAccess;
import com.github.giannigr.racmc.presentation.client.mixin.BlasterHandRendererAccess;
import com.github.giannigr.racmc.gameplay.weapons.drone.DroneCue;
import com.github.giannigr.racmc.gameplay.weapons.drone.DroneDeviceItem;
import com.github.giannigr.racmc.gameplay.weapons.drone.DroneEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Client-only bounded presentation; no state here participates in contacts or payment. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class DroneClient {
    private static final int LAUNCH_LIMIT = 48;
    private static final Map<UUID, Launch> LAUNCHES = new LinkedHashMap<>();
    private static final ArrayList<Voice> VOICES = new ArrayList<>();
    private static final ArrayList<Burst> BURSTS = new ArrayList<>();

    private static Level world;
    private static DroneArt.Media media;
    private static long tick;
    private static long renderFrame;
    private static Camera camera;
    private static Matrix4f inverseWorldClip;
    private static ItemStack main = ItemStack.EMPTY;
    private static long equipped = Long.MIN_VALUE;

    private static final class Launch {
        final long born;
        final Vec3 accepted;
        Vec3 palm;
        long palmFrame;
        Vec3 firstPerson;
        long firstPersonFrame = -1;

        Launch(Vec3 accepted) {
            this.born = tick;
            this.accepted = accepted;
        }
    }

    private record Voice(DroneVoice voice, long started) {}
    record Burst(Vec3 point, long started) {}

    private DroneClient() {}

    public static void accept(Level level, DroneCue cue) {
        var mc = Minecraft.getInstance();
        if (mc.level != level || !level.dimension().location().equals(cue.dimension())
                || !(level.getEntity(cue.ownerId()) instanceof Player owner) || !owner.getUUID().equals(cue.owner())
                || !owner.isAlive() || owner.isSpectator() || owner.position().distanceToSqr(cue.point()) > 100)
            return;
        refresh(mc);
        if (cue.kind() == DroneCue.Kind.DEPLOY) {
            if (LAUNCHES.containsKey(cue.owner()) || LAUNCHES.size() < LAUNCH_LIMIT)
                LAUNCHES.put(cue.owner(), new Launch(cue.point()));
            return;
        }
        if (media == null) return;
        if (cue.kind() == DroneCue.Kind.STRIKE && BURSTS.size() < 24) BURSTS.add(new Burst(cue.point(), tick));
        if (VOICES.size() >= 12) return;
        var voice = new DroneVoice(media.sounds().get(cue.kind().soundSlot()), cue.point());
        var manager = mc.getSoundManager();
        manager.play(voice);
        if (manager.isActive(voice)) VOICES.add(new Voice(voice, tick));
        else voice.close();
    }

    static float equipAge(float partial) {
        return equipped == Long.MIN_VALUE ? Float.POSITIVE_INFINITY : tick - equipped + partial;
    }

    static float deployAge(Player owner, float partial) {
        var launch = LAUNCHES.get(owner.getUUID());
        return launch == null ? Float.POSITIVE_INFINITY : tick - launch.born + partial;
    }

    static void capturePalm(Player owner, Vector3f relative) {
        var launch = LAUNCHES.get(owner.getUUID());
        if (camera == null || launch == null) return;
        launch.palm = camera.getPosition().add(DroneFit.vector(relative));
        launch.palmFrame = renderFrame;
    }

    /** The world entity is always tracked; this offset vanishes as the deployed mesh leaves the hand. */
    static Vec3 renderOffset(DroneEntity drone, float partial) {
        if (camera == null || media == null || drone.level() != world || drone.tickCount > 7
                || !(world.getEntity(drone.ownerId()) instanceof Player owner)) return Vec3.ZERO;
        var launch = LAUNCHES.get(owner.getUUID());
        if (launch == null || tick - launch.born > 7 || drone.position().distanceToSqr(launch.accepted) > 4)
            return Vec3.ZERO;
        var mc = Minecraft.getInstance();
        boolean localHand = owner == mc.player && owner == camera.getEntity()
                && mc.options.getCameraType().isFirstPerson();
        if (localHand && launch.firstPersonFrame != renderFrame) {
            launch.firstPerson = firstPersonSocket(mc, launch.accepted, partial);
            launch.firstPersonFrame = renderFrame;
        }
        Vec3 socket = localHand ? launch.firstPerson
                : renderFrame - launch.palmFrame <= 1 ? launch.palm : null;
        if (socket == null || launch.accepted.distanceToSqr(socket) > 1 || !joinClear(owner, socket, launch.accepted))
            return Vec3.ZERO;
        double weight = Math.max(0, 1 - (drone.tickCount + partial) / 6.0);
        return socket.subtract(launch.accepted).scale(weight * weight);
    }

    private static Vec3 firstPersonSocket(Minecraft mc, Vec3 accepted, float partial) {
        var player = mc.player;
        if (mc.options.hideGui || player.isSleeping() || player.isScoping() || inverseWorldClip == null)
            return null;
        var using = player.getUseItem();
        if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND
                && (using.is(Items.BOW) || using.is(Items.CROSSBOW))) return null;
        var renderer = (BlasterGameRendererAccess) mc.gameRenderer;
        if (!renderer.racmc$rendersHand()) return null;
        var item = ((BlasterHandRendererAccess) renderer.racmc$handRenderer()).racmc$renderedMainHand();
        if (!(item.getItem() instanceof DroneDeviceItem)) return null;
        var projection = mc.gameRenderer.getProjectionMatrix(renderer.racmc$handFov(camera, partial, false));
        var pose = new PoseStack();
        renderer.racmc$bobHurt(pose, partial);
        if (mc.options.bobView().get()) renderer.racmc$bobView(pose, partial);
        pose.mulPose(Axis.XP.rotationDegrees((player.getViewXRot(partial)
                - Mth.lerp(partial, player.xBobO, player.xBob)) * .1f));
        pose.mulPose(Axis.YP.rotationDegrees((player.getViewYRot(partial)
                - Mth.lerp(partial, player.yBobO, player.yBob)) * .1f));
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        var display = left ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        var model = mc.getItemRenderer().getModel(item, world, player, player.getId() + display.ordinal());
        if (!model.isCustomRenderer()) return null;
        model.getTransforms().getTransform(display).apply(left, pose);
        if (!DroneDrawing.firstPerson(media, projection, left, player, partial, pose)) return null;
        var screen = projection.transformProject(pose.last().pose().transformPosition(DroneFit.socket()));
        var forward = DroneFit.vector(camera.rotation().transform(new Vector3f(0, 0, -1)));
        return DroneFit.lift(screen, inverseWorldClip, camera.getPosition(), forward, accepted);
    }

    private static boolean joinClear(Player owner, Vec3 a, Vec3 b) {
        if (!world.hasChunksAt(BlockPos.containing(a), BlockPos.containing(b))
                || TriangleRays.clip(world, new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, owner))
                        .getType() != HitResult.Type.MISS) return false;
        return world.getEntitiesOfClass(FallingBlockEntity.class, new AABB(a, b).inflate(.01),
                entity -> entity.getBoundingBox().contains(a) || entity.getBoundingBox().contains(b)
                        || entity.getBoundingBox().clip(a, b).isPresent()).isEmpty();
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        tick++;
        var mc = Minecraft.getInstance();
        refresh(mc);
        ItemStack held = mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem();
        if (held.getItem() != main.getItem()) equipped = tick;
        main = held;
        LAUNCHES.values().removeIf(launch -> tick - launch.born > 8);
        BURSTS.removeIf(burst -> tick - burst.started > 13);
        var manager = mc.getSoundManager();
        VOICES.removeIf(voice -> {
            if (!voice.voice.isStopped() && tick - voice.started < 80 && manager.isActive(voice.voice)) return false;
            stopVoice(manager, voice.voice);
            return true;
        });
    }

    @SubscribeEvent public static void stage(RenderLevelStageEvent event) {
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            renderFrame++;
            camera = event.getCamera();
            inverseWorldClip = LAUNCHES.isEmpty() ? null
                    : new Matrix4f(event.getProjectionMatrix()).mul(event.getModelViewMatrix()).invert();
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES && media != null && !BURSTS.isEmpty()) {
            DroneFlightRenderer.bursts(event, media, BURSTS, tick);
        }
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        resetCues();
        world = null;
        media = null;
        DroneDrawing.invalidate();
        DroneFlightRenderer.invalidate();
    }

    private static void refresh(Minecraft mc) {
        if (world != mc.level) {
            resetCues();
            world = mc.level;
        }
        var art = world == null ? null : DroneResources.get();
        if (art != media) {
            closeVoices();
            BURSTS.clear();
            DroneDrawing.invalidate();
            DroneFlightRenderer.invalidate();
            media = art;
        }
    }

    private static void closeVoices() {
        var manager = Minecraft.getInstance().getSoundManager();
        for (var voice : VOICES) stopVoice(manager, voice.voice);
        VOICES.clear();
    }

    private static void stopVoice(SoundManager manager, DroneVoice voice) {
        voice.close();
        manager.stop(voice);
    }

    private static void resetCues() {
        LAUNCHES.clear();
        closeVoices();
        BURSTS.clear();
        camera = null;
        inverseWorldClip = null;
        equipped = Long.MIN_VALUE;
        main = ItemStack.EMPTY;
    }
}
