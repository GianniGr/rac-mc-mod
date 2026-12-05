package com.github.giannigr.racmc.gameplay.trigger;

import java.util.Objects;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Server observation; the level adapter supplies either authored approach geometry or actual plate contact. */
public record AuthoredGroundedInput(Predicate<ServerPlayer> shape, Predicate<ServerPlayer> condition)
        implements AuthoredTrigger.Input {
    public AuthoredGroundedInput {
        Objects.requireNonNull(shape);
        Objects.requireNonNull(condition);
    }

    @Override
    public boolean matches(ServerLevel level, ServerPlayer player) {
        return player.level() == level && onFoot(player) && player.onGround()
                && shape.test(player) && condition.test(player);
    }

    public static boolean onFoot(Player player) {
        return player.isAlive() && !player.isSpectator() && !player.getAbilities().flying && !player.noPhysics
                && !player.isPassenger() && !player.isVehicle() && !player.isSleeping();
    }
}
