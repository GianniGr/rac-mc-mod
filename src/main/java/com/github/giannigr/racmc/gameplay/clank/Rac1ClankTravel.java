package com.github.giannigr.racmc.gameplay.clank;

import com.github.giannigr.racmc.gameplay.crank.CrankNetwork;
import com.github.giannigr.racmc.gameplay.crank.CrankServer;
import com.github.giannigr.racmc.gameplay.collision.Rac1LedgeTraversal;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel;
import com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpTraversal;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotNetwork;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotServer;
import java.util.function.Predicate;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerPlayer;

/** Common-side bridge: no client class in a dedicated-server constant pool. */
public final class Rac1ClankTravel {
    public enum Result { VANILLA, OTHER_REPLACEMENT, LOCAL_PREDICTION }

    private static Predicate<Player> prediction=player->false;
    private Rac1ClankTravel() {}
    public static void prediction(Predicate<Player> delegate) {prediction=java.util.Objects.requireNonNull(delegate);}
    public static Result replace(Player player) {
        if (player.level().isClientSide()) {
            if (KerwanCablePose.of(player) != KerwanCablePose.IDLE
                    || SwingshotNetwork.ownsClientTravel(player) || CrankNetwork.ownsClientTravel(player)) {
                WallJumpTraversal.predict(player, true);
                return Result.OTHER_REPLACEMENT;
            }
            if (Rac1LedgeTraversal.travel(player, false)) return Result.LOCAL_PREDICTION;
            boolean clank = prediction.test(player);
            if (WallJumpTraversal.predict(player, clank) || clank) return Result.LOCAL_PREDICTION;
            return Result.VANILLA;
        }
        return player instanceof ServerPlayer server
                && (Rac1GoldBoltStage.blocks(server) || Rac1ClankRuntime.ownsTravel(server)
                    || SwingshotServer.replacesTravel(server) || CrankServer.ownsTravel(server)
                    || KerwanCableTravel.ownsTravel(server) || WallJumpTraversal.ownsTravel(server))
                ? Result.OTHER_REPLACEMENT : Result.VANILLA;
    }
}
