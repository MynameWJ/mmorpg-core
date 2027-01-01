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
import java.util.TreeMap;
import org.slf4j.Logger;

/** setting.toml 解析後的設定 (唯讀)。伺服器與客戶端各有一份；客戶端登入時會被伺服器的設定覆蓋。 */
public final class RpgSetting {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** [general] class_mode 可以填的值。 */
    static final Set<String> CLASS_MODES = Set.of("auto", "mage", "archer", "gunner", "mage_gunner");
    private static final Set<String> LEVEL_VARS = Set.of("level", "max_level");
    private static final String DEFAULT_XP = "(100 + level * 50 + level ^ 2 * 2) * (1 + max(0, level - 20) * 0.03)";

    public record StatDef(String id, String displayName, List<Effect> effects) {}

    public record RaceDef(String id, String displayName, List<Effect> effects) {}

    /**
     * 一組會隨等級解鎖的能力。always = 一直都有；perLevel = 每級累加；steps = 到達等級後解鎖。
     * 同一種能力升級時取代，不相加。
     */
    public record Abilities(List<Effect> always, List<Effect> perLevel, TreeMap<Integer, List<Effect>> steps,
                            Map<Integer, List<Effect>> cache) {
        public List<Effect> at(int level) {
            return cache.computeIfAbsent(level, lv -> {
                List<Effect> out = new ArrayList<>(always);
                for (Effect e : perLevel) out.add(new Effect(e.attributeId(), e.totalFor(lv), e.op(), Double.NaN));
                Map<String, Effect> best = new LinkedHashMap<>();
                steps.headMap(lv, true).values().forEach(list -> list.forEach(e -> best.put(e.attributeId() + e.op(), e)));
                out.addAll(best.values());
                return List.copyOf(out);
            });
        }

        private static Abilities parse(ConfigFile f, String sec) {
            TreeMap<Integer, List<Effect>> steps = new TreeMap<>();
            for (String key : f.section(sec).keySet()) {
                if (!key.startsWith("lv_")) continue;
                try {
                    int lv = Integer.parseInt(key.substring(3));
                    steps.put(lv, Effect.parseList(f.getStringList(sec, key, List.of()), "[" + sec + "] " + key));
                } catch (NumberFormatException e) {
                    LOGGER.warn("[MMORPG Core] [{}] {} 不是有效的等級，已略過", sec, key);
                }
            }
            return new Abilities(Effect.parseList(f.getStringList(sec, "effects", List.of()), "[" + sec + "]"),
                    Effect.parseList(f.getStringList(sec, "per_level", List.of()), "[" + sec + "] per_level"), steps,
                    new java.util.concurrent.ConcurrentHashMap<>());
        }
    }

    /** 主職。startStats = 開局送的屬性點，不能拿去改配。 */
    public record ClassDef(String id, String displayName, double xpCombat, int customMaxLevel, double[] customXpTable,
                           Map<String, Integer> startStats, Abilities abilities) {}

    /** 副職。 */
    public record JobDef(String id, String displayName, Abilities abilities) {}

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
    private final Map<String, JobDef> jobs = new LinkedHashMap<>();
    private double damageSoft, damageSoftRate;
    private final Map<String, Double> ability = new HashMap<>();
    private int jobFocusMax, jobOtherMax;
    private double[] jobThresholds;
    private final Map<String, Double> lifeValues = new HashMap<>();
    private Expr dishExpr;
    private List<String> chefMods = List.of(), chefCookware = List.of();
    private List<String> dishExtra = List.of(), dishExclude = List.of();
    private boolean tabLevel, giveHandbook;

    /** 會被「單一屬性超過 100 點減半」影響的效果。 */
    private static final Set<String> SOFT_EFFECTS = Set.of("mmorpgcore:melee_damage", "mmorpgcore:ranged_damage", "mmorpgcore:magic_damage", "mmorpgcore:gun_damage");

