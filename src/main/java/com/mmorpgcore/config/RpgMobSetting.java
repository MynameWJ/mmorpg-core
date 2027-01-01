package com.mmorpgcore.config;

import com.mmorpgcore.compat.MaidCompat;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgTags;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

/** mob_setting.toml 解析後的設定 (只在伺服器端使用)。 */
public final class RpgMobSetting {
    public record MobStat(String id, double weight, List<Effect> effects) {}

    public static final int LATE_LEVEL = 60;
    public static final List<String> DEFAULT_TRINKETS = List.of("enigmaticlegacyplus", "enigmaticlegacy");
    static final List<String> DEFAULT_PAIN = List.of("enigmaticlegacyplus:cursed_ring", "enigmaticlegacy:cursed_ring");

    public enum Tier { NORMAL, ELITE, BOSS }

    /** 分級數值：strength = 強度比例；growth = 隨等級成長的速度；maxHit = 單次傷害上限 (玩家最大血量的比例)。 */
    public record TierDef(double strength, double healthGrowth, double damageGrowth, double damageCurve,
                          double maxHit, double xp, double healthReference, double damageReference,
                          double lateHealth, double lateDamage) {
        /** 60 級以後另外加的血量與傷害倍率。60 級以下固定 1，不影響原本的平衡。 */
        public double lateHealthAt(int level) { return late(lateHealth, level); }
        public double lateDamageAt(int level) { return late(lateDamage, level); }
        private static double late(double perLevel, int level) { return Math.max(0.1, 1.0 + Math.max(0, level - LATE_LEVEL) * perLevel); }

        /** 該等級的傷害成長倍率。curve > 0 時前期較慢、後期較快 (以 60 級為基準)。 */
        public double damageGrowthAt(int level) {
            return damageCurve == 0.0 ? damageGrowth : damageGrowth * Math.pow(Math.max(0, level - 1) / 59.0, damageCurve);
        }
    }

    private static final Set<String> RETALIATORS = Set.of(
            "minecraft:iron_golem", "minecraft:wolf", "minecraft:polar_bear", "minecraft:bee",
            "minecraft:goat", "minecraft:llama", "minecraft:trader_llama", "minecraft:panda",
            "minecraft:dolphin");

    /** 預設是否啟用等級：敵對怪物、Boss、會反擊的生物 = true，其餘 = false。 */
    public static boolean defaultEnabled(EntityType<?> type) {
        if (type == EntityType.PLAYER || type == EntityType.ARMOR_STAND) return false;
        if (type.getCategory() == MobCategory.MONSTER) return true;
        if (type.is(RpgTags.BOSSES)) return true;
        return isRetaliator(type);
    }

    static boolean isRetaliator(EntityType<?> type) {
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
        return RETALIATORS.contains(id.toString());
    }

    private boolean enabled = true;
    private int minLevel = 1;
    private int maxLevel = 60;
    private boolean showName = true;
    private boolean nonHostileGivesXp;

    private double scanRadius = 64.0;
    private int offsetMin = -2;
    private int offsetMax = 2;
    private boolean byDistance;
    private double distanceStart = 200.0;
    private double distanceZone = 200.0;
    private double distanceLevels = 2.0;
    private int distanceRandom = 1;
    private final Map<String, Integer> dimensionBonus = new HashMap<>();
    private double noPlayerDistPerLevel = 150.0;
    private int noPlayerRandomExtra = 4;
    private int dangerousDiff = 5;

    private double pointsPerLevel = 10.0;
    private boolean randomDistribution;
    private int guaranteedLevels = 10;
    private final List<MobStat> stats = new ArrayList<>();
    private final Map<String, Boolean> enabledMobs = new HashMap<>();

