package com.github.giannigr.racmc.effect;

import com.github.giannigr.racmc.asset.effect.EffectAssetRef;
import java.util.*;
import static com.github.giannigr.racmc.effect.EffectSignal.Point;

/** Pure client presentation lifecycle. Entity spawn is authoritative shot admission too;
 * packet+spawn deduplicate by UUID. Terminal-before-spawn never resurrects a trail.
 * Sources are value snapshots, never retained Minecraft entity references. */
public final class EffectPlaybackSession {
    public record Source(UUID lifecycle, Point position, Point tangent, int originalAge) {}
    public record Launch(long tick, Point origin) {}
    private final String sha1;
    private final EffectRuntime runtime;
    private final EffectEventGate gate = new EffectEventGate();
    private final Map<UUID, Rac1BlasterVisuals> shots = new HashMap<>();
    private final Map<UUID, Long> terminal = new HashMap<>();
    private final Map<UUID, Launch> births = new HashMap<>();
    private final Queue<EffectSignal> ammoBreaks = new ArrayDeque<>();
    private long generation;
    private Rac1ProceduralEffects procedural;
    private EffectAssetRef ammoBreakDust;
    private boolean bombFlashReady;
    private long lastBlast = Long.MIN_VALUE / 2;
    public EffectPlaybackSession(String sha1, EffectClock.Profile profile, int capacity) {
        this.sha1 = sha1;
        runtime = new EffectRuntime(profile, capacity);
    }
    public EffectRuntime runtime() { return runtime; }
    public void bombFlashReady(boolean ready) { bombFlashReady = ready; }
    public void ammoBreakDust(EffectAssetRef dust) { ammoBreakDust = dust; }
    public boolean ammoBreakReady() { return ammoBreakDust != null && procedural != null; }
    public void blastTables(com.github.giannigr.racmc.asset.effect.Rac1BlastTables tables) {
        if (procedural != null) procedural.clear();
        procedural = new Rac1ProceduralEffects(runtime, sha1, tables);
    }
    public void collisionContext(Point camera, Rac1ProceduralEffects.Collision collision) {
        if (procedural != null) procedural.context(camera, collision);
    }
    public void beginWorld(String dimension, long generation) {
        clear();
        this.generation = generation;
        gate.beginWorld(dimension, generation);
    }
    public void clear() {
        shots.values().forEach(Rac1BlasterVisuals::close);
        shots.clear();
        births.clear();
        ammoBreaks.clear();
        terminal.clear();
        runtime.clear();
        if (procedural != null) procedural.clear();
        lastBlast = Long.MIN_VALUE / 2;
    }
    public boolean ownsProjectile(UUID id) { return shots.containsKey(id) || terminal.containsKey(id); }

    public Launch launch(UUID id) { return births.get(id); }

    /** Head first, then the ordered trail sprites. Never contains impact or end effects. */
    public long[] projectileSprites(UUID id) {
        var shot = shots.get(id);
        return shot != null && shot.active() ? shot.spriteHandles() : new long[0];
    }