    /** 職業能力的細節數值：名稱、預設值、說明 (設定檔與管理介面共用)。 */
    public record Knob(String key, double value, String label, String doc) {}
    public static final List<Knob> ABILITY = List.of(
            new Knob("combo_step", 0.02, "戰士連打每下增加", "戰士：連打同一隻，每一下增加多少傷害 (0.02 = 2%)，累積到能力表寫的上限"),
            new Knob("combo_seconds", 6, "戰士連打間隔 (秒)", "戰士：幾秒內沒再打到同一隻就重算"),
            new Knob("sneak_memory", 10, "刺客重新偷襲 (秒)", "刺客：怪物沒有目標時，隔幾秒沒打牠才又算偷襲"),
            new Knob("distance_start", 6, "弓箭手加成起點 (格)", "弓箭手：離目標幾格開始越遠越痛"),
            new Knob("distance_full", 24, "弓箭手加成全滿 (格)", "弓箭手：離目標幾格時加成達到上限"),
            new Knob("spread_targets", 4, "範圍法術全傷目標數", "範圍法術：同一波最多幾隻吃到完整傷害，超過的打折，避免一招清光整群"),
            new Knob("spread_rate", 0.5, "超過目標數的傷害", "範圍法術：超過上面數量的目標，受到幾成傷害 (1 = 不打折)"),
            new Knob("mage_late_from", 45, "法師成長放慢的等級", "法師：從這一級之後，法術傷害的成長放慢 (不是扣傷害，每升一級還是會變強，只是加得比較少)"),
            new Knob("mage_late_growth", 0.4, "法師後期成長幾成", "法師：上面那一級之後，智力與熟練度帶來的法術傷害成長只算幾成 (1 = 不放慢)"),
            new Knob("mage_end_growth", 0.7, "法師 60 級後智力幾成", "法師：60 級以後，智力帶來的魔力、回魔與法術傷害成長只算幾成 (1 = 不放慢)。60 級以下不受影響"),
            new Knob("gun_start", 0.80, "玩家 1 級槍械傷害", "玩家拿槍：1 級的傷害倍率 (1 = 不打折)，慢慢降到下面的最低點。不影響女僕"),
            new Knob("gun_early", 0.72, "玩家槍械傷害最低點", "玩家拿槍：最低點那一級的傷害倍率，之後隨等級慢慢回到 1。不影響女僕"),
            new Knob("gun_early_from", 20, "槍械最低點在幾級", "玩家拿槍：倍率最低的等級"),
            new Knob("gun_early_to", 60, "低等槍械幾級恢復", "玩家拿槍：到這一級完全恢復"),
            new Knob("crowd_guard_max", 0.60, "守護者抗圍攻上限", "守護者：被很多怪盯上時，最多再少受幾成傷害"),
            new Knob("heavy_line", 0.08, "抗重擊起算", "戰士、刺客、守護者抗重擊：怪物一下打掉標準血量的多少以上，超過的部分才打折"),
            new Knob("guard_range", 8, "守護者獨自減傷距離 (格)", "守護者：幾格內沒有隊友才有獨自減傷。幫扛的距離寫在職業各等級的 guard_range，那裡沒寫時才用這個"),
            new Knob("guard_hit_cap", 0.20, "守護者每下最多扛", "守護者：每一下最多扛自己等級標準血量的多少，超過的留給隊友"),
            new Knob("guard_second_cap", 0.40, "守護者每秒最多扛", "守護者：每秒合計最多扛標準血量的多少 (範圍技打到很多隊友時共用)"),
            new Knob("guard_stop", 0.30, "守護者停扛血量", "守護者：自己的血量低於多少就不再幫忙扛"),
            new Knob("reflect_cap", 0.05, "守護者反彈每下上限", "守護者：盾牌反彈一下最多標準血量的多少；同一隻怪每秒最多一次，只算近戰。0 = 關閉反彈"),
            new Knob("blood_cap", 0.02, "惡魔血契每秒最多回血", "惡魔：血契每秒最多回標準血量的多少，範圍技打到一群怪也不會瞬間補滿"),
            new Knob("rage_seconds", 5, "惡魔狂血時間 (秒)", "惡魔：打倒怪物後增傷維持幾秒"),
            new Knob("hurt_step", 0.02, "獸人蠻怒每下增加", "獸人：每被怪打一下增加多少傷害，累積到種族寫的上限"),
            new Knob("hurt_seconds", 6, "獸人蠻怒時間 (秒)", "獸人：幾秒沒再被打就歸零"),
            new Knob("aura_range", 12, "天使光環距離 (格)", "天使：自己和幾格內的隊友受到的治療增加；多個天使不疊加"),
            new Knob("heal_seconds", 2, "牧師補血間隔 (秒)", "牧師：每幾秒補一次，跟攻擊速度無關"),
            new Knob("heal_self", 0.5, "牧師補自己的效果", "牧師：沒有隊友要補時補自己，效果是補隊友的多少"),
            new Knob("combat_seconds", 8, "戰鬥狀態維持 (秒)", "多久沒打怪、沒被打就算離開戰鬥 (牧師只在戰鬥中補血)"),
            new Knob("near_death_at", 0.20, "瀕死血量", "牧師：隊友血量低於多少算瀕死"),
            new Knob("near_death_seconds", 60, "瀕死急救冷卻 (秒)", "牧師：同一個隊友隔多久才能再急救一次"),
            new Knob("serve_range", 8, "廚師上菜距離 (格)", "廚師：上菜時幾格內的隊友會吃到"),
            new Knob("serve_seconds", 30, "廚師上菜冷卻 (秒)", "廚師：隔多久才能再上一次菜"),
            new Knob("dish_full", 20, "最好的料理 (飽食總和)", "飢餓值 + 飽和度達到多少算最好的料理"),
            new Knob("dish_min", 0.6, "小點心的效果時間", "最小的點心，藥水效果維持最好料理的幾成時間"),
            new Knob("sense_seconds", 3, "礦工感應時間 (秒)", "礦工：礦脈亮幾秒"));

