package com.github.giannigr.racmc.levels.rac1.novalis.terrain;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1StaticCollision;
import com.github.giannigr.racmc.gameplay.collision.TriangleMesh;
import com.github.giannigr.racmc.gameplay.water.AuthoredWater;
import com.github.giannigr.racmc.gameplay.water.AuthoredWater.Contact;
import com.github.giannigr.racmc.gameplay.water.SubmergedPassage;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Level 01 liquid contact. A projected marker is a ceiling only where an independent solid bed closes it. */
public final class NovalisWaterVolume implements AuthoredWater.Volume {
    private static final double EPSILON = 1e-5;
    private static final double MAX_BED_SEARCH = 8;
    private static final double MIN_DEPTH = .02;
    private static final double MIN_SURFACE_UP = .5;
    private static final double MIN_BED_UP = .35;
    private static final double MIN_CURRENT_SLOPE = .025;
    private static final double MAX_CURRENT = .014;

    private final TriangleMesh solids;
    private final List<TriangleMesh.Triangle> ceilings;
    private final Long2ObjectOpenHashMap<List<Surface>> chunks = new Long2ObjectOpenHashMap<>();
    private List<SubmergedPassage> passages = List.of();

    public NovalisWaterVolume(Rac1StaticCollision.Result collision) {
        this(collision.mesh(), collision.waterFaces().stream().map(Rac1StaticCollision.WaterFace::triangle).toList());
        if (NovalisExteriorProfile.CAVE_WALL.digests().contains(collision.geometrySha256())) {
            var water = collision.waterFaces();
            // Both verified editions share this geometry identity and ordered surface markers.
            // These are the paired pool faces at the rocky tunnel and curved pipe, respectively.
            passages = List.of(
                    SubmergedPassage.trace(solids, this, water.get(484).triangle(), List.of(water.get(470).triangle())),
                    SubmergedPassage.trace(solids, this, water.get(736).triangle(),
                            List.of(water.get(707).triangle(), water.get(710).triangle(), water.get(712).triangle())));
        }
    }

    NovalisWaterVolume(TriangleMesh solids, List<TriangleMesh.Triangle> markers) {
        this.solids = solids;
        var projected = new ArrayList<TriangleMesh.Triangle>();
        for (var marker : markers) {
            Vec3 normal = marker.b().subtract(marker.a()).cross(marker.c().subtract(marker.a())).normalize();
            if (Math.abs(normal.y) < MIN_SURFACE_UP) continue; // A falling sheet has no swimmable column.
            if (normal.y < 0) normal = normal.reverse();
            projected.add(marker);
            var surface = new Surface(marker, normal);
            for (int x = section(surface.minX()); x <= section(surface.maxX()); x++) {
                for (int z = section(surface.minZ()); z <= section(surface.maxZ()); z++) {
                    chunks.computeIfAbsent(ChunkPos.asLong(x, z), key -> new ArrayList<>()).add(surface);
                }
            }
        }
        ceilings = List.copyOf(projected);
    }

    public List<TriangleMesh.Triangle> ceilings() {
        return ceilings;
    }

    private record Surface(TriangleMesh.Triangle triangle, Vec3 normal) {
        double minX() { return Math.min(triangle.a().x, Math.min(triangle.b().x, triangle.c().x)); }
        double maxX() { return Math.max(triangle.a().x, Math.max(triangle.b().x, triangle.c().x)); }
        double minZ() { return Math.min(triangle.a().z, Math.min(triangle.b().z, triangle.c().z)); }
        double maxZ() { return Math.max(triangle.a().z, Math.max(triangle.b().z, triangle.c().z)); }

        double ceiling(double x, double z) {
            var a = triangle.a();
            var b = triangle.b();
            var c = triangle.c();
            double abX = b.x - a.x, abZ = b.z - a.z, acX = c.x - a.x, acZ = c.z - a.z;
            double area = abX * acZ - abZ * acX;
            double u = ((x - a.x) * acZ - (z - a.z) * acX) / area;
            double v = (abX * (z - a.z) - abZ * (x - a.x)) / area;
            return u < -EPSILON || v < -EPSILON || u + v > 1 + EPSILON
                    ? Double.NaN : a.y + u * (b.y - a.y) + v * (c.y - a.y);
        }

        Vec3 current() {
            // The horizontal component of the upward normal points downhill.
            Vec3 downhill = new Vec3(normal.x, 0, normal.z);
            return downhill.lengthSqr() < MIN_CURRENT_SLOPE * MIN_CURRENT_SLOPE
                    ? Vec3.ZERO : downhill.scale(MAX_CURRENT);
        }
    }

    private static int section(double coordinate) {
        return SectionPos.blockToSectionCoord(Mth.floor(coordinate));
    }

    @Override
    public boolean contains(Vec3 point) {
        return contact(point.x, point.z, point.y, point.y) != null;
    }

    @Override
    public @Nullable Contact contact(AABB body) {
        double x = (body.minX + body.maxX) * .5, z = (body.minZ + body.maxZ) * .5;
        Contact best = contact(x, z, body.minY, body.maxY);
        // Sample inside the footprint so banks do not depend on a single block center.
        for (double sampleX : new double[] {body.minX, body.maxX}) {
            for (double sampleZ : new double[] {body.minZ, body.maxZ}) {
                var sample = contact(sampleX, sampleZ, body.minY, body.maxY);
                if (sample != null && (best == null || sample.depth() > best.depth())) best = sample;
            }
        }
        return best;
    }

    private @Nullable Contact contact(double x, double z, double bottom, double top) {
        var candidates = chunks.get(ChunkPos.asLong(section(x), section(z)));
        Contact best = null;
        for (var candidate : candidates == null ? List.<Surface>of() : candidates) {
            double ceiling = candidate.ceiling(x, z);
            if (!Double.isFinite(ceiling) || ceiling <= bottom || ceiling - MAX_BED_SEARCH >= top
                    || best != null && ceiling - bottom <= best.depth()) continue;
            var bed = solids.clip(new Vec3(x, ceiling + EPSILON, z),
                    new Vec3(x, ceiling - MAX_BED_SEARCH, z)).orElse(null);
            if (bed != null && bed.normal().y >= MIN_BED_UP && ceiling - bed.point().y >= MIN_DEPTH
                    && top > bed.point().y) {
                best = new Contact(ceiling - bottom, candidate.current());
            }
        }
        for (var passage : passages) {
            double depth = passage.depth(x, z, bottom, top);
            if (depth > 0 && (best == null || depth > best.depth())) best = new Contact(depth, Vec3.ZERO);
        }
        return best;
    }
}
