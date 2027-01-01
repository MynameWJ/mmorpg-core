package com.mmorpgcore.event;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.ConfigManager;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

/** 每次世界 (或伺服器) 啟動前重新讀取設定檔，所以改完設定不用重開遊戲。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class ConfigEventHandlers {
    private ConfigEventHandlers() {}

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        ConfigManager.loadAll();
    }
}
