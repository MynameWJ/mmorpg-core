package com.mmorpgcore.logic;

import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.item.ChefMark;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.RpgRules;
import com.mmorpgcore.util.RpgSync;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.Level;

/** 副職：經驗、升級、料理判定與廚師的效果。 */
public final class LifeService {
    private LifeService() {}

    // ------------------------------------------------------------------ 經驗
    /** 給副職經驗並顯示在畫面下方，回傳實際得到的經驗 (到上限時是 0)。 */
    public static double grant(ServerPlayer player, String job, double base, String what) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = RpgService.data(player);
        int before = s.jobLevel(d, job), cap = s.jobCap(d, job);
        double now = d.getLifeXp(job), top = s.jobThreshold(cap);
        if (now >= top - 1.0E-6) {
            RpgService.actionBar(player, "§a" + what + "　§7" + s.jobName(job) + " Lv." + before + (job.equals(d.getFocus()) ? " 已滿級" : "，不是專精最多到這裡"));
            return 0.0;
        }
        double gained = Math.min(top - now, base * (1.0 + s.virtualBonus(d, "xp_bonus")) * d.activeBoostMultiplier());
        if (gained <= 0.0) return 0.0;
        d.setLifeXp(job, now + gained);
        int after = s.jobLevel(d, job);
        RpgService.actionBar(player, String.format(Locale.ROOT, "§a%s §f+§a%.1f §f%s經驗", what, gained, s.jobName(job)));
        if (after > before) {
            AttributeUpdater.reapply(player);
            player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.7F, 1.3F);
            boolean ability = s.job(job).abilities().steps().subMap(before, false, after, true).size() > 0;
            player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, "§6[RPG] §f" + s.jobName(job) + "升到 §aLv." + after + (ability ? "§f，解鎖新能力！§7 (按 O 看副職頁)" : "")));
        }
        RpgSync.sync(player);
        return gained;
    }

    /** 選擇副職專精。1.x 的生活熟練度會換成同樣等級，加到選的副職上。 */
    public static void chooseFocus(ServerPlayer player, String job) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = RpgService.data(player);
        d.setFocus(job);
        double old = d.getProficiencyExp(RpgRules.CRAFT_LIFE);
        if (old <= 0.0) return;
        double level = s.profLevel(old) + (s.profLevel(old) >= s.profMaxLevel() ? 0.0 : s.profProgress(old));
        level = Math.min(level * s.jobFocusMax() / s.profMaxLevel(), s.jobFocusMax());
        int whole = (int) Math.floor(level);
        double xp = s.jobThreshold(whole) + (level - whole) * (s.jobThreshold(whole + 1) - s.jobThreshold(whole));
        d.setLifeXp(job, Math.min(s.jobThreshold(s.jobFocusMax()), d.getLifeXp(job) + xp));
        d.addProficiencyExp(RpgRules.CRAFT_LIFE, -old);
        player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, "§6[RPG] §f原本的生活熟練度已換成 §a" + s.jobName(job) + " Lv." + s.jobLevel(d, job)));
    }

    /** 同一個地方一直釣，經驗越來越少；換到 16 格外就恢復。 */
    private static final Map<UUID, Deque<BlockPos>> SPOTS = new HashMap<>();

    public static double fishFactor(ServerPlayer p, BlockPos at) {
        RpgSetting s = RpgSetting.get();
        Deque<BlockPos> last = SPOTS.computeIfAbsent(p.getUUID(), k -> new ArrayDeque<>());
        long same = last.stream().filter(b -> b.distSqr(at) <= 16 * 16).count();
        last.addLast(at.immutable());
        if (last.size() > 100) last.removeFirst();
        double free = Math.max(1.0, s.life("fish_spot_free"));
        return same < free ? 1.0 : Math.max(s.life("fish_spot_min"), 1.0 - (same - free) / (free * 2.0));
    }

    public static void clear() { SPOTS.clear(); }

    // ------------------------------------------------------------------ 料理
    private static RecipeManager cachedFrom;
    private static Object cachedRecipes;
    private static RpgSetting cachedSetting;
    private static Set<Item> dishes = Set.of();

    /** 料理：能吃、由配方做出來、材料裡也有食物。所有模組的配方都看得到，不用逐個支援。 */
    public static boolean isDish(Level level, ItemStack stack) {
        return stack.has(DataComponents.FOOD) && dishes(level).contains(stack.getItem());
    }

    /** 做出來可以蓋廚師標記的料理：只算設定檔 chef_mods 列出的模組。 */
    public static Set<Item> chefDishes(Level level) {
        dishes(level);
        return chefDishes;
    }

    public static boolean chefMod(net.minecraft.resources.ResourceLocation id) { return RpgSetting.get().chefMods().stream().anyMatch(id.getNamespace()::startsWith); }

    private static Set<Item> chefDishes = Set.of();
    /** 這些配方做出來的是材料，不是料理。 */
    private static final Set<String> NOT_COOKING = Set.of("millstone", "chopping_board", "cutting", "bamboo_tray");

    public static synchronized Set<Item> dishes(Level level) {
        RecipeManager manager = level.getRecipeManager();
        RpgSetting s = RpgSetting.get();
        Object recipes = manager.getRecipes().size();
        if (manager == cachedFrom && recipes.equals(cachedRecipes) && s == cachedSetting) return dishes;
        Set<Item> out = new HashSet<>();
        for (RecipeHolder<?> holder : manager.getRecipes()) {
            try {
                ItemStack result = holder.value().getResultItem(level.registryAccess());
                if (result == null || !result.has(DataComponents.FOOD) || out.contains(result.getItem())) continue;
                for (Ingredient in : holder.value().getIngredients()) {
                    boolean food = false;
                    for (ItemStack i : in.getItems()) {
                        if (i.has(DataComponents.FOOD) && !i.is(result.getItem())) food = true;
                    }
                    if (food) {
                        out.add(result.getItem());
                        break;
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                // 個別模組的配方讀不到就略過，可以用設定檔手動加
            }
        }
        for (String id : s.extraDishes()) item(id).ifPresent(out::add);
        for (String id : s.excludeDishes()) item(id).ifPresent(out::remove);
        Set<Item> chef = new HashSet<>();
        for (RecipeHolder<?> holder : manager.getRecipes()) {
            var type = BuiltInRegistries.RECIPE_SERIALIZER.getKey(holder.value().getSerializer()); // 森羅物語的配方類型沒有登記名稱
            if (type == null || !chefMod(type) || NOT_COOKING.contains(type.getPath())) continue;
            try {
                ItemStack result = holder.value().getResultItem(level.registryAccess());
                if (result != null && !result.isEmpty() && (result.has(DataComponents.FOOD) || result.getItem() instanceof net.minecraft.world.item.BlockItem)) chef.add(result.getItem());
            } catch (RuntimeException | LinkageError e) {
                // 讀不到的配方略過
            }
        }
        for (Item i : out) if (chefMod(BuiltInRegistries.ITEM.getKey(i))) chef.add(i);
        for (String id : s.excludeDishes()) item(id).ifPresent(chef::remove);
        chefDishes = chef;
        cachedFrom = manager;
        cachedRecipes = recipes;
        cachedSetting = s;
        return dishes = out;
    }

    private static java.util.Optional<Item> item(String id) {
        var rl = net.minecraft.resources.ResourceLocation.tryParse(id);
        return rl == null ? java.util.Optional.empty() : BuiltInRegistries.ITEM.getOptional(rl);
    }

    /** 越飽的料理效果越好，小點心約六成。 */
    public static double quality(FoodProperties food) {
        RpgSetting s = RpgSetting.get();
        double min = Math.min(1.0, s.ability("dish_min"));
        return min + (1.0 - min) * Math.min(1.0, (food.nutrition() + food.saturation()) / Math.max(1.0, s.ability("dish_full")));
    }

    /** 這位玩家現在做料理會蓋的標記；不是廚師 (廚師等級還沒有藥效) 時是 null。 */
    public static ChefMark chefMark(ServerPlayer p) {
        RpgSetting s = RpgSetting.get();
        int level = s.jobLevel(RpgService.data(p), RpgRules.CHEF);
        Integer step = s.job(RpgRules.CHEF).abilities().steps().floorKey(level);
        return step == null || s.jobAbility(RpgRules.CHEF, step, "dish_minutes") <= 0.0 ? null : new ChefMark(p.getScoreboardName(), step);
    }

    /** 藥水效果的說明，例如「挖掘加速 I、夜視」。順序與 applyDish 相同。 */
    public static List<MobEffectInstance> dishEffects(int level, double quality) {
        RpgSetting s = RpgSetting.get();
        int ticks = (int) Math.round(s.jobAbility(RpgRules.CHEF, level, "dish_minutes") * 1200 * quality);
        List<MobEffectInstance> out = new ArrayList<>();
        if (ticks <= 0) return out;
        effect(out, MobEffects.DIG_SPEED, s.jobAbility(RpgRules.CHEF, level, "dish_haste"), ticks);
        effect(out, MobEffects.MOVEMENT_SPEED, s.jobAbility(RpgRules.CHEF, level, "dish_speed"), ticks);
        effect(out, MobEffects.NIGHT_VISION, s.jobAbility(RpgRules.CHEF, level, "dish_night"), ticks);
        return out;
    }

    private static void effect(List<MobEffectInstance> out, Holder<MobEffect> effect, double power, int ticks) {
        if (power >= 1.0) out.add(new MobEffectInstance(effect, ticks, (int) Math.min(10, power) - 1, false, false, true));
    }

    /** 吃到廚師做的料理。沒有標記就沒有效果。 */
    public static void applyDish(ServerPlayer target, double quality, ChefMark mark) {
        if (mark != null) dishEffects(mark.level(), quality).forEach(target::addEffect);
    }

    /** 這道料理值多少經驗：第一次吃加成、同一天越吃越少。 */
    private static double dishXp(ServerPlayer p, ItemStack stack, FoodProperties food, boolean first) {
        RpgSetting s = RpgSetting.get();
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        int times = RpgService.data(p).countDish(id, p.serverLevel().getDayTime() / 24000L);
        double left = Math.max(0.0, 1.0 - times * s.life("dish_daily_decay"));
        return s.dishXp(food.nutrition(), food.saturation()) * (first ? Math.max(1.0, s.life("dish_first")) : left);
    }

    /** 吃東西：第一次吃任何食物都給廚師經驗；料理每次都給 (當天遞減)，廚師做的料理再給藥水效果。 */
    public static void onEat(ServerPlayer p, ItemStack stack, FoodProperties food) {
        PlayerRpgData d = RpgService.data(p);
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        boolean first = !d.hasEaten(id);
        boolean dish = isDish(p.level(), stack);
        d.markEaten(id);
        applyDish(p, quality(food), stack.get(ChefMark.TYPE));
        if (dish) {
            if (p.getRandom().nextDouble() < RpgSetting.get().virtualBonus(d, "dish_save") && !p.hasInfiniteMaterials()) giveBack(p, stack.copyWithCount(1));
        }
        if (first || dish) {
            double xp = dishXp(p, stack, food, first);
            if (xp > 0.0) grant(p, RpgRules.CHEF, xp, first ? "品嚐新料理" : "吃料理");
            else RpgService.actionBar(p, "§7今天這道料理吃膩了，明天才有經驗");
        }
        RpgSync.sync(p);
    }

    /** 廚師上菜：消耗一份料理，附近同隊一起得到效果。回傳有沒有成功。 */
    public static boolean serve(ServerPlayer p, ItemStack stack) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = RpgService.data(p);
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food == null || s.virtualBonus(d, "serve") <= 0.0 || !stack.has(ChefMark.TYPE)) return false;
        int now = p.server.getTickCount();
        Integer last = SERVED.get(p.getUUID());
        int wait = (int) (s.ability("serve_seconds") * 20);
        if (last != null && now >= last && now - last < wait) {
            RpgService.actionBar(p, "§7再等 " + ((wait - (now - last) + 19) / 20) + " 秒才能上菜");
            return false;
        }
        SERVED.put(p.getUUID(), now);
        List<ServerPlayer> eaters = new ArrayList<>(ClassAbilities.teammates(p, s.ability("serve_range")));
        for (ServerPlayer o : eaters) {
            applyDish(o, quality(food), stack.get(ChefMark.TYPE));
            RpgService.actionBar(o, "§6" + p.getScoreboardName() + " 上菜：" + stack.getHoverName().getString());
        }
        applyDish(p, quality(food), stack.get(ChefMark.TYPE));
        if (!eaters.isEmpty()) Achievements.award(p, "chef_serve");
        double xp = dishXp(p, stack, food, false) * (1.0 + s.life("serve_share") * eaters.size());
        p.level().playSound(null, p.blockPosition(), SoundEvents.PLAYER_BURP, SoundSource.PLAYERS, 0.8F, 1.1F);
        p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, true);
        boolean saved = p.hasInfiniteMaterials() || p.getRandom().nextDouble() < s.virtualBonus(d, "dish_save");
        if (!saved) {
            ItemStack bowl = food.usingConvertsTo().map(ItemStack::copy).orElse(stack.getCraftingRemainingItem());
            stack.shrink(1);
            if (!bowl.isEmpty()) giveBack(p, bowl);
        }
        if (xp > 0.0) grant(p, RpgRules.CHEF, xp, "上菜給 " + eaters.size() + " 位隊友");
        else RpgService.actionBar(p, "§a已上菜給 " + eaters.size() + " 位隊友§7 (今天這道沒有經驗了)");
        return true;
    }

    private static final Map<UUID, Integer> SERVED = new HashMap<>();

    /** 測試與重開世界時使用：忘掉所有冷卻。 */
    public static void clearCooldowns() {
        SERVED.clear();
    }

    private static void giveBack(ServerPlayer p, ItemStack stack) {
        if (!p.getInventory().add(stack)) p.drop(stack, false);
    }
}
