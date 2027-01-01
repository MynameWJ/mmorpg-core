package com.mmorpgcore.util;

import com.mmorpgcore.MmorpgCore;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

/** 固定代碼與小工具。所有數值 (等級、經驗、倍率...) 都已移到 config/mmorpg/setting.toml，由 RpgSetting 提供。 */
public final class RpgRules {
    private RpgRules() {}

    public static final String NONE = "NONE";

    // 種族代碼
    public static final String HUMAN = "HUMAN";
    public static final String ELF = "ELF";
    public static final String DWARF = "DWARF";
    public static final String DEMON = "DEMON";
    public static final String ORC = "ORC";
    public static final String ANGEL = "ANGEL";
    public static final List<String> RACES = List.of(HUMAN, ELF, DWARF, DEMON, ORC, ANGEL);

    // 職業代碼
    public static final String WARRIOR = "WARRIOR";
    public static final String MAGE = "MAGE";
    public static final String ARCHER = "ARCHER";
    public static final String GUNNER = "GUNNER";
    public static final String ASSASSIN = "ASSASSIN";
    public static final String GUARDIAN = "GUARDIAN";
    public static final String PRIEST = "PRIEST";
    // 副職代碼
    public static final String CHEF = "CHEF";
    public static final String MINER = "MINER";
    public static final String FARMER = "FARMER";
    public static final String FISHER = "FISHER";
    /** 所有主職。法師、神槍手要裝對應模組才開放，實際可選的清單請用 RpgSetting.activeClasses()。 */
    public static final List<String> CLASSES = List.of(WARRIOR, ASSASSIN, GUARDIAN, ARCHER, MAGE, GUNNER, PRIEST);
    /** 所有副職：四個都能練，選一個專精。 */
    public static final List<String> JOBS = List.of(CHEF, MINER, FARMER, FISHER);

    // 智力要裝魔法模組才有；靈巧永遠開放
    public static final String INT = "INT";
    public static final String DEX = "DEX";

    // 熟練度代碼 (順序與 setting.toml 的預設值順序一致)。生活熟練度 2.0 起改成副職等級，只留給舊存檔轉換
    public static final String MELEE = "MELEE";
    public static final String RANGED = "RANGED";
    public static final String MAGIC = "MAGIC";
    public static final String CRAFT_LIFE = "CRAFT_LIFE";
    public static final List<String> PROFS = List.of(MELEE, RANGED, MAGIC, CRAFT_LIFE);

    public enum XpSource { COMBAT, FOOD, MINING, FARMING }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MmorpgCore.MODID, path);
    }

    public static ResourceLocation rl(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }

    public static String profDisplayName(String key) {
        return switch (key) {
            case MELEE -> "近戰";
            case RANGED -> "遠程";
            case MAGIC -> "魔法";
            case CRAFT_LIFE -> "生活";
            default -> key;
        };
    }

    /** 主職的代表色，和 client.Theme.accent 相同；伺服器也用得到，所以放這裡。 */
    public static int classColor(String id) {
        return switch (id) {
            case WARRIOR -> 0xF07A6A;
            case ASSASSIN -> 0xC08CFF;
            case GUARDIAN -> 0xF0C050;
            case ARCHER -> 0x86D86E;
            case MAGE -> 0x9A90FF;
            case GUNNER -> 0x62C8E8;
            case PRIEST -> 0xFFE9A8;
            default -> 0xFFFFFF;
        };
    }

    public static boolean isValidRace(String s) { return RACES.contains(s); }
    public static boolean isValidClass(String s) { return CLASSES.contains(s); }
    public static boolean isValidJob(String s) { return JOBS.contains(s); }
}
