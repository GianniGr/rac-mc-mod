package com.github.giannigr.racmc.levels.rac1.novalis.mechanism;

import com.github.giannigr.racmc.gameplay.crank.CrankPlacement;
import com.github.giannigr.racmc.gameplay.mechanism.MechanismTrack;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankSources;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankSources.Census;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankSources.EulerX;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankSources.Group;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankSources.Problem;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1CrankSources.Translation;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.LinkState;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Moby;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Point;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Data;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisCranks;
import com.github.giannigr.racmc.levels.rac1.novalis.NovalisLevel;
import com.github.giannigr.racmc.levels.rac1.novalis.mechanism.NovalisMechanismTracks.Receiver;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Source/geometry parity for the incumbent L01 footprint; no world or registration access. */
public final class NovalisCrankSourceFit {
    // The incumbent decimal literals and binary32 source fields round slightly differently.
    private static final double FIT_EPSILON = 1e-4;
    private static final String PREFIX = "novalis-cranks/";
    private static final Map<ResourceLocation, Receiver> LEGACY_RECEIVERS =
            NovalisMechanismTracks.RECEIVERS.stream().collect(Collectors.toUnmodifiableMap(
                    receiver -> NovalisCranks.id(receiver.placement()), Function.identity()));

    public record TranslationFit(ResourceLocation crankId, List<Receiver> receivers) {
        public TranslationFit { receivers = List.copyOf(receivers); }
    }

    public record Staged(Census census, List<TranslationFit> translationFits) {
        public Staged { translationFits = List.copyOf(translationFits); }
    }

    private NovalisCrankSourceFit() {}

    /**
     * Call from preparation holding the verified L01 source and admitted profile. The serialized
     * owner retains that provenance and all runtime checks; this result provides no admission.
     */
    public static Data<Staged> stage(Rac1Gameplay gameplay) {
        var census = Rac1CrankSources.inspect(gameplay);
        var groups = census.groups().stream().collect(Collectors.toMap(
                group -> NovalisCranks.id(group.crank().placement().row()), Function.identity()));
        var coverage = new ArrayList<Coverage>();
        var fits = new ArrayList<TranslationFit>();
        boolean ambiguous = census.unlinked().stream().anyMatch(receiver ->
                receiver.problem().orElseThrow() != Problem.AUTHORED_NONE);
        for (var crank : NovalisCranks.PLACEMENTS) {
            coverage.add(compare(crank, groups.remove(crank.id()), ambiguous, fits));
        }
        for (var group : census.groups()) {
            int row = group.crank().placement().row();
            var id = NovalisCranks.id(row);
            if (groups.containsKey(id)) {
                coverage.add(new Coverage(PREFIX + id.getPath(), Support.UNRESOLVED, "No incumbent fit for this crank"));
            }
        }
        for (var receiver : census.unlinked()) {
            Problem problem = receiver.problem().orElseThrow();
            var support = problem == Problem.AUTHORED_NONE ? Support.SCENERY_ONLY : Support.UNRESOLVED;
            coverage.add(new Coverage(PREFIX + "receiver-" + receiver.placement().row(), support, problem.name()));
        }
        coverage.add(new Coverage(PREFIX + "admission", Support.UNRESOLVED,
                "Static geometry evidence only; other receiver classes and visit/progression admission are unverified"));
        return new Data<>(new Staged(census, fits), coverage);
    }

