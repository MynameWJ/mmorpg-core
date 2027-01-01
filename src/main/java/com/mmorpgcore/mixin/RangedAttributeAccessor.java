package com.mmorpgcore.mixin;

import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 解除原版最大生命 1024 的上限，Boss 才能顯示真正的血量。 */
@Mixin(RangedAttribute.class)
public interface RangedAttributeAccessor {
    @Accessor("maxValue") double mmorpgcore$getMaxValue();
    @Mutable @Final @Accessor("maxValue") void mmorpgcore$setMaxValue(double value);
}