    /** 副職經驗來源。1 點大約等於花 1 秒，四個副職練滿的時間才會差不多。 */
    public static final List<Knob> LIFE = List.of(
            new Knob("ore_xp", 5, "挖一般礦", "礦工：挖到一般礦石的經驗"),
            new Knob("rich_ore_xp", 7.5, "挖深層礦、石英、遺骸", "礦工：深板岩礦、下界石英、遠古遺骸的經驗"),
            new Knob("crop_xp", 1, "收一株作物", "農夫：收成一株成熟作物的經驗"),
            new Knob("breed_xp", 8, "繁殖一次", "農夫：繁殖一次動物的經驗"),
            new Knob("fish_xp", 15, "釣到一次", "漁夫：釣到一次的經驗"),
            new Knob("fish_spot_free", 20, "同地點前幾條全額", "漁夫：同一個地方釣到第幾條之後，經驗開始變少"),
            new Knob("fish_spot_min", 0.25, "同地點最低經驗", "漁夫：同一個地方一直釣，經驗最低剩多少"),
            new Knob("dish_first", 3, "第一次吃的倍率", "廚師：第一次嘗到新料理的經驗倍率"),
            new Knob("dish_daily_decay", 0.25, "同一道每天遞減", "廚師：同一道料理當天每多吃一次，經驗少多少 (隔天重置)"),
            new Knob("serve_share", 0.5, "上菜每位隊友加成", "廚師：上菜時每多一位隊友吃到，經驗多多少"));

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
    private static final String DEFAULT_GEAR_CROWD = "40 + level * 4.5";
    private static final String DEFAULT_GEAR_BURST = "115 * 1.037 ^ (level - 1)";
    private static final String DEFAULT_GEAR_BOW = "12 + (level - 1) * 0.2";
    private static final String DEFAULT_GEAR_SPELL = "32 + (level - 1) * 0.6";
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
    private double gearWeaponExcess, crowdPower;
    private Expr gearBurst, gearCrowd;
    private int burstTicks;
    private double lateFree = 1.25, lateFreeTrinket = 6.0, latePower = 0.15, lateHealth = 1.3, trinketHeal = 0.02, lateLeast = 0.05, trinketGuard = 0.2, trinketRevive = 0.1, trinketShield = 0.2, trinketTotalMob = 1.8, trinketTotalBoss = 1.6;
    private boolean trinketWeaken, trinketCooldown = true, trinketHealEffects = true;
    private double lateFreeMob = 2.0;
    private List<String> trinketHealExempt = List.of();
    private Expr gearSpell;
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
    private List<String> gunTopPacks;
    private volatile GunTops gunTops;
    private final Map<String, Double> gunTypeBonus = new java.util.HashMap<>();
    private final Map<String, Double> gunTypeReference = new java.util.HashMap<>();
    private double gunAmmoReturn;

    static final String RUNTIME = "runtime";

    private RpgSetting() {}

    /** 開放法師 + 智力。 */
    public boolean magicMode() { return magicMode; }

    /** 開放神槍手。 */
    public boolean gunMode() { return gunMode; }

    public String modeName() {
        return magicMode && gunMode ? "基本 5 職 + 法師 + 神槍手" : magicMode ? "基本 5 職 + 法師" : gunMode ? "基本 5 職 + 神槍手" : "基本 5 職";
    }

    public boolean isActiveClass(String id) {
        if (RpgRules.MAGE.equals(id)) return magicMode;
        if (RpgRules.GUNNER.equals(id)) return gunMode;
        return RpgRules.isValidClass(id);
    }

    /** 目前可以選擇的職業。 */
    public List<String> activeClasses() {
        return RpgRules.CLASSES.stream().filter(this::isActiveClass).toList();
    }

