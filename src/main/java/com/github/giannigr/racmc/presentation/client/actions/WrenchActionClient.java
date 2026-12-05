package com.github.giannigr.racmc.presentation.client.actions;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.actions.WrenchActionNetwork;
import com.github.giannigr.racmc.gameplay.actions.WrenchActionPresentation;
import com.github.giannigr.racmc.gameplay.actions.WrenchActionState;
import com.github.giannigr.racmc.gameplay.actions.WrenchActions;
import com.github.giannigr.racmc.gameplay.actions.WrenchActionInput;
import com.github.giannigr.racmc.gameplay.actions.WrenchGroundNetwork;
import com.github.giannigr.racmc.gameplay.crank.CrankNetwork;
import com.github.giannigr.racmc.gameplay.crank.CrankRequest;
import com.github.giannigr.racmc.gameplay.crank.CrankSnapshot;
import com.github.giannigr.racmc.content.item.Rac1WrenchBlockPolicy;
import com.github.giannigr.racmc.content.item.Rac1WrenchEvents;
import com.github.giannigr.racmc.games.rac1.audio.WrenchAudioGate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Accepted-state view only. The render path does not predict damage or mutate flight simulation. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class WrenchActionClient {
    private static final Map<UUID, WrenchActionNetwork.Snapshot> STATES = new HashMap<>();
    private static final Map<UUID, WrenchActionNetwork.Snapshot> PREVIOUS = new HashMap<>();
    private static long intentSerial;
    private static boolean pressed;
    private static boolean crankPress;
    private static int airTicks;
    private static net.minecraft.client.multiplayer.ClientLevel world;

    static {
        WrenchActionNetwork.clientReceiver(WrenchActionClient::receive);
        WrenchGroundNetwork.clientReceiver(WrenchGroundClient::receive);
    }

    private WrenchActionClient() {}

    private static void receive(WrenchActionNetwork.Snapshot snapshot) {
        WrenchActionNetwork.Snapshot previous = STATES.get(snapshot.player());
        if (previous == null || snapshot.serverTick() >= previous.serverTick()) {
            if (previous != null && snapshot.serverTick() > previous.serverTick()) {
                PREVIOUS.put(snapshot.player(), previous);
            }
            STATES.put(snapshot.player(), snapshot);
        }
    }

    /** P27 renderer consumes this without advancing action time. Idle on stale/missing owner. */
    public static WrenchActionPresentation presentation(Player player) {
        var ground = WrenchGroundClient.frame(player, 1);
        if (ground != null) return WrenchGroundRendering.presentation(ground);
        return legacyPresentation(player);
    }

    private static WrenchActionPresentation legacyPresentation(Player player) {
        WrenchActionNetwork.Snapshot snapshot = STATES.get(player.getUUID());
        if (snapshot == null || !WrenchActions.isWrench(player.getMainHandItem())
                || player.level().getGameTime() - snapshot.serverTick() > 40) {
            return WrenchActionPresentation.idle();
        }
        return snapshot.view();
    }

    /** An audio edge can start one voice; snapshots only sustain/stop that already-started voice. */
    public static boolean cometInFlight(Player player, long action, long now) {
        var state = STATES.get(player.getUUID());
        if (world != player.level() || state == null || !state.available()
                || !player.isAlive() || !WrenchActions.isWrench(player.getMainHandItem())) return false;
        return WrenchAudioGate.flightMatches(action, state.view().serial(), state.view().phase(),
                state.serverTick(), now);
    }

    public static boolean slim(Player player) {
        var state = STATES.get(player.getUUID());
        return state != null && state.slim();
    }

    public static float facingYaw(Player player, float partial) {
        var now = STATES.get(player.getUUID());
        var before = PREVIOUS.get(player.getUUID());
        if (now == null) return player.getYRot();
        if (before == null || before.view().serial() != now.view().serial()) return now.facingYaw();
        return before.facingYaw() + (float) Math.IEEEremainder(
                now.facingYaw() - before.facingYaw(), 360) * Math.clamp(partial, 0, 1);
    }

    /** Interpolation only: never advances clip events, flight, damage or inventory. */
    public static WrenchActionPresentation presentation(Player player, float partialTick) {
        var ground = WrenchGroundClient.frame(player, partialTick);
        if (ground != null) return WrenchGroundRendering.presentation(ground);
        var current = legacyPresentation(player);
        var old = PREVIOUS.get(player.getUUID());
        if (old == null) return current;
        var previous = old.view();
        if (previous.serial() != current.serial() || previous.phase() != current.phase()
                || previous.bodySequence() != current.bodySequence()
                || previous.wrenchSequence() != current.wrenchSequence()
                || current.clipSeconds() < previous.clipSeconds()) return current;
        double alpha = Math.clamp(partialTick, 0, 1);
        double spinDelta = Math.IEEEremainder(
                current.localSpinRadians() - previous.localSpinRadians(), 2 * Math.PI);
        return new WrenchActionPresentation(current.serial(), current.phase(), current.bodySequence(),
                current.wrenchSequence(), lerp(previous.clipSeconds(), current.clipSeconds(), alpha),
                lerp(previous.wrenchClipSeconds(), current.wrenchClipSeconds(), alpha),
                lerp(previous.bodyBlendWeight(), current.bodyBlendWeight(), alpha),
                lerp(previous.wrenchBlendWeight(), current.wrenchBlendWeight(), alpha),
                current.heldVisible(), previous.detachedPosition().lerp(current.detachedPosition(), alpha),
                previous.localSpinRadians() + spinDelta * alpha, current.detachedRotation());
    }

    private static double lerp(double a, double b, double fraction) {
        return a + (b - a) * fraction;
    }

    @SubscribeEvent
    public static void input(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft mc = Minecraft.getInstance();
        if (!event.isAttack()) return;
        boolean repeated = pressed;
        pressed = true;
        if (mc.player == null || mc.screen != null) return;
        // A held crank press stays consumed even if the player switches items before releasing it.
        // Creative's continuous block attack can destroy immediately.
        if (repeated && crankPress) {
            consume(event, WrenchActionInput.Route.NATIVE, true);
            return;
        }
        if (!WrenchActions.isWrench(mc.player.getMainHandItem())) return;
        WrenchActionNetwork.Snapshot snapshot = STATES.get(mc.player.getUUID());
        boolean legacy = snapshot != null && snapshot.available();
        boolean legacyBusy = legacyPresentation(mc.player).phase() != WrenchActionPresentation.Phase.IDLE;
        boolean groundBusy = WrenchGroundClient.frame(mc.player, 1) != null;
        if (dispatchCrank(event, mc, repeated, legacyBusy || groundBusy)) return;
        boolean crouching = mc.player.isShiftKeyDown();
        boolean grounded = mc.player.onGround();
        boolean ground = WrenchGroundClient.supported(mc) && !mc.player.isSpectator()
                && !mc.player.getAbilities().flying && !mc.player.isPassenger()
                && !mc.player.isUsingItem() && !mc.player.isAutoSpinAttack() && !mc.player.isInWater()
                && !mc.player.isInLava() && !mc.player.onClimbable()
                && !mc.player.getCooldowns().isOnCooldown(mc.player.getMainHandItem().getItem())
                && mc.gameMode != null && !mc.gameMode.getPlayerMode().isBlockPlacingRestricted();
        var target = observedTarget(mc);
        var route = WrenchActionInput.route(legacy, ground, grounded, crouching, airTicks,
                mc.player.getDeltaMovement().y < 0,
                legacy && !grounded && !crouching ? WrenchActions.groundClearance(mc.player) : 0, target);
        boolean nativeMining = route == WrenchActionInput.Route.NATIVE && target == WrenchActionInput.Target.BLOCK;
        if (!consume(event, route, legacyBusy || groundBusy && !nativeMining)) return;
        if (repeated || legacyBusy) return;
        if (route == WrenchActionInput.Route.GROUND) {
            PacketDistributor.sendToServer(new WrenchGroundNetwork.Press(++intentSerial));
            return;
        }
        if (groundBusy || route == WrenchActionInput.Route.NATIVE) return;
        WrenchActionState.Intent action = route == WrenchActionInput.Route.THROW
                ? WrenchActionState.Intent.THROW : WrenchActionState.Intent.SLAM;
        PacketDistributor.sendToServer(new WrenchActionNetwork.Intent(++intentSerial,
                action.ordinal(), mc.player.getSkin().model()
                        == net.minecraft.client.resources.PlayerSkin.Model.SLIM));
    }

    private static boolean dispatchCrank(InputEvent.InteractionKeyMappingTriggered event, Minecraft mc,
            boolean repeated, boolean wrenchBusy) {
        var connection = mc.getConnection();
        if (connection == null || !connection.hasChannel(CrankRequest.TYPE)
                || !connection.hasChannel(CrankSnapshot.TYPE)) return false;
        boolean operating = CrankNetwork.ownsClientTravel(mc.player);
        if (!repeated) {
            var request = wrenchBusy && !operating ? null : CrankNetwork.attackRequest();
            crankPress = request != null;
            if (request != null) PacketDistributor.sendToServer(request);
        }
        return (crankPress || operating) && consume(event, WrenchActionInput.Route.NATIVE, true);
    }

    private static WrenchActionInput.Target observedTarget(Minecraft mc) {
        if (mc.hitResult instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK) {
            var policy = Rac1WrenchEvents.action(mc.level.getBlockState(block.getBlockPos()));
            return policy == Rac1WrenchBlockPolicy.Action.INSTANT_CRATE
                    || policy == Rac1WrenchBlockPolicy.Action.EXPLOSIVE_ADAPTER_REQUIRED
                    ? WrenchActionInput.Target.CRATE : WrenchActionInput.Target.BLOCK;
        }
        if (mc.hitResult instanceof EntityHitResult entity) {
            return entity.getEntity() instanceof LivingEntity
                    ? WrenchActionInput.Target.ENTITY : WrenchActionInput.Target.UTILITY_ENTITY;
        }
        return WrenchActionInput.Target.MISS;
    }

    @SubscribeEvent
    public static void keyReleased(InputEvent.Key event) {
        if (event.getAction() == org.lwjgl.glfw.GLFW.GLFW_RELEASE
                && Minecraft.getInstance().options.keyAttack.matches(event.getKey(), event.getScanCode())) {
            pressed = false;
            crankPress = false;
        }
    }

    @SubscribeEvent
    public static void mouseReleased(InputEvent.MouseButton.Post event) {
        if (event.getAction() == org.lwjgl.glfw.GLFW.GLFW_RELEASE
                && Minecraft.getInstance().options.keyAttack.matchesMouse(event.getButton())) {
            pressed = false;
            crankPress = false;
        }
    }

    public static boolean consume(InputEvent.InteractionKeyMappingTriggered event,
            WrenchActionInput.Route route, boolean busy) {
        if (!busy && route == WrenchActionInput.Route.NATIVE) return false;
        event.setCanceled(true);
        event.setSwingHand(false);
        return true;
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (world != mc.level) {
            STATES.clear();
            PREVIOUS.clear();
            world = mc.level;
            airTicks = 0;
            pressed = mc.options.keyAttack.isDown();
            crankPress = false;
        }
        if (!mc.options.keyAttack.isDown()) {
            pressed = false;
            crankPress = false;
        } else if (mc.screen != null || mc.player == null
                || !WrenchActions.isWrench(mc.player.getMainHandItem())) pressed = true;
        WrenchGroundClient.tick(mc.level);
        airTicks = mc.player == null || mc.player.onGround() ? 0 : Math.min(100, airTicks + 1);
        if (mc.level != null) {
            long now = mc.level.getGameTime();
            STATES.entrySet().removeIf(entry -> now - entry.getValue().serverTick() > 100);
        }
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        STATES.clear();
        PREVIOUS.clear();
        intentSerial = 0;
        pressed = false;
        crankPress = false;
        airTicks = 0;
        world = null;
        WrenchGroundClient.setWorld(null);
    }
}
