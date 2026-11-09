package com.mmorpgcore.config;

import com.mmorpgcore.util.RpgTags;
import java.util.ArrayList;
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

        for (Map.Entry<String, String> e : f.section("mob_enabled").entrySet()) {
            String v = e.getValue().trim().toLowerCase(Locale.ROOT);
            if (v.equals("true") || v.equals("false")) s.enabledMobs.put(e.getKey(), Boolean.parseBoolean(v));
        }
        return s;
    }

    /** 這種生物是否啟用等級。清單裡沒有的生物 (之後才裝的模組) 使用預設規則。 */
    public boolean isMobEnabled(EntityType<?> type) {
        Boolean b = enabledMobs.get(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString());
        return b != null ? b : defaultEnabled(type);
    }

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
