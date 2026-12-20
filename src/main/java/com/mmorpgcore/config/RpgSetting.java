package com.mmorpgcore.config;

import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgRules;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;

/** setting.toml 解析後的設定 (唯讀)。伺服器與客戶端各有一份；客戶端登入時會被伺服器的設定覆蓋。 */
public final class RpgSetting {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Set<String> LEVEL_VARS = Set.of("level", "max_level");
    private static final String DEFAULT_XP = "100 + level * 50 + level ^ 2 * 2";

    public record StatDef(String id, String displayName, List<Effect> effects) {}

    public record RaceDef(String id, String displayName, List<Effect> effects) {}

    public record ClassDef(String id, String displayName, double xpCombat, double xpFood, double xpMining,
                           double xpFarming, double magicMultiplier, int customMaxLevel, double[] customXpTable,
                           List<Effect> effects) {
        public double multiplier(RpgRules.XpSource source) {
            return switch (source) {
                case COMBAT -> xpCombat;
                case FOOD -> xpFood;
                case MINING -> xpMining;
                case FARMING -> xpFarming;
            };
        }
    }

    // ------------------------------------------------------------------ 全域實例
    private static volatile RpgSetting current;

    public static RpgSetting get() {
        RpgSetting c = current;
        if (c == null) {
            c = parse(SettingTemplate.build().defaults());
            current = c;
        }
        return c;
    }

    static void set(RpgSetting setting) {
        current = setting;
    }

    // ------------------------------------------------------------------ 資料
    private boolean magicMode;
    private int maxLevel = 60;
    private Expr xpExpr;
    private double[] xpTable;
    private int[] pointsAt;
    private int[] cumulativePoints;

    private final List<StatDef> stats = new ArrayList<>();
    private final Map<String, StatDef> statMap = new LinkedHashMap<>();
    private final Map<String, RaceDef> races = new HashMap<>();
    private final Map<String, ClassDef> classes = new HashMap<>();
    private boolean classCustomEnabled;

    private boolean repeatFoodXp;
    private double repeatFoodDecay;
    private double repeatFoodMin;

    private double lifeXpPerLevel;
    private double miningXp;
    private double miningRichXp;
    private double farmingXp;
    private double breedingXp;
    private Expr foodExpr;
    private Expr combatExpr;

    private int profMax = 50;
    private double[] profThresholds;
    private final Map<String, Double> profExp = new HashMap<>();
    private final Map<String, Double> profBonus = new HashMap<>();
    private final Map<String, Double> percentAttrs = new HashMap<>();

    static final String RUNTIME = "runtime";

    private RpgSetting() {}

    /** true = 法師 + 智力；false = 弓箭手 + 靈巧。 */
    public boolean magicMode() { return magicMode; }

    public boolean isActiveClass(String id) {
        if (RpgRules.MAGE.equals(id)) return magicMode;
        if (RpgRules.ARCHER.equals(id)) return !magicMode;
        return RpgRules.isValidClass(id);
    }

    /** 目前可以選擇的職業。 */
    public List<String> activeClasses() {
        return RpgRules.CLASSES.stream().filter(this::isActiveClass).toList();
    }

    /** 目前有用的熟練度 (沒有魔法模組時隱藏魔法熟練度)。 */
    public List<String> activeProfs() {
        return RpgRules.PROFS.stream().filter(p -> magicMode || !RpgRules.MAGIC.equals(p)).toList();
    }

