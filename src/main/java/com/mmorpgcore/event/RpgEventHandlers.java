package com.mmorpgcore.event;

import com.mmorpgcore.entity.TrainingDummy;
import com.mmorpgcore.logic.Achievements;
import com.mmorpgcore.logic.ClassAbilities;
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
            RpgService.migrate(sp);      // 1.x 存檔升級、模組有增減時重選職業
            RpgService.giveHandbook(sp);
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

    static IntegerProperty findAgeProperty(BlockState state) {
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
    private enum DamageKind { MELEE, RANGED, GUN, OTHER_GUN, MAGIC, NONE }

    /** 這一下有沒有人在用 trinket_mods 的道具。沒有的話全部走原本的公式。 */
    private static boolean trinkets(Entity victim, DamageSource source) {
        List<String> mods = ConfigManager.mob().trinketMods();
        return com.mmorpgcore.compat.CurioCompat.uses(victim, mods) || com.mmorpgcore.compat.CurioCompat.uses(source.getEntity(), mods);
    }

    /** 有用那些道具：我們最先算，道具的減傷、加傷接在後面乘，才不會被上限吃掉。 */
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void onDamagePreTrinkets(LivingDamageEvent.Pre event) {
        landed(event);
        com.mmorpgcore.logic.Overview.before(event);
        long now = event.getEntity().level().getGameTime();
        while (!LATE.isEmpty() && LATE.peek().time != now) LATE.pop();
        Late late = new Late(event, now, event.getNewDamage());
        if (!LATE.isEmpty() && LATE.peek().event.getSource().getEntity() == event.getSource().getEntity()) late.base = Math.min(late.base, LATE.peek().raw); // 打人途中又觸發的追加傷害，以原本那一下為準
        late.raw = late.base;
        LATE.push(late);
        if (trinkets(event.getEntity(), event.getSource())) scale(event);
    }

    @SubscribeEvent
    public static void onDamagePre(LivingDamageEvent.Pre event) {
        if (!trinkets(event.getEntity(), event.getSource())) scale(event);
    }

    /** 一次傷害：base = 沒有別的模組插手時應該打多少。 */
    private static final class Late {
        final LivingDamageEvent.Pre event;
        final long time;
        double raw, base;
        double pre = 1.0D; // 飾品加的攻擊力與攻速已經讓 base 變成幾倍
        boolean done; // 我們的公式算完了沒
        double power, cut = 1.0D; // 清怪標準線：打折前的傷害、打了幾折
        double times, given; // 這一下途中，同一隻怪已經吃到的追加傷害：打折前、打折後各是幾倍
        double rawDamage, givenDamage; // 同上，實際傷害量 (只給面板看)
        Late(LivingDamageEvent.Pre event, long time, double base) { this.event = event; this.time = time; this.base = base; }
    }
    private static final java.util.ArrayDeque<Late> LATE = new java.util.ArrayDeque<>();
    /** 自動測試用：通知每一下被別的模組乘了幾倍、打折後幾倍。正式版沒有人掛上去。 */
    public static java.util.function.BiConsumer<Double, Double> onLate = (a, b) -> {};

    /** 這個人的飾品受總倍數上限管 (有戴其他模組的飾品，而且沒戴七咒戒)。 */
    private static boolean capped(ServerPlayer player, LivingEntity target) {
        List<String> mods = ConfigManager.mob().trinketMods();
        return RpgSetting.get().trinketTotal(strict(target)) > 0.0D && RpgService.isRealPlayer(player) && com.mmorpgcore.compat.CurioCompat.wearsOther(player, mods) && !com.mmorpgcore.compat.CurioCompat.cursed(player);
    }

    /** 飾品在這一刀途中追加的傷害：武器超過等級的折扣跟那一刀一樣，不能因為換了傷害種類就不打折。沒戴其他模組飾品的人一律 1。 */
    private static double outerFactor(LivingDamageEvent.Pre event, ServerPlayer player, int level) {
        if (LATE.size() < 2 || LATE.peek().event != event || !capped(player, event.getEntity())) return 1.0D;
        double least = 1.0D;
        for (Late l : LATE) if (l.event != event && l.event.getSource().getEntity() == player && l.event.getEntity() == event.getEntity()) least = Math.min(least, GearScaling.weaponFactor(player, level, l.event.getSource(), event.getEntity(), l.event.getOriginalDamage()));
        return least;
    }

    private static void scale(LivingDamageEvent.Pre event) {
        float before = event.getNewDamage();
        // 挨打的人戴著其他模組的飾品：先照沒戴的樣子算 (單下上限才對得上)，再把飾品的減傷乘回去
        if (before >= 0.0F && event.getEntity() instanceof ServerPlayer hurt && !LATE.isEmpty() && LATE.peek().event == event && LATE.peek().base > 0.0D && guarded(hurt)) {
            Late late = LATE.peek();
            double resisted = com.mmorpgcore.logic.TrinketHeal.resisted(hurt, event.getSource()), left = before / late.base;
            if (weaker != null && weaker.from == event.getContainer()) left *= weaker.left;
            event.setNewDamage((float) (late.base / resisted));
            scaleDamage(event);
            late.base = event.getNewDamage() * resisted;
            late.done = true;
            event.setNewDamage((float) (late.base * left));
            return;
        }
        scaleDamage(event);
        if (before <= 0.0F) return;
        Late mine = null, outer = null;
        for (Late l : LATE) if (l.event == event) mine = l; else if (mine != null && outer == null && l.event.getSource().getEntity() == event.getSource().getEntity() && l.event.getEntity() == event.getEntity()) outer = l;
        if (mine == null) return;
        mine.base *= event.getNewDamage() / before;
        mine.done = true;
        // 飾品在一刀途中追加的傷害不能自己再爆擊一次，變得比那一刀還重
        if (outer != null && outer.done && mine.base > outer.base && outer.base > 0.0D && event.getSource().getEntity() instanceof ServerPlayer player && capped(player, event.getEntity())) {
            event.setNewDamage((float) (event.getNewDamage() * outer.base / mine.base));
            mine.base = outer.base;
        }
    }

    /** 全部模組都算完之後：別的模組的飾品最後才乘上去的倍數，超過的部分打折。沒戴的人不變。 */
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void onDamagePreLast(LivingDamageEvent.Pre event) {
        while (!LATE.isEmpty() && LATE.peek().event != event) LATE.pop();
        if (LATE.isEmpty()) return;
        Late late = LATE.pop();
        limitLate(event, late);
        // 挨打的人身上飾品的減傷與閃避 (打中途中追加的那幾下不另外算)
        if (!LATE.isEmpty() || !(event.getEntity() instanceof ServerPlayer hurt) || late.base <= 0.0D || !RpgService.isRealPlayer(hurt) || event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        List<String> mods = ConfigManager.mob().trinketMods();
        if (!com.mmorpgcore.compat.CurioCompat.wearsOther(hurt, mods)) return;
        // 玩家互打時，對方飾品的加傷和自己飾品的減傷混在一起分不開。對方也有戴的話，先當作他加了 PVP_BOOST 倍
        double full = late.base / com.mmorpgcore.logic.TrinketHeal.resisted(hurt, event.getSource()) * (event.getSource().getEntity() instanceof ServerPlayer foe && com.mmorpgcore.compat.CurioCompat.wearsOther(foe, mods) ? PVP_BOOST : 1.0D);
        double was = event.getNewDamage();
        if (event.getNewDamage() < full) event.setNewDamage((float) com.mmorpgcore.logic.TrinketGuard.limit(hurt, full, event.getNewDamage()));
        onShield.accept(new double[] {full, was, event.getNewDamage()});
    }
    private static final double PVP_BOOST = 1.3D;

    /** 飾品讓怪物虛弱也是一種減傷：先還原成沒被虛弱的樣子，等一下跟其他減傷用同一份額度。自己丟的虛弱藥水不算。 */
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void onWeakHit(LivingIncomingDamageEvent event) {
        weaker = null;
        if (!(event.getEntity() instanceof ServerPlayer hurt) || !(event.getSource().getEntity() instanceof Mob mob) || event.getAmount() <= 0.0F || !guarded(hurt)) return;
        double left = com.mmorpgcore.logic.TrinketHeal.weakened(mob);
        if (left >= 1.0D) return;
        event.setAmount((float) (event.getAmount() / left));
        weaker = new Weaker(event.getContainer(), left);
    }
    private record Weaker(DamageContainer from, double left) {}
    private static Weaker weaker;

    /** 這個人的飾品減傷受 trinket_guard 管。 */
    private static boolean guarded(ServerPlayer player) {
        List<String> mods = ConfigManager.mob().trinketMods();
        return RpgSetting.get().trinketGuard() > 0.0D && RpgService.isRealPlayer(player) && com.mmorpgcore.compat.CurioCompat.wearsOther(player, mods) && !com.mmorpgcore.compat.CurioCompat.cursed(player);
    }

    /** 飾品取消死亡、補回半條命再加幾秒無敵，等於多一條命：照樣救，但只留一點血。 */
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST, receiveCanceled = true)
    public static void onRevive(net.neoforged.neoforge.event.entity.living.LivingDeathEvent event) {
        double most = RpgSetting.get().trinketRevive();
        if (!event.isCanceled() || most >= 1.0D || !(event.getEntity() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;
        List<String> mods = ConfigManager.mob().trinketMods();
        if (!com.mmorpgcore.compat.CurioCompat.wearsOther(player, mods) || com.mmorpgcore.compat.CurioCompat.cursed(player)) return;
        float left = (float) Math.max(1.0D, player.getMaxHealth() * most);
        if (player.getHealth() > left) player.setHealth(left);
        player.invulnerableTime = Math.min(player.invulnerableTime, 20);
    }
    /** 自動測試用：沒有飾品時多痛、飾品擋完、實際。正式版沒有人掛上去。 */
    public static java.util.function.Consumer<double[]> onShield = v -> {};

    /** 戴著其他模組飾品的人，最近一次近戰真的打中誰、多重。 */
    private record Blow(long time, float amount) {}
    private static final Map<LivingEntity, Map<UUID, Blow>> BLOWS = new WeakHashMap<>();

    /**
     * 近戰打中後對手有 0.5 秒打不出傷害。有些飾品會縮短它，或在打中途中補一下、順便把它改短，攻速就可以無限有效。
     * 所以自己記：0.5 秒內又打到同一個人，而且無敵時間還在倒數 (武器自己設計的連擊會直接歸零，不算)，就照原版的規則，只有比上一下重的部分才算。
     */
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void onCooldown(LivingIncomingDamageEvent event) {
        // 反過來，自己的飾品也不能把自己的無敵時間加長
        if (event.getEntity() instanceof ServerPlayer hurt && event.getContainer().getPostAttackInvulnerabilityTicks() > 20 && RpgSetting.get().trinketCooldown() && RpgService.isRealPlayer(hurt)
                && com.mmorpgcore.compat.CurioCompat.wearsOther(hurt, ConfigManager.mob().trinketMods())) event.setInvulnerabilityTicks(20);
        if (!(event.getSource().getEntity() instanceof ServerPlayer player) || event.getEntity() == player) return;
        if (!event.getSource().is(DamageTypeTags.IS_PLAYER_ATTACK)) { // 法術、弓箭：飾品也不能縮短。10 以下是法術或槍自己設計成沒有無敵時間，不動
            int ticks = event.getContainer().getPostAttackInvulnerabilityTicks();
            if (ticks > 10 && ticks < 20 && RpgSetting.get().trinketCooldown() && RpgService.isRealPlayer(player) && com.mmorpgcore.compat.CurioCompat.wearsOther(player, ConfigManager.mob().trinketMods())) event.setInvulnerabilityTicks(20);
            return;
        }
        if (!RpgSetting.get().trinketCooldown() || !RpgService.isRealPlayer(player) || event.getSource().is(DamageTypeTags.BYPASSES_COOLDOWN)) return;
        if (!com.mmorpgcore.compat.CurioCompat.wearsOther(player, ConfigManager.mob().trinketMods())) return;
        LivingEntity target = event.getEntity();
        long now = target.level().getGameTime();
        Blow last = BLOWS.computeIfAbsent(target, k -> new java.util.HashMap<>()).get(player.getUUID());
        float amount = event.getAmount();
        boolean soon = last != null && now >= last.time && now - last.time < 10 && target.invulnerableTime > 0;
        if (soon && amount <= last.amount) { event.setCanceled(true); return; }
        coming = new Coming(event.getContainer(), soon ? last.time : now, amount);
        if (soon) event.setAmount(amount - last.amount);
        if (event.getContainer().getPostAttackInvulnerabilityTicks() < 20) event.setInvulnerabilityTicks(20);
    }
    /** 正要打中的這一下。真的打中 (沒被無敵時間擋掉) 才記進 BLOWS。 */
    private record Coming(DamageContainer from, long time, float amount) {}
    private static Coming coming;

    private static void landed(LivingDamageEvent.Pre event) {
        Coming c = coming;
        if (c == null || c.from != event.getContainer() || event.getSource().getEntity() == null) return;
        coming = null;
        BLOWS.computeIfAbsent(event.getEntity(), k -> new java.util.HashMap<>()).put(event.getSource().getEntity().getUUID(), new Blow(c.time, c.amount));
    }

    private static void limitLate(LivingDamageEvent.Pre event, Late late) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player) || event.getEntity() == player || !RpgService.isRealPlayer(player)) return;
        if (late.base <= 0.0D) return;
        if (event.getNewDamage() <= 0.0F) { // 有些飾品會讓這一下完全沒傷害，面板也要看得到
            com.mmorpgcore.logic.Overview.hit(player, event.getEntity(), event.getContainer(), strict(event.getEntity()), late.base, 0.0D, 0.0D);
            return;
        }
        double times = event.getNewDamage() / late.base;
        Late whole = late; // 追加傷害跟引發它的那一下共用同一份額度
        for (Late l : LATE) if (l.event.getEntity() == event.getEntity() && l.event.getSource().getEntity() == player) whole = l;
        List<String> mods = ConfigManager.mob().trinketMods();
        double limited = times;
        if (com.mmorpgcore.compat.CurioCompat.wearsOther(player, mods)) {
            double total = whole.times + times;
            RpgSetting s = RpgSetting.get();
            boolean both = com.mmorpgcore.compat.CurioCompat.cursed(player), boss = strict(event.getEntity());
            double pre = Math.max(late.pre, whole.pre);
            DoubleUnaryOperator most = both || s.trinketTotal(boss) <= 0.0D ? t -> s.limitLate(t, both, boss) : t -> s.limitTotal(t * pre, boss) / pre;
            limited = most.applyAsDouble(total) - whole.given;
            limited = Math.min(times, whole == late ? Math.max(limited, Math.min(times, Math.min(1.0D, most.applyAsDouble(1.0D)))) : Math.max(limited, 0.0D)); // 本來那一下至少算滿
            if (whole == late && late.givenDamage > 0.0D) { // 這一下途中飾品已經追加過傷害：照實際傷害量合起來打折，追加吃掉的從這一下扣
                double sum = most.applyAsDouble(late.rawDamage / late.base + times);
                limited = Math.clamp(sum - late.givenDamage / late.base, Math.min(times, RpgSetting.get().lateLeast()), times);
            }
            if (late.power > 0.0D && late.cut > 0.0D) { // 一次打一群時，飾品多出來的也要在清怪標準線以內
                double cut = com.mmorpgcore.logic.BurstLimit.crowdLate(player, event.getEntity(), late.power * limited, RpgSetting.get().crowdLine(RpgService.data(player).getLevel()));
                limited = Math.min(limited, Math.max(limited * cut / late.cut, Math.min(times, 1.0D)));
            }
        }
        whole.times += times;
        whole.given += limited;
        whole.rawDamage += late.base * times;
        whole.givenDamage += late.base * limited;
        onLate.accept(times, limited);
        if (whole == late) com.mmorpgcore.logic.Overview.hit(player, event.getEntity(), event.getContainer(), strict(event.getEntity()), late.base, whole.rawDamage / late.base, whole.givenDamage / late.base);
        if (limited < times) event.setNewDamage((float) (late.base * limited));
        settled = new Settled(event.getContainer(), whole == late ? null : whole, event.getNewDamage(), limited > 0.0D ? times / limited : 1.0D);
    }

    /** 我們算完的那一下：outer = 它是哪一下途中追加的 (null = 自己就是主攻擊)。 */
    private record Settled(net.neoforged.neoforge.common.damagesource.DamageContainer from, Late outer, double expected, double cut) {}
    private static Settled settled;

    /** 有些模組等全部人算完才改傷害，所以最後以真正扣掉的為準，修正面板的紀錄與追加傷害的帳。 */
    public static void onDamageDone(LivingDamageEvent.Post event) {
        Settled s = settled;
        if (s == null || s.from.getSource() != event.getSource() || s.from.getOriginalDamage() != event.getOriginalDamage()) return;
        settled = null;
        double more = event.getNewDamage() + event.getReduction(net.neoforged.neoforge.common.damagesource.DamageContainer.Reduction.ABSORPTION) - s.expected;
        if (Math.abs(more) < 1.0E-3D * Math.max(1.0D, s.expected)) return;
        if (s.outer == null) com.mmorpgcore.logic.Overview.fix(s.from, more * s.cut, more);
        else { s.outer.rawDamage += more * s.cut; s.outer.givenDamage += more; }
    }

    /** 飾品打折用哪個倍數：Boss、玩家、設成 Boss 的訓練假人用比較嚴的，一般怪與菁英怪用比較寬的。 */
    private static boolean strict(LivingEntity victim) {
        return victim instanceof Player || victim instanceof TrainingDummy dummy && dummy.boss()
                || ConfigManager.mob().tier(victim.getType()) == RpgMobSetting.Tier.BOSS;
    }

    /** 手上的東西揮出去算不算近戰武器 (面板用，規則跟 classify 相同)。 */
    public static boolean isMelee(ItemStack held) { return RpgTags.isMeleeWeapon(held) || RpgTags.untaggedMelee(held); }

    private static void scaleDamage(LivingDamageEvent.Pre event) {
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
            event.setNewDamage((float) ClassAbilities.defend(target, source, event.getNewDamage()));
        } else if (MaidService.data(event.getEntity()) != null) {
            limitMobHit(event, event.getEntity(), MaidService.data(event.getEntity()).getLevel());
        }
        if (victimData != null && source.getEntity() == null && loose(source, event.getOriginalDamage()) && event.getEntity().getKillCredit() instanceof ServerPlayer hunter && com.mmorpgcore.compat.CurioCompat.uses(hunter, ConfigManager.mob().trinketMods())) {
            event.setNewDamage((float) (event.getNewDamage() * fixedGrowth(event.getEntity()))); // 正在跟玩家打的怪，身上別的模組的侵蝕、隕石
        }
        if (!(source.getEntity() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;
        if (event.getEntity() == player || ClassAbilities.reflecting()) return; // 不放大自傷與盾牌反彈

        RpgSetting s = RpgSetting.get();
        PlayerRpgData data = RpgService.data(player);
        double multiplier = 1.0D;
        boolean sureCrit = false;
        GunCompat.Gun gun = GunCompat.fromSource(source, player);
        DamageKind kind = gun != null ? DamageKind.GUN : classify(source, player, event.getOriginalDamage());

        switch (kind) {
            case MAGIC -> multiplier = (1.0D + (s.virtualBonus(data, "magic_damage")
                    + data.getProficiencyLevel(RpgRules.MAGIC) * s.profBonusPerLevel(RpgRules.MAGIC)) * s.mageGrowth(data.getPlayerClass(), data.getLevel()))
                    * (1.0D + s.virtualBonus(data, "class_magic")) * ClassAbilities.spread(player, event.getEntity());
            case MELEE -> {
                ClassAbilities.Strike strike = ClassAbilities.melee(player, data, event.getEntity());
                sureCrit = strike.crit();
                multiplier = (1.0D + s.virtualBonus(data, "melee_damage")
                        + data.getProficiencyLevel(RpgRules.MELEE) * s.profBonusPerLevel(RpgRules.MELEE))
                        * (1.0D + s.virtualBonus(data, "class_melee")) * strike.multiplier();
                for (Late l : LATE) if (l.event == event) { double[] p = com.mmorpgcore.logic.TrinketHealth.power(player, data.getLevel(), source, event.getEntity()); l.pre = p[0] * p[1]; break; }
            }
            case RANGED -> multiplier = (1.0D + s.virtualBonus(data, "ranged_damage")
                    + data.getProficiencyLevel(RpgRules.RANGED) * s.profBonusPerLevel(RpgRules.RANGED))
                    * (1.0D + s.virtualBonus(data, "class_ranged")) * ClassAbilities.distance(data, player, event.getEntity());
            case GUN -> multiplier = gunMultiplier(s, data, gun);
            case OTHER_GUN -> multiplier = com.mmorpgcore.logic.BurstLimit.measuredFactor(player, event.getEntity(), event.getOriginalDamage(), data.getLevel()) * otherGunBonus(s, data);
            case NONE -> { // 反傷之類寫死的數值。空手、拿工具打人與爆炸不算
                if (victimData != null && com.mmorpgcore.compat.CurioCompat.uses(player, ConfigManager.mob().trinketMods()) && !source.is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK) && !source.is(DamageTypeTags.IS_EXPLOSION) && !(source.getDirectEntity() instanceof Projectile)) multiplier = fixedGrowth(event.getEntity());
            }
        }

        if (kind != DamageKind.GUN && kind != DamageKind.OTHER_GUN) multiplier *= Math.max(0.0D, 1.0D + s.virtualBonus(data, "damage_dealt")); // 守護者、牧師的代價

        if (kind != DamageKind.NONE) multiplier *= ClassAbilities.raceDamage(player, data);

        // 武器超過等級時打折 (槍械已在上面換算過)
        if (kind != DamageKind.GUN && kind != DamageKind.OTHER_GUN && kind != DamageKind.MAGIC) {
            multiplier *= Math.min(GearScaling.weaponFactor(player, data.getLevel(), source, event.getEntity(), event.getOriginalDamage()), outerFactor(event, player, data.getLevel()));
        }

        // 法術每一下也一樣：超過的部分照公式打折，不鎖死
        if (kind == DamageKind.MAGIC && event.getOriginalDamage() > 0.0F) {
            multiplier *= s.limitSpell(event.getOriginalDamage(), data.getLevel()) / event.getOriginalDamage();
        }

        // 夜間 / 地底額外加成 (預設只有惡魔)
        double night = s.virtualBonus(data, "night_damage");
        if (night != 0.0D && isNightOrUnderground(player)) {
            multiplier *= 1.0D + night;
        }

        // 內建暴擊：只有沒安裝 Apothic Attributes 時才由本模組處理，基礎值與它相同 (5% 機率、1.5 倍)
        if (kind != DamageKind.NONE && !ModCompat.isLoaded(ModCompat.APOTHIC_ATTRIBUTES)
                && (sureCrit || player.getRandom().nextDouble() < 0.05D + s.bonus(data, ModCompat.CRIT_CHANCE))) {
            multiplier *= 1.5D + s.bonus(data, ModCompat.CRIT_DAMAGE);
            player.crit(event.getEntity());
            player.level().playSound(null, event.getEntity().blockPosition(), SoundEvents.PLAYER_ATTACK_CRIT,
                    SoundSource.PLAYERS, 1.0F, 1.0F);
        }

        if (sureCrit && ModCompat.isLoaded(ModCompat.APOTHIC_ATTRIBUTES)) multiplier *= 1.5D; // 有 Apothic 時暴擊由它處理，這裡補上必暴

        // 清怪標準線：近戰的範圍劍技與其他模組的槍，一次打一群時總傷害有上限。法術不受影響，打單隻不變
        if (kind == DamageKind.MELEE || kind == DamageKind.OTHER_GUN) {
            double power = event.getOriginalDamage() * multiplier, cut = com.mmorpgcore.logic.BurstLimit.crowd(player, event.getEntity(), power, s.crowdLine(data.getLevel()));
            for (Late l : LATE) if (l.event == event) { l.power = power; l.cut = cut; break; }
            multiplier *= cut;
        }

        else for (Late l : LATE) if (l.event == event) { l.power = event.getOriginalDamage() * multiplier; break; } // 槍與法術本身不受清怪標準線限制，只有飾品多出來的部分要看

        // 每秒傷害標準線：不管是哪個模組的法術或武器，超過正常輸出的部分打折。槍械已經有自己的換算
        if (kind != DamageKind.GUN && kind != DamageKind.OTHER_GUN) multiplier *= com.mmorpgcore.logic.BurstLimit.factor(player, event.getEntity(), event.getOriginalDamage() * multiplier, s.burstLine(data.getLevel()));

        // 等級壓制：怪物等級比「這位玩家」高時，玩家打牠的傷害降低 (隊友依各自的等級計算)
        if (victimData != null) {
            RpgMobSetting ms = ConfigManager.mob();
            multiplier *= 1.0D - Math.min(ms.suppressionMax(), ms.suppression(victimData.getLevel(), data.getLevel()));
        }

        if (multiplier != 1.0D) {
            event.setNewDamage((float) (event.getNewDamage() * Math.max(0.0D, multiplier)));
        }
    }

    /** 沒有主人的傷害裡，哪些是其他模組寫死的：自己的傷害類型，或比原版中毒 (每次 1) 重的魔法傷害。 */
    private static boolean loose(DamageSource source, float raw) {
        String mod = namespace(source);
        return !mod.isEmpty() && !mod.equals("minecraft") && !mod.equals("neoforge") || source.is(net.minecraft.world.damagesource.DamageTypes.MAGIC) && raw > 1.0F;
    }

    private static double fixedGrowth(LivingEntity mob) {
        return 1.0D + (com.mmorpgcore.logic.MobScaling.healthGrowth(mob) - 1.0D) * ConfigManager.mob().fixedDamageShare();
    }

    /** 槍械：先換算成符合等級的強度，再加上屬性、熟練度與職業加成。 */
    private static double gunMultiplier(RpgSetting s, PlayerRpgData data, GunCompat.Gun gun) {
        return s.gunFactor(data.getLevel(), gun) * gunBonus(s, data);
    }

    /** 認不出是槍還是魔法道具的遠程武器：靈巧系與智力系的加成取高的，法師拿到也不吃虧。 */
    private static double otherGunBonus(RpgSetting s, PlayerRpgData data) {
        double magic = (1.0D + (s.virtualBonus(data, "magic_damage") + data.getProficiencyLevel(RpgRules.MAGIC) * s.profBonusPerLevel(RpgRules.MAGIC)) * s.mageGrowth(data.getPlayerClass(), data.getLevel()))
                * (1.0D + s.virtualBonus(data, "class_magic")) * Math.max(0.0D, 1.0D + s.virtualBonus(data, "damage_dealt")) * s.gunEarly(data.getLevel());
        return Math.max(gunBonus(s, data), magic);
    }

    private static double gunBonus(RpgSetting s, PlayerRpgData data) {
        return s.gunEarly(data.getLevel())
                * Math.max(0.0D, 1.0D + s.virtualBonus(data, "ranged_damage") + s.virtualBonus(data, "gun_damage")
                + data.getProficiencyLevel(RpgRules.RANGED) * s.profBonusPerLevel(RpgRules.RANGED))
                * (1.0D + s.virtualBonus(data, "class_gun")) * Math.max(0.0D, 1.0D + s.virtualBonus(data, "damage_dealt"));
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

    /**
     * 其他模組讓怪物這一下變成幾倍。先算完上限與遞減，最後才乘回去：不然減傷飾品減掉的部分會被單下上限吃光，等於沒戴。
     * 只看用 trinket_mods 道具的人。加傷只有戴著 full_pain_items 的人才算 (其他加傷照樣受上限保護，不會被秒殺)。
     */
    private record Pain(long time, Entity attacker, double raw, double ours, double times) {}
    private static final Map<LivingEntity, Pain> PAIN = new WeakHashMap<>();

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void onPainFirst(LivingIncomingDamageEvent event) {
        PAIN.remove(event.getEntity());
        if (levelData(event.getSource().getEntity()) == null || !(event.getEntity() instanceof ServerPlayer p) || !com.mmorpgcore.compat.CurioCompat.uses(p, ConfigManager.mob().trinketMods())) return;
        PAIN.put(p, new Pain(p.level().getGameTime(), event.getSource().getEntity(), event.getAmount(), 1.0D, 1.0D));
    }

    /** 全部模組都改完之後，除掉本模組的等級倍率，剩下的就是別人加的倍數；傷害先還原成沒加倍的，照正常流程扣護甲。 */
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void onPainLast(LivingIncomingDamageEvent event) {
        Pain p = PAIN.get(event.getEntity());
        if (p == null || p.raw <= 0.0D) return;
        double times = event.getAmount() / (p.raw * p.ours);
        if (times <= 0.0D || times > 0.999D && times < 1.001D || times > 1.0D && !com.mmorpgcore.compat.CurioCompat.wearsAny(event.getEntity(), ConfigManager.mob().fullPainItems())) { PAIN.remove(event.getEntity()); return; }
        PAIN.put(event.getEntity(), new Pain(p.time, p.attacker, p.raw, p.ours, times));
        event.setAmount((float) (p.raw * p.ours));
    }

    /** 單下上限、職業減傷、守護者分擔都算完了，最後才把別人加的倍數乘回去。 */
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void onPainDamage(LivingDamageEvent.Pre event) {
        Pain p = PAIN.remove(event.getEntity());
        if (p != null && p.time == event.getEntity().level().getGameTime() && p.attacker == event.getSource().getEntity()) event.setNewDamage((float) (event.getNewDamage() * p.times));
    }

    /** 地獄刃片的處決：它用「沒加成的傷害 x5」蓋掉算好的傷害，怪物血量隨等級變多之後反而打不死。條件是它判定的，結果照它說的：直接打死。 */
    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.LOWEST)
    public static void onExecute(LivingDamageEvent.Pre event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer p) || levelData(event.getEntity()) == null || !event.getSource().is(DamageTypeTags.IS_PLAYER_ATTACK)) return;
        if (event.getNewDamage() >= event.getEntity().getHealth() || Math.abs(event.getNewDamage() - event.getOriginalDamage() * 5.0F) > 1.0E-3F) return;
        if (com.mmorpgcore.compat.CurioCompat.wearsAny(p, EXECUTE_ITEMS)) event.setNewDamage(event.getEntity().getHealth() + event.getEntity().getAbsorptionAmount() + 1.0F);
    }
    private static final List<String> EXECUTE_ITEMS = List.of("enigmaticlegacyplus:hell_blade_charm", "enigmaticlegacy:hell_blade_charm");

    /** 一次命中：時間、是誰、重擊的部分。 */
    private record Hit(long time, UUID by, double heavy) {}
    private static final Map<LivingEntity, List<Hit>> HITS = new WeakHashMap<>();

    /** 自動測試用：連打很多下量單下傷害時，每一下都當成第一下。 */
    public static void clearHits(LivingEntity e) { HITS.remove(e); }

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
        Pain pain = PAIN.get(event.getEntity());
        // 打怪的寵物：用加成前的傷害算成長，寵物加傷才不會打折。打玩家：被減過的用減之前的，被加過的照加過的算
        double raw = pain == null ? event.getEntity() instanceof Mob && com.mmorpgcore.compat.CurioCompat.uses(event.getSource().getEntity(), ConfigManager.mob().trinketMods()) ? Math.min(event.getAmount(), event.getContainer().getOriginalDamage()) : event.getAmount()
                : com.mmorpgcore.compat.CurioCompat.wearsAny(event.getEntity(), ConfigManager.mob().fullPainItems()) ? pain.raw : Math.max(pain.raw, event.getAmount());
        double factor = MobScaling.hitFactor((Mob) event.getSource().getEntity(), mob, raw,
                event.getEntity() instanceof Player, ConfigManager.mob());
        mob.setLastHit(factor);
        if (pain != null) PAIN.put(event.getEntity(), new Pain(pain.time, pain.attacker, pain.raw, factor, 1.0D));
        if (factor != 1.0D) event.setAmount((float) (event.getAmount() * factor));
    }

    /** 鐵魔像、女僕這類會自動找怪打的，不要自己跑去打訓練假人。主人正在打的話，寵物照樣會幫忙。 */
    @SubscribeEvent
    public static void onTargetDummy(net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent event) {
        if (!(event.getNewAboutToBeSetTarget() instanceof TrainingDummy dummy)) return;
        if (event.getEntity() instanceof net.minecraft.world.entity.OwnableEntity pet && pet.getOwner() instanceof LivingEntity owner && owner.getLastHurtMob() == dummy) return;
        event.setCanceled(true);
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
        if (event.getOriginalDamage() < 10000F) Achievements.hit(player, event.getNewDamage()); // 有些 Boss 用超大傷害演出死亡
        if (ClassAbilities.reflecting()) return;

        RpgSetting s = RpgSetting.get();
        GunCompat.Gun gun = GunCompat.fromSource(source, player);
        boolean leveled = switch (gun != null ? DamageKind.GUN : classify(source, player, event.getOriginalDamage())) {
            case GUN -> onGunHit(player, s, gun, event.getNewDamage());
            case OTHER_GUN -> RpgService.addProficiency(player, RpgRules.RANGED, s.profExpPerHit(RpgRules.RANGED) * Math.min(1.0D, event.getNewDamage() / (s.gunTarget(RpgService.data(player).getLevel()) * otherGunBonus(s, RpgService.data(player)))));
            case MELEE -> RpgService.addProficiency(player, RpgRules.MELEE, s.profExpPerHit(RpgRules.MELEE));
            case RANGED -> RpgService.addProficiency(player, RpgRules.RANGED, s.profExpPerHit(RpgRules.RANGED));
            case MAGIC -> RpgService.addProficiency(player, RpgRules.MAGIC, s.profExpPerHit(RpgRules.MAGIC));
            case NONE -> false;
        };
        if (leveled) RpgSync.sync(player);

        // 生命偷取：有 Apothic Attributes 時由它的屬性處理 (種族設定檔已加上該屬性)，否則在此手動回血
        ClassAbilities.bloodPact(player, event.getEntity(), event.getNewDamage());
        double steal = s.virtualBonus(RpgService.data(player), "life_steal");
        if (steal > 0.0D && ModCompat.lifeSteal().isEmpty()) {
            float heal = (float) (event.getNewDamage() * steal);
            if (heal > 0.0F) player.heal(heal);
        }
    }

    private static DamageKind classify(DamageSource source, ServerPlayer player, float raw) {
        if (isMagic(source)) return DamageKind.MAGIC;

        Entity direct = source.getDirectEntity();
        if (otherGun(source, player, raw)) return DamageKind.OTHER_GUN;
        if (direct instanceof AbstractArrow
                || (direct instanceof Projectile && holdsRangedWeapon(player))) {
            return DamageKind.RANGED;
        }
        if (direct == player && (RpgTags.isMeleeWeapon(player.getMainHandItem()) || swungUntagged(source, player))) {
            return DamageKind.MELEE;
        }
        return DamageKind.NONE;
    }

    /** 玩家最近一次真的揮手攻擊是哪一刻；投射物是拿著什麼的時候射出去的 (true = 近戰武器)。 */
    private static final Map<Player, Integer> SWING = new WeakHashMap<>();
    private static final Map<Entity, Boolean> SHOT_WITH_MELEE = new WeakHashMap<>();

    @SubscribeEvent(priority = net.neoforged.bus.api.EventPriority.HIGHEST)
    public static void onSwing(net.neoforged.neoforge.event.entity.player.AttackEntityEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) SWING.put(p, p.server.getTickCount());
    }

    @SubscribeEvent
    public static void onShot(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent e) {
        if (!e.getLevel().isClientSide() && e.getEntity() instanceof Projectile q && q.getOwner() instanceof ServerPlayer p) SHOT_WITH_MELEE.put(q, RpgTags.isMeleeWeapon(p.getMainHandItem()));
    }

    /** 揮沒登記標籤的武器時，用的是那個模組自己的傷害類型 (例如破甲戰錘)，不是原版的玩家攻擊。 */
    public static boolean ownType(DamageSource source, ServerPlayer player) {
        String mod = namespace(source);
        ItemStack held = player.getMainHandItem();
        return !mod.isEmpty() && !mod.equals("minecraft") && !mod.equals("neoforge") && source.getDirectEntity() == player && !isMagic(source)
                && mod.equals(BuiltInRegistries.ITEM.getKey(held.getItem()).getNamespace()) && SWING.getOrDefault(player, -1) == player.server.getTickCount()
                && !RpgTags.isMeleeWeapon(held) && RpgTags.untaggedMelee(held);
    }

    /** 作者沒登記近戰標籤的武器：真的揮了手、而且物品自己加攻擊力就算近戰。鎬、鏟、鋤維持不算。 */
    private static boolean swungUntagged(DamageSource source, ServerPlayer player) {
        ItemStack held = player.getMainHandItem();
        return (source.is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK) || ownType(source, player))
                && SWING.getOrDefault(player, -1) == player.server.getTickCount() && RpgTags.untaggedMelee(held);
    }

    private static boolean meleeItem(ItemStack stack) {
        return RpgTags.isMeleeWeapon(stack) || stack.getAttributeModifiers().modifiers().stream().anyMatch(m -> m.attribute().is(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE));
    }

    /** 其他模組的槍：沒有揮手卻打出玩家攻擊，或是模組自己的子彈。看開槍當下拿什麼，換武器、槍壞掉都不影響。 */
    private static boolean otherGun(DamageSource source, ServerPlayer player, float raw) {
        Entity direct = source.getDirectEntity();
        if (direct == null || direct instanceof AbstractArrow) return false;
        if (direct == player) {
            ItemStack held = player.getMainHandItem();
            String item = BuiltInRegistries.ITEM.getKey(held.getItem()).getNamespace();
            if (item.equals("minecraft") || meleeItem(held)) return false;
            return namespace(source).equals(item) || source.is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK) && SWING.getOrDefault(player, -1) != player.server.getTickCount();
        }
        if (!(direct instanceof Projectile)) { // 有些槍模組的子彈不是標準投射物：跟手上的武器同一個模組才算
            String mod = BuiltInRegistries.ENTITY_TYPE.getKey(direct.getType()).getNamespace();
            return !(direct instanceof LivingEntity) && !mod.equals("minecraft") && mod.equals(BuiltInRegistries.ITEM.getKey(player.getMainHandItem().getItem()).getNamespace()) && !meleeItem(player.getMainHandItem());
        }
        return direct instanceof Projectile && !BuiltInRegistries.ENTITY_TYPE.getKey(direct.getType()).getNamespace().equals("minecraft") && !SHOT_WITH_MELEE.getOrDefault(direct, false);
    }

    private static String namespace(DamageSource source) { return source.typeHolder().unwrapKey().map(k -> k.location().getNamespace()).orElse(""); }

    private static Object magicKey;
    private static java.util.Set<String> magicMods = java.util.Set.of();

    /** 魔法模組 = 自己的傷害類型裡，至少三分之一 (含女巫抗性) 被標成魔法，而且作者自己明確標了 2 種以上。只有陽光、聖水這類標記的不算。 */
    static java.util.Set<String> magicMods(net.minecraft.core.RegistryAccess access) {
        var reg = access.registryOrThrow(net.minecraft.core.registries.Registries.DAMAGE_TYPE);
        if (magicKey == reg) return magicMods;
        java.util.Map<String, int[]> count = new java.util.HashMap<>();
        reg.holders().forEach(h -> {
            int[] n = count.computeIfAbsent(h.key().location().getNamespace(), k -> new int[3]);
            n[0]++;
            if (h.is(RpgTags.C_IS_MAGIC) || h.is(RpgTags.NEO_IS_MAGIC)) n[2]++;
            if (h.is(RpgTags.C_IS_MAGIC) || h.is(RpgTags.NEO_IS_MAGIC) || h.is(DamageTypeTags.WITCH_RESISTANT_TO)) n[1]++;
        });
        java.util.Set<String> out = new java.util.HashSet<>();
        count.forEach((k, n) -> { if (!k.equals("minecraft") && (n[2] >= 5 || n[2] >= 2 && n[1] * 3 >= n[0])) out.add(k); });
        magicKey = reg;
        return magicMods = out;
    }

    /** 沒標到的傷害，只有來自魔法模組才算魔法。揮近戰武器、射箭、拿弓都不算。 */
    private static boolean fromMagicMod(DamageSource source) {
        if (!(source.getEntity() instanceof ServerPlayer p)) return false;
        Entity direct = source.getDirectEntity();
        if (source.is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK) || direct instanceof AbstractArrow) return false;
        java.util.Set<String> mods = magicMods(p.level().registryAccess());
        return mods.contains(namespace(source)) || direct != null && direct != p && mods.contains(BuiltInRegistries.ENTITY_TYPE.getKey(direct.getType()).getNamespace());
    }

    private static boolean holdsRangedWeapon(Player player) {
        return RpgTags.isRangedWeapon(player.getMainHandItem()) || RpgTags.isRangedWeapon(player.getOffhandItem());
    }

    /** 魔法傷害多重判定 (滿足任一即成立)：Tag / Ars Nouveau / Iron's Spells 命名空間 / 路徑關鍵字。 */
    static boolean isMagic(DamageSource source) {
        if (source.is(DamageTypeTags.WITCH_RESISTANT_TO)
                || source.is(RpgTags.C_IS_MAGIC)
                || source.is(RpgTags.NEO_IS_MAGIC) || fromMagicMod(source)) {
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
