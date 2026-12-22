package com.mmorpgcore.config;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.nio.file.StandardCopyOption;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

/** 負責 config/mmorpg/ 資料夾：第一次啟動時產生 setting.toml 與 mob_setting.toml，之後讀取並補齊缺少的項目。 */
public final class ConfigManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String DIR_NAME = "mmorpg";

    /** 平衡數值的版本；提高後，舊設定檔會自動備份並換成新數值。 */
    public static final int BALANCE_VERSION = 5;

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
        if (mob) replace(file, "general", "max_level", 60, "0"); // 2.0：怪物上限改成跟著玩家
        else upgradeClasses(file);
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
