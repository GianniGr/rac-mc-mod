package com.github.giannigr.racmc.presentation.client.walloper;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.weapons.walloper.WalloperItem;
import com.github.giannigr.racmc.gameplay.weapons.walloper.WalloperPunch;
import com.github.giannigr.racmc.gameplay.weapons.walloper.WalloperSignal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class WalloperClient {
    record Action(long received, Vec3 aim) {}
    private record Cue(long deadline, int index, Vec3 point) {}
    private static final Map<UUID, Action> PUNCHES = new HashMap<>();
    private static final Map<UUID, Long> DRAWS = new HashMap<>();
    private static final ArrayList<Cue> CUES = new ArrayList<>();
    private static Level world;

    private WalloperClient() {}

    public static void install() { WalloperSignal.installClient(WalloperClient::receive); }

    private static void receive(Level level, WalloperSignal.Frame frame) {
        if (Minecraft.getInstance().level != level || !level.dimension().location().equals(frame.dimension())
                || !(level.getEntity(frame.entityId()) instanceof Player player)
                || !player.getUUID().equals(frame.owner())) return;
        observeLevel(level);
        long now = level.getGameTime();
        switch (frame.kind()) {
            case DRAW -> {
                DRAWS.put(frame.owner(), now);
                if (player == Minecraft.getInstance().player) cue(now, 2, player.getEyePosition());
            }
            case PUNCH -> {
                PUNCHES.put(frame.owner(), new Action(now, frame.aim()));
                cue(now, 0, player.getEyePosition());
            }
            case IMPACT -> cue(now, 1, frame.point());
            case SPARKLE -> WalloperFx.burst(frame.point(), now);
            case STOP -> PUNCHES.remove(frame.owner());
        }
    }

    private static void cue(long now, int index, Vec3 point) {
        var media = WalloperMedia.get();
        if (media != null) {
            Minecraft.getInstance().getSoundManager().play(new WalloperSound(media.sounds().get(index), point));
        } else if (CUES.size() < 32) {
            CUES.add(new Cue(now + 3, index, point));
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        observeLevel(mc.level);
        if (world == null || mc.player == null) return;
        long tick = world.getGameTime();
        boolean held = wielding(mc.player);
        WalloperFx.tick(tick);
        PUNCHES.values().removeIf(action -> tick - action.received() >= WalloperPunch.RECOVERY_TICKS);
        DRAWS.values().removeIf(start -> tick - start > 6);
        CUES.removeIf(cue -> tick > cue.deadline());
        if (held || !CUES.isEmpty()) {
            var media = WalloperMedia.get();
            if (media != null) {
                for (var cue : CUES) mc.getSoundManager().play(new WalloperSound(media.sounds().get(cue.index()), cue.point()));
                CUES.clear();
            }
        }
    }

    private static void observeLevel(Level level) {
        if (world == level) return;
        world = level;
        PUNCHES.clear();
        DRAWS.clear();
        CUES.clear();
        WalloperFx.clearBursts();
        WalloperMedia.invalidate();
    }

    private static boolean wielding(Player player) {
        return player.getMainHandItem().getItem() instanceof WalloperItem && player.isAlive() && !player.isSpectator();
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if (world == Minecraft.getInstance().level && world != null
                && event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            WalloperFx.drawBursts(event, world.getGameTime());
        }
    }

    static Action action(Player player) {
        return world == player.level() && wielding(player) ? PUNCHES.get(player.getUUID()) : null;
    }

    static float age(Player player, Action action, float partial) {
        return action == null ? Float.POSITIVE_INFINITY : player.level().getGameTime() - action.received() + partial;
    }

    static float drawAge(Player player, float partial) {
        Long drawStart = DRAWS.get(player.getUUID());
        return drawStart == null ? Float.POSITIVE_INFINITY : (player.level().getGameTime() - drawStart + partial) / 20;
    }

    public static boolean takesPose(Player player, float partial) {
        return WalloperView.thrust(age(player, action(player), partial)) > 0;
    }

    /** Hook after native PlayerModel.setupAnim; it leaves the other arm and idle walk pose alone. */
    public static void afterSetup(PlayerModel<?> model, LivingEntity entity) {
        if (!(entity instanceof Player player)) return;
        var action = action(player);
        if (action == null) return;
        float partial = com.github.giannigr.racmc.presentation.client.Rac1BlasterClient.renderPartial(player);
        float thrust = WalloperView.thrust(age(player, action, partial));
        if (thrust <= 0) return;
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        var arm = left ? model.leftArm : model.rightArm;
        var sleeve = left ? model.leftSleeve : model.rightSleeve;
        var aim = action.aim();
        var look = com.github.giannigr.racmc.gameplay.weapons.RangedPlayerPose.look(player, partial);
        float yaw = (float) Math.atan2(-aim.x, aim.z);
        float pitch = (float) Math.asin(-aim.y);
        arm.xRot += (pitch - (float) (Math.PI / 2) - arm.xRot) * thrust;
        float angle = net.minecraft.util.Mth.wrapDegrees((float) Math.toDegrees(yaw) - look.bodyYaw());
        arm.yRot += ((float) Math.toRadians(angle) - arm.yRot) * thrust;
        arm.zRot *= 1 - thrust;
        sleeve.copyFrom(arm);
    }

    @SubscribeEvent public static void movement(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof LocalPlayer player) || !player.isUsingItem()
                || player.getUsedItemHand() != InteractionHand.MAIN_HAND || !wielding(player)
                || player.getUseItem() != player.getMainHandItem() || player.isPassenger()) return;
        var input = event.getInput();
        input.leftImpulse *= 5;
        input.forwardImpulse *= 5;
    }
}
