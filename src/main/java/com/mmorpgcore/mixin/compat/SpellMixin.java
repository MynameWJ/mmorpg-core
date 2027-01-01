package com.mmorpgcore.mixin.compat;

import com.mmorpgcore.logic.PartyService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 鐵魔法有些法術套效果或擊退時沒有註明是誰放的，所以在施放期間先記住施法者。沒裝鐵魔法時不會套用。 */
@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.api.spells.AbstractSpell", remap = false)
public abstract class SpellMixin {
    @Inject(method = "castSpell", at = @At("HEAD"))
    private void mmorpgcore$begin(Level level, int spellLevel, ServerPlayer caster, @Coerce Object source, boolean cooldown, CallbackInfo ci) {
        PartyService.act(caster);
    }

    @Inject(method = "castSpell", at = @At("RETURN"))
    private void mmorpgcore$end(Level level, int spellLevel, ServerPlayer caster, @Coerce Object source, boolean cooldown, CallbackInfo ci) {
        PartyService.act(null);
    }
}
