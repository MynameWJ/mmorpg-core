package com.mmorpgcore.event;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.RpgFormat;
import com.mmorpgcore.util.RpgSync;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** 經驗加倍券倒數：只在玩家在線時計時；每 5 秒同步一次，倍率結束或切換時立即同步。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class BoostEventHandlers {
    private BoostEventHandlers() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;

        PlayerRpgData data = RpgService.data(player);
        if (data.totalBoostTicks() <= 0) return;

        int expired = data.tickBoost();
        if (expired > 0) {
            int next = data.activeBoostMultiplier();
            String msg = "§6[RPG] §fx" + expired + " 經驗加倍券已結束";
            if (next > 1) {
                msg += "，改為生效 §ax" + next + "§f (剩餘 §e"
                        + RpgFormat.formatTicks(data.getBoostTicks(next)) + "§f)";
            }
            player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, msg));
            RpgSync.sync(player);
        } else if (player.tickCount % 100 == 0) {
            RpgSync.sync(player);
        }
    }
}
