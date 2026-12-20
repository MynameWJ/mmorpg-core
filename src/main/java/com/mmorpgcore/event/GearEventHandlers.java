package com.mmorpgcore.event;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.data.MaidRpgData;
import com.mmorpgcore.logic.GearScaling;
import com.mmorpgcore.logic.MaidService;
import com.mmorpgcore.logic.RpgService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/** 定期檢查盔甲是否超過等級 (換裝、升級、藥水都會改變盔甲值，所以不只看換裝事件)。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class GearEventHandlers {
    private GearEventHandlers() {}

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player && player.tickCount % 5 == 0 && RpgService.isRealPlayer(player)) {
            GearScaling.update(player, RpgService.data(player).getLevel());
        }
    }

    /** 保護附魔：只對生物造成的傷害打折，摔落、火燒等維持原樣。 */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity target = event.getEntity();
        DamageSource source = event.getSource();
        if (target.level().isClientSide() || source.getEntity() == null || source.getEntity() == target) return;
        MaidRpgData maid = MaidService.data(target);
        int level;
        if (maid != null) level = maid.getLevel();
        else if (target instanceof ServerPlayer player && RpgService.isRealPlayer(player)) level = RpgService.data(player).getLevel();
        else return;
        event.addReductionModifier(DamageContainer.Reduction.ENCHANTMENTS,
                (container, reduction) -> (float) (reduction * GearScaling.protectionFactor(target, level, source)));
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.tickCount % 10 != 0 || mob.level().isClientSide()) return;
        MaidRpgData data = MaidService.data(mob);
        if (data != null) GearScaling.update(mob, data.getLevel());
    }
}
