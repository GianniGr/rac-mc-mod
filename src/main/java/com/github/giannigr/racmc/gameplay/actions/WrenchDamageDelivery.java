package com.github.giannigr.racmc.gameplay.actions;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/** Native hurt/armor/protection dispatch with server-owned legacy source identity bookkeeping. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class WrenchDamageDelivery {
    static final WrenchThrowReceiverGate RECEIVERS = new WrenchThrowReceiverGate();
    public static final float THROW_DAMAGE = 5.1F;
    private static final float GROUND_DAMAGE = 5.1F;
    private record Context(DamageSource source, LivingEntity receiver, int identity, long sourceUpdate) {}
    private static Context current;
    private WrenchDamageDelivery() {}

    static boolean hurt(ServerPlayer owner, LivingEntity receiver, float damage, int identity,
            long sourceUpdate) {
        Context previous = current;
        var source = owner.damageSources().playerAttack(owner);
        current = new Context(source, receiver, identity, sourceUpdate);
        try {
            boolean accepted = receiver.hurt(source, damage);
            if (accepted) RECEIVERS.accepted(owner.getUUID(), receiver.getUUID(), identity, sourceUpdate);
            return accepted;
        } finally {
            current = previous;
        }
    }

    static void groundHurt(ServerPlayer owner, LivingEntity receiver, long sourceUpdate,
            BooleanSupplier offerSound) {
        var level = owner.serverLevel();
        var source = owner.damageSources().playerAttack(owner);
        Context previous = current;
        WrenchMeleeAudio.Attempt outcome;
        current = new Context(source, receiver, 0x47, sourceUpdate);
        try {
            outcome = WrenchMeleeAudio.witnessedHurt(owner, receiver, source,
                    () -> receiver.hurt(source, GROUND_DAMAGE), offerSound);
        } finally {
            current = previous;
        }
        if (outcome.hit() == null) return;
        var sound = SoundEvents.PLAYER_ATTACK_STRONG;
        var category = SoundSource.PLAYERS;
        WrenchMeleeAudio.feedback(level, outcome.hit(), sound, category, 1, 1,
                () -> level.playSound(null, owner.getX(), owner.getY(), owner.getZ(), sound, category, 1, 1));
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void observeNativeIncoming(LivingIncomingDamageEvent event) {
        // A mod reusing the very same source/target in a nested hurt is ambiguous.
        WrenchMeleeAudio.incomingDamage(event.getEntity(), event.getSource());
    }

    @SubscribeEvent
    public static void acceptedNativeDamage(LivingDamageEvent.Post event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer owner)
                || event.getSource().getDirectEntity() != owner
                || !WrenchActions.isWrench(owner.getMainHandItem()) || event.getNewDamage() <= 0) return;
        Context context = current != null && current.source == event.getSource()
                && current.receiver == event.getEntity() ? current : null;
        RECEIVERS.accepted(owner.getUUID(), event.getEntity().getUUID(),
                context == null ? 0x47 : context.identity,
                context == null ? owner.server.getTickCount() * 3L : context.sourceUpdate);
        // Only a scoped ordinary hurt has a witness; slam/throw never open one.
        if (event.getSource().is(DamageTypes.PLAYER_ATTACK)
                && owner.level() == event.getEntity().level()) {
            WrenchMeleeAudio.positiveDamage(event.getEntity(), event.getSource(), event.getNewDamage());
        }
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        RECEIVERS.forget(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void stopped(ServerStoppedEvent event) {
        RECEIVERS.clear();
        current = null;
    }
}
