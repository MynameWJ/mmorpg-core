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
    public static final List<String> RACES = List.of(HUMAN, ELF, DWARF, DEMON);

    // 職業代碼
    public static final String WARRIOR = "WARRIOR";
    public static final String MAGE = "MAGE";
    public static final String ARCHER = "ARCHER";
    public static final String CHEF = "CHEF";
    public static final String MINER = "MINER";
    public static final String FARMER = "FARMER";
    /** 所有職業代碼。法師與弓箭手只會開放其中一個，實際可選的清單請用 RpgSetting.activeClasses()。 */
    public static final List<String> CLASSES = List.of(WARRIOR, MAGE, ARCHER, CHEF, MINER, FARMER);

    // 二選一的屬性：有魔法模組 = 智力，沒有 = 靈巧
    public static final String INT = "INT";
    public static final String DEX = "DEX";

    // 熟練度代碼 (順序與 setting.toml 的預設值順序一致)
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

    public static boolean isValidRace(String s) { return RACES.contains(s); }
    public static boolean isValidClass(String s) { return CLASSES.contains(s); }
}
