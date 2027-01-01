package com.mmorpgcore.compat;

import com.hollingsworth.arsnouveau.api.event.EffectResolveEvent;
import com.hollingsworth.arsnouveau.common.spell.effect.EffectHeal;
import com.hollingsworth.arsnouveau.setup.registry.CapabilityRegistry;
import com.mmorpgcore.logic.HealBridge;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;

/** 新生魔藝：沒有補血事件，所以在治療符文生效的前後記住施法者。只有裝了新生魔藝才會載入這個類別。 */
final class ArsCompat {
    private ArsCompat() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (EffectResolveEvent.Pre e) -> {
            if (e.resolveEffect instanceof EffectHeal && e.shooter instanceof ServerPlayer p) HealBridge.begin(p, null);
        });
        NeoForge.EVENT_BUS.addListener((EffectResolveEvent.Post e) -> {
            if (e.resolveEffect instanceof EffectHeal) HealBridge.end();
        });
    }

    static void addMana(ServerPlayer p, double share) {
        var mana = CapabilityRegistry.getMana(p);
        if (mana != null) mana.addMana(mana.getMaxMana() * share);
    }
}
