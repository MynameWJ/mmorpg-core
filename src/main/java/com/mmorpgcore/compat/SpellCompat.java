package com.mmorpgcore.compat;

import com.mmorpgcore.logic.PartyService;
import io.redspace.ironsspellbooks.api.events.SpellHealEvent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;

/** 鐵魔法的補血事件：補到隊友算隊伍貢獻。只有裝了鐵魔法才會載入這個類別。 */
public final class SpellCompat {
    private SpellCompat() {}

    public static void init() { NeoForge.EVENT_BUS.addListener(SpellCompat::onHeal); }

    private static void onHeal(SpellHealEvent event) { // 這時還沒補，只算真正補得進去的量
        if (event.getEntity() instanceof ServerPlayer healer && event.getTargetEntity() instanceof ServerPlayer target) {
            PartyService.addHeal(healer, target, Math.min(event.getHealAmount(), target.getMaxHealth() - target.getHealth()));
        }
    }
}