    private double playerStrength = 0.8;
    private double suppression = 0.0165;
    private double suppressionMax = 0.9;
    private double bodyVariance = 0.05;
    private double excessGrowth, weakBoost, crowd, crowdMax, burst, burstMax, burstFree, burstWindow, relief, reliefMax, gearSoft, gearRate, playerGearSoft, playerGearRate, standardHealth, standardHealthPerLevel;
    private double minHits = 3.0;
    private double fixedDamageShare = 0.5;
    /** 寫死數值的附帶傷害 (反傷、其他模組的持續傷害) 跟著怪物血量成長幾成。 */
    public double fixedDamageShare() { return fixedDamageShare; }
    private List<String> trinketMods = List.of();
    /** 用這些模組的道具的人，減傷、加傷、反傷照作者寫的生效。其他人的公式完全不受影響。 */
    public List<String> trinketMods() { return trinketMods; }
    private List<String> fullPainItems = List.of();
    /** 戴著這些飾品的玩家，其他模組加的受傷倍數不會被單下上限吃掉。 */
    public List<String> fullPainItems() { return fullPainItems; }
    private final Map<Tier, TierDef> tiers = new EnumMap<>(Tier.class);
    private final Map<String, Tier> tierOf = new HashMap<>();

    private RpgMobSetting() {}

