package com.mmorpgcore.event;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.compat.GunCompat;
import com.mmorpgcore.compat.MaidCompat;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgMobSetting;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.MaidRpgData;
import com.mmorpgcore.data.MobLevelData;
import com.mmorpgcore.logic.GearScaling;
import com.mmorpgcore.logic.MaidService;
import com.mmorpgcore.util.RpgRules.XpSource;
import com.mmorpgcore.util.RpgTags;
import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.VanillaGameEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.BabyEntitySpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** 女僕取得經驗與傷害成長的事件。沒安裝車萬女僕時，每個事件都會立刻結束。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class MaidEventHandlers {
    private MaidEventHandlers() {}

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof Mob mob) MaidService.refresh(mob);
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player && MaidService.isMaid(event.getTarget())) {
            PacketDistributor.sendToPlayer(player, MaidService.payload((Mob) event.getTarget()));
        }
    }

    // ------------------------------------------------------------------ 傷害
    @SubscribeEvent
    public static void onDamagePre(LivingDamageEvent.Pre event) {
        MaidRpgData data = MaidService.data(event.getSource().getEntity());
        if (data == null || event.getEntity() == event.getSource().getEntity()) return;
        Mob maid = (Mob) event.getSource().getEntity();
        GunCompat.Gun gun = GunCompat.fromSource(event.getSource(), maid);
        double multiplier = multiplier(data, gun);
        if (gun == null && !RpgEventHandlers.isMagic(event.getSource())) {
            multiplier *= GearScaling.weaponFactor(maid, data.getLevel(), event.getSource(), event.getEntity(), event.getOriginalDamage());
        }
        MobLevelData victim = RpgEventHandlers.levelData(event.getEntity());
        if (victim != null) { // 等級壓制以女僕自己的等級計算
            RpgMobSetting ms = ConfigManager.mob();
            multiplier *= 1.0D - Math.min(ms.suppressionMax(), ms.suppression(victim.getLevel(), data.getLevel()));
        }
        event.setNewDamage((float) (event.getNewDamage() * Math.max(0.0D, multiplier)));
    }

    private static double multiplier(MaidRpgData data, GunCompat.Gun gun) {
        RpgSetting s = RpgSetting.get();
        double growth = s.maidDamage(data.getLevel());
        return gun == null ? growth : growth * s.gunFactor(data.getLevel(), gun);
    }

    /** 女僕的子彈命中時，同樣有機率回收彈藥到她的背包。 */
    @SubscribeEvent
    public static void onDamagePost(LivingDamageEvent.Post event) {
        MaidRpgData data = MaidService.data(event.getSource().getEntity());
        if (data == null) return;
        Mob maid = (Mob) event.getSource().getEntity();
        GunCompat.Gun gun = GunCompat.fromSource(event.getSource(), maid);
        if (gun == null) return;
        double full = gun.shot() * multiplier(data, gun);
        if (full <= 0.0D) return;
        double chance = RpgSetting.get().gunAmmoReturn() * Math.min(1.0D, event.getNewDamage() / full);
        if (maid.getRandom().nextDouble() < chance) MaidCompat.give(maid, GunCompat.ammo(gun));
    }

    // ------------------------------------------------------------------ 經驗
    @SubscribeEvent
    public static void onKill(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.level().isClientSide()) return;
        MaidRpgData data = MaidService.data(event.getSource().getEntity());
        if (data == null) return;
        MobLevelData mob = RpgEventHandlers.levelData(victim);
        if (!(victim instanceof Enemy) && !(mob != null && ConfigManager.mob().nonHostileGivesXp())) return;
        double xp = RpgSetting.get().combatXp(victim.getAttributeBaseValue(Attributes.MAX_HEALTH),
                mob == null ? 1 : mob.getLevel(), data.getLevel());
        if (mob != null) xp *= ConfigManager.mob().tierDef(victim.getType()).xp();
        MaidService.grantXp((Mob) event.getSource().getEntity(), xp, XpSource.COMBAT);
    }

    /** 吃東西：和玩家一樣，同一種料理只有第一次給經驗 (或依設定遞減)。 */
    @SubscribeEvent
    public static void onEat(LivingEntityUseItemEvent.Finish event) {
        if (event.getEntity().level().isClientSide()) return;
        MaidRpgData data = MaidService.data(event.getEntity());
        FoodProperties food = event.getItem().get(DataComponents.FOOD);
        if (data == null || food == null) return;
        RpgSetting s = RpgSetting.get();
        String id = BuiltInRegistries.ITEM.getKey(event.getItem().getItem()).toString();
        int times = data.getEatCount(id);
        double factor = times == 0 ? 1.0D : s.repeatFoodXp()
                ? Math.max(s.repeatFoodMinMultiplier(), 1.0D - s.repeatFoodDecay() * times) : 0.0D;
        if (factor <= 0.0D) return;
        data.markEaten(id);
        Mob maid = (Mob) event.getEntity();
        MaidService.grantXp(maid, s.foodXp(food.nutrition(), food.saturation()) * factor * MaidService.lifeScale(maid),
                XpSource.FOOD);
    }

    /** 女僕收成或挖掘時不會觸發玩家的破壞事件，改從「方塊被破壞」的遊戲事件判斷。 */
    @SubscribeEvent
    public static void onBlockDestroyed(VanillaGameEvent event) {
        if (!event.getVanillaEvent().is(GameEvent.BLOCK_DESTROY.key())) return;
        if (!(event.getLevel() instanceof ServerLevel level) || !MaidService.isMaid(event.getCause())) return;
        BlockState state = event.getContext().affectedState();
        if (state == null) return;
        Mob maid = (Mob) event.getCause();
        RpgSetting s = RpgSetting.get();
        if (RpgTags.isOre(state)) {
            boolean silk = EnchantmentHelper.getItemEnchantmentLevel(level.registryAccess()
                    .lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH), maid.getMainHandItem()) > 0;
            if (silk) return;
            MaidService.grantXp(maid, s.miningXp(RpgTags.isRichOre(state)) * MaidService.lifeScale(maid), XpSource.MINING);
        } else if (RpgEventHandlers.isCropLike(state) && RpgEventHandlers.isMature(state)) {
            MaidService.grantXp(maid, s.farmingXp() * MaidService.lifeScale(maid), XpSource.FARMING);
        }
    }

    /** 動物寶寶出生時，把經驗給附近正在做「餵養動物」工作的女僕。 */
    @SubscribeEvent
    public static void onBaby(BabyEntitySpawnEvent event) {
        Mob parent = event.getParentA();
        if (event.getChild() == null || !(parent.level() instanceof ServerLevel level)) return;
        BlockPos pos = parent.blockPosition();
        level.getEntitiesOfClass(Mob.class, parent.getBoundingBox().inflate(16.0D),
                        m -> MaidService.isMaid(m) && MaidCompat.isFeedingAnimals(m)).stream()
                .min(Comparator.comparingDouble(m -> m.blockPosition().distSqr(pos)))
                .ifPresent(m -> MaidService.grantXp(m, RpgSetting.get().breedingXp() * MaidService.lifeScale(m),
                        XpSource.FARMING));
    }
}
