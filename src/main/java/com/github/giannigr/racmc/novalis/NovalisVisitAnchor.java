package com.github.giannigr.racmc.novalis;

import com.github.giannigr.racmc.aridia.AridiaLevel;
import com.github.giannigr.racmc.kerwan.KerwanLevel;
import com.github.giannigr.racmc.rilgar.RilgarRaceCourse;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/** Saved expedition phase paired with the original Overworld stand; no client or exterior coordinates. */
record NovalisVisitAnchor(NovalisReturnAnchor overworld, Phase phase) {
    private static final int SHIP_VISIT_VERSION = 3;
    private static final int FOOT_VISIT_VERSION = 4;
    private static final String LANDING_ROUTE = "novalis_landing";
    private static final String GOLD_LINK = "novalis_gold_link";
    private static final String KERWAN_LANDING = "kerwan_landing";
    private static final String RILGAR_LANDING = "rilgar_landing";
    private static final String ARIDIA_LANDING = "aridia_landing";

    enum Phase {
        LEGACY_ROOM(NovalisGoldRoom.LEVEL, ""),
        EXTERIOR(NovalisLevel.LEVEL, LANDING_ROUTE),
        LINKED_ROOM(NovalisGoldRoom.LEVEL, GOLD_LINK),
        KERWAN(KerwanLevel.LEVEL, KERWAN_LANDING),
        RILGAR(RilgarRaceCourse.LEVEL, RILGAR_LANDING),
        ARIDIA(AridiaLevel.KEY, ARIDIA_LANDING);

        final ResourceKey<Level> level;
        final String route;

        Phase(ResourceKey<Level> level, String route) {
            this.level = level;
            this.route = route;
        }

        boolean preparesBerthOnDemand() {
            return this == KERWAN || this == RILGAR || this == ARIDIA;
        }
    }

    NovalisVisitAnchor {
        if (!overworld.isValid() || (phase.preparesBerthOnDemand() && !overworld.shipBerth())) {
            throw new IllegalArgumentException("Invalid planetary visit anchor");
        }
    }

    CompoundTag save() {
        if (phase == Phase.LEGACY_ROOM) return overworld.save();
        CompoundTag tag = new CompoundTag();
        tag.putInt("version", overworld.shipBerth() ? SHIP_VISIT_VERSION : FOOT_VISIT_VERSION);
        tag.put("overworld", overworld.save());
        tag.putString("route", phase.route);
        return tag;
    }

    static @Nullable NovalisVisitAnchor read(CompoundTag tag) {
        if (!tag.contains("version", CompoundTag.TAG_INT)) return null;
        int version = tag.getInt("version");
        if (version != SHIP_VISIT_VERSION && version != FOOT_VISIT_VERSION) {
            NovalisReturnAnchor legacy = NovalisReturnAnchor.read(tag);
            return legacy == null ? null : new NovalisVisitAnchor(legacy, Phase.LEGACY_ROOM);
        }
        if (!tag.contains("overworld", CompoundTag.TAG_COMPOUND)
                || !tag.contains("route", CompoundTag.TAG_STRING)) return null;
        NovalisReturnAnchor berth = NovalisReturnAnchor.read(tag.getCompound("overworld"));
        if (berth == null || berth.shipBerth() != (version == SHIP_VISIT_VERSION)) return null;
        Phase phase = switch (tag.getString("route")) {
            case LANDING_ROUTE -> Phase.EXTERIOR;
            case GOLD_LINK -> Phase.LINKED_ROOM;
            case KERWAN_LANDING -> Phase.KERWAN;
            case RILGAR_LANDING -> Phase.RILGAR;
            case ARIDIA_LANDING -> Phase.ARIDIA;
            default -> null;
        };
        return phase == null || phase.preparesBerthOnDemand() && !berth.shipBerth()
                ? null : new NovalisVisitAnchor(berth, phase);
    }
}