    public static RpgMobSetting parse(ConfigFile f) {
        RpgMobSetting s = new RpgMobSetting();
        s.enabled = f.getBool("general", "enabled", true);
        s.minLevel = Math.max(1, f.getInt("general", "min_level", 1));
        s.maxLevel = f.getInt("general", "max_level", 0);
        s.showName = f.getBool("general", "show_level_name", true);
        s.nonHostileGivesXp = f.getBool("general", "non_hostile_gives_xp", false);

        s.scanRadius = Math.max(1.0, f.getDouble("spawn", "player_scan_radius", 64.0));
        s.offsetMin = f.getInt("spawn", "offset_min", -2);
        s.offsetMax = Math.max(s.offsetMin, f.getInt("spawn", "offset_max", 2));
        s.byDistance = f.getString("spawn", "level_mode", "player").equals("distance");
        s.distanceStart = Math.max(0.0, f.getDouble("spawn", "distance_start", 200.0));
        s.distanceZone = Math.max(1.0, f.getDouble("spawn", "distance_zone", 200.0));
        s.distanceLevels = Math.max(0.0, f.getDouble("spawn", "distance_levels", 2.0));
        s.distanceRandom = Math.max(0, f.getInt("spawn", "distance_random", 1));
        for (String line : f.getStringList("spawn", "dimension_bonus", List.of())) {
            String[] part = line.split(",");
            try {
                s.dimensionBonus.put(part[0].trim(), (int) Math.round(Double.parseDouble(part[1].trim())));
            } catch (RuntimeException e) {
                LogUtils.getLogger().warn("[MMORPG Core] dimension_bonus 的 \"{}\" 格式錯誤，應為：維度ID, 等級", line);
            }
        }
        s.noPlayerDistPerLevel = Math.max(1.0, f.getDouble("spawn", "no_player_distance_per_level", 150.0));
        s.noPlayerRandomExtra = Math.max(0, f.getInt("spawn", "no_player_random_extra", 4));
        s.dangerousDiff = f.getInt("name", "dangerous_level_diff", 5);

        s.pointsPerLevel = Math.max(0.0, f.getDouble("mob_stats", "points_per_level", 10.0));
        s.randomDistribution = f.getBool("mob_stats", "random_distribution", false);
        s.guaranteedLevels = Math.max(1, f.getInt("mob_stats", "guaranteed_levels", 10));
        for (String raw : f.getStringList("mob_stats", "mob_stat_ids", List.of("HEALTH", "DAMAGE", "DEFENSE", "SPEED"))) {
            String id = raw.trim().toUpperCase(Locale.ROOT);
            if (id.isEmpty()) continue;
            String sec = "mob_stat." + id;
            s.stats.add(new MobStat(id, Math.max(0.0, f.getDouble(sec, "weight", 1.0)),
                    Effect.parseList(f.getStringList(sec, "effects", List.of()), "[" + sec + "]")));
        }

        s.playerStrength = Math.max(0.05, f.getDouble("difficulty", "player", 0.8));
        s.suppression = Math.max(0.0, f.getDouble("difficulty", "suppression_per_level", 0.0165));
        s.suppressionMax = Math.max(0.0, Math.min(0.99, f.getDouble("difficulty", "suppression_max_reduction", 0.9)));
        s.bodyVariance = Math.max(0.0, Math.min(0.5, f.getDouble("difficulty", "body_variance", 0.05)));
        s.minHits = Math.max(0.0, f.getDouble("difficulty", "min_hits", 5.0));
        s.excessGrowth = clamp01(f.getDouble("difficulty", "excess_growth", 0.15));
        s.weakBoost = Math.max(0.0, Math.min(1.0, f.getDouble("difficulty", "weak_boost", 0.6)));
        s.relief = Math.max(0.0, f.getDouble("difficulty", "relief_per_level", 0.01));
        s.reliefMax = clamp01(f.getDouble("difficulty", "relief_max", 0.4));
        s.crowd = Math.max(0.0, f.getDouble("difficulty", "crowd_relief", 0.12));
        s.burst = Math.max(0.0, f.getDouble("difficulty", "burst_relief", 1.5));
        s.burstFree = clamp01(f.getDouble("difficulty", "burst_free", 0.2));
        s.burstMax = Math.max(0.0, Math.min(0.95, f.getDouble("difficulty", "burst_relief_max", 0.6)));
        s.burstWindow = Math.max(0.0, Math.min(10.0, f.getDouble("difficulty", "burst_window", 3.0))) * 20.0;
        s.crowdMax = Math.max(0.0, Math.min(0.95, f.getDouble("difficulty", "crowd_relief_max", 0.4)));
        s.gearSoft = clamp01(f.getDouble("difficulty", "mob_gear_soft", 0.3));
        s.gearRate = clamp01(f.getDouble("difficulty", "mob_gear_rate", 0.25));
        s.standardHealth = Math.max(1.0, f.getDouble("difficulty", "standard_health", 20.0));
        s.standardHealthPerLevel = Math.max(0.0, f.getDouble("difficulty", "standard_health_per_level", 0.475));
        s.playerGearSoft = clamp01(f.getDouble("difficulty", "player_gear_soft", 0.45));
        s.playerGearRate = clamp01(f.getDouble("difficulty", "player_gear_rate", 0.6));
        s.fixedDamageShare = clamp01(f.getDouble("difficulty", "fixed_damage_share", 0.5));
        s.trinketMods = List.copyOf(f.getStringList("difficulty", "trinket_mods", DEFAULT_TRINKETS));
        s.fullPainItems = List.copyOf(f.getStringList("difficulty", "full_pain_items", DEFAULT_PAIN));
        // Apothic Attributes 會改寫護甲公式，所以兩種情況各有一組傷害成長
        boolean apothic = ModCompat.isLoaded(ModCompat.APOTHIC_ATTRIBUTES);
        for (Tier t : Tier.values()) {
            String low = t.name().toLowerCase(Locale.ROOT);
            String sec = "tier." + t.name();
            double def = t == Tier.BOSS ? 1.5 : t == Tier.ELITE ? 1.2 : 1.0;
            s.tiers.put(t, new TierDef(
                    Math.max(0.05, f.getDouble("difficulty", low, def)),
                    Math.max(0.0, f.getDouble(sec, "health_growth", 1.0)),
                    Math.max(0.0, f.getDouble(sec, apothic ? "damage_growth" : "vanilla_damage_growth", 1.0)),
                    apothic ? 0.0 : Math.max(0.0, f.getDouble(sec, "vanilla_damage_curve", 0.0)),
                    Math.max(0.0, f.getDouble(sec, "max_hit", 0.0)),
                    Math.max(0.0, f.getDouble(sec, "xp", 1.0)),
                    Math.max(0.0, f.getDouble(sec, "health_reference", 0.0)),
                    Math.max(0.0, f.getDouble(sec, "damage_reference", 0.0)),
                    f.getDouble(sec, "late_health", t == Tier.BOSS ? 0.002 : t == Tier.ELITE ? -0.0033 : -0.0035),
                    f.getDouble(sec, "late_damage", t == Tier.BOSS ? 0.0005 : t == Tier.ELITE ? 0.003 : -0.006)));
            for (String id : f.getStringList("tier_list", low, List.of())) {
                s.tierOf.put(id.trim().toLowerCase(Locale.ROOT), t);
            }
        }

        for (Map.Entry<String, String> e : f.section("mob_enabled").entrySet()) {
            String v = e.getValue().trim().toLowerCase(Locale.ROOT);
            if (v.equals("true") || v.equals("false")) s.enabledMobs.put(e.getKey(), Boolean.parseBoolean(v));
        }
        return s;
    }

