package com.github.giannigr.racmc.presentation.client.gold;

import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltArt;
import com.github.giannigr.racmc.games.rac1.asset.Rac1GoldBoltHeroRig;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltNetwork;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltObserverNetwork.Key;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltObserverNetwork.Start;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;

/** Read-only scenes bound to the exact tracked actor object in the current client world. */
final class Rac1GoldBoltObservers<A> {
    private final Map<Integer, View<A>> views = new HashMap<>();

    void start(A actor, ResourceLocation dimension, int id, UUID uuid, Start stage, long tick) {
        var key = stage.key();
        if (!key.matches(dimension, id, uuid) || tick >= key.endTick()) return;
        var previous = views.get(id);
        if (previous != null && previous.actor == actor && key.startTick() <= previous.key().startTick()) return;
        views.put(id, new View<>(actor, stage, tick));
    }

    void end(Key key) {
        var current = views.get(key.entityId());
        if (current != null && current.key().equals(key)) views.remove(key.entityId());
    }

    @Nullable View<A> get(int id, A actor) {
        var current = views.get(id);
        return current != null && current.actor == actor ? current : null;
    }

    Collection<View<A>> views() {
        return views.values();
    }

    void remove(int id, A actor) {
        var current = get(id, actor);
        if (current != null) views.remove(id);
    }

    void tick(Predicate<A> live, long tick, boolean advance) {
        views.values().removeIf(view -> {
            if (advance) view.clock.tick();
            return !live.test(view.actor) || view.expired(tick);
        });
    }

    void clear() {
        views.clear();
    }

    static final class View<A> {
        final A actor;
        private final Start stage;
        private final Rac1GoldBoltStageClock clock;
        private Rac1GoldBoltScene scene;
        private Rac1GoldBoltScene.Sample sample;
        private boolean slim;

        View(A actor, Start stage, long tick) {
            this.actor = actor;
            this.stage = stage;
            clock = new Rac1GoldBoltStageClock(key().startTick(),
                    Rac1GoldBoltStageClock.ageAtReceipt(key().startTick(), Math.max(tick, stage.serverTick())));
        }

        Key key() {
            return stage.key();
        }

        boolean expired(long tick) {
            return clock.age(tick, 0) >= Rac1GoldBoltNetwork.STAGE_TICKS;
        }

        @Nullable Rac1GoldBoltClient.Moment moment(long tick, float partial, boolean slim,
                                                  Rac1GoldBoltArt art, Rac1GoldBoltHeroRig hero) {
            float age = clock.age(tick, partial);
            if (art == null || hero == null || age >= Rac1GoldBoltNetwork.STAGE_TICKS) return null;
            float seconds = age / 20;
            boolean boltInFlight = seconds < art.endSeconds();
            if (!boltInFlight && seconds >= hero.endSeconds()) return null;
            if (scene == null || scene.art() != art || scene.rig() != hero) {
                scene = Rac1GoldBoltScene.at(key().dimension(), stage.site(), key().incarnation(), stage.feet(), stage.yaw(),
                        key().startTick(), art, hero);
                sample = null;
            }
            if (sample == null || sample.seconds() != seconds || this.slim != slim) {
                sample = scene.sample(seconds, slim);
                this.slim = slim;
            }
            return new Rac1GoldBoltClient.Moment(scene, sample, sample.weight(), partial, boltInFlight);
        }
    }
}
