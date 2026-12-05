package com.github.giannigr.racmc.gameplay.clank;

import com.github.giannigr.racmc.gameplay.crank.CrankNetwork;
import com.github.giannigr.racmc.gameplay.crank.CrankServer;
import com.github.giannigr.racmc.gameplay.gold.Rac1GoldBoltStage;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCablePose;
import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel;
import com.github.giannigr.racmc.gameplay.traversal.walljump.WallJumpTraversal;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotNetwork;
import com.github.giannigr.racmc.gameplay.swingshot.SwingshotServer;
import java.util.function.Predicate;
import net.minecraft.world.entity.player.Player;

/** Common-side bridge: no client class in a dedicated-server constant pool. */
public final class Rac1ClankTravel {
    public enum Result { VANILLA, OTHER_REPLACEMENT, LOCAL_CLANK_PREDICTION }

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
            boolean clank = prediction.test(player);
            return WallJumpTraversal.predict(player, clank) || clank ? Result.LOCAL_CLANK_PREDICTION : Result.VANILLA;
        }
        return player instanceof net.minecraft.server.level.ServerPlayer server
                && (Rac1GoldBoltStage.blocks(server) || Rac1ClankRuntime.ownsTravel(server)
                    || SwingshotServer.replacesTravel(server) || CrankServer.ownsTravel(server)
                    || KerwanCableTravel.ownsTravel(server) || WallJumpTraversal.ownsTravel(server))
                ? Result.OTHER_REPLACEMENT : Result.VANILLA;
    }
}
