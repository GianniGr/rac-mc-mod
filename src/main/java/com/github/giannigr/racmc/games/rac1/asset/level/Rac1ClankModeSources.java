package com.github.giannigr.racmc.games.rac1.asset.level;

import static com.github.giannigr.racmc.games.rac1.asset.level.Rac1LevelBytes.require;

import com.github.giannigr.racmc.games.rac1.asset.AssetFormatException;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Cuboid;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Moby;
import com.github.giannigr.racmc.games.rac1.asset.level.Rac1Gameplay.Parameters;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Class-specific source evidence only. A decoded row is not a loaded actor or a fitted pose. */
public final class Rac1ClankModeSources {
    public static final int O2_MASK_ITEM = 6;

    private static final int BLARG = 6;
    private static final int ORXON = 10;
    private static final int SECTION = 22;
    private static final int CLANK_BODY = 87;
    private static final int CHECKPOINT = 805;
    private static final int GADGETBOT = 857;
    private static final int PAD = 1302;

    private final int levelNumber;
    private final Rac1Gameplay gameplay;

    public Rac1ClankModeSources(int levelNumber, Rac1Gameplay gameplay) {
        this.levelNumber = levelNumber;
        this.gameplay = Objects.requireNonNull(gameplay);
    }

    public record PoseLink(int cuboidIndex, Optional<Cuboid> pose) {}
    public record CheckpointPair(Moby first, Moby alternate) {}
    public record Section(Moby controller, Moby clankBody, PoseLink ratchetReturn, PoseLink firstClank,
                          PoseLink alternateClank, Optional<CheckpointPair> checkpoints) {}

    public sealed interface StationSearch permits RunList, StationGroup {}
    public enum RunList implements StationSearch { INSTANCE }

    /** The source identity matters even when two archives use the same group and placement numbers. */
    public record StationGroup(Rac1ClankModeSources source, int index, List<Moby> orderedMembers)
            implements StationSearch {
        public StationGroup { orderedMembers = List.copyOf(orderedMembers); }
    }

    public record Gadgetbot(Rac1ClankModeSources source, Moby placement, StationSearch stationSearch) {}

    /** Remaining is the raw +0x14 word; retail initializes the mutable counter from required on pad state 0. */
    public record BotPad(Rac1ClankModeSources source, Moby placement, List<Optional<Moby>> targetSlots,
                         int required, int remainingWord) {
        public BotPad { targetSlots = List.copyOf(targetSlots); }
    }

    // ReRAC ae1e343 clank_section.rs; OpenRAC 84bd565 PAL L10 platforms_doors_and_bombthrower.c:395–505.
    public Section section(int row) throws AssetFormatException {
        require(levelNumber == ORXON, "Class 22 Clank section is only sourced on Orxon");
        var controller = placement(row, SECTION);
        var parameters = parameters(controller);
        var body = link(controller, parameters, 0).orElseThrow(
                () -> new AssetFormatException("RaC1 Clank section has no linked body"));
        require(body.classId() == CLANK_BODY, "Clank section body must be class 87");
        int firstCheckpoint = parameters.word(0x18);
        int alternateCheckpoint = parameters.word(0x1c);
        var checkpoints = Optional.<CheckpointPair>empty();
        if (firstCheckpoint != -1 && alternateCheckpoint != -1) {
            var first = link(controller, parameters, 0x18).orElseThrow();
            var alternate = link(controller, parameters, 0x1c).orElseThrow();
            if (first.classId() == CHECKPOINT && alternate.classId() == CHECKPOINT && first.row() != alternate.row()) {
                checkpoints = Optional.of(new CheckpointPair(first, alternate));
            }
        }
        return new Section(controller, body, pose(parameters.word(4)), pose(parameters.word(8)),
                pose(parameters.word(0x14)), checkpoints);
    }

    // ReRAC ae1e343 blarg_gadgetbot.rs: +0x30c selects a MOBY group or the run list.
    public Gadgetbot gadgetbot(int row) throws AssetFormatException {
        requireBotLevel();
        var bot = placement(row, GADGETBOT);
        int group = parameters(bot).word(0x30c);
        if (group == -1) return new Gadgetbot(this, bot, RunList.INSTANCE);
        var rows = gameplay.mobyGroup(group).value().orElseThrow(
                () -> new AssetFormatException("RaC1 Gadgetbot station group is absent"));
        require(new HashSet<>(rows).size() == rows.size(), "Duplicate Gadgetbot station group member");
        var members = rows.stream().map(gameplay.mobys()::get).toList();
        return new Gadgetbot(this, bot, new StationGroup(this, group, members));
    }

    // OpenRAC 84bd565 PAL shared/space_commando_and_door_lock.c:1171–1249, 1310–1328.
    public BotPad pad(int row) throws AssetFormatException {
        requireBotLevel();
        var pad = placement(row, PAD);
        var parameters = parameters(pad);
        var targets = new ArrayList<Optional<Moby>>(4);
        for (int field = 0; field < 0x10; field += Integer.BYTES) {
            targets.add(link(pad, parameters, field));
        }
        return new BotPad(this, pad, targets, parameters.word(0x10), parameters.word(0x14));
    }

    private void requireBotLevel() throws AssetFormatException {
        require(levelNumber == BLARG || levelNumber == ORXON, "Gadgetbot and pad layout is scoped to Blarg and Orxon");
    }

    private Moby placement(int row, int classId) throws AssetFormatException {
        require(row >= 0 && row < gameplay.mobys().size(), "Placement row out of range");
        var placement = gameplay.mobys().get(row);
        require(placement.classId() == classId, "Unexpected placement class; expected " + classId);
        return placement;
    }

    private Parameters parameters(Moby moby) throws AssetFormatException {
        return gameplay.parameters(moby.parameterIndex()).value().orElseThrow(
                () -> new AssetFormatException("RaC1 Clank mode PVAR record is absent"));
    }

    private Optional<Moby> link(Moby owner, Parameters parameters, int field) throws AssetFormatException {
        var link = gameplay.parameterMobyLink(owner.parameterIndex(), field, parameters.word(field));
        require(link.state() != Rac1Gameplay.LinkState.MISSING, "Clank mode MOBY fixup is absent at +" + field);
        return link.value();
    }

    private PoseLink pose(int index) {
        try {
            return new PoseLink(index, gameplay.cuboid(index).value());
        } catch (AssetFormatException malformed) {
            // Preserve the branch operand so a bad unselected pose cannot hide a valid selected pose.
            return new PoseLink(index, Optional.empty());
        }
    }
}
