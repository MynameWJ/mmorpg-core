package com.mmorpgcore.dev;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.compat.GunCompat;
import com.mmorpgcore.config.RpgSetting;
import java.util.Locale;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/** 無視窗：列出所有槍的原始數值與平衡後的倍率 (-Pscenario=gundump)。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class GunDump {
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void started(ServerStartedEvent event) {
        if (!"gundump".equals(System.getProperty("mmorpgcore.scenario"))) return;
        RpgSetting s = RpgSetting.get();
        for (ResourceLocation id : GunCompat.allGuns()) {
            GunCompat.Gun g = GunCompat.gun(id);
            if (g == null) continue;
            System.out.println(String.format(Locale.ROOT, "[GUNDUMP]\t%s\t%s\t%.2f\t%.2f\t%b\t%.4f\t%.4f",
                    id, g.type(), g.shot(), g.dps(), g.explosive(), s.gunFactor(1, g) * g.dps() / 9.0, s.gunFactor(1, g)));
        }
        System.out.println("[GUNDUMP] END");
        event.getServer().halt(false);
    }
}
