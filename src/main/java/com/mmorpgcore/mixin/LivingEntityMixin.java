package com.mmorpgcore.mixin;

import com.mmorpgcore.logic.PartyService;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 友傷關閉時，隊友丟的中毒、緩速等有害效果也不會套到身上；增益照常。 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Inject(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z", at = @At("HEAD"), cancellable = true)
    private void mmorpgcore$party(MobEffectInstance effect, Entity source, CallbackInfoReturnable<Boolean> ci) {
        if (effect.getEffect().value().getCategory() != MobEffectCategory.HARMFUL) return;
        Entity self = (Entity) (Object) this;
        if (source != null ? PartyService.protects(source, self) : PartyService.actingProtects(self)) ci.setReturnValue(false);
    }

    @Inject(method = "knockback(DDD)V", at = @At("HEAD"), cancellable = true)
    private void mmorpgcore$push(double strength, double x, double z, CallbackInfo ci) {
        if (PartyService.actingProtects((Entity) (Object) this)) ci.cancel();
    }
}