    /** 這種生物是否啟用等級。清單裡沒有的生物 (之後才裝的模組) 使用預設規則。 */
    public boolean isMobEnabled(EntityType<?> type) {
        if (MaidCompat.isMaid(type) || type == com.mmorpgcore.entity.ModEntities.TRAINING_DUMMY.get()) return false; // 女僕與訓練假人自己管等級
        Boolean b = enabledMobs.get(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString());
        return b != null ? b : defaultEnabled(type);
    }

    /** 分級：清單優先，其次是各模組標記的 Boss (#c:bosses)，其餘為一般怪物。 */
    public Tier tier(EntityType<?> type) {
        Tier t = tierOf.get(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString());
        if (t != null) return t;
        return type.is(RpgTags.BOSSES) ? Tier.BOSS : Tier.NORMAL;
    }

    public TierDef tierDef(EntityType<?> type) { return tiers.get(tier(type)); }

    /** 相對於原版的強度倍率 (血量與傷害各乘一次)。 */
    public double strengthFactor(EntityType<?> type) { return tierDef(type).strength() / playerStrength; }

    /** 等級壓制量：怪物每比玩家高一級 +suppression；玩家等級較高時為 0。 */
    public double suppression(int mobLevel, int playerLevel) {
        return Math.max(0, mobLevel - playerLevel) * suppression;
    }

    private static double clamp01(double v) { return Math.max(0.0, Math.min(1.0, v)); }

    /** 同等級「標準玩家」的血量，單下傷害上限以它為準。 */
    public double standardHealth(int level) { return standardHealth + Math.max(0, level - 1) * standardHealthPerLevel; }

    /** 玩家等級比怪物高時，受到的傷害倍率 (1 = 不減)。 */
    public double relief(int mobLevel, int playerLevel) {
        return 1.0 - Math.min(reliefMax, Math.max(0, playerLevel - mobLevel) * relief);
    }

    /**
     * 等級成長是以「標準怪」為準。原版數值 (含裝備、武器、附魔) 高於標準的部分已經很強，成長只算一部分，
     * 所以不用知道是哪個模組的怪。回傳成長要乘的比例，reference = 0 代表不限制。
     */
    public double growthShare(double value, double reference) {
        return reference <= 0.0 || value <= reference ? 1.0 : Math.pow(value / reference, excessGrowth - 1.0);
    }

    /**
     * 菁英與 Boss 的傷害成長是以很痛的怪為準，原始傷害偏低的招式 (例如法師的普攻) 就會比小怪還輕，
     * 所以越低於標準補越多，最多 3 倍成長。
     */
    public double weakShare(EntityType<?> type, double value, double reference) {
        if (tier(type) == Tier.NORMAL || value >= reference || value <= 0.0) return 1.0;
        return Math.min(3.0, Math.pow(reference / value, weakBoost));
    }