    /** Admit/update before entity rendering as well as the effect pass. Does not advance the
     * fixed simulation clock, consume trail RNG on repeat calls, or resurrect a terminal. */
    public boolean admitProjectile(Source source) {
        UUID id = source.lifecycle();
        if (terminal.containsKey(id)) return false;
        var existing = shots.get(id);
        if (existing != null) return existing.active();
        if (shots.size() >= 512 || terminal.size() >= 4096 || runtime.remaining() < 18) return false;
        var adapter = new Rac1BlasterVisuals(runtime, sha1, id, source.position(),
                id.getLeastSignificantBits());
        if (!adapter.active()) return false;
        adapter.update(source.position(), source.tangent(), source.originalAge());
        shots.put(id, adapter);
        return true;
    }
    public boolean receive(EffectSignal signal, long tick, Point camera) {
        if (!gate.accept(signal, tick, generation)) return false;
        // Same 250ms presentation catch-up bound as the clock. Keep long dedup tombstones,
        // but never replay a historical one-shot after a stalled connection/UI.
        boolean late = tick - signal.serverTick() > 5;
        if (signal.op() == EffectSignal.Op.STOP) {
            var adapter = shots.remove(signal.lifecycle());
            if (adapter != null) adapter.close();
            runtime.stopOwner(signal.lifecycle());
            markTerminal(signal.lifecycle(), tick);
            return true;
        }
        switch (signal.semantic()) {
            case BOMB_GLOVE_DRY_BURST -> {
                if (late || !bombFlashReady) return false;
                BombGloveDryVisuals.emit(runtime, sha1, signal.lifecycle(),
                        signal.anchor(), camera, signal.seed());
            }
            case CRATE_TNT_BLAST -> {
                if (late) return false;
                long originalUpdate = tick * runtime.profile().hz() / 20;
                boolean suppressed = originalUpdate - lastBlast < 2;
                lastBlast = originalUpdate;
                Rac1BlastVisuals.emit(runtime, sha1, signal.lifecycle(),
                        signal.anchor(), camera, signal.seed(), !suppressed && runtime.remaining() > 256);
                if (procedural != null)
                    procedural.blast(signal.lifecycle(), signal.anchor(), camera, signal.seed(), suppressed);
            }
            case CRATE_BREAK_WOOD, CRATE_BREAK_HEALTH -> {
                if (late) return false;
                Rac1BlastVisuals.dust(runtime, sha1, signal.lifecycle(), signal.anchor(), new Random(signal.seed()));
                if (procedural != null)
                    procedural.debris(signal.lifecycle(), signal.anchor(), camera, signal.seed(),
                            signal.semantic() == EffectSignal.Semantic.CRATE_BREAK_HEALTH
                                    ? 348 : Rac1ProceduralEffects.CRATE_SHARD);
            }
            case CRATE_BREAK_AMMO -> {
                if (late || !ammoBreakReady() || ammoBreaks.size() >= 128) return false;
                ammoBreaks.add(signal);
            }
            case BLASTER_SHOT -> {
                if (!terminal.containsKey(signal.lifecycle()) && births.size() < 4096)
                    births.putIfAbsent(signal.lifecycle(), new Launch(signal.serverTick(), signal.anchor()));
            }
            case BLASTER_IMPACT, BLASTER_END -> {
                if (terminal.containsKey(signal.lifecycle())) return false;
                var adapter = shots.remove(signal.lifecycle());
                if (late) {
                    if (adapter != null) adapter.close();
                    markTerminal(signal.lifecycle(), tick);
                    return true; // stop lifecycle, don't restart historical impact smoke
                }
                if (adapter == null) adapter = new Rac1BlasterVisuals(runtime, sha1, signal.lifecycle(),
                        signal.anchor(), signal.seed());
                if (signal.semantic() == EffectSignal.Semantic.BLASTER_IMPACT)
                    adapter.impact(signal.anchor(), signal.impact().tangent(), signal.impact().normal(), signal.seed());
                else adapter.end(signal.anchor(), signal.seed());
                markTerminal(signal.lifecycle(), tick);
            }
        }
        return true;
    }
    private void markTerminal(UUID id, long tick) {
        if (terminal.size() < 4096) terminal.put(id, tick);
        births.remove(id);
    }
    public EffectClock.Advance advance(double seconds, boolean paused, long tick, List<Source> sources) {
        return advance(seconds, paused, tick, sources, () -> {});
    }
    public EffectClock.Advance advance(double seconds, boolean paused, long tick, List<Source> sources,
                                       Runnable additionalFixedUpdate) {
        terminal.entrySet().removeIf(entry -> entry.getValue() < tick - 200);
        births.entrySet().removeIf(entry -> entry.getValue().tick() < tick - 200);
        Set<UUID> tracked = new HashSet<>();
        for (Source source : sources) {
            if (tracked.size() >= 512) break;
            tracked.add(source.lifecycle());
            admitProjectile(source);
        }
        shots.entrySet().removeIf(entry -> {
            if (tracked.contains(entry.getKey())) return false;
            entry.getValue().close(); // Untracking is not an impact.
            return true;
        });
        var advance = runtime.advance(seconds, paused, () -> {
            if (procedural != null) procedural.step();
            for (Source source : sources) {
                var adapter = shots.get(source.lifecycle());
                if (adapter != null) {
                    Launch birth = births.get(source.lifecycle());
                    int age = birth != null
                            ? (int) Math.min(600, Math.max(0, tick - birth.tick()) * runtime.profile().hz() / 20)
                            : Math.min(600, source.originalAge());
                    adapter.update(source.position(), source.tangent(), age);
                }
            }
            additionalFixedUpdate.run();
        });
        if (advance.discontinuity()) {
            if (procedural != null) procedural.clear();
            shots.values().forEach(Rac1BlasterVisuals::close);
            shots.clear();
            // Discard historical one-shots, but a currently tracked authoritative projectile
            // is not historical. Re-admit its imported graphics in this same rendered frame.
            for (Source source : sources) admitProjectile(source);
        }
        // Admit after catch-up/clear, so a fresh packet shows its initial pose on this frame.
        // Recheck age here: a genuinely stale packet must not play after a render stall.
        if (!paused) {
            for (EffectSignal signal : ammoBreaks) {
                if (tick - signal.serverTick() > 5 || !ammoBreakReady()) continue;
                Rac1BlastVisuals.dust(runtime, ammoBreakDust, signal.lifecycle(), signal.anchor(),
                        new Random(signal.seed()));
                procedural.ammoDebris(signal.lifecycle(), signal.anchor(), signal.seed());
            }
            ammoBreaks.clear();
        }
        return advance;
    }
}
