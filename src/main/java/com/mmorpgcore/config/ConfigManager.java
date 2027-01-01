package com.mmorpgcore.config;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.nio.file.StandardCopyOption;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

/** 負責 config/mmorpg/ 資料夾：第一次啟動時產生 setting.toml 與 mob_setting.toml，之後讀取並補齊缺少的項目。 */
public final class ConfigManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String DIR_NAME = "mmorpg";

    /** 平衡數值的版本；提高後，舊設定檔會自動備份並換成新數值。 */
    public static final int BALANCE_VERSION = 12;

    private static volatile RpgMobSetting mob;
    private static volatile String settingText = "";

    private ConfigManager() {}

    public static Path dir() {
        return FMLPaths.CONFIGDIR.get().resolve(DIR_NAME);
    }

    /** 產生 / 補齊 / 讀取兩份設定檔。可重複呼叫 (世界啟動、/rpg reload)。 */
    public static synchronized void loadAll() {
        try {
            Files.createDirectories(dir());
            loadSetting();
        } catch (Exception e) {
            LOGGER.error("[MMORPG Core] 讀取 setting.toml 失敗，使用預設值", e);
        }
        try {
            loadMob();
        } catch (Exception e) {
            LOGGER.error("[MMORPG Core] 讀取 mob_setting.toml 失敗，使用預設值", e);
        }
    }

    private static void loadSetting() throws IOException {
        Path path = dir().resolve("setting.toml");
        ConfigTemplate template = SettingTemplate.build();
        ConfigFile file = ConfigFile.readFile(path);
        boolean old = outdated(file); // 升級過一定要寫回，不然下次開機又升級一次
        ConfigFile existing = upgrade(path, file, "class_mode");
        if (!Files.exists(path) || old || !template.covers(existing)) {
            for (String key : new String[]{"reference_dps", "quality_min", "quality_max"}) existing.remove("gun", key); // 1.5.0 起改用各類型的標準與軟上下限
            Files.writeString(path, template.render(existing), StandardCharsets.UTF_8);
            LOGGER.info("[MMORPG Core] 已產生 / 更新設定檔: {}", path);
            existing = ConfigFile.readFile(path);
        }
        ConfigFile merged = template.defaults();
        merged.overlay(existing);
        merged.remove(RpgSetting.RUNTIME);
        RpgSetting parsed = RpgSetting.parse(merged);
        RpgSetting.set(parsed);
        LOGGER.info("[MMORPG Core] 職業模式：{}", parsed.modeName());
        merged.put(RpgSetting.RUNTIME, "magic_mode", String.valueOf(parsed.magicMode())); // 讓客戶端與伺服器一致
        merged.put(RpgSetting.RUNTIME, "gun_mode", String.valueOf(parsed.gunMode()));
        settingText = merged.serialize();
    }

    private static boolean outdated(ConfigFile file) { return file.getInt("general", "balance_version", 1) < BALANCE_VERSION; }

    /** 舊版平衡的設定檔：先備份，再只留下與平衡無關的選項 ([general] 的 keep 與 [mob_enabled])。 */
    private static ConfigFile upgrade(Path path, ConfigFile old, String... keep) throws IOException {
        int version = old.getInt("general", "balance_version", 1);
        if (!Files.exists(path) || version >= BALANCE_VERSION) return old;
        if (version >= 2) return upgradeKeeping(path, old, version);
        Path backup = path.resolveSibling(path.getFileName().toString().replace(".toml", ".backup-v" + version + ".toml"));
        if (!Files.exists(backup)) Files.copy(path, backup);
        LOGGER.warn("[MMORPG Core] {} 已升級為新的平衡數值，舊檔備份在 {}", path.getFileName(), backup);

        ConfigFile kept = new ConfigFile();
        for (String key : keep) {
            if (old.has("general", key)) kept.put("general", key, old.getRaw("general", key));
        }
        old.section("mob_enabled").forEach((k, v) -> kept.put("mob_enabled", k, v));
        return kept; // 缺少的項目 (包含版本) 由呼叫端用範本補齊並寫回
    }

    /** 1.5.1 之後：只更新沒被改過的平衡數值，其他設定 (等級方式、合成表、分級…) 全部保留。 */
    private static ConfigFile upgradeKeeping(Path path, ConfigFile file, int version) throws IOException {
        Path backup = path.resolveSibling(path.getFileName().toString().replace(".toml", ".backup-v" + version + ".toml"));
        if (!Files.exists(backup)) Files.copy(path, backup);
        LOGGER.warn("[MMORPG Core] {} 已升級，舊檔備份在 {}", path.getFileName(), backup);
        file.put("general", "balance_version", String.valueOf(BALANCE_VERSION));
        boolean mob = path.getFileName().toString().startsWith("mob_");
        if (mob) {
            replace(file, "general", "max_level", 60, "0"); // 2.0：怪物上限改成跟著玩家
            replace(file, "difficulty", "suppression_per_level", 0.015, "0.0165"); // 2.0.6：沒改過才換
        }
        else {
            for (String sec : List.copyOf(file.sections())) // 2.0.7：20 級後升級需求提高，沒改過才換
                if (file.getString(sec, "xp_formula", "").trim().equals("100 + level * 50 + level ^ 2 * 2")) file.remove(sec, "xp_formula");
            if (version < 5) upgradeClasses(file);
            if (version < 6) upgradeRaces(file);
            upgradeGuardian(file);
            upgradeChef(file);
            upgradeEarly(file);
            replace(file, "gear", "late_boost_free", 1.5, "1.25"); // 2.0.12：沒改過才換
            file.remove("gear", "late_boost_boss_only"); // 2.0.14：改成一般怪自己的倍數 late_boost_free_mob
        }
        if (version >= 4) return file;
        if (mob) replace(file, "difficulty", "standard_health_per_level", 0.375, "0.475");
        else if (file.getStringList("level_bonus", "effects", List.of()).equals(List.of("minecraft:generic.max_health, 0.15, ADD_VALUE, 30"))) {
            file.remove("level_bonus", "effects"); // 沒改過就換成新的預設
        }
        if (mob && version == 2) {
            replace(file, "difficulty", "min_hits", 3, "5");
            replace(file, "tier.NORMAL", "max_hit", 0.7, "0.6");
            replace(file, "tier.ELITE", "max_hit", 0.8, "0.35");
            replace(file, "tier.NORMAL", "vanilla_damage_growth", 1.58, "0.42");
            replace(file, "tier.NORMAL", "vanilla_damage_curve", 0.95, "0.4");
            replace(file, "tier.NORMAL", "damage_growth", 1.0, "0.45");
            replace(file, "tier.ELITE", "vanilla_damage_growth", 0.13, "0.04");
            replace(file, "tier.ELITE", "damage_growth", 0.15, "0.05");
            replace(file, "tier.BOSS", "vanilla_damage_growth", 0.1, "0.03");
            replace(file, "tier.BOSS", "damage_growth", 0.11, "0.04");
            replace(file, "tier.BOSS", "max_hit", 0.9, "0.5");
        }
        return file;
    }

    /** 2.0：職業拆成主職與副職，舊的職業區段全部換新，其他設定保留。 */
    private static void upgradeClasses(ConfigFile file) {
        for (String sec : List.copyOf(file.sections())) if (sec.startsWith("class.")) file.remove(sec);
        for (String old : List.of("CHEF", "MINER", "FARMER")) file.remove("advanced.class." + old);
        for (String old : List.of("exp_craft_life", "bonus_per_level_craft_life")) file.remove("proficiency", old);
        List<String> ids = file.getStringList("stat_points", "stat_ids", List.of());
        if (ids.equals(List.of("STR", "INT", "AGI", "VIT"))) file.remove("stat_points", "stat_ids"); // 沒改過就用新的順序
    }

    /** 2.0.1：種族改版、守護者扛更多。只換掉沒改過的項目。 */
    private static void upgradeRaces(ConfigFile file) {
        Map<String, List<String>> old = Map.of(
                "race.HUMAN", List.of("mmorpgcore:xp_bonus, 0.10", "minecraft:generic.max_health, 2.0, ADD_VALUE", "mmorpgcore:melee_damage, 0.05", "mmorpgcore:ranged_damage, 0.05", "mmorpgcore:magic_damage, 0.05"),
                "race.ELF", List.of("minecraft:generic.movement_speed, 0.10, ADD_MULTIPLIED_BASE", "minecraft:generic.max_health, -2.0, ADD_VALUE", "irons_spellbooks:mana_regen, 0.20, ADD_MULTIPLIED_BASE",
                        "ars_nouveau:ars_nouveau.perk.mana_regen, 0.20, ADD_MULTIPLIED_BASE", "mmorpgcore:ranged_damage, 0.10", "mmorpgcore:magic_damage, 0.10"),
                "race.DWARF", List.of("minecraft:player.block_break_speed, 0.25, ADD_MULTIPLIED_BASE", "minecraft:generic.armor, 2.0, ADD_VALUE", "minecraft:generic.knockback_resistance, 0.3, ADD_VALUE",
                        "minecraft:generic.movement_speed, -0.05, ADD_MULTIPLIED_BASE"),
                "race.DEMON", List.of("apothic_attributes:life_steal, 0.02, ADD_VALUE", "mmorpgcore:life_steal, 0.02", "mmorpgcore:night_damage, 0.12"));
        old.forEach((sec, effects) -> { if (file.getStringList(sec, "effects", List.of()).equals(effects)) file.remove(sec, "effects"); });
        if (file.getStringList("class.GUARDIAN", "lv_30", List.of()).equals(List.of("mmorpgcore:guard_share, 0.20"))) file.remove("class.GUARDIAN", "lv_30");
        if (file.getStringList("class.GUARDIAN", "lv_60", List.of()).equals(List.of("mmorpgcore:guard_share, 0.30"))) file.remove("class.GUARDIAN", "lv_60");
        replace(file, "ability", "guard_hit_cap", 0.1, "0.2");
        replace(file, "ability", "guard_second_cap", 0.2, "0.4");
    }

    /** 2.0.2：守護者 1 級就能幫扛，距離跟著等級變大；法師高等小降、神槍手高等小升。只換掉沒改過的等級。 */
    private static void upgradeGuardian(ConfigFile file) {
        Map<String, List<String>> old = Map.of("lv_1", List.of("mmorpgcore:final_reduction, 0.12"), "lv_15", List.of("mmorpgcore:shield_reflect, 0.20"), "lv_30", List.of("mmorpgcore:guard_share, 0.25"), "lv_60", List.of("mmorpgcore:guard_share, 0.40"));
        old.forEach((key, effects) -> { if (file.getStringList("class.GUARDIAN", key, List.of()).equals(effects)) file.remove("class.GUARDIAN", key); });
        for (String[] o : new String[][] {{"WARRIOR", "lv_1", "mmorpgcore:class_melee, 0.10"}, {"WARRIOR", "lv_15", "minecraft:generic.armor, 2.0, ADD_VALUE"}, {"WARRIOR", "lv_30", "mmorpgcore:combo, 0.10"}, {"WARRIOR", "lv_45", "mmorpgcore:kill_heal, 0.05"},
                {"WARRIOR", "lv_60", "mmorpgcore:combo, 0.15"}, {"ASSASSIN", "lv_1", "mmorpgcore:sneak_attack, 0.25"}, {"ASSASSIN", "lv_30", "mmorpgcore:sneak_reset, 3"}}) {
            if (file.getStringList("class." + o[0], o[1], List.of()).equals(List.of(o[2]))) file.remove("class." + o[0], o[1]);
        }
        if (file.getStringList("class.GUARDIAN", "lv_45", List.of()).equals(List.of("minecraft:generic.max_health, 4.0, ADD_VALUE", "mmorpgcore:final_reduction, 0.20"))) file.remove("class.GUARDIAN", "lv_45");
        for (String[] o : new String[][] {{"MAGE", "lv_60", "class_magic, 0.20"}, {"MAGE", "lv_100", "class_magic, 0.25"}, {"GUNNER", "lv_60", "class_gun, 0.35"}, {"GUNNER", "lv_100", "class_gun, 0.40"}}) {
            if (file.getStringList("class." + o[0], o[1], List.of()).equals(List.of("mmorpgcore:" + o[2]))) file.remove("class." + o[0], o[1]);
        }
    }

    /** 2.0.3：廚師的回血與血量上限大幅降低，只換沒改過的等級。 */
    private static void upgradeChef(ConfigFile file) {
        Map<String, List<String>> old = Map.of("lv_10", List.of("mmorpgcore:dish_heal, 0.15"), "lv_20", List.of("mmorpgcore:dish_health, 0.10", "mmorpgcore:dish_minutes, 3"),
                "lv_40", List.of("mmorpgcore:dish_heal, 0.20", "mmorpgcore:dish_minutes, 6"), "lv_50", List.of("mmorpgcore:dish_heal, 0.25", "mmorpgcore:dish_health, 0.15", "mmorpgcore:dish_save, 0.30"));
        // 守護者、牧師的整體傷害各再少 5%，只換沒改過的
        for (String[] o : new String[][] {{"GUARDIAN", "-0.15", "-0.20"}, {"PRIEST", "-0.20", "-0.25"}}) {
            String raw = file.getRaw("class." + o[0], "effects"), was = "\"mmorpgcore:damage_dealt, " + o[1] + "\"";
            if (raw != null && raw.contains(was)) file.put("class." + o[0], "effects", raw.replace(was, "\"mmorpgcore:damage_dealt, " + o[2] + "\""));
        }
        old.forEach((key, effects) -> { if (file.getStringList("job.CHEF", key, List.of()).equals(effects)) file.remove("job.CHEF", key); });
    }

    /** 2.0.6：刺客前期減傷、法師前期回魔。只換沒改過的等級。 */
    private static void upgradeEarly(ConfigFile file) {
        for (String[] o : new String[][] {{"ASSASSIN", "lv_1", "mmorpgcore:sneak_attack, 0.25; mmorpgcore:class_melee, 0.20; mmorpgcore:heavy_guard, 0.30"},
                {"ASSASSIN", "lv_15", "minecraft:generic.movement_speed, 0.05, ADD_MULTIPLIED_BASE"}, {"ASSASSIN", "lv_30", "mmorpgcore:sneak_reset, 3; mmorpgcore:class_melee, 0.30"},
                {"MAGE", "lv_1", "mmorpgcore:class_magic, 0.10"},
                {"MAGE", "lv_15", "irons_spellbooks:max_mana, 50.0, ADD_VALUE; ars_nouveau:ars_nouveau.perk.max_mana, 50.0, ADD_VALUE"}}) {
            if (file.getStringList("class." + o[0], o[1], List.of()).equals(List.of(o[2].split("; ")))) file.remove("class." + o[0], o[1]);
        }
    }

    private static void replace(ConfigFile file, String section, String key, double from, String to) {
        if (file.has(section, key) && Math.abs(file.getDouble(section, key, from) - from) < 1.0E-9) file.put(section, key, to);
    }

    // ------------------------------------------------------------------ 遊戲內指令編輯
    private static Path path(boolean mobFile) {
        return dir().resolve(mobFile ? "mob_setting.toml" : "setting.toml");
    }

    public static ConfigTemplate template(boolean mobFile) {
        return mobFile ? MobSettingTemplate.build() : SettingTemplate.build();
    }

    /** 目前檔案的內容 (預設值 + 使用者修改)。 */
    public static ConfigFile view(boolean mobFile) {
        ConfigFile merged = template(mobFile).defaults();
        merged.overlay(ConfigFile.readFile(path(mobFile)));
        return merged;
    }

    /**
     * 修改一項設定並存檔 (保留註解)。input = null 代表還原預設值。回傳存入的內容。
     * 格式不對會丟出 IllegalArgumentException，檔案不會被更動。呼叫端負責重新載入。
     */
    public static synchronized String edit(boolean mobFile, String section, String key, String input) throws IOException {
        ConfigTemplate template = template(mobFile);
        String current = view(mobFile).getRaw(section, key);
        if (current == null) throw new IllegalArgumentException("找不到設定 [" + section + "] " + key);
        if (key.equals("balance_version")) throw new IllegalArgumentException("這一項不能修改");
        String raw;
        if (input == null) {
            raw = template.defaults().getRaw(section, key);
            if (raw == null) throw new IllegalArgumentException("這一項是自訂的，沒有預設值");
        } else {
            raw = ConfigValue.normalize(section, key, current, input);
        }
        Path target = path(mobFile);
        ConfigFile file = ConfigFile.readFile(target);
        file.put(section, key, raw);
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.writeString(tmp, template.render(file), StandardCharsets.UTF_8);
        Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        return raw;
    }

    private static void loadMob() throws IOException {
        Path path = dir().resolve("mob_setting.toml");
        ConfigTemplate template = MobSettingTemplate.build();
        ConfigFile file = ConfigFile.readFile(path);
        boolean old = outdated(file); // 升級過一定要寫回，不然下次開機又升級一次
        ConfigFile existing = upgrade(path, file, "enabled", "show_level_name", "non_hostile_gives_xp");
        if (!Files.exists(path) || old || !template.covers(existing)) {
            Files.writeString(path, template.render(existing), StandardCharsets.UTF_8);
            LOGGER.info("[MMORPG Core] 已產生 / 更新怪物設定檔: {}", path);
            existing = ConfigFile.readFile(path);
        }
        ConfigFile merged = template.defaults();
        merged.overlay(existing);
        mob = RpgMobSetting.parse(merged);
    }

    public static RpgMobSetting mob() {
        RpgMobSetting m = mob;
        if (m == null) {
            loadAll();
            m = mob;
        }
        return m != null ? m : RpgMobSetting.parse(MobSettingTemplate.build().defaults());
    }

    /** 同步給客戶端的 setting 內容 (不含註解)。 */
    public static String settingText() {
        return settingText;
    }

    /** 客戶端收到伺服器的 setting 後套用，讓面板顯示與伺服器一致。 */
    public static void applyServerSetting(String text) {
        ConfigFile merged = SettingTemplate.build().defaults();
        merged.overlay(ConfigFile.parse(text));
        RpgSetting.set(RpgSetting.parse(merged));
    }
}
