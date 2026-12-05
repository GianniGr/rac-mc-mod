package com.github.giannigr.racmc.presentation.client;

import com.github.giannigr.racmc.content.item.Rac1BlasterAnimation;
import com.github.giannigr.racmc.content.item.Rac1BlasterGrip;
import com.github.giannigr.racmc.content.item.Rac1BlasterSprint;
import com.github.giannigr.racmc.content.item.RacMcItems;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.Input;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

/**
 * The state of the Blaster on the client.
 *
 * <p>The client does not fire the weapon: it only draws it. The state of the weapon of a player
 * is read out of the state of the use of the item, which the server sends to every client by
 * itself, so that the players around see the weapon fire as well.
 *
 * <p>The state of the use of the item is forgotten by the game when the player changes the slot,
 * when the player dies and when the player leaves and comes back, so the weapon stops firing in
 * every one of these cases without anything else having to be done.
 */
public final class Rac1BlasterClient {

    /** The animation of the weapon of every player that is in the world. */
    private static final Map<java.util.UUID, Rac1BlasterAnimation> ANIMATIONS = new HashMap<>();

    /** The player that is drawn at the moment, or {@code null} when none is drawn. */
    private static LivingEntity current;
    private static net.minecraft.client.model.HumanoidModel<?> currentModel;
    private static float currentPartial;
    private static ClientLevel animationWorld;

    /** The trigger of the sprint of the player of the client. */
    private static final Rac1BlasterSprint.Trigger SPRINT = new Rac1BlasterSprint.Trigger();

    private Rac1BlasterClient() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Remembers the player that is drawn.
     *
     * @param event the event that is fired before a living entity is drawn
     */
    public static void onRenderLivingPre(RenderLivingEvent.Pre<?, ?> event) {
        current = event.getEntity();
        currentPartial = event.getPartialTick();
        currentModel = event.getRenderer().getModel() instanceof net.minecraft.client.model.HumanoidModel<?> model
                ? model : null;
    }

    /**
     * Forgets the player that was drawn.
     *
     * @param event the event that is fired after a living entity was drawn
     */
    public static void onRenderLivingPost(RenderLivingEvent.Post<?, ?> event) {
        current = null;
        currentModel = null;
        currentPartial = 0;
    }

    /**
     * The player that is drawn at the moment.
     *
     * @return the player, or {@code null} when none is drawn
     */
    public static LivingEntity current() {
        return current;
    }

    /** The arm of the model currently drawing the player, with its live animation pose. */
    public static net.minecraft.client.model.geom.ModelPart renderArm(Player player, boolean left) {
        return current != player || currentModel == null ? null : left ? currentModel.leftArm : currentModel.rightArm;
    }

    public static float renderPartial(LivingEntity entity) {
        return current == entity ? currentPartial
                : Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
    }

    /**
     * Whether a player is firing the weapon at the moment.
     *
     * <p>The weapon is fired with the main hand only. A player that fires the weapon uses it
     * with the main hand and holds the Blaster in the main hand, so the answer is the same on
     * every client and the pose of the arm and the animation of the shot agree with the shots
     * that are really made.
     *
     * @param entity the entity
     * @return {@code true} when the entity fires the weapon
     */
    public static boolean isFiring(LivingEntity entity) {
        if (!(entity instanceof Player player)) {
            return false;
        }
        return Rac1BlasterArmPose.aimsWithMainHand(player.isUsingItem(),
                player.getUsedItemHand() == InteractionHand.MAIN_HAND,
                player.getMainHandItem().is(RacMcItems.BLASTER.get()));
    }

