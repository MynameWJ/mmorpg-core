package com.mmorpgcore.mixin;

import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.logic.RpgService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.FishingHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 漁夫：等魚的時間變短。只在重新開始等的那一刻縮短一次。 */
@Mixin(FishingHook.class)
public abstract class FishingHookMixin {
    @Shadow private int timeUntilLured;
    @Unique private int mmorpgcore$before;

    @Inject(method = "catchingFish", at = @At("HEAD"))
    private void mmorpgcore$begin(BlockPos pos, CallbackInfo ci) { mmorpgcore$before = timeUntilLured; }

    @Inject(method = "catchingFish", at = @At("RETURN"))
    private void mmorpgcore$faster(BlockPos pos, CallbackInfo ci) {
        if (mmorpgcore$before > 0 || timeUntilLured <= 0) return;
        if (!(((FishingHook) (Object) this).getPlayerOwner() instanceof ServerPlayer p) || !RpgService.isRealPlayer(p)) return;
        double speed = RpgSetting.get().virtualBonus(RpgService.data(p), "fishing_speed");
        if (speed > 0.0D) timeUntilLured = Math.max(1, (int) Math.round(timeUntilLured * (1.0D - Math.min(0.9D, speed))));
    }
}
