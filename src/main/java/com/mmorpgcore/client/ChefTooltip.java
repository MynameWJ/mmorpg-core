package com.mmorpgcore.client;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.item.ChefMark;
import com.mmorpgcore.logic.LifeService;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.effect.MobEffectInstance;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/** 廚師做的料理：滑鼠移上去看得到是誰做的、吃了有什麼效果。 */
@EventBusSubscriber(modid = MmorpgCore.MODID, value = Dist.CLIENT)
public final class ChefTooltip {
    private ChefTooltip() {}

    @SubscribeEvent
    public static void onTooltip(ItemTooltipEvent event) {
        ChefMark mark = event.getItemStack().get(ChefMark.TYPE);
        if (mark == null) return;
        event.getToolTip().add(Component.literal("§6廚師製作：" + mark.name()));
        var food = event.getItemStack().get(DataComponents.FOOD);
        for (MobEffectInstance e : LifeService.dishEffects(mark.level(), food == null ? 1.0 : LifeService.quality(food))) {
            MutableComponent line = Component.literal("§9吃了有 ").append(Component.translatable(e.getDescriptionId()));
            if (e.getAmplifier() > 0) line.append(" " + (e.getAmplifier() + 1) + " 級");
            event.getToolTip().add(line.append(String.format(java.util.Locale.ROOT, " (%d:%02d)", e.getDuration() / 1200, e.getDuration() / 20 % 60)));
        }
    }
}