    /**
     * Lets the player of the client start to sprint while the weapon is fired.
     *
     * <p>The game of blocks refuses every player that uses an item the right to start to sprint,
     * and the launcher is held with the trigger. The rules of the game of blocks are kept as they
     * are here, and only the use of the item is put aside: the food of the player, the water,
     * the collision, the crouch, the blindness, the passenger, the fall of the player and every
     * other item keep the rules of the game of blocks.
     *
     * <p>The sprint is started the same way the game of blocks starts it: with the key of the
     * sprint, or with the trigger of the sprint, which is armed while the player lets go of the
     * key of the forward.
     *
     * @param player the player of the client
     * @param input the input of the player
     * @param firing whether the movement hook recognized an actively used launcher
     */
    public static void sprint(LocalPlayer player, Input input, boolean firing) {
        SPRINT.tick();
        if (!firing) {
            // The weapon is not fired: the game of blocks holds the trigger of the sprint itself.
            SPRINT.clear();
            return;
        }
        Rac1BlasterSprint.Conditions conditions = conditions(player, input);
        if (!Rac1BlasterSprint.mayStart(conditions)) {
            SPRINT.clear();
            return;
        }
        boolean start = false;
        if (Rac1BlasterSprint.enoughImpulse(conditions)) {
            start = conditions.sprintKey() || SPRINT.armed();
            SPRINT.clear();
        } else if (Rac1BlasterSprint.mayArm(conditions)) {
            SPRINT.arm();
        } else {
            // The game of blocks forgets the trigger of the sprint while the player holds the
            // key of the crouch.
            SPRINT.clear();
        }
        if (start) {
            player.setSprinting(true);
        }
    }

    /**
     * The conditions of the sprint of the player of the client.
     *
     * @param player the player of the client
     * @param input the input of the player
     * @return the conditions of the sprint of the player
     */
    private static Rac1BlasterSprint.Conditions conditions(LocalPlayer player, Input input) {
        boolean passenger = player.isPassenger();
        boolean underWater = player.isUnderWater();
        float impulse = underWater
                ? (input.hasForwardImpulse() ? 1.0f : 0.0f)
                : input.forwardImpulse;
        return new Rac1BlasterSprint.Conditions(
                passenger ? player.getVehicle().onGround() : player.onGround(),
                player.isInWater(), underWater || player.canStartSwimming(),
                input.shiftKeyDown, player.hasEffect(MobEffects.BLINDNESS), passenger,
                !passenger || player.getVehicle().canSprint()
                        && player.getVehicle().isControlledByLocalInstance(),
                player.isFallFlying(), player.isSpectator(),
                player.getFoodData().getFoodLevel(), player.mayFly(), impulse,
                Minecraft.getInstance().options.keySprint.isDown());
    }

    /**
     * Brings the state of the weapons of the players of the world up to date.
     *
     * <p>The state is looked at once a tick, so that the moment of the change is known and the
     * blend of the weapon can be measured from it.
     *
     * @param level the world of the client
     */
    public static void update(ClientLevel level) {
        if (animationWorld != level) {
            ANIMATIONS.clear();
            current = null;
            currentModel = null;
            currentPartial = 0;
            animationWorld = level;
        }
        int tick = (int) level.getGameTime();
        List<AbstractClientPlayer> players = level.players();
        for (AbstractClientPlayer player : players) {
            Rac1BlasterAnimation animation = ANIMATIONS.computeIfAbsent(player.getUUID(),
                    key -> new Rac1BlasterAnimation());
            animation.setFiring(isFiring(player), tick);
        }
        // The players that left the world are removed, so that their weapons are not drawn with
        // an old state.
        ANIMATIONS.keySet().removeIf(id -> {
            for (AbstractClientPlayer player : players) {
                if (player.getUUID().equals(id)) {
                    return false;
                }
            }
            return true;
        });
    }

    /**
     * The animation of the weapon of a player.
     *
     * @param entity the player
     * @return the animation, or {@code null} when the player is not known
     */
    public static Rac1BlasterAnimation animationOf(LivingEntity entity) {
        return entity == null ? null : ANIMATIONS.get(entity.getUUID());
    }

