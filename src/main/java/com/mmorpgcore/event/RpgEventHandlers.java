package com.mmorpgcore.event;

import com.mmorpgcore.entity.TrainingDummy;
import com.mmorpgcore.logic.Achievements;
import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.compat.GunCompat;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgMobSetting;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.MobLevelData;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlacedOres;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.GearScaling;
import com.mmorpgcore.logic.MaidService;
import com.mmorpgcore.logic.MobScaling;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.ModPayloads;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgRules;
import com.mmorpgcore.util.RpgRules.XpSource;
import com.mmorpgcore.util.RpgSync;
import com.mmorpgcore.util.RpgTags;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.DoubleUnaryOperator;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.BabyEntitySpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** 所有遊戲事件匯流排 (GAME bus) 的監聽器。數值一律從 RpgSetting / RpgMobSetting (設定檔) 讀取。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class RpgEventHandlers {
    private RpgEventHandlers() {}

    // =====================================================================
    // 1. 玩家生命週期：登入 / 重生 / 切換維度 → 重新套用屬性並同步
    // =====================================================================
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            ModPayloads.sendSetting(sp); // 先送設定，客戶端面板才能正確顯示
            RpgService.migrateMode(sp);  // 魔法模組有增減時，轉換法師 / 弓箭手
            AttributeUpdater.reapply(sp);
            RpgSync.sync(sp);
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            AttributeUpdater.reapply(sp);
            if (!event.isEndConquered()) {
                sp.setHealth(sp.getMaxHealth());
            }
            RpgSync.sync(sp);
        }
    }

    @SubscribeEvent
    public static void onChangeDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            AttributeUpdater.reapply(sp);
            RpgSync.sync(sp);
        }
    }

    // =====================================================================
    // 2. 飲食經驗：第一次 100%；重複吃是否給經驗、每次遞減多少，由設定檔決定
    // =====================================================================
    @SubscribeEvent
    public static void onFoodFinish(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;

        ItemStack stack = event.getItem();
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food == null) return;

        RpgSetting s = RpgSetting.get();
        double extraHeal = s.virtualBonus(RpgService.data(player), "food_heal"); // 廚師特色：每次都生效
        if (extraHeal > 0.0D) player.heal((float) extraHeal);

        String foodId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        PlayerRpgData data = RpgService.data(player);

        int times = data.getEatCount(foodId); // 之前吃過幾次
        double factor;
        if (times == 0) {
            factor = 1.0D;
        } else if (!s.repeatFoodXp()) {
            RpgService.actionBar(player, "§7已品嚐過的料理，無法獲得額外經驗");
            return;
        } else {
            factor = Math.max(s.repeatFoodMinMultiplier(), 1.0D - s.repeatFoodDecay() * times);
        }

        data.markEaten(foodId);
        if (factor <= 0.0D) {
            RpgService.actionBar(player, "§7這道料理已經吃膩了，不再提供經驗");
            RpgSync.sync(player);
            return;
        }

        // 1.21.1：nutrition() = 飢餓值；saturation() 已是實際飽和度
        double baseXp = s.foodXp(food.nutrition(), food.saturation()) * factor;
        double gained = RpgService.grantXp(player, baseXp * lifeScale(player), XpSource.FOOD);
        RpgService.addProficiency(player, RpgRules.CRAFT_LIFE, s.profExpPerHit(RpgRules.CRAFT_LIFE));

        if (times == 0) {
            RpgService.actionBar(player, String.format(
                    "§6品嚐新料理！§f獲得 §a%.1f§f 點經驗值 §7(已解鎖美食圖鑑: %d 種)",
                    gained, data.getEatenFoods().size()));
        } else {
            RpgService.actionBar(player, String.format(
                    "§6再次品嚐 §7(第 %d 次，經驗 %.0f%%)§f 獲得 §a%.1f§f 點經驗值",
                    times + 1, factor * 100.0D, gained));
        }
        RpgSync.sync(player);
    }

    // =====================================================================
    // 3. 挖礦 / 農作物收成 (BreakEvent)
    // =====================================================================
    @SubscribeEvent(priority = EventPriority.LOWEST) // 等領地模組決定要不要取消
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)
                || !RpgService.isRealPlayer(player) || player.isCreative()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockState state = event.getState();
        BlockPos pos = event.getPos();

        if (RpgTags.isOre(state)) {
            handleOre(player, level, state, pos);
        } else if (isCropLike(state) && isMature(state)) {
            rewardHarvest(player);
        }
    }

    /** 生活類經驗隨玩家等級成長，讓礦工、農夫、廚師後期也升得動。 */
    private static double lifeScale(ServerPlayer player) {
        return 1.0D + (RpgService.data(player).getLevel() - 1) * RpgSetting.get().lifeXpPerLevel();
    }

    private static void handleOre(ServerPlayer player, ServerLevel level, BlockState state, BlockPos pos) {
        // 放置過的礦再挖不給經驗 (遠古遺骸不用絲綢之觸也會掉自己)
        if (PlacedOres.remove(level, pos)) {
            RpgService.actionBar(player, "§7放置過的礦石不提供挖礦經驗");
            return;
        }
        // Anti-Silk Touch Exploit：絲綢之觸且掉落「礦石方塊本身」→ 不給經驗
        if (silkTouchYieldsBlock(player, level, state, pos)) {
            RpgService.actionBar(player, "§7以絲綢之觸採集的礦石不提供挖礦經驗");
            return;
        }
        RpgSetting s = RpgSetting.get();
        double gained = RpgService.grantXp(player, s.miningXp(RpgTags.isRichOre(state)) * lifeScale(player), XpSource.MINING);
        RpgService.addProficiency(player, RpgRules.CRAFT_LIFE, s.profExpPerHit(RpgRules.CRAFT_LIFE));
        RpgService.actionBar(player, String.format("§b挖礦 §f+§a%.1f §fXP", gained));
        RpgSync.sync(player);
    }

    private static boolean silkTouchYieldsBlock(ServerPlayer player, ServerLevel level, BlockState state, BlockPos pos) {
        ItemStack tool = player.getMainHandItem();
        Holder<Enchantment> silk = level.registryAccess()
                .lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH);
        if (EnchantmentHelper.getItemEnchantmentLevel(silk, tool) <= 0) return false;

        Item self = state.getBlock().asItem();
        for (ItemStack drop : Block.getDrops(state, level, pos, level.getBlockEntity(pos), player, tool)) {
            if (drop.is(self)) return true;
        }
        return false;
    }

    private static void rewardHarvest(ServerPlayer player) {
        RpgSetting s = RpgSetting.get();
        double gained = RpgService.grantXp(player, s.farmingXp() * lifeScale(player), XpSource.FARMING);
        RpgService.addProficiency(player, RpgRules.CRAFT_LIFE, s.profExpPerHit(RpgRules.CRAFT_LIFE));
        RpgService.actionBar(player, String.format("§a收成 §f+§a%.1f §fXP", gained));
        RpgSync.sync(player);
    }

    /** 農夫特色：破壞成熟作物時，有機率讓掉落物加倍。 */
    @SubscribeEvent
    public static void onBlockDrops(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;
        if (!isCropLike(event.getState()) || !isMature(event.getState())) return;
        double chance = RpgSetting.get().virtualBonus(RpgService.data(player), "double_harvest");
        if (chance <= 0.0D || player.getRandom().nextDouble() >= chance) return;

        for (ItemEntity drop : List.copyOf(event.getDrops())) {
            ItemEntity extra = new ItemEntity(event.getLevel(), drop.getX(), drop.getY(), drop.getZ(), drop.getItem().copy());
            extra.setDefaultPickUpDelay();
            event.getDrops().add(extra);
        }
    }

    /** 拉弓速度 (弓與弩)：兩端都會執行，所以拉弓動畫也會同步變快。 */
    @SubscribeEvent
    public static void onDrawBow(LivingEntityUseItemEvent.Tick event) {
        if (!(event.getEntity() instanceof Player player)) return;
        Item item = event.getItem().getItem();
        if (!(item instanceof BowItem) && !(item instanceof CrossbowItem)) return;
        double speed = RpgSetting.get().virtualBonus(RpgService.data(player), "draw_speed");
        if (speed <= 0.0D) return;
        int t = player.tickCount;
        int extra = (int) (Math.floor((t + 1) * speed) - Math.floor(t * speed));
        if (extra > 0) event.setDuration(event.getDuration() - extra);
    }

    /** 農作物判定：原版 CropBlock / 地獄疙瘩 / 甜莓 / #minecraft:crops / Farmer's Delight 全部方塊。 */
    static boolean isCropLike(BlockState state) {
        Block b = state.getBlock();
        if (b instanceof CropBlock || b instanceof NetherWartBlock || b == Blocks.SWEET_BERRY_BUSH) return true;
        if (state.is(BlockTags.CROPS)) return true;
        return BuiltInRegistries.BLOCK.getKey(b).getNamespace().equals(ModCompat.FARMERS_DELIGHT);
    }

    private static IntegerProperty findAgeProperty(BlockState state) {
        for (Property<?> property : state.getProperties()) {
            if (property instanceof IntegerProperty ip && ip.getName().equals("age")) return ip;
        }
        return null;
    }

    /** 防刷：必須 age == maxAge (100% 成熟) 才算收成。 */
    static boolean isMature(BlockState state) {
        if (state.getBlock() instanceof CropBlock crop) return crop.isMaxAge(state);
        IntegerProperty age = findAgeProperty(state);
        if (age == null) return false;
        return state.getValue(age) >= Collections.max(age.getPossibleValues());
    }

    // ---- 右鍵收成 (Farmer's Delight 番茄、甜莓叢等)：記錄點擊當下的成熟狀態，下一 tick 檢查是否被收成 ----
    private record PendingHarvest(UUID playerId, ResourceKey<Level> dim, BlockPos pos, Block block,
                                  IntegerProperty age, int ageBefore, int tick) {}

    private static final List<PendingHarvest> PENDING = new ArrayList<>();

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getEntity() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;

        BlockPos pos = event.getPos().immutable();
        BlockState state = level.getBlockState(pos);
        if (!isCropLike(state) || !isMature(state)) return;
        IntegerProperty age = findAgeProperty(state);
        if (age == null) return;
        if (PENDING.size() > 256) return;

        for (PendingHarvest p : PENDING) {
            if (p.playerId().equals(player.getUUID()) && p.pos().equals(pos)) return;
        }
        PENDING.add(new PendingHarvest(player.getUUID(), level.dimension(), pos, state.getBlock(),
                age, state.getValue(age), player.server.getTickCount()));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        MinecraftServer server = event.getServer();
        int currentTick = server.getTickCount();

        Iterator<PendingHarvest> it = PENDING.iterator();
        while (it.hasNext()) {
            PendingHarvest p = it.next();
            if (p.tick() >= currentTick) continue; // 等到下一 tick 再判斷
            it.remove();

            ServerLevel level = server.getLevel(p.dim());
            ServerPlayer player = server.getPlayerList().getPlayer(p.playerId());
            if (level == null || player == null) continue;

            BlockState now = level.getBlockState(p.pos());
            boolean harvested = !now.is(p.block())
                    || (now.hasProperty(p.age()) && now.getValue(p.age()) < p.ageBefore());
            if (harvested) rewardHarvest(player);
        }
    }

    // =====================================================================
    // 4. 動物繁殖 (農業經驗)
    // =====================================================================
    @SubscribeEvent
    public static void onBabySpawn(BabyEntitySpawnEvent event) {
        if (!(event.getCausedByPlayer() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;
        if (event.getChild() == null) return;

        RpgSetting s = RpgSetting.get();
        double gained = RpgService.grantXp(player, s.breedingXp() * lifeScale(player), XpSource.FARMING);
        RpgService.addProficiency(player, RpgRules.CRAFT_LIFE, s.profExpPerHit(RpgRules.CRAFT_LIFE));
        RpgService.actionBar(player, String.format("§a畜牧 §f+§a%.1f §fXP", gained));
        RpgSync.sync(player);
    }

    // =====================================================================
    // 6. 怪物動態等級
    // =====================================================================
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        GunCompat.onSpawn(event.getEntity());
        if (!(event.getEntity() instanceof Mob mob)) return;

        RpgMobSetting ms = ConfigManager.mob();
        if (!ms.enabled() || !ms.isMobEnabled(mob.getType())) return; // 沒啟用就不掛資料

        MobLevelData mobData = mob.getData(ModAttachments.MOB_DATA);
        if (mobData.isCurrent()) return; // 已初始化絕不重骰 / 重複加血 (舊版算法的怪物會重算一次)

        Level level = event.getLevel();
        // true = 把創造模式玩家也納入搜尋；旁觀者仍被排除
        Player nearest = level.getNearestPlayer(mob.getX(), mob.getY(), mob.getZ(), ms.scanRadius(), true);

        int playerLevel = nearest == null ? -1 : RpgService.data(nearest).getLevel();
        int mobLevel = chooseLevel(mob, level, playerLevel, ms);

        mobData.setLevel(mobLevel);
        mobData.setBody(mob.getRandom().nextDouble() * 2.0D - 1.0D);
        mobData.markInitialized();

        MobScaling.apply(mob, mobLevel, ms);
        if (ms.showName()) applyMobName(mob, mobLevel, playerLevel, ms);
    }

    /** 依設定決定新生成怪物的等級。playerLevel = -1 代表附近沒有玩家。 */
    public static int chooseLevel(Mob mob, Level level, int playerLevel, RpgMobSetting ms) {
        BlockPos spawn = level.getSharedSpawnPos();
        int mobLevel;
        if (ms.byDistance()) {
            double ratio = level.dimensionType().coordinateScale(); // 地獄 1 格 = 主世界 8 格
            double dist = Math.hypot(mob.getX() * ratio - spawn.getX(), mob.getZ() * ratio - spawn.getZ());
            mobLevel = ms.distanceLevel(dist, level.dimension().location().toString())
                    + mob.getRandom().nextIntBetweenInclusive(-ms.distanceRandom(), ms.distanceRandom());
        } else if (playerLevel > 0) {
            mobLevel = playerLevel + mob.getRandom().nextIntBetweenInclusive(ms.offsetMin(), ms.offsetMax());
        } else {
            double dist = Math.sqrt(mob.blockPosition().distSqr(spawn));
            mobLevel = ms.minLevel() + (int) (dist / ms.noPlayerDistPerLevel())
                    + mob.getRandom().nextInt(ms.noPlayerRandomExtra() + 1);
        }
        return Mth.clamp(mobLevel, ms.minLevel(), ms.maxLevel());
    }

    /** 設定重新載入後，讓目前已載入的怪物也立刻套用新數值。 */
    public static void refreshMobs(MinecraftServer server) {
        RpgMobSetting ms = ConfigManager.mob();
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof Mob maid) MaidService.refresh(maid);
                MobLevelData data = levelData(entity);
                if (data == null) continue;
                Mob mob = (Mob) entity;
                if (hasLevelName(mob)) {
                    mob.setCustomName(null);
                    mob.setCustomNameVisible(false);
                }
                if (mob instanceof TrainingDummy dummy) {
                    dummy.setDummyLevel(data.getLevel());
                    continue;
                }
                if (!ms.enabled() || !ms.isMobEnabled(mob.getType())) {
                    float ratio = mob.getHealth() / Math.max(1.0F, mob.getMaxHealth());
                    MobScaling.clear(mob);
                    mob.setHealth(mob.getMaxHealth() * ratio);
                    mob.removeData(ModAttachments.MOB_DATA);
                    continue;
                }
                MobScaling.refresh(mob, ms);
                if (ms.showName()) {
                    Player nearest = level.getNearestPlayer(mob.getX(), mob.getY(), mob.getZ(), ms.scanRadius(), true);
                    applyMobName(mob, data.getLevel(), nearest == null ? -1 : RpgService.data(nearest).getLevel(), ms);
                }
            }
        }
    }

    /** 名稱是不是本模組加的 [Lv.XX] (玩家用名牌取的名字不動)。 */
    private static boolean hasLevelName(Mob mob) {
        return mob.hasCustomName() && mob.getCustomName().getString().startsWith("[Lv.");
    }

    /** 頭頂等級名稱：高於附近玩家指定等級以上顯示紅色。已有自訂名稱 (名牌) 或 Boss 不覆蓋。 */
    private static void applyMobName(Mob mob, int mobLevel, int nearestPlayerLevel, RpgMobSetting ms) {
        if ((mob.hasCustomName() && !hasLevelName(mob)) || mob.getType().is(RpgTags.BOSSES)) return;

        boolean dangerous = nearestPlayerLevel > 0 && mobLevel >= nearestPlayerLevel + ms.dangerousDiff();
        boolean elite = ms.tier(mob.getType()) != RpgMobSetting.Tier.NORMAL;
        MutableComponent name = Component.literal("[").withStyle(ChatFormatting.GRAY)
                .append(Component.literal("Lv." + mobLevel)
                        .withStyle(dangerous ? ChatFormatting.RED : ChatFormatting.YELLOW))
                .append(Component.literal("] ").withStyle(ChatFormatting.GRAY))
                .append(mob.getType().getDescription().copy().withStyle(elite ? ChatFormatting.GOLD : ChatFormatting.WHITE));
        mob.setCustomName(name);
        mob.setCustomNameVisible(true);
    }

    // =====================================================================
    // 7. 傷害攔截：各類傷害加成 (屬性點 / 種族 / 熟練度 / 職業) 全部來自設定檔
    // =====================================================================
    private enum DamageKind { MELEE, RANGED, GUN, MAGIC, NONE }

    @SubscribeEvent
    public static void onDamagePre(LivingDamageEvent.Pre event) {
        DamageSource source = event.getSource();
        MobLevelData victimData = levelData(event.getEntity());
        if (victimData != null && (source.getEntity() instanceof ServerPlayer || MaidService.data(source.getEntity()) != null)) {
            softenGear(event, share -> ConfigManager.mob().gearBlock(event.getEntity().getType(), share));
        }
        if (victimData != null && victimData.getGuard() > 1.0D) { // 血量超過 1024 上限的部分
            event.setNewDamage((float) (event.getNewDamage() / victimData.getGuard()));
        }
        if (event.getEntity() instanceof ServerPlayer target) {
            limitMobHit(event, target, RpgService.data(target).getLevel());
        } else if (MaidService.data(event.getEntity()) != null) {
            limitMobHit(event, event.getEntity(), MaidService.data(event.getEntity()).getLevel());
        }
        if (!(source.getEntity() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;
        if (event.getEntity() == player) return; // 不放大自傷

        RpgSetting s = RpgSetting.get();
        PlayerRpgData data = RpgService.data(player);
        double multiplier = 1.0D;
        GunCompat.Gun gun = GunCompat.fromSource(source, player);
        DamageKind kind = gun != null ? DamageKind.GUN : classify(source, player);

        switch (kind) {
            case MAGIC -> multiplier = (1.0D + s.virtualBonus(data, "magic_damage")
                    + data.getProficiencyLevel(RpgRules.MAGIC) * s.profBonusPerLevel(RpgRules.MAGIC))
                    * s.magicMultiplier(data.getPlayerClass());
            case MELEE -> multiplier = 1.0D + s.virtualBonus(data, "melee_damage")
                    + data.getProficiencyLevel(RpgRules.MELEE) * s.profBonusPerLevel(RpgRules.MELEE);
            case RANGED -> multiplier = 1.0D + s.virtualBonus(data, "ranged_damage")
                    + data.getProficiencyLevel(RpgRules.RANGED) * s.profBonusPerLevel(RpgRules.RANGED);
            case GUN -> multiplier = gunMultiplier(s, data, gun);
            case NONE -> { }
        }

        // 武器超過等級時打折 (槍械已在上面換算過)
        if (kind != DamageKind.GUN && kind != DamageKind.MAGIC) {
            multiplier *= GearScaling.weaponFactor(player, data.getLevel(), source, event.getEntity(), event.getOriginalDamage());
        }

        // 夜間 / 地底額外加成 (預設只有惡魔)
        double night = s.virtualBonus(data, "night_damage");
        if (night != 0.0D && isNightOrUnderground(player)) {
            multiplier *= 1.0D + night;
        }

        // 內建暴擊：只有沒安裝 Apothic Attributes 時才由本模組處理，基礎值與它相同 (5% 機率、1.5 倍)
        if (kind != DamageKind.NONE && !ModCompat.isLoaded(ModCompat.APOTHIC_ATTRIBUTES)
                && player.getRandom().nextDouble() < 0.05D + s.bonus(data, ModCompat.CRIT_CHANCE)) {
            multiplier *= 1.5D + s.bonus(data, ModCompat.CRIT_DAMAGE);
            player.crit(event.getEntity());
            player.level().playSound(null, event.getEntity().blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT,
                    SoundSource.PLAYERS, 1.0F, 1.0F);
        }

        // 等級壓制：怪物等級比「這位玩家」高時，玩家打牠的傷害降低 (隊友依各自的等級計算)
        if (victimData != null) {
            RpgMobSetting ms = ConfigManager.mob();
            multiplier *= 1.0D - Math.min(ms.suppressionMax(), ms.suppression(victimData.getLevel(), data.getLevel()));
        }

        if (multiplier != 1.0D) {
            event.setNewDamage((float) (event.getNewDamage() * Math.max(0.0D, multiplier)));
        }
    }

    /** 槍械：先換算成符合等級的強度，再加上屬性、熟練度與職業加成。 */
    private static double gunMultiplier(RpgSetting s, PlayerRpgData data, GunCompat.Gun gun) {
        return s.gunFactor(data.getLevel(), gun)
                * Math.max(0.0D, 1.0D + s.virtualBonus(data, "ranged_damage") + s.virtualBonus(data, "gun_damage")
                + data.getProficiencyLevel(RpgRules.RANGED) * s.profBonusPerLevel(RpgRules.RANGED));
    }

    /** 子彈命中：熟練度依傷害換算 (連射不會刷得特別快)，並有機率回收彈藥。回傳熟練度是否升級。 */
    private static boolean onGunHit(ServerPlayer player, RpgSetting s, GunCompat.Gun gun, double damage) {
        PlayerRpgData data = RpgService.data(player);
        double multiplier = gunMultiplier(s, data, gun);
        if (multiplier <= 0.0D || damage <= 0.0D) return false;
        // 霰彈的每顆彈丸、穿甲與非穿甲會分開計算傷害，所以用「佔一發的比例」換算
        double share = Math.min(1.0D, damage / (gun.shot() * multiplier));
        double chance = (s.gunAmmoReturn() + s.virtualBonus(data, "ammo_return")) * share;
        if (!player.hasInfiniteMaterials() && player.getRandom().nextDouble() < chance) {
            ItemStack ammo = GunCompat.ammo(gun);
            if (!ammo.isEmpty()) player.getInventory().add(ammo); // 背包滿了就不給，不掉在地上
        }
        return RpgService.addProficiency(player, RpgRules.RANGED,
                s.profExpPerHit(RpgRules.RANGED) * Math.min(1.0D, damage / (gun.dps() * multiplier)));
    }

    /** 有等級的生物才回傳資料，其他回傳 null。 */
    static MobLevelData levelData(Entity entity) {
        if (!(entity instanceof Mob mob) || !mob.hasData(ModAttachments.MOB_DATA)) return null;
        MobLevelData d = mob.getData(ModAttachments.MOB_DATA);
        return d.isInitialized() ? d : null;
    }

    /** 怪物打玩家或女僕：先套用單次傷害上限 (避免滿血秒殺)，再加上等級壓制。 */
    private static void limitMobHit(LivingDamageEvent.Pre event, LivingEntity target, int targetLevel) {
        Entity attacker = event.getSource().getEntity();
        MobLevelData mob = levelData(attacker);
        if (mob == null) return;
        RpgMobSetting ms = ConfigManager.mob();
        softenGear(event, ms::playerGearBlock);
        double damage = event.getNewDamage();
        double maxHit = ms.maxHit(attacker.getType(), event.getSource().is(DamageTypeTags.IS_EXPLOSION));
        if (maxHit > 0.0D) damage = MobScaling.softLimit(damage, maxHit * (target instanceof Player
                // 用同等級的標準血量，不用自己的血量：不然體質點再多，能扛的下數都一樣
                ? Math.min(ms.standardHealth(targetLevel), target.getMaxHealth() * 1.8D) : target.getMaxHealth()));
        damage *= (1.0D + ms.suppression(mob.getLevel(), targetLevel)) * ms.relief(mob.getLevel(), targetLevel)
                * pressure(target, attacker, damage / ms.standardHealth(targetLevel), ms);
        event.setNewDamage((float) damage);
    }

    /** 一次命中：時間、是誰、重擊的部分。 */
    private record Hit(long time, UUID by, double heavy) {}
    private static final Map<LivingEntity, List<Hit>> HITS = new WeakHashMap<>();

    /** 被圍毆 (最近 2 秒內還有幾隻別的怪物打到他) 與連續重擊 (同一隻最近幾秒打得多重) 的減傷。share = 這一下佔標準血量多少。 */
    private static double pressure(LivingEntity target, Entity attacker, double share, RpgMobSetting ms) {
        long now = target.level().getGameTime();
        UUID id = attacker.getUUID();
        List<Hit> hits = HITS.computeIfAbsent(target, k -> new ArrayList<>());
        double keep = Math.max(40.0D, ms.burstWindow());
        hits.removeIf(h -> now - h.time > keep || h.time > now);
        long others = hits.stream().filter(h -> now - h.time <= 40 && !h.by.equals(id)).map(Hit::by).distinct().count();
        double heavy = hits.stream().filter(h -> now - h.time <= ms.burstWindow() && h.by.equals(id)).mapToDouble(Hit::heavy).sum();
        hits.add(new Hit(now, id, ms.heavyPart(share)));
        return ms.crowdRelief((int) others) * ms.burstRelief(heavy);
    }

    /** 原版鑽石裝擋八成、加保護 IV 擋九成以上，裝備一好就完全打不動 (怪物和玩家都是)，所以越高的部分只算一部分。 */
    private static void softenGear(LivingDamageEvent.Pre event, DoubleUnaryOperator limit) {
        double blocked = event.getContainer().getReduction(DamageContainer.Reduction.ARMOR)
                + event.getContainer().getReduction(DamageContainer.Reduction.ENCHANTMENTS);
        double full = event.getNewDamage() + blocked;
        if (blocked <= 0.0D || full <= 0.0D) return;
        double share = blocked / full;
        double kept = limit.applyAsDouble(share);
        if (kept < share) event.setNewDamage((float) (full * (1.0D - kept)));
    }

    /** 怪物的等級傷害倍率：近戰、箭、爆炸、法術都會套用。 */
    @SubscribeEvent
    public static void onMobAttack(LivingIncomingDamageEvent event) {
        MobLevelData mob = levelData(event.getSource().getEntity());
        if (mob == null) return;
        double factor = MobScaling.hitFactor((Mob) event.getSource().getEntity(), mob, event.getAmount(),
                event.getEntity() instanceof Player, ConfigManager.mob());
        mob.setLastHit(factor);
        if (factor != 1.0D) event.setAmount((float) (event.getAmount() * factor));
    }

    /** 內建閃避：同樣只在沒安裝 Apothic Attributes 時生效。 */
    @SubscribeEvent
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;
        if (ModCompat.isLoaded(ModCompat.APOTHIC_ATTRIBUTES)) return;
        DamageSource source = event.getSource();
        if (source.getDirectEntity() == null || source.getEntity() == player
                || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) || source.is(DamageTypeTags.IS_EXPLOSION)) return;

        double chance = RpgSetting.get().bonus(RpgService.data(player), ModCompat.DODGE_CHANCE);
        if (chance > 0.0D && player.getRandom().nextDouble() < chance) {
            event.setCanceled(true);
            RpgService.actionBar(player, "§b閃避！");
            player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP,
                    SoundSource.PLAYERS, 0.7F, 1.6F);
        }
    }

    /** 傷害「實際造成後」才給熟練度與生命偷取，避免無效攻擊刷熟練度。 */
    @SubscribeEvent
    public static void onDamagePost(LivingDamageEvent.Post event) {
        DamageSource source = event.getSource();
        if (event.getEntity() instanceof TrainingDummy dummy) { // 只統計傷害，不給熟練度、回收彈藥與吸血
            dummy.record(source.getEntity(), event.getNewDamage());
            return;
        }
        if (!(source.getEntity() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;
        if (event.getEntity() == player) return;
        Achievements.hit(player, event.getNewDamage());

        RpgSetting s = RpgSetting.get();
        GunCompat.Gun gun = GunCompat.fromSource(source, player);
        boolean leveled = switch (gun != null ? DamageKind.GUN : classify(source, player)) {
            case GUN -> onGunHit(player, s, gun, event.getNewDamage());
            case MELEE -> RpgService.addProficiency(player, RpgRules.MELEE, s.profExpPerHit(RpgRules.MELEE));
            case RANGED -> RpgService.addProficiency(player, RpgRules.RANGED, s.profExpPerHit(RpgRules.RANGED));
            case MAGIC -> RpgService.addProficiency(player, RpgRules.MAGIC, s.profExpPerHit(RpgRules.MAGIC));
            case NONE -> false;
        };
        if (leveled) RpgSync.sync(player);

        // 生命偷取：有 Apothic Attributes 時由它的屬性處理 (種族設定檔已加上該屬性)，否則在此手動回血
        double steal = s.virtualBonus(RpgService.data(player), "life_steal");
        if (steal > 0.0D && ModCompat.lifeSteal().isEmpty()) {
            float heal = (float) (event.getNewDamage() * steal);
            if (heal > 0.0F) player.heal(heal);
        }
    }

    private static DamageKind classify(DamageSource source, ServerPlayer player) {
        if (isMagic(source)) return DamageKind.MAGIC;

        Entity direct = source.getDirectEntity();
        if (direct instanceof AbstractArrow
                || (direct instanceof Projectile && holdsRangedWeapon(player))) {
            return DamageKind.RANGED;
        }
        if (direct == player && RpgTags.isMeleeWeapon(player.getMainHandItem())) {
            return DamageKind.MELEE;
        }
        return DamageKind.NONE;
    }

    private static boolean holdsRangedWeapon(Player player) {
        return RpgTags.isRangedWeapon(player.getMainHandItem()) || RpgTags.isRangedWeapon(player.getOffhandItem());
    }

    /** 魔法傷害多重判定 (滿足任一即成立)：Tag / Ars Nouveau / Iron's Spells 命名空間 / 路徑關鍵字。 */
    static boolean isMagic(DamageSource source) {
        if (source.is(DamageTypeTags.WITCH_RESISTANT_TO)
                || source.is(RpgTags.C_IS_MAGIC)
                || source.is(RpgTags.NEO_IS_MAGIC)) {
            return true;
        }
        Optional<ResourceKey<DamageType>> key = source.typeHolder().unwrapKey();
        if (key.isEmpty()) return false;

        ResourceLocation id = key.get().location();
        String ns = id.getNamespace();
        if (ns.equals(ModCompat.ARS_NOUVEAU) || ns.equals(ModCompat.IRONS_SPELLBOOKS)) return true;

        String path = id.getPath();
        return path.contains("magic") || path.contains("spell")
                || path.contains("indirect_magic") || path.contains("thorns");
    }

    private static boolean isNightOrUnderground(ServerPlayer player) {
        Level level = player.level();
        BlockPos pos = player.blockPosition();

        boolean night = false;
        if (level.dimensionType().hasSkyLight() && !level.dimensionType().hasFixedTime()) {
            long t = level.getDayTime() % 24000L;
            night = t >= 13000L && t < 23000L;
        }
        boolean underground = !level.canSeeSky(pos) && pos.getY() < level.getSeaLevel() - 8;
        return night || underground;
    }
}
