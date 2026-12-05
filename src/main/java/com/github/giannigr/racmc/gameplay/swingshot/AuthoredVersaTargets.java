package com.github.giannigr.racmc.gameplay.swingshot;

import com.github.giannigr.racmc.levels.rac1.aridia.AridiaVersaTargets;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1ArtLevel;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelArt;
import com.github.giannigr.racmc.games.rac1.asset.level.RilgarSewerMedia;
import com.github.giannigr.racmc.gameplay.collision.rac1.OriginalCollisionProfile;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanVersaTargets;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Versa-Target enrollment for one original collision profile, in authored order. */
public record AuthoredVersaTargets(Rac1ArtLevel artLevel, OriginalCollisionProfile profile, long identityNamespace,
                                  PointTransform sourceToWorld, List<Entry> entries) {
    public AuthoredVersaTargets {
        entries = List.copyOf(entries);
    }

    @FunctionalInterface
    public interface PointTransform {
        Vec3 apply(double x, double y, double z);
    }

    public record Entry(int row, SwingshotTarget.Kind kind, Vec3 sourcePivot, OptionalInt uid) {
        public Entry(int row, SwingshotTarget.Kind kind, double x, double y, double z) {
            this(row, kind, new Vec3(x, y, z), OptionalInt.empty());
        }

        public Entry(int row, int uid, SwingshotTarget.Kind kind, double x, double y, double z) {
            this(row, kind, new Vec3(x, y, z), OptionalInt.of(uid));
        }

        public boolean matches(Rac1LevelArt.Transform pose) {
            return matchesPivot(pose.x(), pose.y(), pose.z());
        }

        public boolean matchesPivot(double x, double y, double z) {
            // The archive stores IEEE float pivots; retain the deployed double anchors.
            return (float) sourcePivot.x == x && (float) sourcePivot.y == y && (float) sourcePivot.z == z;
        }

        public boolean matchesIdentityWord(int identityWord) {
            // +0x0c is a UID only for bindings with independently established UID evidence.
            return uid.isEmpty() || uid.getAsInt() == identityWord;
        }
    }

    private static List<AuthoredVersaTargets> levels() {
        return List.of(AridiaVersaTargets.PLACEMENTS, KerwanVersaTargets.PLACEMENTS);
    }

    public static AuthoredVersaTargets forArt(Rac1ArtLevel level) {
        if (level == Rac1ArtLevel.RILGAR_RACE_COURSE) return RilgarSewerMedia.PLACEMENTS;
        return levels().stream().filter(input -> input.artLevel == level).findFirst().orElse(null);
    }

    public static AuthoredVersaTargets forProfile(OriginalCollisionProfile profile) {
        return levels().stream().filter(input -> input.profile == profile).findFirst().orElse(null);
    }

    public Entry entryAt(int row) {
        for (var entry : entries) {
            if (entry.row() == row) return entry;
        }
        return null;
    }

    public SwingshotTarget forInstance(Rac1LevelArt.Instance instance) {
        if (instance.key().kind() != Rac1LevelArt.SceneryKind.MOBY) return null;
        var entry = entryAt(instance.id());
        return entry != null && instance.key().id() == entry.kind().classId() && entry.matches(instance.transform())
                ? target(entry) : null;
    }

    public List<SwingshotTarget> targets() {
        return entries.stream().map(this::target).toList();
    }

    public SwingshotTarget target(Entry entry) {
        var source = entry.sourcePivot();
        var anchor = sourceToWorld.apply(source.x, source.y, source.z);
        return new SwingshotTarget(new SwingshotTarget.Identity(profile.level(), BlockPos.containing(anchor),
                new UUID(identityNamespace, entry.row())), entry.kind(), anchor);
    }
}
