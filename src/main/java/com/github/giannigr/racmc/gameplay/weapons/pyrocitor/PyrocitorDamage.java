package com.github.giannigr.racmc.gameplay.weapons.pyrocitor;

import com.github.giannigr.racmc.RacMcConstants;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** Watches only the synchronous native hurt for this paid living contact. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID)
public final class PyrocitorDamage {
    private static final int FIRE_TICKS = 40;
    private static final ThreadLocal<Attempt> ACTIVE = new ThreadLocal<>();

    private record Attempt(LivingEntity target, DamageSource source, Acceptance acceptance) {
        boolean matches(LivingEntity entity, DamageSource damage) {
            return target == entity && source == damage;
        }
    }

    static final class Acceptance {
        int incoming;
        boolean applied;

        void observe(float healthDamage, float absorbed) {
            applied |= healthDamage > 0 || absorbed > 0;
        }

        boolean accepted(boolean hurt) {
            // A callback that reuses the same source and target makes attribution ambiguous.
            return hurt && incoming == 1 && applied;
        }
    }

    private PyrocitorDamage() {}

    static void deliver(LivingEntity target, DamageSource source, float damage, BooleanSupplier current,
                        BooleanSupplier validContact) {
        deliver(current, validContact, () -> hurt(target, source, damage),
                () -> !target.isInvulnerableTo(source) && !target.fireImmune()
                        && !target.hasEffect(MobEffects.FIRE_RESISTANCE),
                 ticks -> igniteAtLeast(target, ticks));
    }

    static void igniteAtLeast(LivingEntity target, int minimumTicks) {
        if (target.getAttributeValue(Attributes.BURNING_TIME) <= 0) return;
        // Native ignition applies the multiplier and preserves existing longer fire.
        target.igniteForTicks(minimumTicks);
        if (target.getRemainingFireTicks() < minimumTicks) target.setRemainingFireTicks(minimumTicks);
    }

    static void deliver(BooleanSupplier current, BooleanSupplier validContact, BooleanSupplier hurt,
                        BooleanSupplier canIgnite, IntConsumer ignite) {
        if (validContact.getAsBoolean() && current.getAsBoolean() && hurt.getAsBoolean()
                && current.getAsBoolean() && validContact.getAsBoolean() && canIgnite.getAsBoolean()
                && current.getAsBoolean() && validContact.getAsBoolean()) {
            ignite.accept(FIRE_TICKS);
        }
    }

    private static boolean hurt(LivingEntity target, DamageSource source, float damage) {
        var previous = ACTIVE.get();
        var acceptance = new Acceptance();
        ACTIVE.set(new Attempt(target, source, acceptance));
        try {
            return acceptance.accepted(target.hurt(source, damage));
        } finally {
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public static void incoming(LivingIncomingDamageEvent event) {
        var attempt = ACTIVE.get();
        if (attempt != null && attempt.matches(event.getEntity(), event.getSource())) attempt.acceptance().incoming++;
    }

    @SubscribeEvent
    public static void applied(LivingDamageEvent.Post event) {
        var attempt = ACTIVE.get();
        if (attempt != null && attempt.matches(event.getEntity(), event.getSource())) {
            attempt.acceptance().observe(event.getNewDamage(), event.getReduction(DamageContainer.Reduction.ABSORPTION));
        }
    }
}