    /** 目前有用的熟練度 (沒有魔法模組時隱藏魔法熟練度)。 */
    public List<String> activeProfs() {
        return RpgRules.PROFS.stream().filter(p -> !RpgRules.CRAFT_LIFE.equals(p) && (magicMode || !RpgRules.MAGIC.equals(p))).toList();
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
                // 舊設定檔只寫其中一個，兩個一起處理；智力要有魔法模組才出現
                s.addStat(f, RpgRules.DEX);
                if (s.magicMode) s.addStat(f, RpgRules.INT);
            } else {
                s.addStat(f, id);
            }
        }

        s.damageSoft = Math.max(0.0, f.getDouble("stat_points", "damage_soft", 100.0));
        s.damageSoftRate = Math.max(0.0, Math.min(1.0, f.getDouble("stat_points", "damage_soft_rate", 0.5)));
        s.tabLevel = f.getBool("display", "tab_level", true);
        s.giveHandbook = f.getBool("display", "give_handbook", true);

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
                    f.getDouble(sec, "xp_combat", 1.0), cMax, table(cExpr, cMax, s.maxLevel),
                    startStats(f.getStringList(sec, "start_stats", List.of()), sec), Abilities.parse(f, sec)));
        }
        for (Knob k : ABILITY) s.ability.put(k.key(), Math.max(0.0, f.getDouble("ability", k.key(), k.value())));

        // ---- 副職 ----
        for (String id : RpgRules.JOBS) {
            String sec = "job." + id;
            s.jobs.put(id, new JobDef(id, f.getString(sec, "display_name", id), Abilities.parse(f, sec)));
        }
        s.jobFocusMax = Math.max(1, Math.min(LEVEL_LIMIT, f.getInt("life", "focus_max_level", 50)));
        s.jobOtherMax = Math.max(1, Math.min(s.jobFocusMax, f.getInt("life", "other_max_level", 20)));
        Expr jobCost = expr(f, "life", "cost_formula", "14 * level", LEVEL_VARS);
        s.jobThresholds = new double[s.jobFocusMax + 1];
        for (int lv = 1; lv <= s.jobFocusMax; lv++) {
            s.jobThresholds[lv] = s.jobThresholds[lv - 1]
                    + Math.max(1.0, jobCost.eval(Map.of("level", (double) lv, "max_level", (double) s.jobFocusMax)));
        }
        for (Knob k : LIFE) s.lifeValues.put(k.key(), Math.max(0.0, f.getDouble("life", k.key(), k.value())));
        s.dishExpr = expr(f, "life", "dish_formula", "(nutrition + saturation) * 3", Set.of("nutrition", "saturation"));
        s.chefMods = f.getStringList("life", "chef_mods", List.of("kaleidoscope", "farmersdelight"));
        s.chefCookware = f.getStringList("life", "chef_cookware", List.of("pot", "stockpot", "steamer", "shawarma_spit", "teapot", "grill", "skillet"));
        s.dishExtra = f.getStringList("life", "extra_dishes", List.of());
        s.dishExclude = f.getStringList("life", "exclude_dishes", List.of());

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
        s.gunTopPacks = f.getStringList("gun", "top_packs", List.of("tacz"));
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
        s.gearBurst = expr(f, "gear", "burst_formula", DEFAULT_GEAR_BURST, LEVEL_VARS);
        s.burstTicks = (int) Math.round(Math.max(0.0, f.getDouble("gear", "burst_seconds", 5)) * 20);
        s.lateFree = Math.max(0.0, f.getDouble("gear", "late_boost_free", 1.25));
        s.lateFreeMob = Math.max(0.0, f.getDouble("gear", "late_boost_free_mob", 2.0));
        s.trinketHeal = Math.max(0.0, f.getDouble("gear", "trinket_heal", 0.02));
        s.trinketGuard = Math.max(0.0, Math.min(1.0, f.getDouble("gear", "trinket_guard", 0.2)));
        s.trinketRevive = Math.max(0.0, Math.min(1.0, f.getDouble("gear", "trinket_revive", 0.1)));
        s.trinketShield = Math.max(0.0, Math.min(1.0, f.getDouble("gear", "trinket_shield", 0.2)));
        s.trinketTotalMob = Math.max(0.0, f.getDouble("gear", "trinket_total_mob", 1.8));
        s.trinketTotalBoss = Math.max(0.0, f.getDouble("gear", "trinket_total_boss", 1.6));
        s.trinketWeaken = f.getDouble("gear", "trinket_weaken_player", 0) > 0;
        s.trinketCooldown = f.getDouble("gear", "trinket_cooldown", 1) > 0;
        s.trinketHealEffects = f.getDouble("gear", "trinket_heal_effects", 1) > 0;
        s.trinketHealExempt = List.copyOf(f.getStringList("gear", "trinket_heal_exempt", List.of("irons_spellbooks", "ars_nouveau")));
        s.lateFreeTrinket = Math.max(0.0, f.getDouble("gear", "late_boost_free_trinket", 6.0));
        s.lateHealth = Math.max(0.0, f.getDouble("gear", "late_health_free", 1.3));
        s.lateLeast = Math.max(0.01, Math.min(1.0, f.getDouble("gear", "late_extra_least", 0.05)));
        s.latePower = Math.max(0.0, Math.min(1.0, f.getDouble("gear", "late_boost_power", 0.15)));
        s.gearCrowd = expr(f, "gear", "crowd_formula", DEFAULT_GEAR_CROWD, LEVEL_VARS);
        s.crowdPower = Math.max(0.0, Math.min(1.0, f.getDouble("gear", "crowd_power", 0.05)));
        s.gearBow = expr(f, "gear", "bow_formula", DEFAULT_GEAR_BOW, LEVEL_VARS);
        s.gearSpell = expr(f, "gear", "spell_formula", DEFAULT_GEAR_SPELL, LEVEL_VARS);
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

    private static Map<String, Integer> startStats(List<String> raw, String sec) {
        Map<String, Integer> out = new LinkedHashMap<>();
        for (String r : raw) {
            String[] p = r.split(",");
            try {
                out.put(p[0].trim().toUpperCase(Locale.ROOT), Math.max(0, Integer.parseInt(p[1].trim())));
            } catch (RuntimeException e) {
                LOGGER.warn("[MMORPG Core] [{}] start_stats 格式錯誤，應為 \"屬性, 點數\"：{}", sec, r);
            }
        }
        return out;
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
        return source == RpgRules.XpSource.COMBAT ? classDef(playerClass).xpCombat() : 1.0;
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
            int pts = statPoints(data, st.id());
            if (pts <= 0) continue;
            for (Effect e : st.effects()) {
                if (e.attributeId().equals(id)) sum += e.totalFor(effective(e, grown(data, st.id(), pts)));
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
        for (Effect e : classEffects(data)) {
            if (e.attributeId().equals(id)) sum += e.totalFor(1.0);
        }
        for (String job : jobs.keySet()) {
            for (Effect e : jobEffects(data, job)) {
                if (e.attributeId().equals(id)) sum += e.totalFor(1.0);
            }
        }
        return sum;
    }

    /** 一個特殊效果是誰給的：stat = 哪個屬性點，null = from 寫的來源。加起來等於 virtualBonus。 */
    public record Give(StatDef stat, String from, double amount) {}
    public List<Give> sources(PlayerRpgData data, String name) {
        String id = Effect.VIRTUAL_PREFIX + name;
        List<Give> out = new ArrayList<>();
        for (StatDef st : stats) {
            int pts = statPoints(data, st.id());
            if (pts > 0) for (Effect e : st.effects()) if (e.attributeId().equals(id)) out.add(new Give(st, "", e.totalFor(effective(e, grown(data, st.id(), pts)))));
        }
        for (Effect e : levelEffects) if (e.attributeId().equals(id)) out.add(new Give(null, "等級 " + data.getLevel(), e.totalFor(Math.max(0, data.getLevel() - 1))));
        RaceDef race = races.get(data.getRace());
        if (race != null) for (Effect e : race.effects()) if (e.attributeId().equals(id)) out.add(new Give(null, "種族 " + raceName(data.getRace()), e.totalFor(1.0)));
        for (Effect e : classEffects(data)) if (e.attributeId().equals(id)) out.add(new Give(null, "主職 " + className(data.getPlayerClass()), e.totalFor(1.0)));
        for (String job : jobs.keySet()) for (Effect e : jobEffects(data, job)) if (e.attributeId().equals(id)) out.add(new Give(null, "副職 " + jobName(job), e.totalFor(1.0)));
        return out;
    }

    /** 自己配的點數 + 主職開局送的點數。 */
    public int statPoints(PlayerRpgData data, String stat) {
        return data.getStat(stat) + (isValidStat(stat) ? classDef(data.getPlayerClass()).startStats().getOrDefault(stat, 0) : 0);
    }

    /** 60 級以後，法師的智力成長放慢 (魔力、回魔、法術傷害都算)。點數是每級平均拿到的，做法和 mageGrowth 相同；60 級以下完全不變。 */
    public double grown(PlayerRpgData data, String stat, double points) {
        int level = data.getLevel();
        if (level <= RpgMobSetting.LATE_LEVEL || !"INT".equals(stat) || !"MAGE".equals(data.getPlayerClass())) return points;
        double keep = Math.max(0.0, Math.min(1.0, ability("mage_end_growth")));
        return points * (1.0 - (1.0 - keep) * (level - RpgMobSetting.LATE_LEVEL) / (level - 1.0));
    }

    /** 計算效果用的點數：傷害類效果超過軟上限的部分打折，其他效果照算。 */
    public double effective(Effect e, double points) {
        return points <= damageSoft || !SOFT_EFFECTS.contains(e.attributeId()) ? points : damageSoft + (points - damageSoft) * damageSoftRate;
    }

    public double damageSoft() { return damageSoft; }

    /** 主職目前解鎖的能力。沒開放的職業 (模組被移除) 沒有加成。 */
    public List<Effect> classEffects(PlayerRpgData data) {
        String cls = data.getPlayerClass();
        return RpgRules.NONE.equals(cls) || !isActiveClass(cls) ? List.of() : classDef(cls).abilities().at(data.getLevel());
    }

    public List<Effect> jobEffects(PlayerRpgData data, String job) {
        JobDef j = jobs.get(job);
        return j == null ? List.of() : j.abilities().at(jobLevel(data, job));
    }

    // ------------------------------------------------------------------ 能力細節與副職
    public double ability(String key) { return ability.getOrDefault(key, 0.0); }
    public double life(String key) { return lifeValues.getOrDefault(key, 0.0); }
    public boolean tabLevel() { return tabLevel; }
    /** 第一次進遊戲送一本冒險手冊。 */
    public boolean giveHandbook() { return giveHandbook; }

    public JobDef job(String id) { return jobs.get(id); }
    public String jobName(String id) {
        JobDef j = jobs.get(id);
        return j == null ? "未選擇" : j.displayName();
    }

    public int jobCap(PlayerRpgData data, String job) { return job.equals(data.getFocus()) ? jobFocusMax : jobOtherMax; }
    public int jobFocusMax() { return jobFocusMax; }
    public int jobOtherMax() { return jobOtherMax; }

    /** 目前有效的副職等級。不是專精時超過上限的部分先凍結。 */
    public int jobLevel(PlayerRpgData data, String job) { return Math.min(jobCap(data, job), rawJobLevel(data.getLifeXp(job))); }

    public int rawJobLevel(double xp) {
        int lv = 0;
        while (lv < jobFocusMax && xp >= jobThresholds[lv + 1] - 1.0E-6) lv++;
        return lv;
    }

    /** 升到第 level 級需要的累計經驗。 */
    public double jobThreshold(int level) { return jobThresholds[Math.max(0, Math.min(level, jobFocusMax))]; }

    public double dishXp(double nutrition, double saturation) {
        return Math.max(0.0, dishExpr.eval(Map.of("nutrition", nutrition, "saturation", saturation)));
    }

    public List<String> extraDishes() { return dishExtra; }
    public List<String> excludeDishes() { return dishExclude; }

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
    /** 法術每一下的原始傷害：上限以內不變，超過的部分打折 (次方與武器相同)，沒有鎖死。 */
    public double limitSpell(double value, int level) { return limitGear(value, atLevel(gearSpell, level), gearWeaponExcess); }
    /** 其他模組的槍：沒有資料表，改用「實際打出來的每秒傷害」套同一條槍械公式。dps = 這幾秒量到的原始每秒傷害。 */
    public double measuredGunFactor(int level, double dps) {
        if (!gunBalance || dps <= 0.0) return 1.0;
        double q = Math.pow(dps / 60.0, gunSpread);
        if (q > gunSoftMax) q = gunSoftMax + (q - gunSoftMax) * gunSoftRate;
        return Math.max(Math.min(1.0, gunTarget(level) / dps), gunTarget(level) * q / dps); // 本來就比標準弱的不再往下壓
    }
    public double gunTarget(int level) { return gunDps.eval(Map.of("level", (double) level, "max_level", (double) maxLevel)); }
    /** 清怪標準線：同樣幾秒內對所有怪加起來的傷害。0 = 關閉。 */
    public double crowdLine(int level) { return atLevel(gearCrowd, level); }
    public double limitCrowd(double total, double line) { return limitGear(total, line, crowdPower); }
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

    /** 每一種槍裡，基準槍包 (預設 TaC 原版) 最強那把的倍率：打身體與爆頭分開。 */
    private record GunTops(Object key, Map<String, Double> body, Map<String, Double> head) {}

    private GunTops gunTops() {
        Object key = GunCompat.packKey();
        GunTops t = gunTops;
        if (t != null && t.key() == key) return t;
        Map<String, Double> body = new HashMap<>(), head = new HashMap<>();
        for (var id : GunCompat.allGuns()) {
            GunCompat.Gun g = gunTopPacks.contains(id.getNamespace()) ? GunCompat.gun(id) : null;
            if (g == null) continue;
            double q = gunRawQuality(g);
            body.merge(g.type(), q, Math::max);
            head.merge(g.type(), q * g.headTotal(), Math::max);
        }
        return gunTops = new GunTops(key, body, head);
    }

    public double gunTop(String type, boolean head) { return (head ? gunTops().head() : gunTops().body()).getOrDefault(type, 0.0); }

    /**
     * 超過基準的部分開根號，以百分點計算、小數無條件進位。例：基準 184%、這把 271% → 184 + √87 = 194%。
     * 用百分點是因為倍率差不到 1，直接開根號反而會變大。
     */
    public static double overTop(double value, double top) {
        if (top <= 0.0 || value <= top) return value;
        return Math.min(value, Math.ceil(top * 100.0 + Math.sqrt((value - top) * 100.0) - 1.0E-6) / 100.0);
    }

    /** 槍的強度：1.0 = 同類型的標準槍。比原版同類型最強的還強時，超過的部分開根號。 */
    public double gunQuality(GunCompat.Gun gun) { return overTop(gunRawQuality(gun), gunTop(gun.type(), false)); }

    /** 爆頭時整發相當於標準槍的幾倍。 */
    public double gunHeadQuality(GunCompat.Gun gun) {
        return Math.max(gunQuality(gun) * Math.min(1.0, gun.headTotal()), overTop(gunRawQuality(gun) * gun.headTotal(), gunTop(gun.type(), true)));
    }

    /** 這把槍的爆頭倍率要再乘上多少 (打身體的打折已經另外算過)。 */
    public double gunHeadFactor(GunCompat.Gun gun) {
        if (!gunBalance || gun.head() <= 0.0 || gun.boom() >= 0.999 || gunTop(gun.type(), true) <= 0.0) return 1.0;
        double bullet = (gunHeadQuality(gun) / gunQuality(gun) - gun.boom()) / (1.0 - gun.boom());
        return Math.max(Math.min(1.0, gun.head()), bullet) / gun.head();
    }

    /** 還沒跟基準槍包比較前的強度。超過軟上限 (或低於軟下限) 的部分只算一部分。 */
    public double gunRawQuality(GunCompat.Gun gun) {
        double reference = gunTypeReference.getOrDefault(gun.type(), 0.0);
        if (reference <= 0.0) reference = GunCompat.typeMedian(gun.type());
        if (reference <= 0.0) reference = 60.0;
        double q = Math.pow(gun.dps() / reference, gunSpread);
        if (q > gunSoftMax) q = gunSoftMax + (q - gunSoftMax) * gunSoftRate;
        else if (q < gunSoftMin) q = gunSoftMin - (gunSoftMin - q) * gunSoftRate;
        return q * gunTypeBonus.getOrDefault(gun.type(), 1.0);
    }

    /** 槍械傷害倍率：把這把槍的原始傷害換算成該等級應有的強度，好槍保留優勢。 */
    /** 玩家拿槍的等級倍率：1 級 gun_start → 最低點 gun_early → 恢復成 1。 */
    public double gunEarly(int level) {
        double from = Math.max(1, ability("gun_early_from")), to = Math.max(from + 1, ability("gun_early_to")), low = ability("gun_early");
        if (level < from) return ability("gun_start") + (low - ability("gun_start")) * Math.max(0.0, level - 1) / (from - 1);
        return low + (1.0 - low) * Math.max(0.0, Math.min(1.0, (level - from) / (to - from)));
    }

    /**
     * 法師的法術傷害加成 (智力 + 熟練度) 在後期成長放慢。點數是每級平均拿到的，所以 45 級後才長出來的部分佔
     * (level - 45) / (level - 1)，這一部分只算 mage_late_growth 成。45 級以前完全不變。
     */
    public double mageGrowth(String cls, int level) {
        double from = Math.max(1, ability("mage_late_from"));
        if (!"MAGE".equals(cls) || level <= from) return 1.0;
        return 1.0 - (1.0 - Math.max(0.0, Math.min(1.0, ability("mage_late_growth")))) * (level - from) / (level - 1.0);
    }

    /** 副職在某一級的能力數值，沒有就是 0。 */
    public double jobAbility(String job, int level, String name) {
        double sum = 0.0;
        for (Effect e : job(job).abilities().at(level)) if (e.attributeId().equals(Effect.VIRTUAL_PREFIX + name)) sum += e.amount();
        return sum;
    }

    /** 做的料理會帶藥水效果的模組、以及右鍵直接取出料理的鍋具。 */
    public List<String> chefMods() { return chefMods; }
    public List<String> chefCookware() { return chefCookware; }

    /** 某一級正常情況下，對同一個目標在 burst_seconds 秒內最多打出的總傷害。超過的部分打折，不管是什麼武器。 */
    /** 其他模組在最後才乘上去的倍數：free 倍以內不變，超過的部分照次方打折。free 填 0 = 關閉。 */
    public double limitLate(double times, boolean trinket) { return limitLate(times, trinket, true); }
    public double latePower() { return latePower; }
    /** 追加傷害用完額度時，本來那一下至少剩幾倍。 */
    public double lateLeast() { return lateLeast; }
    /** 幾倍以內不打折，0 = 不打折。 */
    public double lateFree(boolean trinket, boolean boss) {
        double base = boss ? lateFree : lateFreeMob;
        return base <= 0.0 ? 0.0 : trinket ? Math.max(base, lateFreeTrinket) : base;
    }
    /** 近戰武器在這個等級能完全發揮的攻擊力。 */
    public double weaponLimit(int level) { return gearEnabled ? atLevel(gearWeapon, level) : Double.MAX_VALUE; }
    /** boss = 打 Boss 或玩家，用比較嚴的倍數；其他怪用 late_boost_free_mob。 */
    public double limitLate(double times, boolean trinket, boolean boss) {
        double free = lateFree(trinket, boss);
        return free <= 0.0 || times <= free ? times : free * Math.pow(times / free, latePower);
    }

    /** 戰鬥中，其他模組飾品每秒最多回最大血量的幾分之幾。0 = 不限制。 */
    public double trinketHeal() { return trinketHeal; }
    /** 飾品的總倍數上限。0 = 關閉，改用 late_boost_* 的舊算法。 */
    public double trinketTotal(boolean boss) { return boss ? trinketTotalBoss : trinketTotalMob; }
    /** 全部飾品加起來讓你變成 times 倍 (沒戴 = 1)：上限的前四成照給，之後越加越少，永遠不超過上限。 */
    public double limitTotal(double times, boolean boss) {
        double most = trinketTotal(boss), free = 1.0 + (most - 1.0) * 0.4;
        return most <= 1.0 ? Math.min(times, 1.0) : times <= free ? times : free + (most - free) * (1.0 - Math.exp((free - times) / (most - free)));
    }
    /** 飾品給的再生狀態也算進上面的回血上限。 */
    public boolean trinketHealEffects() { return trinketHealEffects; }
    /** 最近 10 秒內，其他模組飾品的減傷與閃避加起來最多擋幾成。0 = 不限制。 */
    public double trinketGuard() { return trinketGuard; }
    /** 飾品把人從死亡救回來時，最多剩幾成血。1 = 不限制。 */
    public double trinketRevive() { return trinketRevive; }
    /** 飾品給的吸收護盾最多是最大血量的幾成。1 = 不限制。 */
    public double trinketShield() { return trinketShield; }
    /** 其他模組的飾品不能縮短對手受傷後的無敵時間。 */
    public boolean trinketWeaken() { return trinketWeaken; }
    public boolean trinketCooldown() { return trinketCooldown; }
    public List<String> trinketHealExempt() { return trinketHealExempt; }

    /** 其他模組飾品加的最大血量是幾倍：free 倍以內不變，超過的部分照同一個次方打折。free 填 0 = 關閉。 */
    public double limitHealth(double times) {
        double free = lateHealth <= 0.0 ? 0.0 : Math.max(1.0, lateHealth);
        return free <= 0.0 || times <= free ? times : free * Math.pow(times / free, latePower);
    }

    public double burstLine(int level) { return atLevel(gearBurst, level); }
    public int burstTicks() { return burstTicks; }
    public double limitBurst(double total, double line) { return burstTicks <= 0 ? total : limitGear(total, line, gearWeaponExcess); }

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
