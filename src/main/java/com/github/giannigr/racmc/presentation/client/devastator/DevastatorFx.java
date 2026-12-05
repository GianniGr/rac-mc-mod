package com.github.giannigr.racmc.presentation.client.devastator;

import com.github.giannigr.racmc.gameplay.effect.EffectClock;
import com.github.giannigr.racmc.gameplay.effect.EffectMaterial;
import com.github.giannigr.racmc.gameplay.effect.EffectRuntime;
import com.github.giannigr.racmc.gameplay.effect.EffectSignal.Point;
import com.github.giannigr.racmc.gameplay.effect.Rac1ProceduralEffects;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.function.BiPredicate;
import net.minecraft.world.phys.Vec3;

/** Client-only particles from accepted events or observed live flight. */
final class DevastatorFx {
    private static final int CAPACITY = 1024;
    private static final Vec3 UP = new Vec3(0, 1, 0);
    private static final Vec3 RIGHT = new Vec3(1, 0, 0);
    private static final EffectMaterial ADDITIVE_REPEAT = new EffectMaterial(EffectMaterial.Blend.ADDITIVE,
            true, false, true, EffectMaterial.Address.REPEAT);
    private static final int ORANGE = 0x4f007fff, LIGHT = 0x1fffffff, DARK_RED = 0x1f00007f;
    private enum Shape { SMOKE, SPARK, STREAK, PUFF, RING, SHELL }
    record Flight(UUID id, Vec3 point, Vec3 heading, boolean joined) {}
    private final Map<UUID, Flight> last = new LinkedHashMap<>();
    private final List<Particle> pool = new ArrayList<>();
    private final EffectClock clock;
    private final DevastatorFxAssets assets;
    private int step;

    private static final class Particle {
        final Shape shape;
        final int texture, life, start, end;
        final float size, growth, spin;
        final double damping, gravity;
        final EffectMaterial material;
        Vec3 position, previous, velocity;
        final Vec3 rotation;
        int age;
        boolean nearLaunch;

        Particle(Shape shape, int texture, Vec3 point, Vec3 velocity, int life, float size,
                 float growth, float spin, double damping, double gravity, int start, int end,
                 EffectMaterial material, Vec3 rotation) {
            this.shape = shape;
            this.texture = texture;
            this.position = this.previous = point;
            this.velocity = velocity;
            this.life = life;
            this.size = size;
            this.growth = growth;
            this.spin = spin;
            this.damping = damping;
            this.gravity = gravity;
            this.start = start;
            this.end = end;
            this.material = material;
            this.rotation = rotation;
        }

        boolean advance() {
            if (++age >= life) return true;
            previous = position;
            position = position.add(velocity);
            velocity = velocity.add(0, gravity, 0).scale(damping);
            return false;
        }
    }

    DevastatorFx(DevastatorFxAssets assets, EffectClock.Profile profile) {
        this.assets = assets;
        this.clock = new EffectClock(profile);
    }

    void muzzle(Vec3 at, Vec3 heading, long seed, boolean firstPerson) {
        int first = pool.size();
        var rng = new SplittableRandom(seed);
        // Keep the large third-person smoke burst out of the first-person view.
        for (int i = 0; !firstPerson && i < 24; i++) {
            Vec3 v = around(heading, (i + rng.nextDouble(-.5, .5)) * Math.TAU / 24)
                    .scale(rng.nextDouble(.05, .1));
            puff(at, v, DevastatorFxAssets.SMOKE, 60_000, 3000, rng.nextInt(30, 91), .85, -.001,
                    0x1effffff, EffectMaterial.ADDITIVE, rng);
        }
        int sparks = firstPerson ? 3 : 6;
        for (int i = 0; i < sparks; i++) {
            Vec3 v = around(heading, i * Math.TAU / 6 + rng.nextDouble(0, Math.PI / 4))
                    .scale(rng.nextDouble(.05, .1));
            spark(Shape.SPARK, at, v, 10_000, rng.nextInt(20, 61), ORANGE, LIGHT, rng);
        }
        nearLaunch(first);
    }

    void blast(Vec3 at, Vec3 tangent, Vec3 normal, double cameraDistance, long seed) {
        blast(at, tangent, normal, cameraDistance, seed, false);
    }

