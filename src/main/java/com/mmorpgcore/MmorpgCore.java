package com.mmorpgcore;

import com.mmorpgcore.compat.MaidCompat;
import com.mmorpgcore.compat.SpellCompat;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.entity.ModEntities;
import com.mmorpgcore.item.ModItems;
import com.mmorpgcore.item.TicketSources;
import com.mmorpgcore.network.ModPayloads;
import com.mmorpgcore.util.RpgSync;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

@Mod(MmorpgCore.MODID)
public class MmorpgCore {
    public static final String MODID = "mmorpgcore";

    public MmorpgCore(IEventBus modEventBus) {
        ModAttachments.ATTACHMENTS.register(modEventBus);
        ModEntities.ENTITIES.register(modEventBus);
        modEventBus.addListener(ModEntities::attributes);
        ModItems.ITEMS.register(modEventBus);
        ModItems.CREATIVE_TABS.register(modEventBus);
        TicketSources.LOOT.register(modEventBus);
        modEventBus.addListener(ModPayloads::register);   // 註冊網路封包
        modEventBus.addListener(this::commonSetup);
        RpgSync.setHandler(ModPayloads::sendSync);        // 掛上 S2C 同步
    }

    /** 此時所有模組的生物都已註冊完成，可以產生 config/mmorpg/ 下的設定檔與生物清單。 */
    private void commonSetup(FMLCommonSetupEvent event) {
        ConfigManager.loadAll();
        event.enqueueWork(MaidCompat::init);
        if (ModCompat.isLoaded(ModCompat.IRONS_SPELLBOOKS)) event.enqueueWork(() -> SpellCompat.init()); // 用 lambda，沒裝時不會載入類別
    }
}
