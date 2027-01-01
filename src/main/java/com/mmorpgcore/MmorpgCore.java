package com.mmorpgcore;

import com.mmorpgcore.compat.MaidCompat;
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
        com.mmorpgcore.data.ShownStats.ATTRIBUTES.register(modEventBus);
        modEventBus.addListener(com.mmorpgcore.data.ShownStats::attach);
        com.mmorpgcore.item.ChefMark.COMPONENTS.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        ModItems.CREATIVE_TABS.register(modEventBus);
        TicketSources.LOOT.register(modEventBus);
        modEventBus.addListener(ModPayloads::register);   // 註冊網路封包
        modEventBus.addListener(this::commonSetup);
        modEventBus.addListener((net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent e) -> e.enqueueWork(com.mmorpgcore.logic.Overview::listen)); // 只給面板看飾品加傷，要排在所有模組後面
        com.mmorpgcore.compat.GunCompat.register();      // 有裝 TaC Zero 時調整爆頭倍率
        RpgSync.setHandler(ModPayloads::sendSync);        // 掛上 S2C 同步
    }

    private static final double HEALTH_CAP = 1_000_000.0; // 再高的話小數精度會不夠，打牠會不扣血

    /** 伺服器與客戶端都要做，兩邊的血條才會一致。其他模組已經調得更高時不動它。 */
    private static void liftHealthCap() {
        if (net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH.value() instanceof net.minecraft.world.entity.ai.attributes.RangedAttribute a) {
            var cap = (com.mmorpgcore.mixin.RangedAttributeAccessor) a;
            if (cap.mmorpgcore$getMaxValue() < HEALTH_CAP) cap.mmorpgcore$setMaxValue(HEALTH_CAP);
        }
    }

    /** 此時所有模組的生物都已註冊完成，可以產生 config/mmorpg/ 下的設定檔與生物清單。 */
    private void commonSetup(FMLCommonSetupEvent event) {
        ConfigManager.loadAll();
        event.enqueueWork(MmorpgCore::liftHealthCap);
        event.enqueueWork(MaidCompat::init);
        event.enqueueWork(com.mmorpgcore.compat.ManaCompat::init);
    }
}
