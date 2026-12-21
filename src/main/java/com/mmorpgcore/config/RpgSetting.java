package com.mmorpgcore.config;

import com.mmorpgcore.compat.GunCompat;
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
    /** [general] class_mode 可以填的值。 */
    static final Set<String> CLASS_MODES = Set.of("auto", "mage", "archer", "gunner", "mage_gunner");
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
    private boolean gunMode;
    /** 等級上限最多能設多高 (每級都要建表)。 */
    public static final int LEVEL_LIMIT = 1000;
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

    private static final String DEFAULT_GEAR_ARMOR = "8 + (level - 1) * 0.4";
    private static final String DEFAULT_GEAR_TOUGHNESS = "1 + (level - 1) * 0.2";
    private static final String DEFAULT_GEAR_WEAPON = "7 + (level - 1) * 0.08";
    private static final String DEFAULT_GEAR_BOW = "12 + (level - 1) * 0.2";
    private static final String DEFAULT_GEAR_PROTECTION = "4 + (level - 1) * 0.21";
    private static final String DEFAULT_MAID_DAMAGE = "1 + (level - 1) * 0.035";
    private int maxLevelsPerGain;

    /** 一張券的取得方式。recipe = 3x3 的 9 格，由左上到右下，空字串 = 空格。 */
    public record TicketDef(String id, boolean craft, List<String> recipe, int count, boolean loot, double chance) {}

    public static final List<String> TICKETS =
            List.of("reset_race", "reset_class", "reset_stats", "xp_boost_2", "xp_boost_3", "xp_boost_5");
    private final List<TicketDef> tickets = new ArrayList<>();
    private List<String> lootOnly = List.of();
    private List<String> lootExclude = List.of();

    private double gearMobWear;
    private List<Effect> levelEffects = List.of();
    private boolean partyEnabled, partyFriendlyFire;
    private int partyMaxSize;
    private double partyBonus, partyRange, partyEqualShare, partyMinShare, partyHealWeight;
    private boolean gearEnabled;
    private Expr gearArmor;
    private Expr gearToughness;
    private double gearExcess;
    private Expr gearWeapon;
    private Expr gearBow;
    private double gearWeaponExcess;
    private Expr gearProtection;

    private boolean maidEnabled;
    private double maidXpMin;
    private double maidXpMax;
    private Expr maidDamage;
    private double maidHealth;
    private double maidArmor;

    private static final String DEFAULT_GUN_DPS = "9 + (level - 1) * 0.2";
    private boolean gunBalance;
    private Expr gunDps;
    /** 槍械類型 (TaC Zero 的 type) 與預設加成。 */
    public static final Map<String, Double> GUN_TYPES = gunTypes();
    private double gunSpread;
    private double gunSoftMin;
    private double gunSoftMax;
    private double gunSoftRate;
    private final Map<String, Double> gunTypeBonus = new java.util.HashMap<>();
    private final Map<String, Double> gunTypeReference = new java.util.HashMap<>();
    private double gunAmmoReturn;

    static final String RUNTIME = "runtime";

    private RpgSetting() {}

    /** 開放法師 + 智力。 */
    public boolean magicMode() { return magicMode; }

    /** 開放神槍手 + 靈巧。兩種模式都沒有時，開放弓箭手 + 靈巧。 */
    public boolean gunMode() { return gunMode; }

    public String modeName() {
        return magicMode && gunMode ? "法師 + 神槍手" : magicMode ? "法師" : gunMode ? "神槍手" : "弓箭手";
    }

    public boolean isActiveClass(String id) {
        if (RpgRules.MAGE.equals(id)) return magicMode;
        if (RpgRules.ARCHER.equals(id)) return !magicMode && !gunMode;
        if (RpgRules.GUNNER.equals(id)) return gunMode;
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

        // ---- 法師 / 弓箭手 / 神槍手 ----
        // 客戶端收到的內容帶有 [runtime] (伺服器的判斷結果)，以伺服器為準
        if (f.has(RUNTIME, "magic_mode")) {
            s.magicMode = f.getBool(RUNTIME, "magic_mode", false);
            s.gunMode = f.getBool(RUNTIME, "gun_mode", false);
        } else {
            String mode = f.getString("general", "class_mode", "auto").trim().toLowerCase(Locale.ROOT);
            boolean auto = !CLASS_MODES.contains(mode) || mode.equals("auto");
            s.magicMode = auto ? ModCompat.magicInstalled() : mode.startsWith("mage");
            s.gunMode = auto ? ModCompat.gunInstalled() : mode.endsWith("gunner");
        }

        // ---- 等級 ----
        s.maxLevel = Math.max(1, Math.min(LEVEL_LIMIT, f.getInt("leveling", "max_level", 60)));
        for (String id : TICKETS) {
            String sec = "item." + id;
            s.tickets.add(new TicketDef(id, f.getBool(sec, "craft", false), f.getStringList(sec, "recipe", List.of()),
                    Math.max(1, Math.min(16, f.getInt(sec, "recipe_count", 1))), f.getBool(sec, "loot", false),
                    Math.max(0.0, Math.min(1.0, f.getDouble(sec, "loot_chance", 0.0)))));
        }
        s.lootOnly = f.getStringList("items", "loot_only", List.of());
        s.lootExclude = f.getStringList("items", "loot_exclude", List.of());
        s.maxLevelsPerGain = Math.max(0, f.getInt("leveling", "max_levels_per_gain", 2));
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
            if (id.equals(RpgRules.INT) || id.equals(RpgRules.DEX)) {
                // 智力與靈巧共用同一格：依模式自動替換或同時出現，舊設定檔不用改
                if (s.magicMode) s.addStat(f, RpgRules.INT);
                if (s.gunMode || !s.magicMode) s.addStat(f, RpgRules.DEX);
            } else {
                s.addStat(f, id);
            }
        }

        s.partyEnabled = f.getBool("party", "enabled", true);
        s.partyFriendlyFire = f.getBool("party", "friendly_fire", false);
        s.partyMaxSize = Math.max(2, Math.min(32, f.getInt("party", "max_size", 5)));
        s.partyBonus = Math.max(0.0, f.getDouble("party", "bonus_per_member", 0.2));
        s.partyRange = Math.max(1.0, f.getDouble("party", "range", 64.0));
        s.partyEqualShare = Math.max(0.0, Math.min(1.0, f.getDouble("party", "equal_share", 0.5)));
        s.partyMinShare = Math.max(0.0, Math.min(1.0, f.getDouble("party", "min_share", 0.05)));
        s.partyHealWeight = Math.max(0.0, f.getDouble("party", "heal_weight", 0.5));
        s.levelEffects = Effect.parseList(f.getStringList("level_bonus", "effects", List.of()), "[level_bonus]");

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

        // ---- 槍械 ----
        s.gunBalance = f.getBool("gun", "enabled", true);
        s.gunDps = expr(f, "gun", "dps_formula", DEFAULT_GUN_DPS, LEVEL_VARS);
        s.gunSpread = Math.max(0.0, Math.min(1.0, f.getDouble("gun", "quality_spread", 0.5)));
        s.gunSoftMin = Math.max(0.0, f.getDouble("gun", "soft_min", 0.7));
        s.gunSoftMax = Math.max(s.gunSoftMin, f.getDouble("gun", "soft_max", 1.5));
        s.gunSoftRate = Math.max(0.0, Math.min(1.0, f.getDouble("gun", "soft_rate", 0.5)));
        GUN_TYPES.forEach((type, bonus) -> {
            s.gunTypeBonus.put(type, Math.max(0.0, f.getDouble("gun", type + "_bonus", bonus)));
            s.gunTypeReference.put(type, Math.max(0.0, f.getDouble("gun", type + "_reference", 0.0)));
        });
        s.gunAmmoReturn = Math.max(0.0, f.getDouble("gun", "ammo_return", 0.6));

        // ---- 女僕 ----
        s.gearMobWear = Math.max(0.0, Math.min(1.0, f.getDouble("gear", "mob_wear", 0.0)));
        s.gearEnabled = f.getBool("gear", "enabled", true);
        s.gearArmor = expr(f, "gear", "armor_formula", DEFAULT_GEAR_ARMOR, LEVEL_VARS);
        s.gearToughness = expr(f, "gear", "toughness_formula", DEFAULT_GEAR_TOUGHNESS, LEVEL_VARS);
        s.gearExcess = Math.max(0.0, Math.min(1.0, f.getDouble("gear", "excess_power", 0.25)));
        s.gearWeapon = expr(f, "gear", "weapon_formula", DEFAULT_GEAR_WEAPON, LEVEL_VARS);
        s.gearBow = expr(f, "gear", "bow_formula", DEFAULT_GEAR_BOW, LEVEL_VARS);
        s.gearWeaponExcess = Math.max(0.0, Math.min(1.0, f.getDouble("gear", "weapon_excess_power", 0.4)));
        s.gearProtection = expr(f, "gear", "protection_formula", DEFAULT_GEAR_PROTECTION, LEVEL_VARS);

        s.maidEnabled = f.getBool("maid", "enabled", true);
        s.maidXpMin = Math.max(0.0, f.getDouble("maid", "xp_min", 0.5));
        s.maidXpMax = Math.max(s.maidXpMin, f.getDouble("maid", "xp_max", 0.8));
        s.maidDamage = expr(f, "maid", "damage_formula", DEFAULT_MAID_DAMAGE, LEVEL_VARS);
        s.maidHealth = Math.max(0.0, f.getDouble("maid", "health_per_level", 0.5));
        s.maidArmor = Math.max(0.0, f.getDouble("maid", "armor_per_level", 0.05));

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

    private void addStat(ConfigFile f, String id) {
        if (id.isEmpty() || statMap.containsKey(id)) return;
        String sec = "stat." + id;
        StatDef def = new StatDef(id, f.getString(sec, "display_name", id),
                Effect.parseList(f.getStringList(sec, "effects", List.of()), "[" + sec + "]"));
        stats.add(def);
        statMap.put(id, def);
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

    public boolean partyEnabled() { return partyEnabled; }
    /** 隊長沒有自己切換過的隊伍使用這個值。 */
    public boolean partyFriendlyFire() { return partyFriendlyFire; }
    public int partyMaxSize() { return partyMaxSize; }
    /** 附近每多一位隊友，總經驗增加的比例。 */
    public double partyBonus() { return partyBonus; }
    public double partyRange() { return partyRange; }
    /** 隊伍的經驗有多少比例平均分，其餘依傷害分。 */
    public double partyEqualShare() { return partyEqualShare; }
    public double partyMinShare() { return partyMinShare; }
    /** 補滿一位隊友等於打掉怪物多少比例的血。 */
    public double partyHealWeight() { return partyHealWeight; }

    /** 每升一級自動獲得的效果。 */
    public List<Effect> levelEffects() { return levelEffects; }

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
        for (Effect e : levelEffects) {
            if (e.attributeId().equals(id)) sum += e.totalFor(Math.max(0, data.getLevel() - 1));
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

    /** 一次獲得經驗最多升幾級 (打一隻怪、吃一次東西…)。0 = 不限制。 */
    public int maxLevelsPerGain() { return maxLevelsPerGain; }

    // ------------------------------------------------------------------ 重製券與加倍券
    public List<TicketDef> tickets() { return tickets; }
    public List<String> lootOnly() { return lootOnly; }
    public List<String> lootExclude() { return lootExclude; }

    // ------------------------------------------------------------------ 裝備與等級
    public double armorLimit(int level) { return atLevel(gearArmor, level); }
    public double toughnessLimit(int level) { return atLevel(gearToughness, level); }

    private double atLevel(Expr e, int level) {
        return e.eval(Map.of("level", (double) level, "max_level", (double) maxLevel));
    }

    /** 上限以內原樣發揮，超過的部分打折 (次方越小折越多)。 */
    public double limitGear(double value, double limit) { return limitGear(value, limit, gearExcess); }

    private double limitGear(double value, double limit, double power) {
        if (!gearEnabled || value <= limit) return value;
        return limit <= 0.0 ? 0.0 : limit * Math.pow(value / limit, power);
    }

    public double limitWeapon(double value, int level) { return limitGear(value, atLevel(gearWeapon, level), gearWeaponExcess); }
    public double limitBow(double value, int level) { return limitGear(value, atLevel(gearBow, level), gearWeaponExcess); }
    public double limitProtection(double value, int level) { return limitGear(value, atLevel(gearProtection, level), gearExcess); }

    // ------------------------------------------------------------------ 女僕
    public boolean maidEnabled() { return maidEnabled; }
    /** 怪物的等級傷害倍率，有多少會算進護甲與盾牌的耐久損耗。 */
    public double gearMobWear() { return gearMobWear; }

    public double maidHealthPerLevel() { return maidHealth; }
    public double maidArmorPerLevel() { return maidArmor; }

    /** roll = 0~1 的骰值，換算成經驗倍率。 */
    public double maidXpMultiplier(double roll) { return maidXpMin + (maidXpMax - maidXpMin) * roll; }

    public double maidDamage(int level) {
        return Math.max(0.0, maidDamage.eval(Map.of("level", (double) level, "max_level", (double) maxLevel)));
    }

    // ------------------------------------------------------------------ 槍械
    private static Map<String, Double> gunTypes() {
        Map<String, Double> m = new java.util.LinkedHashMap<>();
        m.put("pistol", 0.9);
        m.put("smg", 1.0);
        m.put("rifle", 1.0);
        m.put("dmr", 1.0);
        m.put("shotgun", 1.0);
        m.put("sniper", 1.15);
        m.put("mg", 1.0);
        m.put("rpg", 1.0);
        return java.util.Collections.unmodifiableMap(m);
    }

    /** 槍的強度：1.0 = 同類型的標準槍。超過軟上限 (或低於軟下限) 的部分只算一部分，不會鎖死。 */
    public double gunQuality(GunCompat.Gun gun) {
        double reference = gunTypeReference.getOrDefault(gun.type(), 0.0);
        if (reference <= 0.0) reference = GunCompat.typeMedian(gun.type());
        if (reference <= 0.0) reference = 60.0;
        double q = Math.pow(gun.dps() / reference, gunSpread);
        if (q > gunSoftMax) q = gunSoftMax + (q - gunSoftMax) * gunSoftRate;
        else if (q < gunSoftMin) q = gunSoftMin - (gunSoftMin - q) * gunSoftRate;
        return q * gunTypeBonus.getOrDefault(gun.type(), 1.0);
    }

    /** 槍械傷害倍率：把這把槍的原始傷害換算成該等級應有的強度，好槍保留優勢。 */
    public double gunFactor(int level, GunCompat.Gun gun) {
        if (!gunBalance || gun.dps() <= 0.0) return 1.0;
        double target = gunDps.eval(Map.of("level", (double) level, "max_level", (double) maxLevel));
        return Math.max(0.0, target) * gunQuality(gun) / gun.dps();
    }

    /** 每發命中回收一發彈藥的機率 (不含職業加成)。槍械平衡關閉時沒有。 */
    public double gunAmmoReturn() { return gunBalance ? gunAmmoReturn : 0.0; }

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