    /**
     * The place of the mouth of the weapon in the world, for a player.
     *
     * <p>The place is built out of the place of the player and out of the turn of the body of the
     * player, in the same way the server builds it when it fires a shot, so that the mouth of the
     * drawn weapon and the mouth of the weapon in the world are the same place of the world.
     *
     * @param player the player
     * @return the place of the mouth of the weapon in the world
     */
    public static Rac1BlasterGrip.Point muzzleOf(Player player) {
        return muzzleOf(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
    }

    public static Rac1BlasterGrip.Point muzzleOf(Player player, float partial) {
        return Rac1BlasterGrip.muzzle(com.github.giannigr.racmc.gameplay.weapons.RangedPlayerPose.of(
                player, partial, expectedSlim(player), player instanceof AbstractClientPlayer client
                        ? client.getDeltaMovementLerped(partial) : player.getDeltaMovement()));
    }

    public static boolean expectedSlim(Player player) {
        var mc = Minecraft.getInstance();
        var info = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(player.getUUID());
        return com.github.giannigr.racmc.gameplay.weapons.RangedSkin.of(
                info == null ? player.getGameProfile() : info.getProfile(), mc.getMinecraftSessionService());
    }

    /** Actual PlayerModel hand offset may temporarily use the UUID skin while a profile loads.
     * Reconcile ONLY its known +/- .5 model-unit offset to the profile-derived authoritative
     * hand; do not move the player's arm/head, rescale the gun or accept remote coordinates.
     */
    public static com.github.giannigr.racmc.gameplay.weapons.WeaponDefinition.Vector skinCorrection(Player player) {
        var zero = new com.github.giannigr.racmc.gameplay.weapons.WeaponDefinition.Vector(0, 0, 0);
        if (player != current || currentModel == null || !(player instanceof AbstractClientPlayer client)) return zero;
        boolean actualSlim = client.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM;
        boolean agreedSlim = expectedSlim(player);
        if (actualSlim == agreedSlim) return zero;
        boolean left = player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
        var arm = left ? currentModel.leftArm : currentModel.rightArm;
        var pose = new com.github.giannigr.racmc.gameplay.weapons.HandPoseSnapshot(zero, 0, 1, left,
                new com.github.giannigr.racmc.gameplay.weapons.WeaponDefinition.Vector(arm.x, arm.y, arm.z),
                new com.github.giannigr.racmc.gameplay.weapons.WeaponDefinition.Vector(
                        Math.toDegrees(arm.xRot), Math.toDegrees(arm.yRot), Math.toDegrees(arm.zRot)),
                new com.github.giannigr.racmc.gameplay.weapons.WeaponDefinition.Vector(arm.xScale, arm.yScale, arm.zScale),
                .9375, 1.501);
        double difference = ((agreedSlim ? 1 : 0) - (actualSlim ? 1 : 0)) * (left ? -.5 : .5) / 16;
        return com.github.giannigr.racmc.gameplay.weapons.HandTransform.localForModelDisplacement(
                com.github.giannigr.racmc.gameplay.weapons.Rac1BlasterDefinition.INSTANCE, pose,
                new com.github.giannigr.racmc.gameplay.weapons.WeaponDefinition.Vector(difference, 0, 0));
    }

    /**
     * The share of the pose of the shot in the pose of the weapon of a player.
     *
     * @param entity the player
     * @param tick the tick of the client, with its partial tick
     * @return the share, from {@code 0} (the held weapon) to {@code 1} (the shot)
     */
    public static float weightOf(LivingEntity entity, float tick) {
        Rac1BlasterAnimation animation = animationOf(entity);
        return animation == null ? 0.0f : animation.weight(tick);
    }

    /**
     * The moment of the sequence of the shot of the weapon of a player.
     *
     * @param entity the player
     * @param tick the tick of the client, with its partial tick
     * @return the moment of the sequence in seconds
     */
    public static float fireTimeOf(LivingEntity entity, float tick) {
        Rac1BlasterAnimation animation = animationOf(entity);
        return animation == null ? 0.0f : animation.fireTime(tick);
    }
}