    private static Coverage compare(CrankPlacement incumbent, Group group, boolean ambiguous,
                                    List<TranslationFit> fits) {
        String scope = PREFIX + incumbent.id().getPath();
        if (group == null) return new Coverage(scope, Support.UNRESOLVED, "Incumbent crank row missing");
        if (group.crank().problem().isPresent()) {
            return new Coverage(scope, Support.UNRESOLVED, "Crank: " + group.crank().problem().orElseThrow());
        }
        var settings = group.crank().settings().orElseThrow();
        Moby crank = group.crank().placement();
        if (!near(world(crank.pivot()), incumbent.anchor()) || !upright(crank)
                || Math.abs(Mth.wrapDegrees(NovalisLevel.sourceToWorldYaw(crank.rotation().z())
                    - incumbent.restYaw())) > FIT_EPSILON || settings.turns() != incumbent.turns()) {
            return new Coverage(scope, Support.UNRESOLVED, "Crank pose or turns differ");
        }
        var receivers = group.receivers().stream().collect(Collectors.toMap(
                receiver -> NovalisCranks.id(receiver.placement().row()), Function.identity()));
        if (receivers.size() != incumbent.targets().size() || !receivers.keySet().containsAll(incumbent.targets())) {
            return new Coverage(scope, Support.UNRESOLVED, "Whole receiver roster differs");
        }
        var translated = new ArrayList<Receiver>();
        boolean rotation = false;
        // The incumbent sweep uses this order. Source receiver order is placement order.
        for (var target : incumbent.targets()) {
            var receiver = receivers.get(target);
            int row = receiver.placement().row();
            if (receiver.problem().isPresent()) {
                return new Coverage(scope, Support.UNRESOLVED,
                        "Receiver " + row + ": " + receiver.problem().orElseThrow());
            }
            var legacy = LEGACY_RECEIVERS.get(target);
            var pose = matchingPose(crank.row(), receiver.placement(), legacy);
            if (pose == null) return new Coverage(scope, Support.UNRESOLVED, "Receiver " + row + " pose/class differs");
            switch (receiver.motion().orElseThrow()) {
                case Translation end -> {
                    Point start = receiver.placement().pivot();
                    var shift = NovalisLevel.sourceToWorldDirection(
                            end.endX() - (double) start.x(), end.endY() - (double) start.y(), 0)
                            .scale(NovalisLevel.BLOCKS_PER_SOURCE_UNIT);
                    if (!near(shift, legacy.track().translation())) {
                        return new Coverage(scope, Support.UNRESOLVED, "Receiver " + row + " endpoint differs");
                    }
                    var track = new MechanismTrack(pose, shift, 0, legacy.track().localPieces());
                    translated.add(new Receiver(row, legacy.sourceClass(), crank.row(), track));
                }
                case EulerX end -> {
                    double angle = Mth.wrapDegrees((double) end.endDegrees());
                    if (Math.abs(Math.toRadians(angle) - legacy.track().localXRotation()) > FIT_EPSILON) {
                        return new Coverage(scope, Support.UNRESOLVED, "Receiver " + row + " Euler-X target differs");
                    }
                    rotation = true;
                }
            }
        }
        if (rotation) {
            return new Coverage(scope, Support.UNSUPPORTED, "Whole roster matches; Euler-X requires a separate adapter");
        }
        if (ambiguous || settings.camera().lookup().state() == LinkState.MISSING
                || settings.checkpoint().lookup().state() == LinkState.MISSING) {
            return new Coverage(scope, Support.UNRESOLVED, "Unresolved receiver ownership or cuboid reference");
        }
        if (settings.rearm() != 0 || settings.checkpoint().lookup().state() == LinkState.PRESENT) {
            return new Coverage(scope, Support.UNSUPPORTED, "Checkpoint or rearm behavior requires a separate adapter");
        }
        fits.add(new TranslationFit(incumbent.id(), translated));
        return new Coverage(scope, Support.SCENERY_ONLY, "Whole translating roster fits; staged geometry only");
    }

    private static MechanismTrack.Pose matchingPose(int crank, Moby receiver, Receiver legacy) {
        if (legacy == null || legacy.crankPlacement() != crank || receiver.classId() != legacy.sourceClass()
                || !upright(receiver) || receiver.scale() <= 0) return null;
        double yaw = receiver.rotation().z();
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        var pose = new MechanismTrack.Pose(world(receiver.pivot()),
                NovalisLevel.sourceToWorldDirection(cos, sin, 0),
                NovalisLevel.sourceToWorldDirection(-sin, cos, 0),
                NovalisLevel.sourceToWorldDirection(0, 0, 1),
                receiver.scale() * NovalisLevel.BLOCKS_PER_SOURCE_UNIT);
        var expected = legacy.track().rest();
        return near(pose.pivot(), expected.pivot()) && near(pose.axisX(), expected.axisX())
                && near(pose.axisY(), expected.axisY()) && Math.abs(pose.scale() - expected.scale()) <= FIT_EPSILON
                ? pose : null;
    }

    private static boolean upright(Moby placement) {
        return placement.rotation().x() == 0 && placement.rotation().y() == 0;
    }

    private static Vec3 world(Point point) {
        return NovalisLevel.sourceToWorld(point.x(), point.y(), point.z());
    }

    private static boolean near(Vec3 first, Vec3 second) {
        return first.distanceToSqr(second) <= FIT_EPSILON * FIT_EPSILON;
    }
}
