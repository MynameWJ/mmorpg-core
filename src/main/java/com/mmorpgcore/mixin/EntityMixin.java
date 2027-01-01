package com.mmorpgcore.mixin;

import com.mmorpgcore.logic.PartyService;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 隊友 (和他們的女僕、寵物) 視為同一隊，讓各種模組的範圍攻擊會略過、範圍補血會補到。 */
@Mixin(Entity.class)
public abstract class EntityMixin {
    @Inject(method = "isAlliedTo(Lnet/minecraft/world/entity/Entity;)Z", at = @At("RETURN"), cancellable = true)
    private void mmorpgcore$party(Entity other, CallbackInfoReturnable<Boolean> ci) {
        if (!ci.getReturnValueZ() && other != null && PartyService.protects((Entity) (Object) this, other)) ci.setReturnValue(true);
    }
}
