package com.github.giannigr.racmc.gameplay.encounter;

import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Completion;
import com.github.giannigr.racmc.gameplay.encounter.AuthoredEncounters.Group;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKey;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.AuthoredKind;
import com.github.giannigr.racmc.levels.loading.EnemyEncounterContract.SourceNamespace;
import com.github.giannigr.racmc.levels.loading.LevelLoader.Game;
import com.github.giannigr.racmc.levels.loading.LevelLoader.LevelId;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import net.minecraft.core.UUIDUtil;

/** Pure save boundary; an adapter must serialize transitions against the latest committed ledger. */
public final class EncounterProgress {
    private static final int VERSION = 1;
    private static final Codec<String> ID = Codec.STRING.validate(id -> id.isBlank()
            ? DataResult.error(() -> "Blank encounter identity") : DataResult.success(id));
    private static final Codec<Game> GAME = Codec.STRING.comapFlatMap(name -> Arrays.stream(Game.values())
            .filter(game -> game.name().equals(name)).findFirst().map(DataResult::success)
            .orElseGet(() -> DataResult.error(() -> "Unknown encounter source game")), Game::name);
    private static final Codec<LevelId> LEVEL = RecordCodecBuilder.create(instance -> instance.group(
            GAME.fieldOf("game").forGetter(LevelId::game),
            Codec.intRange(0, Integer.MAX_VALUE).fieldOf("archive").forGetter(LevelId::number)
    ).apply(instance, LevelId::new));
    private static final Codec<SourceNamespace> SOURCE = RecordCodecBuilder.create(instance -> instance.group(
            LEVEL.fieldOf("level").forGetter(SourceNamespace::level),
            ID.fieldOf("edition").forGetter(SourceNamespace::verifiedEdition)
    ).apply(instance, SourceNamespace::new));
    private static final Codec<Group> GROUP = RecordCodecBuilder.create(instance -> instance.group(
            SOURCE.fieldOf("source").forGetter(Group::source),
            ID.fieldOf("id").forGetter(group -> group.key().id())
    ).apply(instance, (source, id) -> new Group(source, new AuthoredKey(source.level(), AuthoredKind.GROUP, id))));

    public record Mission(Group prerequisite, AuthoredKey key, String grant) {
        private static final Codec<Mission> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                GROUP.fieldOf("group").forGetter(Mission::prerequisite),
                ID.fieldOf("id").forGetter(mission -> mission.key().id()),
                ID.fieldOf("grant").forGetter(Mission::grant)
        ).apply(instance, (group, id, grant) -> new Mission(group,
                new AuthoredKey(group.source().level(), AuthoredKind.MISSION, id), grant)));

        public Mission {
            if (key.kind() != AuthoredKind.MISSION || !key.level().equals(prerequisite.source().level())
                    || grant.isBlank()) throw new IllegalArgumentException("Invalid authored mission scope");
        }

        private MissionScope scope() { return new MissionScope(prerequisite.source(), key); }
    }

    private record MissionScope(SourceNamespace source, AuthoredKey key) {}

    private record Receipt(Mission mission, UUID player) {
        private static final Codec<Receipt> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Mission.CODEC.fieldOf("mission").forGetter(Receipt::mission),
                UUIDUtil.CODEC.fieldOf("player").forGetter(Receipt::player)
        ).apply(instance, Receipt::new));
    }

    /** All fields are required. Absence of the whole ledger in a legacy save supplies no authorization. */
    public static final Codec<EncounterProgress> CODEC = RecordCodecBuilder.<EncounterProgress>create(
            instance -> instance.group(
                    Codec.intRange(VERSION, VERSION).fieldOf("version").forGetter(progress -> VERSION),
                    GROUP.listOf().fieldOf("completed_groups").forGetter(progress -> progress.groups),
                    Mission.CODEC.listOf().fieldOf("completed_missions").forGetter(progress -> progress.missions),
                    Receipt.CODEC.listOf().fieldOf("receipts").forGetter(progress -> progress.receipts)
            ).apply(instance, (version, groups, missions, receipts) -> new EncounterProgress(groups, missions, receipts))
    ).validate(EncounterProgress::validate);

    private final List<Group> groups;
    private final List<Mission> missions;
    private final List<Receipt> receipts;

    private EncounterProgress(List<Group> groups, List<Mission> missions, List<Receipt> receipts) {
        this.groups = List.copyOf(groups);
        this.missions = List.copyOf(missions);
        this.receipts = List.copyOf(receipts);
    }

    /** Only for an explicitly admitted new ledger; never a fallback for absent or invalid saves. */
    public static EncounterProgress newLedger() {
        return new EncounterProgress(List.of(), List.of(), List.of());
    }

    public EncounterProgress recordGroup(Completion proof) {
        var group = proof.group();
        return groups.contains(group) ? this : new EncounterProgress(appended(groups, group), missions, receipts);
    }

    /** A committed successful transition is the shared mission effect boundary. */
    public Optional<EncounterProgress> completeMission(Mission mission, BooleanSupplier serverGate) {
        if (!groups.contains(mission.prerequisite())
                || missions.stream().anyMatch(done -> done.scope().equals(mission.scope()))
                || !serverGate.getAsBoolean()) return Optional.empty();
        return Optional.of(new EncounterProgress(groups, appended(missions, mission), receipts));
    }

    /** Returns a receipt transition only. The server verifies the participant and grant eligibility. */
    public Optional<EncounterProgress> claim(Mission mission, UUID serverPlayer, Predicate<UUID> eligibleParticipant) {
        var receipt = new Receipt(mission, Objects.requireNonNull(serverPlayer));
        if (!missions.contains(mission) || receipts.contains(receipt)
                || !eligibleParticipant.test(serverPlayer)) return Optional.empty();
        return Optional.of(new EncounterProgress(groups, missions, appended(receipts, receipt)));
    }

    private DataResult<EncounterProgress> validate() {
        if (groups.stream().distinct().count() != groups.size()
                || missions.stream().map(Mission::scope).distinct().count() != missions.size()
                || receipts.stream().distinct().count() != receipts.size()
                || missions.stream().anyMatch(mission -> !groups.contains(mission.prerequisite()))
                || receipts.stream().anyMatch(receipt -> !missions.contains(receipt.mission()))) {
            return DataResult.error(() -> "Duplicate or disconnected encounter progress");
        }
        return DataResult.success(this);
    }

    private static <T> List<T> appended(List<T> current, T entry) {
        var next = new ArrayList<>(current);
        next.add(entry);
        return next;
    }
}
