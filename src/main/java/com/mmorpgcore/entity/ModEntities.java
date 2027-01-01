package com.mmorpgcore.entity;

import com.mmorpgcore.MmorpgCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModEntities {
    private ModEntities() {}

    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, MmorpgCore.MODID);
    public static final DeferredHolder<EntityType<?>, EntityType<TrainingDummy>> TRAINING_DUMMY = ENTITIES.register("training_dummy",
            () -> EntityType.Builder.<TrainingDummy>of(TrainingDummy::new, MobCategory.MISC).sized(0.6F, 2.2F).eyeHeight(1.74F)
                    .clientTrackingRange(10).build("mmorpgcore:training_dummy"));

    public static void attributes(EntityAttributeCreationEvent event) { event.put(TRAINING_DUMMY.get(), TrainingDummy.attributes().build()); }
}