    // ------------------------------------------------------------------ 解析
    public static RpgSetting parse(ConfigFile f) {
        RpgSetting s = new RpgSetting();

        // ---- 法師 / 弓箭手 二選一 ----
        // 客戶端收到的內容帶有 [runtime] magic_mode (伺服器的判斷結果)，以伺服器為準
        s.magicMode = f.has(RUNTIME, "magic_mode")
                ? f.getBool(RUNTIME, "magic_mode", false)
                : switch (f.getString("general", "class_mode", "auto").trim().toLowerCase(Locale.ROOT)) {
                    case "mage" -> true;
                    case "archer" -> false;
                    default -> ModCompat.magicInstalled();
                };

        // ---- 等級 ----
        s.maxLevel = Math.max(1, f.getInt("leveling", "max_level", 60));
        s.xpExpr = expr(f, "leveling", "xp_formula", DEFAULT_XP, LEVEL_VARS);
        s.xpTable = table(s.xpExpr, s.maxLevel, s.maxLevel);

        // ---- 屬性點 ----
        Expr pointsExpr = expr(f, "stat_points", "points_per_level", "3", LEVEL_VARS);
        s.pointsAt = new int[s.maxLevel + 1];
        s.cumulativePoints = new int[s.maxLevel + 1];
        for (int lv = 2; lv <= s.maxLevel; lv++) {
            double v = pointsExpr.eval(Map.of("level", (double) lv, "max_level", (double) s.maxLevel));
            int p = (int) Math.max(0, Math.floor(v));
            s.pointsAt[lv] = p;
            s.cumulativePoints[lv] = s.cumulativePoints[lv - 1] + p;
        }

        for (String raw : f.getStringList("stat_points", "stat_ids", List.of("STR", "INT", "AGI", "VIT"))) {
            String id = raw.trim().toUpperCase(Locale.ROOT);
            // 智力與靈巧共用同一格：依模式自動替換，舊設定檔不用改
            if (id.equals(RpgRules.INT) && !s.magicMode) id = RpgRules.DEX;
            else if (id.equals(RpgRules.DEX) && s.magicMode) id = RpgRules.INT;
            if (id.isEmpty() || s.statMap.containsKey(id)) continue;
            String sec = "stat." + id;
            StatDef def = new StatDef(id, f.getString(sec, "display_name", id),
                    Effect.parseList(f.getStringList(sec, "effects", List.of()), "[" + sec + "]"));
            s.stats.add(def);
            s.statMap.put(id, def);
        }

        // ---- 種族 ----
        for (String id : RpgRules.RACES) {
            String sec = "race." + id;
            s.races.put(id, new RaceDef(id, f.getString(sec, "display_name", id),
                    Effect.parseList(f.getStringList(sec, "effects", List.of()), "[" + sec + "]")));
        }

        // ---- 職業 ----
        s.classCustomEnabled = f.getBool("advanced", "class_custom_enabled", false);
        List<String> classIds = new ArrayList<>(RpgRules.CLASSES);
        classIds.add(RpgRules.NONE);
        for (String id : classIds) {
            String sec = "class." + id;
            String adv = "advanced.class." + id;
            int cMax = Math.max(1, Math.min(s.maxLevel, f.getInt(adv, "max_level", s.maxLevel)));
            Expr cExpr = expr(f, adv, "xp_formula", DEFAULT_XP, LEVEL_VARS);
            s.classes.put(id, new ClassDef(id, f.getString(sec, "display_name", id),
                    f.getDouble(sec, "xp_combat", 1.0), f.getDouble(sec, "xp_food", 1.0),
                    f.getDouble(sec, "xp_mining", 1.0), f.getDouble(sec, "xp_farming", 1.0),
                    f.getDouble(sec, "magic_damage_multiplier", 1.0),
                    cMax, table(cExpr, cMax, s.maxLevel),
                    Effect.parseList(f.getStringList(sec, "effects", List.of()), "[" + sec + "]")));
        }

        // ---- 吃東西 ----
        s.repeatFoodXp = f.getBool("advanced", "repeat_food_xp", false);
        s.repeatFoodDecay = Math.max(0.0, f.getDouble("advanced", "repeat_food_decay", 0.25));
        s.repeatFoodMin = Math.max(0.0, f.getDouble("advanced", "repeat_food_min_multiplier", 0.0));

        // ---- 經驗來源 ----
        s.lifeXpPerLevel = Math.max(0.0, f.getDouble("xp_sources", "life_xp_per_level", 0.05));
        s.miningXp = f.getDouble("xp_sources", "mining_xp", 12.0);
        s.miningRichXp = f.getDouble("xp_sources", "mining_rich_xp", 18.0);
        s.farmingXp = f.getDouble("xp_sources", "farming_xp", 10.0);
        s.breedingXp = f.getDouble("xp_sources", "breeding_xp", 25.0);
        s.foodExpr = expr(f, "xp_sources", "food_formula", "(nutrition + saturation) * 5",
                Set.of("nutrition", "saturation"));
        s.combatExpr = expr(f, "xp_sources", "combat_formula", "max_health * 1.5 * (1 + mob_level * 0.05)",
                Set.of("max_health", "mob_level", "player_level"));

        // ---- 熟練度 ----
        s.profMax = Math.max(1, f.getInt("proficiency", "max_level", 50));
        Expr costExpr = expr(f, "proficiency", "cost_formula", "50 * level", LEVEL_VARS);
        s.profThresholds = new double[s.profMax + 1];
        for (int lv = 1; lv <= s.profMax; lv++) {
            double cost = Math.max(1.0, costExpr.eval(Map.of("level", (double) lv, "max_level", (double) s.profMax)));
            s.profThresholds[lv] = s.profThresholds[lv - 1] + cost;
        }
        double[] defExp = {2.0, 3.0, 3.0, 2.0};
        double[] defBonus = {0.01, 0.015, 0.015, 0.01};
        for (int i = 0; i < RpgRules.PROFS.size(); i++) {
            String key = RpgRules.PROFS.get(i);
            String low = key.toLowerCase(Locale.ROOT);
            s.profExp.put(key, f.getDouble("proficiency", "exp_" + low, defExp[i]));
            s.profBonus.put(key, f.getDouble("proficiency", "bonus_per_level_" + low, defBonus[i]));
        }
        // ---- 面板顯示：以百分比顯示的屬性 ----
        for (String raw : f.getStringList("display", "percent_attributes", List.of())) {
            String[] p = raw.split(",");
            String id = p[0].trim().toLowerCase(Locale.ROOT);
            if (id.isEmpty()) continue;
            double base = 1.0;
            if (p.length >= 2) {
                try {
                    base = Double.parseDouble(p[1].trim());
                } catch (NumberFormatException e) {
                    LOGGER.warn("[MMORPG Core] [display] percent_attributes 的基準值格式錯誤: \"{}\"", raw);
                }
            }
            s.percentAttrs.put(id, base == 0.0 ? 1.0 : base);
        }
        return s;
    }

