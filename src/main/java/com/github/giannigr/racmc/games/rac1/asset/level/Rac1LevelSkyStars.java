package com.github.giannigr.racmc.games.rac1.asset.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelSky.Rgba;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SplittableRandom;

/**
 * Camera-local procedural star pass for a single visit to an admitted RaC1 level.
 * Dispatch and sprite math: ReRAC ae1e343, {@code rc-game/src/sky_stars.rs} and
 * {@code docs/plan/sky_render_notes.md} ("Stars in the port"); OpenRAC 84bd565,
 * {@code src/overlays/shared/sky_particles.c} (PAL). No sprite scratch bytes are needed.
 */
public final class Rac1LevelSkyStars {
    public static final int GS_ADDITIVE_ALPHA = 0x48;
    public static final float REFERENCE_HALF_DIAGONAL_SCALE = 832f;
    public static final float BILLBOARD_Y_SCALE = 1.0625f;

    private static final double RADIUS = 50;
    private static final int ANGLE_MASK = 0xfff;
    private static final double ANGLE_STEP = Math.TAU / 4096;

    private final Dispatch dispatch;
    private final long noiseSeed;
    private final List<Twinkler> twinklers;
    private final List<Mover> movers;

    private Rac1LevelSkyStars(Dispatch dispatch, long visitSeed) {
        this.dispatch = dispatch;
        var random = new SplittableRandom(visitSeed);
        noiseSeed = random.nextLong();
        twinklers = new ArrayList<>(dispatch.twinkleCount());
        movers = new ArrayList<>(dispatch.movingCount());
        for (int i = 0; i < dispatch.twinkleCount(); i++) {
            int slot = dispatch.firstTexture() + random.nextInt(2);
            float rotation = (float) random.nextDouble(-Math.PI, Math.PI);
            float size = (32 + random.nextInt(48)) / 256f;
            double azimuth = random.nextDouble(-Math.PI, Math.PI);
            double polar = random.nextDouble(-Math.PI, Math.PI);
            double cosPolar = StrictMath.cos(polar);
            var position = position(azimuth, polar, 36 * cosPolar * cosPolar + 16);
            int tint = random.nextInt(24);
            int alpha = 0x30 + random.nextInt(32);
            Rgba base = random.nextBoolean()
                    ? new Rgba(0x50, 0x50, 0x50 + tint, alpha)
                    : new Rgba(0x50 | tint, 0x50 + tint, 0x50, alpha);
            twinklers.add(new Twinkler(slot, position, size, rotation, base));
        }
        for (int i = 0; i < dispatch.movingCount(); i++) {
            movers.add(new Mover(random.nextInt(4096), random.nextInt(4096)));
        }
    }

    /** A replacement sky for this level is incomplete without a usable star pass. */
    public static boolean required(Rac1ArtLevel level) {
        return dispatch(level) != null;
    }

    /**
     * Prepare from the level and decoded sky of the same verified art generation. Empty means
     * either no star dispatch or unsupported inputs. If {@link #required(Rac1ArtLevel)} is true, the caller
     * must keep native sky until the complete replacement, including this pass, can render.
     */
    public static Optional<Rac1LevelSkyStars> prepare(Rac1ArtLevel level, Rac1LevelSky sky, long visitSeed) {
        var dispatch = dispatch(level);
        var fx = sky.fx();
        if (dispatch == null || fx.starBeforeShell().orElse(-1) != dispatch.beforeShell()
                || fx.initialSpriteCount() != 0 || fx.spriteCapacity() < dispatch.count()
                || sky.textures().size() <= dispatch.firstTexture() + 1) {
            return Optional.empty();
        }
        // The procedural texture byte indexes the sky texture definitions directly, not the FX list.
        return Optional.of(new Rac1LevelSkyStars(dispatch, visitSeed));
    }

