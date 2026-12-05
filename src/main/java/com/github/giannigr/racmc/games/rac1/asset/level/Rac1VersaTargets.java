package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.levels.loading.LevelLoader.Support.PLAYABLE;
import static com.github.giannigr.racmc.levels.loading.LevelLoader.Support.SCENERY_ONLY;
import static com.github.giannigr.racmc.levels.loading.LevelLoader.Support.UNRESOLVED;
import static com.github.giannigr.racmc.levels.loading.LevelLoader.Support.UNSUPPORTED;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets;
import com.github.giannigr.racmc.gameplay.swingshot.AuthoredVersaTargets.Entry;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotTarget.Kind;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Coverage;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Data;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Support;
import java.util.ArrayList;
import net.minecraft.world.phys.AABB;

/** Stages ordinary static RaC1 Versa-Targets for an already verified source/profile pairing. */
public final class Rac1VersaTargets {
    // ReRAC ae1e3432, hero/swingshot.rs (Record) and moby_update/classes/swing_target.rs (activation).
    private static final int PARAMETER_BYTES = 0x40;
    private static final int NONE = -1;

    public enum Gate { MISSION, LINKED_OBJECT }
    public enum GateState { SATISFIED, BLOCKED, UNRESOLVED }

    @FunctionalInterface
    public interface GateEvidence {
        GateEvidence NONE = (moby, gate, operand) -> GateState.UNRESOLVED;

        /**
         * Resolve the authored operand in this source and current progression snapshot, including
         * its reference bounds and any source-specific link mapping.
         * For a linked object, SATISFIED requires a verified link and removal of that actor.
         * An absent mapping, an unloaded actor, and an unimplemented mechanic are unresolved.
         */
        GateState state(Rac1Gameplay.Moby moby, Gate gate, int operand);
    }

    private Rac1VersaTargets() {}

    /**
     * Enumerates supported classes in archive order. The binding supplies the profile, transform and
     * stable namespace; optional pinned entries keep deployed pivots and check known UIDs. It does
     * not select an edition or install targets. Only use the staged catalog where the edition,
     * collision, and matching client art can all be admitted with the same placements.
     */
    public static Data<AuthoredVersaTargets> discover(Rac1Gameplay gameplay, AuthoredVersaTargets binding,
            GateEvidence evidence) {
        var entries = new ArrayList<Entry>();
        var coverage = new ArrayList<Coverage>();
        for (var moby : gameplay.mobys()) {
            var pin = binding.entryAt(moby.row());
            var kind = kind(moby.classId());
            if (kind == null && pin == null) continue;

            var pivot = moby.pivot();
            var entry = pin == null ? new Entry(moby.row(), kind, pivot.x(), pivot.y(), pivot.z()) : pin;
            Coverage result;
            try {
                result = resolve(gameplay, binding, evidence, moby, kind, entry);
            } catch (AssetFormatException malformed) {
                result = coverage(moby.row(), UNRESOLVED, malformed.getMessage());
            }
            coverage.add(result);
            if (result.support() == PLAYABLE) entries.add(entry);
        }
        for (var pin : binding.entries()) {
            if (pin.row() >= gameplay.mobys().size()) {
                coverage.add(coverage(pin.row(), UNRESOLVED, "Pinned Versa-Target row is missing"));
            }
        }
        return new Data<>(new AuthoredVersaTargets(binding.artLevel(), binding.profile(),
                binding.identityNamespace(), binding.sourceToWorld(), entries), coverage);
    }

    private static Coverage resolve(Rac1Gameplay gameplay, AuthoredVersaTargets binding, GateEvidence evidence,
            Rac1Gameplay.Moby moby, Kind kind, Entry entry) throws AssetFormatException {
        int row = moby.row();
        var pivot = moby.pivot();
        if (kind != entry.kind() || !entry.matchesPivot(pivot.x(), pivot.y(), pivot.z())
                || !entry.matchesIdentityWord(moby.identityWord())) {
            return coverage(row, UNRESOLVED, "Pinned Versa-Target class, pivot or UID does not match");
        }
        if (moby.scale() <= 0 || moby.scale() > 16 || moby.mode() != 0
                || moby.visitFlags() != 0 || moby.rootedWord() != 0) {
            return coverage(row, UNSUPPORTED, "Unsupported Versa-Target placement flags or scale");
        }
        var lookup = gameplay.parameters(moby.parameterIndex());
        if (lookup.state() != Rac1Gameplay.LinkState.PRESENT) {
            return coverage(row, UNRESOLVED, "Missing Versa-Target parameters: " + lookup.state());
        }
        var params = lookup.value().orElseThrow();
        if (params.size() < PARAMETER_BYTES) {
            return coverage(row, UNRESOLVED, "Truncated Versa-Target parameters");
        }
        if (params.size() != PARAMETER_BYTES || params.word(0) != (kind == Kind.SWING ? 1 : 0)) {
            return coverage(row, UNSUPPORTED, "Unsupported Versa-Target parameter layout or kind");
        }
        int mission = params.word(0x30);
        int linkedObject = params.word(0x3c);
        int exclusionCuboid = params.word(0x1c);
        float reach = params.floatWord(0x20);
        if (mission < NONE || linkedObject < NONE || exclusionCuboid < NONE || !Float.isFinite(reach)) {
            return coverage(row, UNRESOLVED, "Malformed Versa-Target gate or reach");
        }
        if (exclusionCuboid != NONE || reach != 0) {
            return coverage(row, UNSUPPORTED, "Versa-Target needs an authored exclusion cuboid or reach adapter");
        }
        var source = entry.sourcePivot();
        var anchor = binding.sourceToWorld().apply(source.x, source.y, source.z);
        if (!Double.isFinite(anchor.x) || !Double.isFinite(anchor.y) || !Double.isFinite(anchor.z)) {
            return coverage(row, UNRESOLVED, "Nonfinite transformed Versa-Target anchor");
        }
        if (!binding.profile().footprint().contains(new AABB(anchor, anchor))) {
            return coverage(row, SCENERY_ONLY, "Versa-Target anchor is outside the profile footprint");
        }

        // A proven removal clears the waiting state, even with a mission operand. A live or
        // unresolved object still prevents activation after the mission operand has been cleared.
        Gate gate = linkedObject == NONE ? Gate.MISSION : Gate.LINKED_OBJECT;
        int operand = linkedObject == NONE ? mission : linkedObject;
        if (operand != NONE) {
            switch (evidence.state(moby, gate, operand)) {
                case BLOCKED -> { return coverage(row, SCENERY_ONLY, "Gated by " + gate + " " + operand); }
                case UNRESOLVED -> { return coverage(row, UNRESOLVED, "Unresolved " + gate + " " + operand); }
                case SATISFIED -> { }
            }
        }
        return coverage(row, PLAYABLE, "Verified " + kind + " Versa-Target");
    }

    private static Kind kind(int classId) {
        if (classId == Kind.PULL.classId()) return Kind.PULL;
        if (classId == Kind.SWING.classId()) return Kind.SWING;
        return null;
    }

    private static Coverage coverage(int row, Support support, String detail) {
        return new Coverage("versa-target:" + row, support, detail);
    }
}
