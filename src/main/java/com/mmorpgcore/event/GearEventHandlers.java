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
import net.neoforged.neoforge.event.entity.living.ArmorHurtEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.MobLevelData;
import java.util.List;
import net.minecraft.world.entity.EquipmentSlot;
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
            com.mmorpgcore.logic.TrinketHealth.update(player);
            if (player.tickCount % 20 == 0) com.mmorpgcore.data.ShownStats.update(player);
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

    /** 原版依「減傷前的傷害」扣護甲耐久，怪物的等級倍率會讓高等級時幾下就壞，所以這裡除回去。 */
    @SubscribeEvent
    public static void onArmorHurt(ArmorHurtEvent event) {
        double wear = wear(event.getDamageSource());
        if (wear <= 1.0D) return;
        for (EquipmentSlot slot : List.copyOf(event.getArmorMap().keySet())) {
            float damage = event.getNewDamage(slot);
            if (damage > 1.0F) event.setNewDamage(slot, (float) Math.max(1.0D, damage / wear));
        }
    }

    @SubscribeEvent
    public static void onShieldBlock(LivingShieldBlockEvent event) {
        double wear = wear(event.getDamageSource());
        if (wear > 1.0D && event.getBlocked()) event.setShieldDamage((float) (event.shieldDamage() / wear));
    }

    private static double wear(DamageSource source) {
        MobLevelData mob = RpgEventHandlers.levelData(source.getEntity());
        if (mob == null || mob.getLastHit() <= 1.0D) return 1.0D;
        return mob.getLastHit() / (1.0D + (mob.getLastHit() - 1.0D) * RpgSetting.get().gearMobWear());
    }

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.tickCount % 10 != 0 || mob.level().isClientSide()) return;
        MaidRpgData data = MaidService.data(mob);
        if (data != null) GearScaling.update(mob, data.getLevel());
    }
}
