package com.mmorpgcore.compat;

import com.mmorpgcore.logic.HealBridge;
import com.mmorpgcore.util.ModCompat;
import io.redspace.ironsspellbooks.api.events.SpellHealEvent;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.network.SyncManaPacket;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/** 鐵魔法：補血事件只能看不能改，所以先記住是誰補的，真正補血時再加成。只有裝了鐵魔法才會載入這個類別。 */
final class SpellCompat {
    private SpellCompat() {}

    static void init() {
        NeoForge.EVENT_BUS.addListener((SpellHealEvent e) -> {
            if (e.getEntity() instanceof ServerPlayer healer) HealBridge.begin(healer, e.getTargetEntity());
        });
    }

    static void addMana(ServerPlayer p, double share) {
        MagicData m = MagicData.getPlayerMagicData(p);
        double max = ModCompat.ironsMaxMana().map(p::getAttributeValue).orElse(100.0);
        m.setMana((float) Math.max(m.getMana(), Math.min(max, m.getMana() + max * share)));
        PacketDistributor.sendToPlayer(p, new SyncManaPacket(m));
    }
}