    private static Expr expr(ConfigFile f, String section, String key, String def, Set<String> vars) {
        String text = f.getString(section, key, def);
        try {
            return Expr.parse(text, vars);
        } catch (RuntimeException e) {
            LOGGER.warn("[MMORPG Core] 設定 [{}] {} 的公式 \"{}\" 無法使用 ({})，已改用預設公式 \"{}\"",
                    section, key, text, e.getMessage(), def);
            return Expr.parse(def, vars);
        }
    }

    /** 建立「等級 → 升級所需經驗」表，索引 = 等級。 */
    private static double[] table(Expr e, int varMax, int size) {
        double[] t = new double[size + 1];
        for (int lv = 1; lv <= size; lv++) {
            t[lv] = Math.max(1.0, e.eval(Map.of("level", (double) lv, "max_level", (double) varMax)));
        }
        return t;
    }

    // ------------------------------------------------------------------ 等級 / 經驗
    public int maxLevel() {
        return maxLevel;
    }

    public int maxLevelFor(String playerClass) {
        if (classCustomEnabled) {
            ClassDef c = classes.get(playerClass);
            if (c != null) return c.customMaxLevel();
        }
        return maxLevel;
    }

    /** 該職業在 level 級時，升到下一級需要的經驗。 */
    public double requiredXp(String playerClass, int level) {
        double[] table = xpTable;
        if (classCustomEnabled) {
            ClassDef c = classes.get(playerClass);
            if (c != null && c.customXpTable() != null) table = c.customXpTable();
        }
        int lv = Math.max(1, Math.min(level, table.length - 1));
        return table[lv];
    }

    // ------------------------------------------------------------------ 屬性點
    public int pointsForReaching(int level) {
        if (level < 2 || level >= pointsAt.length) return level < 2 ? 0 : pointsAt[pointsAt.length - 1];
        return pointsAt[level];
    }

    public int totalPointsForLevel(int level) {
        int lv = Math.max(1, Math.min(level, cumulativePoints.length - 1));
        return cumulativePoints[lv];
    }

    public List<StatDef> stats() {
        return stats;
    }

    public boolean isValidStat(String id) {
        return statMap.containsKey(id);
    }

    // ------------------------------------------------------------------ 種族 / 職業
    public RaceDef race(String id) {
        return races.get(id);
    }

