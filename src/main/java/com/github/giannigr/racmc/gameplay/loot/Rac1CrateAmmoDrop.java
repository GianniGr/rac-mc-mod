package com.github.giannigr.racmc.gameplay.loot;

import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** Presentation marker on the native item entity, never a component of the ammo stack. */
public interface Rac1CrateAmmoDrop {
    double GRAVITY_PER_TICK = 9.8 / (20.0 * 20.0);

    boolean racmc$isCrateAmmo();

    void racmc$setCrateAmmo(boolean value);

    void racmc$syncAmmoRemainder();

    static boolean isMarked(ItemEntity item) {
        return ((Rac1CrateAmmoDrop) item).racmc$isCrateAmmo();
    }

    static ItemEntity create(ServerLevel level, Vec3 origin, ItemStack stack, UUID crateId) {
        if (Rac1AmmoPresentationNetwork.Art.of(stack) == null) {
            return new ItemEntity(level, origin.x, origin.y, origin.z, stack);
        }
        var velocity = launch(RandomSource.create(crateId.getMostSignificantBits() ^ crateId.getLeastSignificantBits()));
        var item = new ItemEntity(level, origin.x, origin.y, origin.z, stack, velocity.x, velocity.y, velocity.z);
        ((Rac1CrateAmmoDrop) item).racmc$setCrateAmmo(true);
        return item;
    }

    static Vec3 launch(RandomSource random) {
        double angle = random.nextDouble() * 2.0 * Math.PI;
        double lateral = random.nextDouble() * 2.5 / 20.0;
        double up = (4.0 + random.nextDouble() * 2.0) / 20.0;
        return new Vec3(Math.cos(angle) * lateral, up, Math.sin(angle) * lateral);
    }
}
