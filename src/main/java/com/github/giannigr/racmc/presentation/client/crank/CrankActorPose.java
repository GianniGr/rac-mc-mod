package com.github.giannigr.racmc.presentation.client.crank;

import static com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltHeroRig.Joint.*;

import com.github.giannigr.racmc.gameplay.actions.WrenchActionGeometry;
import com.github.giannigr.racmc.gameplay.actions.WrenchSteveRig;
import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.Rac1AnimatedAsset;
import com.github.giannigr.racmc.games.rac1.asset.Rac1CrankRig;
import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltHeroRig.Joint;
import com.github.giannigr.racmc.presentation.level.Rac1LevelDisplay;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Retarget accepted Ratchet landmarks to the actual avatar and seat the tool at the bolt. */
public final class CrankActorPose {
    public static final float FALLBACK_JAW = .78f;
    private static final Quaternionf BASIS = new Quaternionf().rotationAxis((float) Math.PI,
            (float) Math.sqrt(.5), 0, (float) -Math.sqrt(.5));

    public record Held(Rac1AnimatedAsset wrench, float seconds, Matrix4f adjustment) {}
    public record Draw(Matrix4f root, Held held) {}

    private CrankActorPose() {}

    /** Called within the existing scoped player render, after vanilla setupAnim. */
    public static Draw apply(Player player, PlayerModel<?> model, float partial) {
        var seen = CrankClient.actor(player);
        if (seen == null || !(player.level() instanceof ClientLevel level)) return null;
        var placement = NovalisCranks.PLACEMENTS.stream().filter(p -> p.id().equals(seen.frame().placement()))
                .findFirst().orElseThrow();
        long now = level.getGameTime();
        boolean left = player.getMainArm() == HumanoidArm.LEFT;
        boolean slim = player instanceof AbstractClientPlayer client && client.getSkin().model() == PlayerSkin.Model.SLIM;
        float yaw = seen.yaw(partial, now);
        var position = player.getPosition(partial);
        var feet = seen.feet(partial, now).subtract(position);
        float nativeYaw = Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot);
        var nativeFrame = WrenchSteveRig.world(0, 0, 0, nativeYaw, player.getScale(), player.isCrouching());
        var accepted = WrenchSteveRig.world(feet.x, feet.y, feet.z, yaw, player.getScale(), false);
        var root = nativeFrame.invert().mul(accepted);
        // The socket seats just below the top of the original bolt head, above the shaft.
        var bolt = placement.anchor().add(0, .735, 0).subtract(position);
        var jaw = new Matrix4f(accepted).invert().transformPosition(
                new Vector3f((float) bolt.x, (float) bolt.y, (float) bolt.z));
        var art = Rac1LevelDisplay.crankArt(level);
        Held held = null;
        if (art != null) {
            try {
                var rig = art.rig();
                var clock = seen.pose();
                float wrenchSeconds = rig.sourceWrenchSeconds(2)
                        + (float) Math.max(0, (CrankClient.viewTick(seen.frame(), partial) - seen.frame().latchTick()) / 20);
                float motionSeconds = clock.seconds() + (float) Math.clamp(
                        (CrankClient.viewTick(seen.frame(), partial) - seen.frame().tick()) / 20, 0, .05);
                var active = rig.sample(clock.motion(), cursor(rig, clock.motion(), motionSeconds), wrenchSeconds);
                var outgoing = clock.weight() < 1
                        ? rig.sample(clock.outgoing(), cursor(rig, clock.outgoing(), clock.outgoingSeconds()), wrenchSeconds)
                        : active;
                var hand = new Quaternionf(BASIS).mul(outgoing.hand().getUnnormalizedRotation(new Quaternionf())
                        .normalize().slerp(active.hand().getUnnormalizedRotation(new Quaternionf()).normalize(), clock.weight()));
                if (left) hand.set(hand.x, -hand.y, -hand.z, hand.w);
                var main = left ? model.leftArm : model.rightArm;
                var other = left ? model.rightArm : model.leftArm;
                var grip = directed(main, direction(outgoing, active, RIGHT_SHOULDER, RIGHT_PALM, clock.weight(), left));
                var free = directed(other, direction(outgoing, active, LEFT_SHOULDER, LEFT_PALM, clock.weight(), left));
                var fit = CrankGrip.fit(grip, left, slim, new Vec3(jaw.x, jaw.y, jaw.z), hand,
                        active.jawInWrench(), WrenchActionGeometry.STEVE_MESH_SCALE);
                apply(main, fit == null ? grip : fit.arm());
                apply(other, free);
                leg(model.rightLeg, direction(outgoing, active, left ? LEFT_HIP : RIGHT_HIP,
                        left ? LEFT_ANKLE : RIGHT_ANKLE, clock.weight(), left));
                leg(model.leftLeg, direction(outgoing, active, left ? RIGHT_HIP : LEFT_HIP,
                        left ? RIGHT_ANKLE : LEFT_ANKLE, clock.weight(), left));
                held = new Held(rig.wrench(), wrenchSeconds, fit == null ? null : fit.itemAdjustment());
            } catch (AssetFormatException | IllegalArgumentException unavailable) {
                // Native stance remains usable when the optional original rig cannot fit this actor.
            }
        }
        if (held == null) {
            var arm = left ? model.leftArm : model.rightArm;
            var aimed = directed(arm, new Vector3f(jaw).sub(arm.x / 16, arm.y / 16, arm.z / 16));
            var fit = CrankGrip.fit(aimed, left, slim, new Vec3(jaw.x, jaw.y, jaw.z), new Quaternionf(),
                    new Matrix4f().translation(FALLBACK_JAW, 0, 0), WrenchActionGeometry.STEVE_MESH_SCALE);
            apply(arm, fit == null ? aimed : fit.arm());
            held = new Held(null, 0, fit == null ? null : fit.itemAdjustment());
        }
        model.head.yRot = Mth.clamp((float) Math.atan2(-jaw.x, -jaw.z), -1.2f, 1.2f);
        model.head.xRot = Mth.clamp((float) Math.atan2(jaw.y, Math.hypot(jaw.x, jaw.z)), -.55f, .8f);
        model.hat.copyFrom(model.head);
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightPants.copyFrom(model.rightLeg);
        model.leftPants.copyFrom(model.leftLeg);
        return new Draw(root, held);
    }

    private static float cursor(Rac1CrankRig rig, Rac1CrankRig.Motion motion, float seconds) {
        return motion == Rac1CrankRig.Motion.LATCH ? rig.sourceSeconds(motion, 2) + seconds : seconds;
    }

    private static Vector3f direction(Rac1CrankRig.Frame outgoing, Rac1CrankRig.Frame active,
            Joint from, Joint to, float weight, boolean mirror) {
        var vector = outgoing.joint(to).sub(outgoing.joint(from))
                .lerp(active.joint(to).sub(active.joint(from)), weight);
        return new Vector3f(mirror ? vector.z : -vector.z, -vector.y, -vector.x);
    }

    private static WrenchSteveRig.Part directed(ModelPart part, Vector3f direction) {
        var rotation = direction.lengthSquared() < 1e-8f ? new Quaternionf()
                : new Quaternionf().rotationTo(new Vector3f(0, 1, 0), direction.normalize()).normalize();
        var euler = CrankGrip.euler(rotation);
        return new WrenchSteveRig.Part(part.x, part.y, part.z, euler.x, euler.y, euler.z);
    }

    private static void apply(ModelPart arm, WrenchSteveRig.Part pose) {
        arm.setRotation(pose.xRot(), pose.yRot(), pose.zRot());
    }

    private static void leg(ModelPart leg, Vector3f direction) {
        leg.xRot = Mth.clamp((float) Math.atan2(direction.z, direction.y), -.55f, .55f);
        leg.zRot = Mth.clamp((float) Math.atan2(-direction.x, direction.y), -.2f, .2f);
    }
}
