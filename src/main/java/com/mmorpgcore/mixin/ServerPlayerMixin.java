package com.mmorpgcore.mixin;

import com.mmorpgcore.logic.PartyService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 友傷關閉時隊友不能互相傷害。原版與法術模組用這個判斷箭會不會穿過去、範圍效果 (擊退、冰凍) 要不要算。 */
@Mixin(ServerPlayer.class)
public abstract class ServerPlayerMixin {
    @Inject(method = "canHarmPlayer", at = @At("HEAD"), cancellable = true)
    private void mmorpgcore$party(Player other, CallbackInfoReturnable<Boolean> ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (PartyService.protects(self.server, self.getUUID(), other.getUUID())) ci.setReturnValue(false);
    }
}
