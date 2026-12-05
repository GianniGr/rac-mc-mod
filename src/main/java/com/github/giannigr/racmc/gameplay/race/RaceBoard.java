package com.github.giannigr.racmc.gameplay.race;

import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Race operations on exactly one board mounted by its server-side rider. */
interface RaceBoard {
    record Sample(long gameTick, int mountSession, float yaw, Vec3 feet,
                  List<RaceMotion> motions, boolean grounded, boolean hazard) {
        public Sample {
            motions = List.copyOf(motions);
        }
    }

    interface Listener {
        void moved(RaceBoard board, ServerPlayer rider, Sample sample);
    }

    interface Factory {
        @Nullable RaceBoard spawn(ServerPlayer rider, RaceCourse.Pose pose, Listener listener);
    }

    Vec3 feet();
    int entityId();
    float yaw();
    int mountSession();
    boolean mountedBy(ServerPlayer rider);
    boolean release(ServerPlayer rider, boolean released);
    boolean recover(ServerPlayer rider, RaceCourse.Pose pose);
    boolean boost(ServerPlayer rider, int ticks);
    void scrub(ServerPlayer rider, double retainedSpeed);
    void retire();
}