    /** 同時被多隻怪物打時，每一下剩下的比例。others = 除了這隻以外，最近也打到你的怪物數量。 */
    public double crowdRelief(int others) { return 1.0 - Math.min(crowdMax, others * crowd); }

    /** 一下打掉標準血量的多少 (share) 才算重擊；回傳超過的部分，會累積到之後幾下的減傷。 */
    public double heavyPart(double share) { return Math.max(0.0, share - burstFree); }

    /** 同一隻怪在 burst_window 秒內連續重擊時，這一下剩下的比例。heavy = 牠先前幾下的 heavyPart 總和。 */
    public double burstRelief(double heavy) { return 1.0 - Math.min(burstMax, heavy * burst); }

    /** 連續重擊要記多久 (tick)。 */
    public double burstWindow() { return burstWindow; }

    /** 怪物的護甲與保護附魔最後能擋掉的比例：超過 mob_gear_soft 的部分只算 mob_gear_rate。Boss 不套用。 */
    public double gearBlock(EntityType<?> type, double blocked) {
        if (tier(type) == Tier.BOSS || blocked <= gearSoft) return blocked;
        return gearSoft + (blocked - gearSoft) * gearRate;
    }

    /** 玩家與女僕的護甲、保護附魔最後能擋掉怪物多少傷害。 */
    public double playerGearBlock(double blocked) {
        return blocked <= playerGearSoft ? blocked : playerGearSoft + (blocked - playerGearSoft) * playerGearRate;
    }

    public double suppressionMax() { return suppressionMax; }

    /** 體質差異：只有一般怪有，菁英與 Boss 固定。 */
    public double bodyVariance(EntityType<?> type) { return tier(type) == Tier.NORMAL ? bodyVariance : 0.0; }

    /** 單次攻擊最多打掉最大血量的比例；0 = 不限制。一般怪的非爆炸攻擊另外保證能撐 min_hits 下。 */
    public double maxHit(EntityType<?> type, boolean explosion) {
        double max = tierDef(type).maxHit();
        if (explosion || minHits <= 0.0 || tier(type) != Tier.NORMAL) return max;
        return max > 0.0 ? Math.min(max, 1.0 / minHits) : 1.0 / minHits;
    }

    public boolean enabled() { return enabled; }
    public int minLevel() { return minLevel; }
    /** 0 = 跟著玩家的等級上限。 */
    public int maxLevel() { return Math.max(minLevel, maxLevel > 0 ? maxLevel : RpgSetting.get().maxLevel()); }
    public boolean showName() { return showName; }
    public boolean nonHostileGivesXp() { return nonHostileGivesXp; }
    public double scanRadius() { return scanRadius; }
    /** true = 依離重生點的距離決定怪物等級；false = 依附近玩家等級。 */
    public boolean byDistance() { return byDistance; }
    public int distanceRandom() { return distanceRandom; }

    /** 距離模式：起始範圍內是最低等級，之後每多一圈就提高幾級，再加上維度的額外等級 (尚未套用上下限)。 */
    public int distanceLevel(double distance, String dimension) {
        double zones = distance < distanceStart ? 0.0 : Math.floor((distance - distanceStart) / distanceZone) + 1.0;
        return minLevel + (int) Math.floor(zones * distanceLevels) + dimensionBonus.getOrDefault(dimension, 0);
    }

    public int offsetMin() { return offsetMin; }
    public int offsetMax() { return offsetMax; }
    public double noPlayerDistPerLevel() { return noPlayerDistPerLevel; }
    public int noPlayerRandomExtra() { return noPlayerRandomExtra; }
    public int dangerousDiff() { return dangerousDiff; }
    public double pointsPerLevel() { return pointsPerLevel; }
    public boolean randomDistribution() { return randomDistribution; }
    public int guaranteedLevels() { return guaranteedLevels; }
    public List<MobStat> stats() { return stats; }
}
