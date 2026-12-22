package com.mmorpgcore.item;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.util.RpgRules;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 廚師料理的狀態效果。強度等級 + 1 = 百分比。 */
public final class ModEffects {
    private ModEffects() {}

    public static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, MmorpgCore.MODID);

    /** 料理回血持續多久 (tick)，每秒補一次。 */
    public static final int HEAL_TICKS = 200;

    /** 10 秒內慢慢補回最大生命的 (等級 + 1)%。 */
    public static final DeferredHolder<MobEffect, MobEffect> DISH_HEAL = EFFECTS.register("dish_heal", () -> new MobEffect(MobEffectCategory.BENEFICIAL, 0xF2A65A) {
        @Override
        public boolean applyEffectTick(LivingEntity entity, int amplifier) {
            if (entity.getHealth() < entity.getMaxHealth()) entity.heal(entity.getMaxHealth() * (amplifier + 1) / 100F / (HEAL_TICKS / 20F));
            return true;
        }

        @Override
        public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) { return duration % 20 == 0; }
    });

    /** 最大生命 +(等級 + 1)%。 */
    public static final DeferredHolder<MobEffect, MobEffect> DISH_HEALTH = EFFECTS.register("dish_health", () -> new MobEffect(MobEffectCategory.BENEFICIAL, 0xE8574F) {}
            .addAttributeModifier(Attributes.MAX_HEALTH, RpgRules.id("dish_health"), 0.01, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
}
