package com.mmorpgcore.mixin.compat;

import com.mmorpgcore.logic.PartyService;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 法術彈擊中時的範圍效果 (例如酸液的破甲) 同樣沒有註明來源，這裡先記住是誰射的。 */
@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.entity.spells.AbstractMagicProjectile", remap = false)
public abstract class MagicProjectileMixin {
    @Inject(method = "handleHitDetection", at = @At("HEAD"))
    private void mmorpgcore$begin(CallbackInfo ci) {
        Projectile self = (Projectile) (Object) this;
        if (!self.level().isClientSide()) PartyService.act(self.getOwner());
    }

    @Inject(method = "handleHitDetection", at = @At("RETURN"))
    private void mmorpgcore$end(CallbackInfo ci) {
        if (!((Projectile) (Object) this).level().isClientSide()) PartyService.act(null);
    }
}