    void blast(Vec3 at, Vec3 tangent, Vec3 normal, double cameraDistance, long seed, boolean gold) {
        int scale = gold ? 2 : 1;
        var rng = new SplittableRandom(seed);
        for (int i = 0; i < 10; i++) {
            Vec3 direction = normal == null ? randomDirection(rng)
                    : contactDirection(tangent, normal, rng.nextDouble(0, Math.TAU));
            Vec3 streak = direction.scale(rng.nextDouble(8.5, 16.5) / 60).add(0, 5.0 / 60, 0).scale(scale);
            spark(Shape.STREAK, at, streak, 40_000 * scale, rng.nextInt(60, 121),
                    blastColor(ORANGE, gold), blastColor(DARK_RED, gold), rng);

            add(new Particle(Shape.PUFF, DevastatorFxAssets.FIRST_BLAST_PUFF, at,
                    velocity(randomDirection(rng).scale(rng.nextDouble(0, .05) * scale)), ticks(rng.nextInt(20, 36)),
                    200_000 * scale, 0, 0, 1, 0, blastColor(color(assets.blastStart(), rng), gold),
                    blastColor(color(assets.blastEnd(), rng), gold),
                    EffectMaterial.ADDITIVE, Vec3.ZERO));
        }
        int rings = Math.min(3, (int) (cameraDistance / 2));
        for (int i = 0; i < rings; i++) {
            double speed = (rng.nextDouble(8, 10) - Math.max(0, 7 - cameraDistance)) / 60 * scale;
            ring(at, speed, rng.nextInt(15, 21), blastColor(color(assets.blastStart(), rng), gold),
                    blastColor(color(assets.blastEnd(), rng), gold), rng);
            ring(at, speed / 2, rng.nextInt(5, 11), 0x7fffffff, 0x00ffffff, rng);
        }
        if (cameraDistance > 9) {
            shell(at, 4 * scale, 15, gold ? 0x203c7f3c : 0x207f7f7f, rng);
            shell(at, 4 * scale, 24, gold ? 0x203c7f3c : 0x207f7f7f, rng);
        }
        shell(at, 4 * scale, 20, gold ? 0x30007f20 : 0x30007f7f, rng);
        shell(at, 2 * scale, 19, 0x20ffffff, rng);
    }

    private static int blastColor(int abgr, boolean gold) {
        return gold ? (abgr & 0xffff0000) | (abgr & 0xff) << 8 | (abgr >>> 8 & 0xff) : abgr;
    }

    List<EffectRuntime.Draw> frame(double seconds, boolean paused, List<Flight> flights, Vec3 camera,
                                   BiPredicate<Vec3, Vec3> clear) {
        var update = clock.advance(seconds, paused);
        if (update.discontinuity()) {
            last.clear();
            pool.clear();
        }
        for (int index = 0; index < update.steps(); index++) {
            pool.removeIf(particle -> particle.advance() || particle.nearLaunch
                    && !clear.test(particle.previous, particle.position));
            ++step;
            for (var flight : flights) {
                var previous = last.get(flight.id());
                if (previous == null) {
                    if (index == 0 && flight.joined()) trail(flight, flight.point());
                    continue;
                }
                double distance = previous.point().distanceToSqr(flight.point());
                if (distance < 4 && distance > 1e-10
                        && (!(flight.joined() || previous.joined()) || clear.test(previous.point(), flight.point())))
                    trail(flight, previous.point().lerp(flight.point(), (index + 1.0) / update.steps()));
            }
        }
        var current = new LinkedHashMap<UUID, Flight>();
        for (var flight : flights) {
            var previous = last.get(flight.id());
            current.put(flight.id(), update.steps() == 0 && !paused && previous != null ? previous : flight);
        }
        last.clear();
        last.putAll(current);
        var draws = new ArrayList<EffectRuntime.Draw>(pool.size());
        for (var particle : pool) {
            var draw = draw(particle, update.interpolation());
            if (draw != null) draws.add(draw);
        }
        draws.sort(Comparator.comparing((EffectRuntime.Draw draw) -> draw.material().blend())
                .thenComparingDouble(draw -> -draw.position().distanceSquared(point(camera))));
        return draws;
    }

    private void trail(Flight flight, Vec3 at) {
        int first = pool.size();
        var rng = new SplittableRandom(flight.id().getLeastSignificantBits() ^ step);
        var drift = randomDirection(rng).scale(rng.nextDouble(.1, .2) / 60)
                .subtract(flight.heading().scale(rng.nextDouble(.1, 1) / 60));
        puff(at, drift, DevastatorFxAssets.TRAIL_DARK, 40_000, 1000, 40, 1, .0002,
                0x32505050, EffectMaterial.NORMAL, rng);
        puff(at, drift, DevastatorFxAssets.SMOKE, 40_000, 1000, 7, 1, .0004,
                0x7fb0b0b0, EffectMaterial.ADDITIVE, rng);
        spark(Shape.SPARK, at, around(flight.heading(), rng.nextDouble(0, Math.TAU)).scale(.02),
                25_000, 15, ORANGE, LIGHT, rng);
        if (flight.joined()) nearLaunch(first);
    }

    private void nearLaunch(int first) {
        for (int i = first; i < pool.size(); i++) pool.get(i).nearLaunch = true;
    }

    private void puff(Vec3 at, Vec3 v, int texture, float size, float growth, int lifetime,
                      double damping, double gravity, int color, EffectMaterial material, SplittableRandom rng) {
        add(new Particle(Shape.SMOKE, texture, at, velocity(v), ticks(lifetime), size,
                growth * 60 / clock.profile().hz(), (float) Math.toRadians(rng.nextInt(-3, 4) * 360f / 256),
                damping, gravity, color, color & 0x00ffffff, material, rotation(rng, false)));
    }

