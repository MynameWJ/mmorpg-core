package com.mmorpgcore.config;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import net.neoforged.fml.loading.FMLPaths;
import org.slf4j.Logger;

/** 負責 config/mmorpg/ 資料夾：第一次啟動時產生 setting.toml 與 mob_setting.toml，之後讀取並補齊缺少的項目。 */
public final class ConfigManager {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String DIR_NAME = "mmorpg";

    private static volatile RpgMobSetting mob;
    private static volatile String settingText = "";

    private ConfigManager() {}

    public static Path dir() {
        return FMLPaths.CONFIGDIR.get().resolve(DIR_NAME);
    }

    /** 產生 / 補齊 / 讀取兩份設定檔。可重複呼叫 (世界啟動、/mmorpg reload)。 */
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
        ConfigFile existing = ConfigFile.readFile(path);
        if (!Files.exists(path) || !template.covers(existing)) {
            Files.writeString(path, template.render(existing), StandardCharsets.UTF_8);
            LOGGER.info("[MMORPG Core] 已產生 / 更新設定檔: {}", path);
            existing = ConfigFile.readFile(path);
        }
        ConfigFile merged = template.defaults();
        merged.overlay(existing);
        merged.remove(RpgSetting.RUNTIME);
        RpgSetting parsed = RpgSetting.parse(merged);
        RpgSetting.set(parsed);
        LOGGER.info("[MMORPG Core] 職業模式：{}", parsed.magicMode() ? "法師 + 智力" : "弓箭手 + 靈巧");
        merged.put(RpgSetting.RUNTIME, "magic_mode", String.valueOf(parsed.magicMode())); // 讓客戶端與伺服器一致
        settingText = merged.serialize();
    }

    private static void loadMob() throws IOException {
        Path path = dir().resolve("mob_setting.toml");
        ConfigTemplate template = MobSettingTemplate.build();
        ConfigFile existing = ConfigFile.readFile(path);
        if (!Files.exists(path) || !template.covers(existing)) {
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
