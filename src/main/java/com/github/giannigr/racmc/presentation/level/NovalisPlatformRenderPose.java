package com.github.giannigr.racmc.presentation.level;

import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.Instance;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt.SceneryKind;
import com.github.giannigr.racmc.presentation.level.NovalisLevelScene.Part;
import com.github.giannigr.racmc.gameplay.movers.platform.NovalisPlatformEntity;
import com.github.giannigr.racmc.gameplay.movers.platform.PlatformRoute;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Reposition the verified local instance by the tracked native support pose. */
final class NovalisPlatformRenderPose {
    record Anchor(int placement, Vec3 authoredPivot, boolean showUntracked) {
        Anchor(int placement, Vec3 authoredPivot) {
            this(placement, authoredPivot, true);
        }

        @Nullable Vec3 translation(Map<Integer, Vec3> tracking) {
            Vec3 deck = tracking.get(placement);
            return deck == null ? null : deck.subtract(authoredPivot);
        }
    }

    private final Anchor[] anchors;
    private final Vec3[] offsets;
    private final boolean[] trackedOnce;
    private final int[] movingOrdinals;
    private final Set<Integer> originalPlacements;

    NovalisPlatformRenderPose(int partCount, Map<Integer, Anchor> movingAnchors) {
        anchors = new Anchor[partCount];
        offsets = new Vec3[partCount];
        movingAnchors.forEach((ordinal, anchor) -> anchors[ordinal] = anchor);
        trackedOnce = new boolean[partCount];
        movingOrdinals = movingAnchors.keySet().stream().mapToInt(Integer::intValue).toArray();
        originalPlacements = movingAnchors.values().stream().map(Anchor::placement).collect(Collectors.toUnmodifiableSet());
    }

    Set<Integer> originalPlacements() {
        return originalPlacements;
    }

    void sample(Map<Integer, Vec3> tracking, java.util.function.IntPredicate requiresTrackedPose) {
        for (int ordinal : movingOrdinals) {
            Vec3 offset = anchors[ordinal].translation(tracking);
            if (offset != null) trackedOnce[ordinal] = true;
            // The authored rest art covers first tracking. Losing a known body must not restore a stale rest pose.
            offsets[ordinal] = offset == null && !trackedOnce[ordinal] && anchors[ordinal].showUntracked()
                    && !requiresTrackedPose.test(anchors[ordinal].placement()) ? Vec3.ZERO : offset;
        }
    }

    boolean moves(Part part) {
        return anchors[part.ordinal()] != null;
    }

    @Nullable Vec3 offset(Part part) {
        return moves(part) ? offsets[part.ordinal()] : Vec3.ZERO;
    }

    @Nullable Part atTrackedPose(Part part) {
        if (!moves(part)) return part;
        Vec3 offset = offset(part);
        if (offset == null) return null;
        if (offset.equals(Vec3.ZERO)) return part;
        AABB bounds = part.bounds().move(offset);
        return new Part(part.ordinal(), bounds, part.visibilityBit(), part.drawDistance());
    }

    static @Nullable PlatformRoute matches(Instance instance) {
        if (instance.key().kind() != SceneryKind.MOBY) return null;
        var route = PlatformRoute.byPlacement(instance.id());
        return route != null && instance.key().id() == route.sourceClass() ? route : null;
    }

    static Map<Integer, Vec3> tracking(ClientLevel level, float partialTick) {
        var centers = new HashMap<Integer, Vec3>();
        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof NovalisPlatformEntity deck && !deck.isRemoved()) {
                var route = deck.route();
                if (route != null) centers.put(route.placement(), deck.getPosition(partialTick));
            }
        }
        return centers;
    }
}
