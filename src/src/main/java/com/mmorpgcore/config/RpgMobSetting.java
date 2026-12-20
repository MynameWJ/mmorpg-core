package com.mmorpgcore.config;

import com.mmorpgcore.compat.MaidCompat;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgTags;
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

    public enum Tier { NORMAL, ELITE, BOSS }

    /** 分級數值：strength = 強度比例；growth = 隨等級成長的速度；maxHit = 單次傷害上限 (玩家最大血量的比例)。 */
    public record TierDef(double strength, double healthGrowth, double damageGrowth, double damageCurve,
                          double maxHit, double xp) {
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
    private double noPlayerDistPerLevel = 150.0;
    private int noPlayerRandomExtra = 4;
    private int dangerousDiff = 5;

    private double pointsPerLevel = 10.0;
    private boolean randomDistribution;
    private int guaranteedLevels = 10;
    private final List<MobStat> stats = new ArrayList<>();
    private final Map<String, Boolean> enabledMobs = new HashMap<>();

    private double playerStrength = 0.8;
    private double suppression = 0.015;
    private double suppressionMax = 0.9;
    private final Map<Tier, TierDef> tiers = new EnumMap<>(Tier.class);
    private final Map<String, Tier> tierOf = new HashMap<>();

    private RpgMobSetting() {}

    public static RpgMobSetting parse(ConfigFile f) {
        RpgMobSetting s = new RpgMobSetting();
        s.enabled = f.getBool("general", "enabled", true);
        s.minLevel = Math.max(1, f.getInt("general", "min_level", 1));
        s.maxLevel = Math.max(s.minLevel, f.getInt("general", "max_level", 60));
        s.showName = f.getBool("general", "show_level_name", true);
        s.nonHostileGivesXp = f.getBool("general", "non_hostile_gives_xp", false);

        s.scanRadius = Math.max(1.0, f.getDouble("spawn", "player_scan_radius", 64.0));
        s.offsetMin = f.getInt("spawn", "offset_min", -2);
        s.offsetMax = Math.max(s.offsetMin, f.getInt("spawn", "offset_max", 2));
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
        s.suppression = Math.max(0.0, f.getDouble("difficulty", "suppression_per_level", 0.015));
        s.suppressionMax = Math.max(0.0, Math.min(0.99, f.getDouble("difficulty", "suppression_max_reduction", 0.9)));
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
                    Math.max(0.0, f.getDouble(sec, "xp", 1.0))));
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
        if (MaidCompat.isMaid(type)) return false; // 女僕有自己的等級系統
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

    public double suppressionMax() { return suppressionMax; }

    public boolean enabled() { return enabled; }
    public int minLevel() { return minLevel; }
    public int maxLevel() { return maxLevel; }
    public boolean showName() { return showName; }
    public boolean nonHostileGivesXp() { return nonHostileGivesXp; }
    public double scanRadius() { return scanRadius; }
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