    private void spark(Shape shape, Vec3 at, Vec3 v, float size, int lifetime, int start, int end,
                       SplittableRandom rng) {
        add(new Particle(shape, shape == Shape.STREAK ? DevastatorFxAssets.STREAK : DevastatorFxAssets.SPARK,
                at, velocity(v), ticks(lifetime), size, 0, 0, .96,
                shape == Shape.STREAK ? -14.6 / (60 * 60) : -.001, start, end,
                EffectMaterial.ADDITIVE, rotation(rng, false)));
    }

    private void ring(Vec3 at, double speed, int life, int start, int end, SplittableRandom rng) {
        add(new Particle(Shape.RING, DevastatorFxAssets.RING, at,
                velocity(randomDirection(rng).scale(speed)), ticks(life), 400_000, 0, 0, .8, 0,
                start, end, rng.nextInt(5) == 0 ? EffectMaterial.NORMAL : EffectMaterial.ADDITIVE,
                rotation(rng, false)));
    }

    private void shell(Vec3 at, float size, int life, int color, SplittableRandom rng) {
        add(new Particle(Shape.SHELL, 0, at, Vec3.ZERO, ticks(life), size, 0,
                (float) (Math.PI / clock.profile().hz()), 1, 0, color, color & 0x00ffffff,
                ADDITIVE_REPEAT, rotation(rng, true)));
    }

    private EffectRuntime.Draw draw(Particle p, double partial) {
        double age = p.age + partial;
        double elapsed = Math.min(1, age / p.life);
        double frame = switch (p.shape) {
            case SMOKE -> p.size + p.growth * age;
            case STREAK, SPARK -> p.size * (1 - elapsed);
            case PUFF -> p.size * elapsed;
            case RING -> Rac1ProceduralEffects.curve(p.size, p.life, Math.max(0, p.life - p.age));
            case SHELL -> p.size * Math.min(1, (age + ticks(4)) / p.life);
        };
        if (!Double.isFinite(frame) || frame <= 0) return null;
        int texture = p.shape == Shape.PUFF
                ? p.texture + Math.min(DevastatorFxAssets.BLAST_PUFF_FRAMES - 1, (int) (elapsed * 10)) : p.texture;
        boolean shell = p.shape == Shape.SHELL;
        var ref = shell ? assets.flash().source() : DevastatorFxAssets.particle(assets.sha1(), texture);
        double spin = p.spin * age;
        Vec3 rot = p.rotation.add(shell ? spin : 0, shell ? spin : 0, spin);
        double colorTime = shell ? Math.clamp((age + ticks(4) - p.life * .5) / (p.life * .5), 0, 1) : elapsed;
        var position = p.previous.lerp(p.position, partial);
        if (Math.abs(position.x) > 30_000_000 || Math.abs(position.y) > 30_000_000
                || Math.abs(position.z) > 30_000_000) return null;
        return new EffectRuntime.Draw(0, ref, shell ? EffectRuntime.Geometry.MESH : EffectRuntime.Geometry.BILLBOARD,
                point(position), (float) frame, point(rot),
                EffectMaterial.rgba(tween(p.start, p.end, colorTime)), p.material, p.nearLaunch ? .05 : 1, 128);
    }

    private void add(Particle particle) {
        if (pool.size() < CAPACITY) pool.add(particle);
    }

    private int ticks(int ntsc) { return Math.max(1, clock.profile().ticks(ntsc)); }
    private Vec3 velocity(Vec3 ntsc) { return ntsc.scale(60.0 / clock.profile().hz()); }

    private static Vec3 around(Vec3 axis, double angle) {
        Vec3 u = axis.cross(Math.abs(axis.y) < .99 ? UP : RIGHT).normalize();
        return u.scale(Math.cos(angle)).add(axis.cross(u).scale(Math.sin(angle)));
    }

    private static Vec3 contactDirection(Vec3 tangent, Vec3 normal, double angle) {
        Vec3 flat = tangent.subtract(normal.scale(tangent.dot(normal)));
        if (flat.lengthSqr() < 1e-9) return around(normal, angle);
        flat = flat.normalize();
        return flat.scale(Math.cos(angle)).add(normal.cross(flat).scale(Math.sin(angle)));
    }

    private static Vec3 randomDirection(SplittableRandom rng) {
        return new Vec3(rng.nextDouble(-1, 1), rng.nextDouble(-1, 1), rng.nextDouble(-1, 1)).normalize();
    }

    private static Vec3 rotation(SplittableRandom rng, boolean allAxes) {
        return allAxes ? new Vec3(rng.nextDouble(-Math.PI, Math.PI), rng.nextDouble(-Math.PI, Math.PI),
                rng.nextDouble(-Math.PI, Math.PI)) : new Vec3(0, 0, rng.nextDouble(0, Math.TAU));
    }

    private static int color(List<Integer> colors, SplittableRandom rng) {
        return colors.get(rng.nextInt(colors.size()));
    }

    private static int tween(int start, int end, double time) {
        int color = 0;
        for (int shift = 0; shift < 32; shift += 8)
            color |= (int) Math.round((start >>> shift & 255) * (1 - time) + (end >>> shift & 255) * time) << shift;
        return color;
    }

    static Point point(Vec3 vector) { return new Point(vector.x, vector.y, vector.z); }
}
