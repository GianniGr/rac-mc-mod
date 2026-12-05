package com.github.giannigr.racmc.presentation.client.visibomb;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.presentation.client.render.Rac1ImportedItemDrawing;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombGunItem;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombMissile;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombMotion;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombNetwork;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombNetwork.Control;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombNetwork.Frame;
import com.github.giannigr.racmc.gameplay.weapons.visibomb.VisibombNetwork.Kind;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** A local camera lease over a tracked server entity. Player position and server camera are untouched. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class VisibombClient {
    private static final int ARRIVAL_TICKS = 5;
    private static final int MAX_RECENT = 64;
    private static final Map<UUID, Launch> LAUNCHES = new HashMap<>();
    private static final Map<UUID, Long> BLASTS = new HashMap<>();
    private static ClientLevel world;
    private static LocalPlayer player;
    private static VisibombViewLease lease = new VisibombViewLease();
    private static Intent intent;
    private static View view;
    private static long now, draw = Long.MIN_VALUE;
    private static boolean useUntilUp;

    record Launch(Frame frame, long tick) {}

    private record Intent(LocalPlayer player, ClientLevel world, ItemStack stack, int slot, GameType mode,
                          boolean creative, long until) {
        boolean matches(Minecraft mc) {
            return mc.player == player && mc.level == world && player.getInventory().selected == slot
                    && player.getMainHandItem() == stack && !stack.isEmpty() && usable(mc, player)
                    && mc.getConnection() != null && mc.getConnection().hasChannel(Control.TYPE)
                    && mc.gameMode.getPlayerMode() == mode && player.getAbilities().instabuild == creative;
        }
    }

    private static final class View {
        final Intent intent;
        final int entityId;
        final long arriveBy;
        final long resourceEpoch;
        final long mediaGeneration;
        final VisibombMouseInput mouse = new VisibombMouseInput();
        VisibombMissile missile;
        CameraType previousType;
        Vec3 anchor;
        boolean wasUseDown;

        View(Intent intent, int entityId, long now, boolean wasUseDown) {
            this.intent = intent;
            this.entityId = entityId;
            this.arriveBy = now + ARRIVAL_TICKS;
            resourceEpoch = Rac1ImportedItemDrawing.epoch();
            mediaGeneration = RacMcClient.media().generation();
            this.wasUseDown = wasUseDown;
        }
    }

    private VisibombClient() {}

    static void attempt(Player owner, ItemStack stack) {
        var mc = Minecraft.getInstance();
        align(mc);
        if (owner == mc.player && mc.level != null && owner instanceof LocalPlayer local
                && view == null && !useUntilUp && mc.getCameraEntity() == local && usable(mc, local)) {
            intent = new Intent(local, mc.level, stack, local.getInventory().selected, mc.gameMode.getPlayerMode(),
                    local.getAbilities().instabuild, now + VisibombMotion.LEASE_TICKS);
        }
    }

    static void accept(Level level, Frame frame) {
        var mc = Minecraft.getInstance();
        align(mc);
        if (level != world || world == null || player == null
                || !world.dimension().location().equals(frame.dimension())) return;
        boolean owner = player.getUUID().equals(frame.owner());
        if (frame.kind() == Kind.STOP) {
            if (owner && lease.ends(frame.token(), frame.tick())) close(mc, false);
            return;
        }
        if (frame.kind() == Kind.VIEW) {
            if (owner && view != null && frame.entity() == view.entityId) lease.refresh(frame.token(), frame.tick(), now);
            return;
        }
        if (Math.abs(frame.tick() - world.getGameTime()) > 20) return;
        switch (frame.kind()) {
            case START -> {
                if (!owner || intent == null || now > intent.until() || !intent.matches(mc)
                        || mc.getCameraEntity() != player || !lease.start(frame.token(), frame.tick(), now)) return;
                view = new View(intent, frame.entity(), now, mc.options.keyUse.isDown());
                intent = null;
                bind(mc);
            }
            case LAUNCH -> {
                if (LAUNCHES.size() < MAX_RECENT) LAUNCHES.putIfAbsent(frame.owner(), new Launch(frame, now));
            }
            case BLAST -> {
                if (BLASTS.size() < MAX_RECENT && BLASTS.putIfAbsent(frame.token(), now) == null)
                    VisibombEffects.blast(mc, frame);
            }
            case DRY -> {
                if (owner && intent != null && intent.matches(mc)) VisibombEffects.weaponCue(mc, 0, player.position());
            }
            case DRAW -> {
                if (owner && player.getMainHandItem().getItem() instanceof VisibombGunItem) {
                    draw = now;
                    VisibombEffects.scheduleDraw(mc);
                }
            }
            default -> { }
        }
    }

    static Launch launch(UUID owner) { return LAUNCHES.get(owner); }

    static float launchAge(UUID owner, float partial) {
        var launch = LAUNCHES.get(owner);
        return launch == null ? Float.POSITIVE_INFINITY : (now - launch.tick() + partial) / 20;
    }

    static float drawAge(float partial) {
        return draw == Long.MIN_VALUE ? Float.POSITIVE_INFINITY : (now - draw + partial) / 20;
    }

    public static boolean following() {
        var mc = Minecraft.getInstance();
        return view != null && view.missile != null && valid(mc, view) && ownsView(mc, view);
    }

    public static boolean steerWithMouse(LocalPlayer local, double turnX, double turnY) {
        if (!following() || view.intent.player() != local) return false;
        view.mouse.add(turnX, turnY);
        return true;
    }

    static double distanceFraction() {
        return following() ? Math.min(1, view.missile.distanceTo(player) / VisibombMotion.RANGE) : 0;
    }

    static long ticks() { return now; }

    private static boolean usable(Minecraft mc, LocalPlayer player) {
        return mc.gameMode != null && player.isAlive() && !player.isRemoved() && !player.isSpectator() && !player.isPassenger()
                && !player.isSleeping() && !player.getAbilities().flying && player.onGround()
                && player.containerMenu == player.inventoryMenu && mc.isWindowActive()
                && mc.screen == null && mc.getOverlay() == null;
    }

    private static void bind(Minecraft mc) {
        if (view == null || view.missile != null || mc.getCameraEntity() != player) return;
        var tracked = world.getEntity(view.entityId);
        if (!(tracked instanceof VisibombMissile missile) || missile.isRemoved() || !missile.committed()
                || !missile.getUUID().equals(lease.token()) || missile.getOwner() != player
                || !withinView(missile)) return;
        view.missile = missile;
        view.previousType = mc.options.getCameraType();
        view.anchor = player.position();
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.setCameraEntity(missile);
    }

    private static boolean withinView(VisibombMissile missile) {
        return missile.level() == world && world.hasChunkAt(missile.blockPosition())
                && missile.distanceToSqr(player) <= (VisibombMotion.RANGE + 2.0) * (VisibombMotion.RANGE + 2.0);
    }

    private static void validate(Minecraft mc) {
        align(mc);
        if (view == null) return;
        if (!valid(mc, view)) {
            close(mc, true);
            return;
        }
        if (view.missile == null) {
            if (now > view.arriveBy || mc.getCameraEntity() != player) close(mc, true);
            else bind(mc);
        } else if (!ownsView(mc, view)) {
            close(mc, true);
        }
    }

    private static boolean valid(Minecraft mc, View current) {
        return lease.live(now) && current.intent.matches(mc) && !mc.options.keyShift.isDown()
                && current.mediaGeneration == RacMcClient.media().generation()
                && current.resourceEpoch == Rac1ImportedItemDrawing.epoch();
    }

    private static boolean ownsView(Minecraft mc, View current) {
        return mc.getCameraEntity() == current.missile && mc.options.getCameraType() == CameraType.FIRST_PERSON
                && world.getEntity(current.entityId) == current.missile && !current.missile.isRemoved()
                && withinView(current.missile) && player.distanceToSqr(current.anchor) <= 4;
    }

    private static void align(Minecraft mc) {
        if (world == mc.level && player == mc.player) return;
        close(mc, false);
        world = mc.level;
        player = mc.player;
        intent = null;
        useUntilUp = false;
        lease = new VisibombViewLease();
        LAUNCHES.clear();
        BLASTS.clear();
        draw = Long.MIN_VALUE;
        VisibombEffects.clear(mc);
    }

    private static void close(Minecraft mc, boolean tellServer) {
        var closing = view;
        view = null;
        if (closing != null) {
            boolean ownsCamera = closing.missile != null && mc.getCameraEntity() == closing.missile;
            if (ownsCamera) mc.setCameraEntity(mc.player);
            if (closing.previousType != null && mc.options.getCameraType() == CameraType.FIRST_PERSON
                    && (ownsCamera || mc.getCameraEntity() == mc.player))
                mc.options.setCameraType(closing.previousType);
            if (tellServer && mc.getConnection() != null && mc.level == closing.intent.world()
                    && mc.player == closing.intent.player()) send(mc, 0, 0, VisibombNetwork.CANCEL);
            useUntilUp = mc.options.keyUse.isDown();
        }
        lease.close();
    }

    private static void send(Minecraft mc, int yawDelta, int pitchDelta, int actions) {
        if (mc.getConnection() != null && mc.getConnection().hasChannel(Control.TYPE)) {
            PacketDistributor.sendToServer(new Control(lease.token(), yawDelta, pitchDelta, actions));
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        now++;
        validate(mc);
        Options keys = mc.options;
        if (!keys.keyUse.isDown()) useUntilUp = false;
        if (view != null) {
            boolean pressed = keys.keyUse.isDown() && !view.wasUseDown;
            view.wasUseDown = keys.keyUse.isDown();
            var steer = view.mouse.drain();
            send(mc, steer.yaw(), steer.pitch(),
                    (keys.keyJump.isDown() ? VisibombNetwork.BOOST : 0) | (pressed ? VisibombNetwork.DETONATE : 0));
        }
        if (intent != null && (now > intent.until() || !intent.matches(mc))) intent = null;
        LAUNCHES.values().removeIf(launch -> now - launch.tick() > 19);
        BLASTS.values().removeIf(tick -> now - tick > 24);
        VisibombEffects.tick(mc);
    }

    @SubscribeEvent public static void render(RenderFrameEvent.Pre event) { validate(Minecraft.getInstance()); }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void screen(ScreenEvent.Opening event) {
        if (!event.isCanceled() && event.getNewScreen() != null) {
            intent = null;
            close(Minecraft.getInstance(), true);
        }
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        var mc = Minecraft.getInstance();
        close(mc, false);
        intent = null;
        VisibombEffects.clear(mc);
    }

    @SubscribeEvent public static void clone(ClientPlayerNetworkEvent.Clone event) {
        close(Minecraft.getInstance(), false);
        intent = null;
    }

    @SubscribeEvent public static void join(EntityJoinLevelEvent event) {
        var mc = Minecraft.getInstance();
        if (event.getLevel() == mc.level && event.getEntity() instanceof VisibombMissile missile) {
            align(mc);
            VisibombEffects.track(missile);
        }
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof VisibombMissile missile) {
            var mc = Minecraft.getInstance();
            if (view != null && view.missile == missile) close(mc, true);
            VisibombEffects.untrack(mc, missile);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void movement(MovementInputUpdateEvent event) {
        if (view != null) validate(Minecraft.getInstance());
        if (view == null || event.getEntity() != view.intent.player()) return;
        var input = event.getInput();
        input.forwardImpulse = input.leftImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = input.shiftKeyDown = false;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void interaction(InputEvent.InteractionKeyMappingTriggered event) {
        if (view != null) validate(Minecraft.getInstance());
        if (view == null && !(useUntilUp && event.isUseItem())) return;
        event.setCanceled(true);
        event.setSwingHand(false);
    }
}
