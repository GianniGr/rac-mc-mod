package com.github.giannigr.racmc.levels.rac1.kerwan.mixin;

import com.github.giannigr.racmc.levels.rac1.kerwan.KerwanCableTravel;
import java.util.function.Consumer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerEntity.class)
abstract class KerwanCableTrackerMixin {
    @Shadow @Final private Entity entity;
    @Shadow @Final private Consumer<Packet<?>> broadcast;

    @Inject(method = "sendChanges", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD,
            target = "Lnet/minecraft/world/entity/Entity;hurtMarked:Z"))
    private void racmc$sendObserverRelease(CallbackInfo callback) {
        // Position and synchronized pose have already gone through vanilla tracking.
        if (entity instanceof ServerPlayer player) KerwanCableTravel.sendObserverRelease(player, broadcast);
    }
}
