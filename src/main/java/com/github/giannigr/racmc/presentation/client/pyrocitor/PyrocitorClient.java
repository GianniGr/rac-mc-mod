package com.github.giannigr.racmc.presentation.client.pyrocitor;

import com.github.giannigr.racmc.RacMcConstants;
import com.github.giannigr.racmc.content.item.PyrocitorItem;
import com.github.giannigr.racmc.platform.neoforge.client.RacMcClient;
import com.github.giannigr.racmc.content.item.Rac1BlasterMovement;
import com.github.giannigr.racmc.content.item.Rac1BlasterSprint;
import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorSignal;
import com.github.giannigr.racmc.gameplay.weapons.pyrocitor.PyrocitorSignal.Kind;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT)
public final class PyrocitorClient {
    private record Loop(long session, PyrocitorVoice voice) {}
    private static final PyrocitorPresentation PRESENTATION = new PyrocitorPresentation();
    private static final Map<UUID, Loop> LOOPS = new HashMap<>();
    private static final ArrayList<PyrocitorVoice> ONE_SHOTS = new ArrayList<>();
    private static final LinkedHashMap<UUID, PyrocitorSignal> FLAMES = new LinkedHashMap<>();
    private static final ArrayDeque<PyrocitorSignal> ONE_SHOT_EDGES = new ArrayDeque<>();
    private static final Rac1BlasterSprint.Trigger SPRINT = new Rac1BlasterSprint.Trigger();
    private static ClientLevel world;
    private static long generation = Long.MIN_VALUE;

    private PyrocitorClient() {}

    private static boolean eligible(Minecraft minecraft, PyrocitorSignal signal) {
        var emitter = minecraft.level.getPlayerByUUID(signal.owner());
        return emitter != null && emitter.isAlive() && !emitter.isSpectator()
                && emitter.getMainHandItem().getItem() instanceof PyrocitorItem
                && minecraft.player.distanceToSqr(signal.from()) <= 32 * 32;
    }

