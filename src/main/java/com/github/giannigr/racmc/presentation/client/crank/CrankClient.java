package com.github.giannigr.racmc.presentation.client.crank;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.gameplay.crank.CrankEngagement;
import com.github.giannigr.racmc.gameplay.crank.CrankNetwork;
import com.github.giannigr.racmc.gameplay.crank.CrankRequest;
import com.github.giannigr.racmc.gameplay.crank.CrankSnapshot;
import com.github.giannigr.racmc.content.item.Rac1WrenchItem;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismCollision;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Client association for one exact attached level. Travel and input are local-operator only. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class CrankClient {
    private static final CrankFrames FRAMES = new CrankFrames();
    private static ClientLevel world;
    private static LocalPlayer local;
    private static long sequence;
    private static long releasedLatch = -1;
    private static long sentTick = Long.MIN_VALUE;
    private static HeldWrench heldWrench;

    private record HeldWrench(int slot, ItemStack stack, GameType mode) {
        static HeldWrench capture(Minecraft mc) {
            return new HeldWrench(mc.player.getInventory().selected, mc.player.getMainHandItem().copy(),
                    mc.gameMode.getPlayerMode());
        }

        boolean matches(Minecraft mc) {
            return mc.gameMode != null && mc.gameMode.getPlayerMode() == mode
                    && mc.player.getInventory().selected == slot
                    && ItemStack.matches(mc.player.getMainHandItem(), stack);
        }
    }

    private CrankClient() {}

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    @SuppressWarnings("removal")
    public static final class Setup {
        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            CrankNetwork.installClient(CrankClient::receive, CrankClient::attack);
            CrankNetwork.installClientTravel(CrankClient::ownsTravel);
            NovalisMechanismCollision.installClientProgress((level, placement) -> {
                var accepted = level instanceof ClientLevel target ? frame(target, placement) : null;
                return accepted == null ? Double.NaN : accepted.progress();
            });
        }
    }

    private static void receive(CrankSnapshot frame) {
        var mc = Minecraft.getInstance();
        associate(mc);
        if (world == null || local == null) return;
        long now = world.getGameTime();
        var previous = FRAMES.get(frame.placement());
        var seen = FRAMES.accept(frame, world.dimension().location(), now);
        if (seen == null) return;
        boolean localActor = actorMatches(local, frame);
        CrankPlayback.accept(world, seen, localActor && seen.retiredOperator());
        if (localActor && seen.controlsLocal() && frame.latchTick() != releasedLatch) {
            if (!canControl(mc, frame)) {
                emergency(mc, frame);
                return;
            }
            if (!seen.knownOperator() && frame.phase() == CrankSnapshot.Phase.LATCH) {
                local.displayClientMessage(Component.translatable("message.racmc.crank.control",
                        Component.keybind("key.sneak")), true);
            }
            local.setPos(frame.feet());
            local.setDeltaMovement(Vec3.ZERO);
        } else if (seen.prior() != null && previous != null && previous.controlsLocal() && actorMatches(local, seen.prior())
                && seen.prior().latchTick() != releasedLatch
                && frame.phase() == CrankSnapshot.Phase.COMPLETE && canControl(mc, seen.prior())
                && local.position().distanceToSqr(frame.feet()) < 1) {
            local.setPos(frame.feet());
        }
    }

    private static void associate(Minecraft mc) {
        if (mc.level == world && mc.player == local) return;
        clear(mc);
        world = mc.level;
        local = mc.player;
    }

    private static void clear(Minecraft mc) {
        CrankOperatingCamera.clear(mc);
        CrankPlayback.clear();
        FRAMES.clear();
        world = null;
        local = null;
        releasedLatch = -1;
        sentTick = Long.MIN_VALUE;
        heldWrench = null;
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear(Minecraft.getInstance());
        sequence = 0;
    }

    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if (event.getLevel() == world) clear(Minecraft.getInstance());
    }

    @SubscribeEvent public static void reattach(ClientPlayerNetworkEvent.Clone event) {
        clear(Minecraft.getInstance());
    }

    @SubscribeEvent public static void shutdown(GameShuttingDownEvent event) {
        clear(Minecraft.getInstance());
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Pre event) {
        var mc = Minecraft.getInstance();
        associate(mc);
        var operator = acceptedOperator(mc);
        if (operator != null && (!canControl(mc, operator) || mc.options.keyShift.isDown() || mc.screen != null
                || mc.getOverlay() != null || !mc.isWindowActive())) emergency(mc, operator);
        CrankOperatingCamera.tick(mc, operator(mc));
        CrankPlayback.tick(mc);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void movement(MovementInputUpdateEvent event) {
        var mc = Minecraft.getInstance();
        var frame = event.getEntity() == mc.player ? operator(mc) : null;
        if (frame == null) return;
        var input = event.getInput();
        if (input.shiftKeyDown) {
            emergency(mc, frame);
            return;
        }
        if (world.getGameTime() != sentTick && supported(mc)) {
            sentTick = world.getGameTime();
            float side = mc.screen == null ? input.leftImpulse : 0;
            float forward = mc.screen == null ? input.forwardImpulse : 0;
            PacketDistributor.sendToServer(request(mc, frame, CrankRequest.Action.MOVE, side, forward));
        }
        input.forwardImpulse = input.leftImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = false;
    }

    private static void emergency(Minecraft mc, CrankSnapshot frame) {
        if (supported(mc)) PacketDistributor.sendToServer(request(mc, frame, CrankRequest.Action.SNEAK, 0, 0));
        releasedLatch = frame.latchTick();
        CrankOperatingCamera.clear(mc);
    }

    private static CrankRequest attack() {
        var mc = Minecraft.getInstance();
        if (!attached(mc) || !supported(mc) || mc.gameMode == null) return null;
        var active = operator(mc);
        if (active != null) return request(mc, active, CrankRequest.Action.PRESS, 0, 0);
        for (var placement : NovalisCranks.PLACEMENTS) {
            var seen = FRAMES.get(placement.id());
            if (fresh(seen) && !seen.frame().phase().operating()
                    && seen.frame().phase() != CrankSnapshot.Phase.COMPLETE
                    && CrankEngagement.canApproach(local, placement)) {
                heldWrench = HeldWrench.capture(mc);
                return request(mc, seen.frame(), CrankRequest.Action.PRESS, 0, 0);
            }
        }
        return null;
    }

    private static CrankRequest request(Minecraft mc, CrankSnapshot from, CrankRequest.Action action,
            float side, float forward) {
        return CrankRequest.from(from, ++sequence, action, axis(side), axis(forward),
                Mth.wrapDegrees(CrankOperatingCamera.steeringYaw(mc)));
    }

    private static float axis(float value) {
        return Float.isFinite(value) ? Math.clamp(value, -1, 1) : 0;
    }

    private static boolean supported(Minecraft mc) {
        var connection = mc.getConnection();
        return connection != null && connection.hasChannel(CrankRequest.TYPE) && connection.hasChannel(CrankSnapshot.TYPE);
    }

    private static boolean attached(Minecraft mc) {
        return world != null && world == mc.level && local != null && local == mc.player
                && world.dimension().equals(NovalisLevel.LEVEL);
    }

    private static boolean ownsTravel(Player player) {
        var mc = Minecraft.getInstance();
        return player == mc.player && operator(mc) != null;
    }

    private static CrankSnapshot operator(Minecraft mc) {
        var frame = acceptedOperator(mc);
        return frame != null && canControl(mc, frame) ? frame : null;
    }

    private static CrankSnapshot acceptedOperator(Minecraft mc) {
        if (!attached(mc)) return null;
        for (var placement : NovalisCranks.PLACEMENTS) {
            var seen = FRAMES.get(placement.id());
            if (fresh(seen) && seen.controlsLocal() && actorMatches(local, seen.frame())
                    && seen.frame().latchTick() != releasedLatch) return seen.frame();
        }
        return null;
    }

    private static boolean canControl(Minecraft mc, CrankSnapshot frame) {
        return heldWrench != null && heldWrench.matches(mc) && CrankEngagement.onFoot(local)
                && local.position().distanceToSqr(frame.feet()) < 4;
    }

    public static boolean localOperating() {
        return operator(Minecraft.getInstance()) != null;
    }

    static double viewTick(CrankSnapshot frame, float partial) {
        var seen = FRAMES.get(frame.placement());
        double since = world == null || seen == null ? 0 : world.getGameTime() - seen.receipt();
        return frame.tick() + Math.clamp(since + partial, 0, 5);
    }

    static CrankFrames.Seen actor(Player player) {
        if (player.level() != world || !player.isAlive() || player.isRemoved()
                || world.getEntity(player.getId()) != player
                || !(player.getMainHandItem().getItem() instanceof Rac1WrenchItem)) return null;
        for (var placement : NovalisCranks.PLACEMENTS) {
            var seen = FRAMES.get(placement.id());
            if (fresh(seen) && actorMatches(player, seen.frame())
                    && (player != local || seen.frame().latchTick() != releasedLatch)) return seen;
        }
        return null;
    }

    static boolean actorMatches(Player player, CrankSnapshot frame) {
        return frame.phase().operating() && frame.entityId() == player.getId()
                && Objects.equals(frame.actor(), player.getUUID());
    }

    private static boolean fresh(CrankFrames.Seen seen) {
        return seen != null && world.getGameTime() - seen.receipt() <= CrankFrames.TIMEOUT;
    }

    public static boolean installed(ClientLevel target, int placement) {
        return frame(target, placement) != null;
    }

    public static CrankSnapshot frame(ClientLevel target, int placement) {
        if (world == null || world != target) return null;
        var seen = FRAMES.get(NovalisCranks.id(placement));
        return seen == null ? null : seen.frame();
    }

    public static double progress(ClientLevel target, int placement, float partial) {
        if (world == null || world != target) return 0;
        var seen = FRAMES.get(NovalisCranks.id(placement));
        return seen == null ? 0 : seen.progress(partial, world.getGameTime());
    }

    public static double sink(ClientLevel target, int placement, float partial) {
        if (world == null || world != target) return 0;
        var seen = FRAMES.get(NovalisCranks.id(placement));
        return seen == null ? 0 : seen.sink(viewTick(seen.frame(), partial));
    }
}