    public ClassDef classDef(String id) {
        ClassDef c = classes.get(id);
        return c != null ? c : classes.get(RpgRules.NONE);
    }

    public String raceName(String id) {
        RaceDef r = races.get(id);
        return r == null ? "未選擇" : r.displayName();
    }

    public String className(String id) {
        if (RpgRules.NONE.equals(id)) return "未選擇";
        ClassDef c = classes.get(id);
        return c == null ? id : c.displayName();
    }

    public double classMultiplier(String playerClass, RpgRules.XpSource source) {
        return classDef(playerClass).multiplier(source);
    }

    public double magicMultiplier(String playerClass) {
        return classDef(playerClass).magicMultiplier();
    }

    public boolean classCustomEnabled() {
        return classCustomEnabled;
    }

    // ------------------------------------------------------------------ 特殊效果 (種族 + 職業 + 屬性點加總)
    /** 例如 name = "magic_damage"：回傳該玩家所有來源加總的加成 (0.1 = +10%)。 */
    public double virtualBonus(PlayerRpgData data, String name) {
        return bonus(data, Effect.VIRTUAL_PREFIX + name);
    }

    /** 同上，但直接指定完整 ID (例如內建暴擊用的 apothic_attributes:crit_chance)。 */
    public double bonus(PlayerRpgData data, String id) {
        double sum = 0.0;
        for (StatDef st : stats) {
            int pts = data.getStat(st.id());
            if (pts <= 0) continue;
            for (Effect e : st.effects()) {
                if (e.attributeId().equals(id)) sum += e.totalFor(pts);
            }
        }
        RaceDef race = races.get(data.getRace());
        if (race != null) {
            for (Effect e : race.effects()) {
                if (e.attributeId().equals(id)) sum += e.totalFor(1.0);
            }
        }
        for (Effect e : classDef(data.getPlayerClass()).effects()) {
            if (e.attributeId().equals(id)) sum += e.totalFor(1.0);
        }
        return sum;
    }

    // ------------------------------------------------------------------ 吃東西
    public boolean repeatFoodXp() { return repeatFoodXp; }
    public double repeatFoodDecay() { return repeatFoodDecay; }
    public double repeatFoodMinMultiplier() { return repeatFoodMin; }

    // ------------------------------------------------------------------ 經驗來源
    public double miningXp(boolean rich) { return rich ? miningRichXp : miningXp; }
    public double lifeXpPerLevel() { return lifeXpPerLevel; }
    public double farmingXp() { return farmingXp; }
    public double breedingXp() { return breedingXp; }

    public double foodXp(double nutrition, double saturation) {
        return Math.max(0.0, foodExpr.eval(Map.of("nutrition", nutrition, "saturation", saturation)));
    }

    public double combatXp(double maxHealth, int mobLevel, int playerLevel) {
        return Math.max(0.0, combatExpr.eval(Map.of("max_health", maxHealth,
                "mob_level", (double) mobLevel, "player_level", (double) playerLevel)));
    }

    // ------------------------------------------------------------------ 熟練度
    public int profMaxLevel() { return profMax; }

    public int profLevel(double totalExp) {
        int lvl = 0;
        while (lvl < profMax && totalExp >= profThresholds[lvl + 1]) lvl++;
        return lvl;
    }

    /** 升到第 level 級所需的「累計」經驗。 */
    public double profThreshold(int level) {
        return profThresholds[Math.max(0, Math.min(level, profMax))];
    }

    /** 從 level-1 升到 level 所需的經驗。 */
    public double profCost(int level) {
        int lv = Math.max(1, Math.min(level, profMax));
        return profThresholds[lv] - profThresholds[lv - 1];
    }

    public double profProgress(double totalExp) {
        int lvl = profLevel(totalExp);
        if (lvl >= profMax) return 1.0;
        return Math.max(0.0, Math.min(1.0, (totalExp - profThresholds[lvl]) / profCost(lvl + 1)));
    }

    /** 該屬性是否以百分比顯示；是的話回傳基準值，否則 null。 */
    public Double percentBase(String attributeId) {
        return percentAttrs.get(attributeId);
    }

    public double profExpPerHit(String key) { return profExp.getOrDefault(key, 0.0); }
    public double profBonusPerLevel(String key) { return profBonus.getOrDefault(key, 0.0); }
}