    private static void receive(PyrocitorSignal signal) {
        var minecraft = Minecraft.getInstance();
        synchronize(minecraft);
        if (minecraft.player == null || world == null || !world.dimension().location().equals(signal.dimension())
                || !PRESENTATION.accept(signal, world.getGameTime())) return;
        if (signal.kind() == Kind.SAMPLE) {
            FLAMES.putLast(signal.owner(), signal);
            if (FLAMES.size() > 128) FLAMES.pollFirstEntry();
        } else if (signal.kind() != Kind.SAMPLE && signal.kind() != Kind.STOP
                && PyrocitorClientMedia.current() != null && ONE_SHOT_EDGES.size() < 32) {
            ONE_SHOT_EDGES.addLast(signal);
        }
    }

    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        var minecraft = Minecraft.getInstance();
        synchronize(minecraft);
        PyrocitorClientMedia.update();
        if (world == null || minecraft.player == null) return;
        long now = world.getGameTime();
        FLAMES.values().removeIf(sample -> now - sample.tick() > PyrocitorJet.life(sample.gold()));
        var manager = minecraft.getSoundManager();
        ONE_SHOTS.removeIf(voice -> {
            if (manager.isActive(voice)) return false;
            voice.close();
            return true;
        });
        var media = PyrocitorClientMedia.current();
        LOOPS.entrySet().removeIf(entry -> {
            var sample = PRESENTATION.active(entry.getKey(), now);
            var loop = entry.getValue();
            if (media == null || sample == null || sample.session() != loop.session()
                    || !eligible(minecraft, sample) || !manager.isActive(loop.voice())) {
                stop(minecraft, loop.voice());
                PRESENTATION.voiceLost(entry.getKey(), loop.session(), now);
                return true;
            }
            loop.voice().position(sample.from());
            return false;
        });
        if (media == null) return;
        for (var edge : ONE_SHOT_EDGES) {
            if (minecraft.player.distanceToSqr(edge.from()) > 32 * 32
                    || edge.kind() != Kind.DRY && !eligible(minecraft, edge)
                    || LOOPS.size() + ONE_SHOTS.size() >= 4) continue;
            int slot = switch (edge.kind()) {
                case DRY -> 0;
                case DRAW_START -> 2;
                case DRAW_FINISH -> 3;
                default -> throw new IllegalStateException("Unexpected Pyrocitor one-shot");
            };
            var voice = new PyrocitorVoice(slot, edge.revision(), edge.from(), media.clips().get(slot));
            manager.play(voice);
            if (manager.isActive(voice)) ONE_SHOTS.add(voice);
            else voice.close();
        }
        ONE_SHOT_EDGES.clear();
        // Reconcile after all received edges: a sample followed by STOP in one batch is silent.
        for (var sample : PRESENTATION.active(now)) {
            if (LOOPS.size() >= 2 || LOOPS.size() + ONE_SHOTS.size() >= 4
                    || LOOPS.containsKey(sample.owner()) || !eligible(minecraft, sample)
                    || !PRESENTATION.claimVoice(sample, now)) continue;
            var voice = new PyrocitorVoice(1, sample.session(), sample.from(), media.clips().get(1));
            manager.play(voice);
            if (manager.isActive(voice)) LOOPS.put(sample.owner(), new Loop(sample.session(), voice));
            else {
                voice.close();
                PRESENTATION.voiceLost(sample.owner(), sample.session(), now);
            }
        }
    }

    private static void synchronize(Minecraft minecraft) {
        long current = RacMcClient.media().generation();
        if (world != minecraft.level || generation != current) {
            boolean changedWorld = world != minecraft.level;
            world = minecraft.level;
            generation = current;
            clear(minecraft, changedWorld || world == null ? Long.MIN_VALUE : world.getGameTime());
        }
    }

    private static void stop(Minecraft minecraft, PyrocitorVoice voice) {
        minecraft.getSoundManager().stop(voice);
        voice.close();
    }

    private static void clear(Minecraft minecraft, long fence) {
        LOOPS.values().forEach(loop -> stop(minecraft, loop.voice()));
        ONE_SHOTS.forEach(voice -> stop(minecraft, voice));
        LOOPS.clear();
        ONE_SHOTS.clear();
        ONE_SHOT_EDGES.clear();
        FLAMES.clear();
        PRESENTATION.clear(fence);
        SPRINT.clear();
        PyrocitorDrawing.clear();
        PyrocitorJetDrawing.clear();
        PyrocitorView.beginFrame(null);
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear(Minecraft.getInstance(), Long.MAX_VALUE);
        world = null;
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        boolean currentWorld = world != null && world == Minecraft.getInstance().level;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            PyrocitorView.beginFrame(currentWorld && !FLAMES.isEmpty() ? event.getCamera().getPosition() : null);
        } else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            try {
                var media = PyrocitorClientMedia.current();
                if (media != null && currentWorld && !FLAMES.isEmpty()) {
                    PyrocitorJetDrawing.render(event, media, FLAMES.values(), world.getGameTime());
                }
            } finally {
                PyrocitorView.beginFrame(null);
            }
        }
    }

    @SubscribeEvent public static void movement(MovementInputUpdateEvent event) {
        var minecraft = Minecraft.getInstance();
        if (!(event.getEntity() instanceof LocalPlayer player) || player != minecraft.player) return;
        if (!player.isUsingItem() || player.getUsedItemHand() != InteractionHand.MAIN_HAND
                || !(player.getMainHandItem().getItem() instanceof PyrocitorItem)
                || player.getUseItem() != player.getMainHandItem()) {
            SPRINT.clear();
            return;
        }
        var input = event.getInput();
        var vehicle = player.getVehicle();
        boolean underwater = player.isUnderWater();
        var conditions = new Rac1BlasterSprint.Conditions(vehicle == null ? player.onGround() : vehicle.onGround(),
                player.isInWater(), underwater || player.canStartSwimming(), input.shiftKeyDown,
                player.hasEffect(MobEffects.BLINDNESS), vehicle != null,
                vehicle == null || vehicle.canSprint() && vehicle.isControlledByLocalInstance(),
                player.isFallFlying(), player.isSpectator(), player.getFoodData().getFoodLevel(),
                player.mayFly(), underwater ? (input.hasForwardImpulse() ? 1f : 0f) : input.forwardImpulse,
                minecraft.options.keySprint.isDown());
        SPRINT.tick();
        if (Rac1BlasterSprint.mayStart(conditions)) {
            if (Rac1BlasterSprint.enoughImpulse(conditions)) {
                if (conditions.sprintKey() || SPRINT.armed()) player.setSprinting(true);
                SPRINT.clear();
            } else if (Rac1BlasterSprint.mayArm(conditions)) {
                SPRINT.arm();
            } else {
                SPRINT.clear();
            }
        } else {
            SPRINT.clear();
        }
        if (vehicle == null) {
            input.leftImpulse = Rac1BlasterMovement.compensate(input.leftImpulse);
            input.forwardImpulse = Rac1BlasterMovement.compensate(input.forwardImpulse);
        }
    }

    @EventBusSubscriber(modid = RacMcConstants.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
    @SuppressWarnings("removal")
    public static final class ModEvents {
        private ModEvents() {}

        @SubscribeEvent public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> PyrocitorSignal.setClientReceiver(PyrocitorClient::receive));
        }

        @SubscribeEvent public static void reload(RegisterClientReloadListenersEvent event) {
            event.registerReloadListener((ResourceManagerReloadListener) resources -> {
                var minecraft = Minecraft.getInstance();
                minecraft.execute(() -> clear(minecraft,
                        minecraft.level == null ? Long.MIN_VALUE : minecraft.level.getGameTime()));
            });
        }
    }
}
