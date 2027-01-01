package com.mmorpgcore.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** 盾牌反彈後要還原無敵時間的紀錄，隊友的下一下才不會被吃掉。 */
@Mixin(LivingEntity.class)
public interface LivingAccessor {
    @Accessor("lastHurt") float mmorpgcore$getLastHurt();
    @Accessor("lastHurt") void mmorpgcore$setLastHurt(float value);
}