    /**
     * Sample an elapsed active sky-frame index. Index zero includes the first native-style update.
     * Use the same index while paused and for repeated draws; start again at zero for a fresh visit.
     * The caller owns frame scheduling: one step per active sky frame, separate from the shell
     * logic counter. A fixed-rate adaptation, if used, is a caller choice; this API assumes no PAL Hz.
     * Sampling is bounded even when jumping forward and never replays missed frames. The visit's
     * private seeded stream and Java trigonometry approximate retail's shared RNG and VU math.
     */
    public Frame frame(long visitFrame) {
        if (visitFrame < 0) throw new IllegalArgumentException("negative visit sky frame");
        var noise = new SplittableRandom(noiseSeed ^ visitFrame);
        var sprites = new ArrayList<Sprite>(dispatch.count());
        for (var star : twinklers) {
            // Three overlapping 5-bit windows of one noise value preserve the correlated tint.
            int bits = noise.nextInt(8192);
            var base = star.base();
            var color = new Rgba(base.r() - 32 + 4 * (bits & 31),
                    base.g() - 32 + 4 * ((bits >>> 4) & 31),
                    base.b() - 32 + 4 * ((bits >>> 8) & 31), base.a());
            sprites.add(new Sprite(dispatch.twinkleKind(), star.textureSlot(), star.position(),
                    star.size(), star.rotation(), color));
        }
        int step = (int) (visitFrame & ANGLE_MASK) + 1;
        for (var star : movers) {
            int a = (star.initialAzimuth() + step) & ANGLE_MASK;
            int b = (star.initialPolar() + step) & ANGLE_MASK;
            double azimuth = (a - 2048) * ANGLE_STEP;
            double polar = (b - 2048) * ANGLE_STEP;
            int alpha = (a & 63) < 8 ? 0x70 : 0x20;
            var color = new Rgba(0xf0, 0x20, 0x20, alpha);
            sprites.add(new Sprite(Kind.MOVING, dispatch.firstTexture() + 1,
                    position(azimuth, polar, RADIUS * StrictMath.abs(StrictMath.cos(polar))),
                    0.16f, 0f, color));
        }
        return new Frame(dispatch.beforeShell(), sprites);
    }

    private static Position position(double azimuth, double polar, double z) {
        double horizontal = StrictMath.sin(polar) * RADIUS;
        return new Position((float) (StrictMath.cos(azimuth) * horizontal),
                (float) (StrictMath.sin(azimuth) * horizontal), (float) z);
    }

    private static Dispatch dispatch(Rac1ArtLevel level) {
        return switch (level) {
            case ARIDIA -> new Dispatch(246, 10, 2, 2, Kind.ARIDIA_TWINKLE);
            case RILGAR_RACE_COURSE -> new Dispatch(120, 8, 1, 0, Kind.TWINKLE);
            case NOVALIS, KERWAN -> null;
        };
    }

    private record Dispatch(int twinkleCount, int movingCount, int beforeShell, int firstTexture, Kind twinkleKind) {
        int count() { return twinkleCount + movingCount; }
    }

    private record Twinkler(int textureSlot, Position position, float size, float rotation, Rgba base) {}

    private record Mover(int initialAzimuth, int initialPolar) {}

    /** Native record kinds 0, 1 and 3, respectively. */
    public enum Kind { MOVING, TWINKLE, ARIDIA_TWINKLE }

    /** Camera-centred source Z-up position; rotate with the camera alone, without shell rotation. */
    public record Position(float x, float y, float z) {}

    /**
     * Pre-projection billboard command. Texture slot indexes {@link Rac1LevelSky#textures()}.
     * UVs cover the full texture (bilinear/clamp, no mips). MODULATE uses raw GS channels:
     * RGB = texel RGB × tint RGB / 128; source alpha = (texel alpha × tint alpha >> 7) / 128.
     * Blend RGB as source × source alpha + destination; no fog, depth test/write or face culling.
     * At reference framebuffer height 416, half-diagonal = size × 832 / forward depth; scale
     * with viewport height and apply the 1.0625 vertical factor to the rotated corners.
     * The native frustum gate keeps each axis when {@code tan(halfFov) * forward}
     * is at least {@code abs(viewAxis) - size / cos(halfFov)}; there is no distance fade.
     */
    public record Sprite(Kind kind, int textureSlot, Position position, float size, float rotationRadians,
                         Rgba tint) {}

    /**
     * Draw this ordered list between the lower-indexed shells and the given zero-based shell
     * ordinal (or after the mesh if that shell is absent). Restore the shell pass state after it.
     */
    public record Frame(int beforeShell, List<Sprite> sprites) {
        public Frame {
            sprites = List.copyOf(sprites);
        }
    }
}
