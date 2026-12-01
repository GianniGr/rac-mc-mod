package com.github.giannigr.racmc.item.weapon.morph;

import com.github.giannigr.racmc.RacMcConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Chicken;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;

/** Native chicken lifecycle and save data; a separate type selects the imported retail model. */
@EventBusSubscriber(modid = RacMcConstants.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
@SuppressWarnings("removal")
public final class MorphORayChicken extends Chicken {
    public static final String KEY = "morph_o_ray_chicken";
    public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(RacMcConstants.MOD_ID, KEY);

    public MorphORayChicken(EntityType<? extends Chicken> type, Level level) {
        super(type, level);
    }

    @Override public boolean isFood(ItemStack stack) {
        return false;
    }

    @Override public boolean canMate(Animal other) {
        return false;
    }

    @Override public void aiStep() {
        // Native locomotion, fall and goals are retained; the original morph cannot lay eggs.
        eggTime = 6000;
        super.aiStep();
    }

    public static EntityType<MorphORayChicken> createType() {
        return EntityType.Builder.<MorphORayChicken>of(MorphORayChicken::new, MobCategory.CREATURE)
                .sized(.4f, .7f).eyeHeight(.644f).passengerAttachments(new Vec3(0, .7, -.1))
                .clientTrackingRange(10).build(ID.toString());
    }

    @SuppressWarnings("unchecked")
    public static EntityType<MorphORayChicken> registeredType() {
        return (EntityType<MorphORayChicken>) BuiltInRegistries.ENTITY_TYPE.getOptional(ID).orElse(null);
    }

    @SubscribeEvent public static void registerAttributes(EntityAttributeCreationEvent event) {
        var type = registeredType();
        if (type != null) event.put(type, Chicken.createAttributes().build());
    }
}
