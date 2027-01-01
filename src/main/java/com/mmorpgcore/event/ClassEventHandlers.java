package com.mmorpgcore.event;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.logic.ClassAbilities;
import com.mmorpgcore.logic.HealBridge;
import com.mmorpgcore.logic.PartyService;
import com.mmorpgcore.logic.RpgService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** 主職能力的事件。傷害倍率與扛傷在 RpgEventHandlers.onDamagePre 依固定順序計算。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class ClassEventHandlers {
    private ClassEventHandlers() {}

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) { ClassAbilities.tick(event.getServer()); }

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) { ClassAbilities.clear(); }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) { ClassAbilities.forget(event.getEntity().getUUID()); }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getSource().getEntity() instanceof ServerPlayer p && RpgService.isRealPlayer(p)) ClassAbilities.onKill(p, event.getEntity());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBlock(LivingShieldBlockEvent event) {
        if (event.getBlocked() && event.getEntity() instanceof ServerPlayer p && RpgService.isRealPlayer(p)) {
            ClassAbilities.markCombat(p);
            ClassAbilities.onBlock(p, event.getDamageSource(), event.getBlockedDamage());
        }
    }

    @SubscribeEvent
    public static void onHurt(LivingDamageEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer p && RpgService.isRealPlayer(p) && event.getSource().getEntity() != null && event.getSource().getEntity() != p) {
            ClassAbilities.markCombat(p);
            ClassAbilities.struck(p, event.getSource().getEntity());
            ClassAbilities.rescue(p);
        }
        if (event.getSource().getEntity() instanceof ServerPlayer p && RpgService.isRealPlayer(p) && ClassAbilities.isFoe(event.getEntity())) {
            ClassAbilities.markCombat(p);
        }
    }

    /** 法術補隊友：牧師加成，並算進隊伍貢獻。 */
    @SubscribeEvent
    public static void onHeal(LivingHealEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer target)) return;
        ServerPlayer healer = HealBridge.take(target);
        if (healer == null || healer == target || !PartyService.members(healer.server, healer.getUUID()).contains(target.getUUID())) return;
        double bonus = RpgSetting.get().virtualBonus(RpgService.data(healer), "spell_heal");
        event.setAmount((float) (event.getAmount() * (1.0D + Math.max(0.0D, bonus)) * ClassAbilities.healTaken(target)));
        PartyService.addHeal(healer, target, Math.min(event.getAmount(), target.getMaxHealth() - target.getHealth()));
    }

    /** 天使：摔落傷害減少。 */
    @SubscribeEvent
    public static void onFall(net.neoforged.neoforge.event.entity.living.LivingFallEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !RpgService.isRealPlayer(p)) return;
        double cut = RpgSetting.get().virtualBonus(RpgService.data(p), "fall_reduction");
        if (cut > 0.0D) event.setDamageMultiplier((float) (event.getDamageMultiplier() * Math.max(0.0D, 1.0D - cut)));
    }

    /** 弓箭手：射出去的箭有機率還一支。還了就不能再撿，不會越射越多。 */
    @SubscribeEvent
    public static void onShoot(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || event.loadedFromDisk() || !(event.getEntity() instanceof AbstractArrow arrow)
                || arrow.pickup != AbstractArrow.Pickup.ALLOWED || arrow.tickCount > 0
                || !(arrow.getOwner() instanceof ServerPlayer p) || !RpgService.isRealPlayer(p)) return;
        double chance = RpgSetting.get().virtualBonus(RpgService.data(p), "arrow_save");
        if (chance <= 0.0D || p.getRandom().nextDouble() >= chance) return;
        ItemStack back = arrow.getPickupItemStackOrigin().copyWithCount(1);
        if (back.is(ItemTags.ARROWS) && p.getInventory().add(back)) arrow.pickup = AbstractArrow.Pickup.CREATIVE_ONLY;
    }
}
