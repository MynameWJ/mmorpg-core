package com.mmorpgcore.config;

import java.util.List;

/** config/mmorpg/setting.toml 的範本 (含中文說明)。 */
public final class SettingTemplate {
    private SettingTemplate() {}

    public static ConfigTemplate build() {
        ConfigTemplate t = new ConfigTemplate();

        t.comment("============================================================",
                " MMORPG Core 主設定檔 (setting.toml)",
                "============================================================",
                "修改後，重新進入世界即可生效；也可以在遊戲內輸入 /rpg reload。",
                "遇到格式錯誤時，模組會自動改用預設值並在 latest.log 顯示警告，不會崩潰。",
                "",
                "【格式】 key = 值　　文字請用雙引號　　布林值只能是 true / false",
                "",
                "【公式】可用 + - * / % ^ 與括號 ( )",
                "  函式：min(a,b) max(a,b) sqrt(x) pow(a,b) floor(x) ceil(x) round(x) abs(x) log(x) log10(x) exp(x) clamp(x,下限,上限)",
                "  每個公式可用的變數會寫在該設定的說明裡。",
                "",
                "【屬性效果】格式： \"屬性ID, 每點數值, 運算方式, 最大總量\"　(運算方式與最大總量可省略)",
                "  運算方式 ADD_VALUE            = 直接加數值 (預設)",
                "  運算方式 ADD_MULTIPLIED_BASE  = 加算「基礎值」的百分比 (0.1 = +10%)",
                "  運算方式 ADD_MULTIPLIED_TOTAL = 最後再乘算 (0.1 = x1.1)",
                "  最大總量：這一條效果累積的上限 (例如閃避率最多 0.4)",
                "  屬性ID 可填任何模組的屬性 (例如 irons_spellbooks:max_mana)，沒安裝的模組會自動忽略。",
                "  常用原版屬性：minecraft:generic.max_health / attack_damage / attack_speed / armor /",
                "                armor_toughness / movement_speed / knockback_resistance / luck、minecraft:player.block_break_speed",
                "",
                "【特殊效果】屬性ID 以 mmorpgcore: 開頭，數值 0.03 代表 +3%：",
                "  mmorpgcore:melee_damage   近戰傷害加成",
                "  mmorpgcore:ranged_damage  遠程傷害加成 (弓、弩、槍)",
                "  mmorpgcore:gun_damage     槍械傷害加成",
                "  mmorpgcore:ammo_return    子彈命中時，回收一發彈藥的機率",
                "  mmorpgcore:magic_damage   魔法傷害加成",
                "  mmorpgcore:class_melee / class_ranged / class_magic / class_gun   最後再乘的傷害加成 (主職用)",
                "  其他主職、副職能力 (combo、guard_share、party_heal…) 看下方職業的設定與面板說明",
                "  mmorpgcore:night_damage   夜間 / 地底時的傷害加成",
                "  mmorpgcore:life_steal     生命偷取 (造成傷害的比例)",
                "  mmorpgcore:xp_bonus       全經驗獲取加成",
                "  mmorpgcore:draw_speed     弓與弩的拉弓速度加成",
                "  mmorpgcore:double_harvest 破壞成熟作物時，掉落物加倍的機率",
                "  mmorpgcore:food_heal      吃完食物額外回復的生命 (直接填生命值，2 = 一顆心)",
                "",
                "【沒裝 Apothic Attributes 也能用】暴擊率、暴擊傷害、閃避率會改由本模組自己計算。",
                "");

        // ------------------------------------------------------------ 法師 / 弓箭手 / 神槍手
        t.section("general").blank();
        t.comment("平衡版本，請勿修改。版本較舊的檔案會先備份成 setting.backup-v*.toml，再換成新的平衡數值。");
        t.entry("balance_version", String.valueOf(ConfigManager.BALANCE_VERSION)).blank();
        t.comment("法師與「智力」只在有裝魔法模組時開放，神槍手只在有裝 TaC Zero 時開放，其他主職一律開放。",
                "  auto        = 自動偵測 (預設)",
                "  archer      = 法師、神槍手都不開放　　mage = 只開放法師",
                "  gunner      = 只開放神槍手　　　　　mage_gunner = 兩個都開放",
                "關掉某個主職後，該主職的玩家可以免費重選，智力點數會退還。");
        t.str("class_mode", "auto").blank();

        // ------------------------------------------------------------ 等級
        t.section("leveling").blank();
        t.comment("玩家等級上限 (1 ~ 1000)，女僕也共用。怪物的上限在 mob_setting.toml 的 [general] max_level。",
                "調低時，已經超過的玩家保留原本等級，只是不再獲得經驗。",
                "進階設定裡可以讓各職業有不同的上限，但不會超過這個值。");
        t.entry("max_level", "60").blank();
        t.comment("單次升等上限：一次獲得經驗 (打倒一隻怪、吃一次料理…) 最多升幾級，避免打高等怪一口氣衝等。",
                "達到上限時，多出來的經驗不保留。女僕也適用；管理員指令不受限制。0 = 不限制");
        t.entry("max_levels_per_gain", "2").blank();
        t.comment("升級所需經驗公式：目前等級為 level 時，升到下一級需要多少經驗。",
                "可用變數：level (目前等級)、max_level (最高等級)",
                "預設 = (100 + level*50 + level^2*2) x (20 級以後每級多 3%)  (Lv1→2 需 152，Lv59→60 約 21,800)",
                "平衡範例 (想改就整行替換)：",
                "  平緩成長 (舊預設) : \"100 + level * 50 + level ^ 2 * 2\"",
                "  指數成長 (後期很肝) : \"120 * 1.09 ^ level\"",
                "  接近線性 (輕鬆)    : \"200 * level\"",
                "  前期快、後期緩衝   : \"80 * level ^ 1.6 + 100\"",
                "  每 10 級一個門檻   : \"100 + level * 50 + floor(level / 10) * 400\"");
        t.str("xp_formula", "(100 + level * 50 + level ^ 2 * 2) * (1 + max(0, level - 20) * 0.03)").blank();

        // ------------------------------------------------------------ 屬性點
        t.section("stat_points").blank();
        t.comment("每升一級獲得多少屬性點。可填數字，也可填公式。",
                "可用變數：level (剛升到的等級)、max_level",
                "範例：\"3\"　或　\"3 + floor(level / 20)\" (每 20 級多 1 點)");
        t.str("points_per_level", "3").blank();
        t.comment("屬性清單。每個屬性都需要有一個對應的 [stat.名稱] 區段 (下方)。",
                "想新增屬性 (例如 LUK)：在這裡加上 \"LUK\"，再自己複製一個 [stat.LUK] 區段即可。",
                "名稱請用英文大寫、數字、底線，不要加空格。");
        t.inlineList("stat_ids", "STR", "DEX", "INT", "AGI", "VIT").blank();
        t.comment("單一屬性超過幾點後，「傷害加成」打折 (其他效果照算)，讓分開點也划算 / 超過的部分算幾成");
        t.entry("damage_soft", "100");
        t.entry("damage_soft_rate", "0.5").blank();

        t.comment("每升一級自動獲得的基礎能力，不用花屬性點 (1 級 = 0)。格式與下方屬性相同：\"屬性ID, 每級數值, 運算方式, 最大總量\"",
                "預設每級 +0.25 最大生命、+0.02 護甲，60 級約 +15 血、+1.2 護甲，等級上限調高時會繼續加。",
                "改最大生命時，mob_setting.toml 的 standard_health_per_level 要跟著加一樣多，怪物的單下上限才會同步。",
                "最大生命的上限已由本模組解除；Minecraft 本身限制護甲 30，超過的部分沒有作用");
        t.section("level_bonus");
        t.list("effects", "minecraft:generic.max_health, 0.25, ADD_VALUE", "minecraft:generic.armor, 0.02, ADD_VALUE, 10").blank();

        stat(t, "STR", "力量",
                "mmorpgcore:melee_damage, 0.016",
                "apothic_attributes:crit_damage, 0.003, ADD_VALUE");
        stat(t, "INT", "智力",
                "mmorpgcore:magic_damage, 0.016",
                "irons_spellbooks:max_mana, 5.0, ADD_VALUE",
                "irons_spellbooks:mana_regen, 0.005, ADD_VALUE",
                "irons_spellbooks:spell_power, 0.002, ADD_VALUE",
                "ars_nouveau:ars_nouveau.perk.max_mana, 5.0, ADD_VALUE",
                "ars_nouveau:ars_nouveau.perk.mana_regen, 0.05, ADD_VALUE");
        stat(t, "DEX", "靈巧",
                "mmorpgcore:ranged_damage, 0.016",
                "mmorpgcore:draw_speed, 0.0025, ADD_VALUE, 0.20");
        stat(t, "AGI", "敏捷",
                "minecraft:generic.attack_speed, 0.006, ADD_VALUE, 0.80",
                "minecraft:generic.movement_speed, 0.0005, ADD_VALUE, 0.02",
                "apothic_attributes:crit_chance, 0.0025, ADD_VALUE, 0.30",
                "apothic_attributes:dodge_chance, 0.0015, ADD_VALUE, 0.20");
        stat(t, "VIT", "體質",
                "minecraft:generic.max_health, 0.5, ADD_VALUE",
                "minecraft:generic.armor, 0.05, ADD_VALUE, 5",
                "minecraft:generic.armor_toughness, 0.02, ADD_VALUE, 3");

        // ------------------------------------------------------------ 種族
        t.comment("============================================================",
                " 種族 (race)：選定後常駐生效。種族代碼固定為 HUMAN / ELF / DWARF / DEMON / ORC / ANGEL",
                " display_name = 顯示名稱；effects = 效果清單 (格式同上，數值不乘點數)",
                "============================================================",
                "");
        race(t, "HUMAN", "人類",
                "mmorpgcore:xp_bonus, 0.10",
                "minecraft:generic.max_health, 2.0, ADD_VALUE",
                "mmorpgcore:damage_dealt, 0.03");
        race(t, "ELF", "精靈",
                "minecraft:generic.movement_speed, 0.05, ADD_MULTIPLIED_BASE",
                "minecraft:generic.max_health, -2.0, ADD_VALUE",
                "irons_spellbooks:mana_regen, 0.20, ADD_MULTIPLIED_BASE",
                "ars_nouveau:ars_nouveau.perk.mana_regen, 0.20, ADD_MULTIPLIED_BASE",
                "mmorpgcore:class_ranged, 0.05",
                "mmorpgcore:class_gun, 0.05",
                "mmorpgcore:class_magic, 0.05");
        race(t, "DWARF", "矮人",
                "minecraft:player.block_break_speed, 0.25, ADD_MULTIPLIED_BASE",
                "mmorpgcore:final_reduction, 0.04",
                "minecraft:generic.knockback_resistance, 0.3, ADD_VALUE",
                "minecraft:generic.movement_speed, -0.05, ADD_MULTIPLIED_BASE");
        race(t, "DEMON", "惡魔",
                "mmorpgcore:blood_pact, 0.03",
                "mmorpgcore:blood_rage, 0.08",
                "mmorpgcore:heal_taken, -0.20");
        race(t, "ORC", "獸人",
                "mmorpgcore:hurt_rage, 0.10",
                "minecraft:generic.max_health, 2.0, ADD_VALUE",
                "minecraft:generic.movement_speed, -0.03, ADD_MULTIPLIED_BASE");
        race(t, "ANGEL", "天使",
                "mmorpgcore:heal_aura, 0.10",
                "mmorpgcore:fall_reduction, 0.50",
                "minecraft:generic.max_health, -2.0, ADD_VALUE");
        t.comment("種族能力的細節 (血契每秒上限、狂血與蠻怒的秒數) 在下面的 [ability]。", "");

        // ------------------------------------------------------------ 職業
        t.comment("============================================================",
                " 主職 (class)：打怪升級，能力隨等級解鎖。戰士 / 刺客 / 守護者 / 弓箭手 / 牧師永遠開放，",
                "                法師要有鐵魔法或新生魔藝，神槍手要有 TaC Zero。NONE = 尚未選擇",
                " xp_combat   = 打怪經驗倍率",
                " start_stats = 開局送的屬性點 \"屬性, 點數\"，不能拿去改配，換主職時換成新主職的",
                " effects     = 一直都有的效果 (格式與種族相同)",
                " lv_15 = [ ... ] = 角色 15 級解鎖的效果。可以自己加任何等級，例如 lv_90。",
                "                   同一種效果升級時是取代，不是相加：lv_60 寫了 class_magic，就不再算 lv_1 的",
                "============================================================",
                "");
        cls(t, "NONE", "未選擇", 0.5, List.of(), List.of());
        cls(t, "WARRIOR", "戰士", 1.2, List.of("STR, 3", "VIT, 2"), List.of(),
                "1", "mmorpgcore:class_melee, 0.10; mmorpgcore:heavy_guard, 0.40",
                "15", "minecraft:generic.armor, 2.0, ADD_VALUE; mmorpgcore:heavy_guard, 0.70",
                "30", "mmorpgcore:combo, 0.10; mmorpgcore:heavy_guard, 0.72",
                "45", "mmorpgcore:kill_heal, 0.05; mmorpgcore:heavy_guard, 0.74",
                "60", "mmorpgcore:combo, 0.15; mmorpgcore:heavy_guard, 0.76",
                "80", "mmorpgcore:kill_heal, 0.07",
                "100", "mmorpgcore:combo, 0.20");
        cls(t, "ASSASSIN", "刺客", 1.2, List.of("AGI, 3", "STR, 2"), List.of("minecraft:generic.max_health, -4.0, ADD_VALUE"),
                "1", "mmorpgcore:sneak_attack, 0.25; mmorpgcore:class_melee, 0.20; mmorpgcore:heavy_guard, 0.30; mmorpgcore:final_reduction, 0.10",
                "15", "minecraft:generic.movement_speed, 0.05, ADD_MULTIPLIED_BASE; mmorpgcore:final_reduction, 0.08",
                "30", "mmorpgcore:sneak_reset, 3; mmorpgcore:class_melee, 0.30; mmorpgcore:final_reduction, 0",
                "45", "mmorpgcore:sneak_attack, 0.40",
                "60", "mmorpgcore:sneak_crit, 1",
                "80", "minecraft:generic.movement_speed, 0.08, ADD_MULTIPLIED_BASE",
                "100", "mmorpgcore:sneak_attack, 0.45");
        cls(t, "GUARDIAN", "守護者", 1.2, List.of("VIT, 4", "STR, 1"), List.of("mmorpgcore:damage_dealt, -0.20", "mmorpgcore:lone_reduction, 0.10"),
                "1", "mmorpgcore:final_reduction, 0.12; mmorpgcore:guard_share, 0.05; mmorpgcore:guard_range, 8; mmorpgcore:crowd_guard, 0.10",
                "15", "mmorpgcore:shield_reflect, 0.10; mmorpgcore:guard_share, 0.20; mmorpgcore:guard_range, 10; mmorpgcore:crowd_guard, 0.15; mmorpgcore:heavy_guard, 0.20",
                "30", "mmorpgcore:final_reduction, 0.16; mmorpgcore:guard_share, 0.30; mmorpgcore:guard_range, 12; mmorpgcore:heavy_guard, 0.30",
                "45", "minecraft:generic.max_health, 4.0, ADD_VALUE; mmorpgcore:final_reduction, 0.20; mmorpgcore:heavy_guard, 0.45",
                "60", "mmorpgcore:guard_share, 0.40; mmorpgcore:guard_range, 16",
                "80", "minecraft:generic.max_health, 6.0, ADD_VALUE",
                "100", "mmorpgcore:final_reduction, 0.22");
        cls(t, "ARCHER", "弓箭手", 1.2, List.of("DEX, 4", "AGI, 1"), List.of(),
                "1", "mmorpgcore:class_ranged, 0.10",
                "15", "mmorpgcore:draw_speed, 0.10",
                "30", "mmorpgcore:distance_damage, 0.10",
                "45", "mmorpgcore:arrow_save, 0.20",
                "60", "mmorpgcore:distance_damage, 0.15",
                "80", "mmorpgcore:arrow_save, 0.30",
                "100", "mmorpgcore:distance_damage, 0.20");
        cls(t, "MAGE", "法師", 1.2, List.of("INT, 4", "VIT, 1"), List.of(),
                "1", "mmorpgcore:class_magic, 0.10; irons_spellbooks:mana_regen, 0.35, ADD_MULTIPLIED_BASE; ars_nouveau:ars_nouveau.perk.mana_regen, 0.35, ADD_MULTIPLIED_BASE",
                "15", "irons_spellbooks:max_mana, 50.0, ADD_VALUE; ars_nouveau:ars_nouveau.perk.max_mana, 50.0, ADD_VALUE; irons_spellbooks:mana_regen, 0.30, ADD_MULTIPLIED_BASE; ars_nouveau:ars_nouveau.perk.mana_regen, 0.30, ADD_MULTIPLIED_BASE",
                "21", "irons_spellbooks:mana_regen, 0.25, ADD_MULTIPLIED_BASE; ars_nouveau:ars_nouveau.perk.mana_regen, 0.25, ADD_MULTIPLIED_BASE",
                "30", "irons_spellbooks:mana_regen, 0.20, ADD_MULTIPLIED_BASE; ars_nouveau:ars_nouveau.perk.mana_regen, 0.20, ADD_MULTIPLIED_BASE",
                "45", "mmorpgcore:kill_mana, 0.10",
                "60", "mmorpgcore:class_magic, 0.12",
                "80", "irons_spellbooks:max_mana, 100.0, ADD_VALUE; ars_nouveau:ars_nouveau.perk.max_mana, 100.0, ADD_VALUE",
                "100", "mmorpgcore:class_magic, 0.17");
        cls(t, "GUNNER", "神槍手", 1.2, List.of("DEX, 3", "AGI, 2"), List.of(),
                "1", "mmorpgcore:class_gun, 0.15",
                "15", "mmorpgcore:ammo_return, 0.10",
                "30", "mmorpgcore:kill_reload, 0.15",
                "45", "mmorpgcore:ammo_return, 0.20",
                "60", "mmorpgcore:class_gun, 0.40",
                "80", "mmorpgcore:ammo_return, 0.25",
                "100", "mmorpgcore:class_gun, 0.45");
        cls(t, "PRIEST", "牧師", 1.2, List.of("VIT, 3", "AGI, 2"), List.of("mmorpgcore:damage_dealt, -0.25", "mmorpgcore:party_heal_vit, 0.0005, ADD_VALUE, 0.05"),
                "1", "mmorpgcore:party_heal, 0.03; mmorpgcore:party_heal_range, 8",
                "15", "mmorpgcore:spell_heal, 0.40; mmorpgcore:party_heal_plain, 0.02",
                "30", "mmorpgcore:party_heal, 0.05; mmorpgcore:party_heal_range, 12",
                "45", "mmorpgcore:near_death, 0.25",
                "60", "mmorpgcore:heal_targets, 2",
                "80", "mmorpgcore:party_heal_range, 16",
                "100", "mmorpgcore:party_heal, 0.06");

        t.section("ability").blank();
        t.comment("主職與副職能力的細節數值");
        for (RpgSetting.Knob k : RpgSetting.ABILITY) {
            t.comment(k.doc());
            t.entry(k.key(), num(k.value())).blank();
        }

        // ------------------------------------------------------------ 副職
        t.comment("============================================================",
                " 副職 (job)：廚師 / 礦工 / 農夫 / 漁夫，四個都能練，選一個專精。不加傷害",
                " per_level = 每升一級累加的效果；lv_10 = 副職 10 級解鎖 (規則與主職相同)",
                "============================================================",
                "");
        job(t, "CHEF", "廚師", List.of(),
                "10", "mmorpgcore:dish_haste, 1; mmorpgcore:dish_minutes, 3",
                "20", "mmorpgcore:dish_speed, 1",
                "30", "mmorpgcore:serve, 1",
                "40", "mmorpgcore:dish_night, 1; mmorpgcore:dish_minutes, 6",
                "50", "mmorpgcore:dish_haste, 2; mmorpgcore:dish_save, 0.30");
        job(t, "MINER", "礦工", List.of(),
                "10", "minecraft:player.block_break_speed, 0.10, ADD_MULTIPLIED_BASE",
                "20", "mmorpgcore:ore_extra, 0.10",
                "30", "mmorpgcore:ore_sense, 8",
                "40", "mmorpgcore:ore_extra, 0.20",
                "50", "mmorpgcore:ore_sense, 12; minecraft:player.block_break_speed, 0.20, ADD_MULTIPLIED_BASE");
        job(t, "FARMER", "農夫", List.of("mmorpgcore:double_harvest, 0.01"),
                "10", "mmorpgcore:breed_extra, 0.10",
                "20", "mmorpgcore:animal_drops, 0.20",
                "30", "mmorpgcore:bumper_harvest, 0.05",
                "40", "mmorpgcore:breed_extra, 0.25",
                "50", "mmorpgcore:bumper_harvest, 0.10");
        job(t, "FISHER", "漁夫", List.of(),
                "10", "mmorpgcore:fishing_speed, 0.15",
                "20", "mmorpgcore:fish_extra, 0.10",
                "30", "mmorpgcore:fish_treasure, 0.50",
                "40", "mmorpgcore:fish_extra, 0.25",
                "50", "mmorpgcore:fishing_speed, 0.30; mmorpgcore:fish_treasure, 1.0");

        t.section("life").blank();
        t.comment("專精的副職最多幾級 / 其他副職最多幾級。超過的部分會凍結，換回專精就恢復");
        t.entry("focus_max_level", "50");
        t.entry("other_max_level", "20").blank();
        t.comment("副職升到第 level 級需要多少經驗。1 點經驗大約等於花 1 秒，預設練到 50 級約 5 小時");
        t.str("cost_formula", "14 * level").blank();
        for (RpgSetting.Knob k : RpgSetting.LIFE) {
            t.comment(k.doc());
            t.entry(k.key(), num(k.value())).blank();
        }
        t.comment("廚師：吃一道料理的經驗。可用變數 nutrition (飢餓值)、saturation (飽和度)");
        t.str("dish_formula", "(nutrition + saturation) * 3").blank();
        t.comment("廚師做的料理會蓋上標記，任何人吃了都有藥水效果。chef_mods = 哪些模組的料理算 (模組 ID 開頭，kaleidoscope 包含森羅物語和它的附加模組)",
                "chef_cookware = 右鍵就直接拿到料理的鍋具 (方塊 ID，不含模組名)。有介面的鍋子和工作台會自動判斷");
        t.entry("chef_mods", "[ \"kaleidoscope\", \"farmersdelight\" ]");
        t.entry("chef_cookware", "[ \"pot\", \"stockpot\", \"steamer\", \"shawarma_spit\", \"teapot\", \"grill\", \"skillet\" ]").blank();
        t.comment("料理 = 能吃、是配方做出來的、而且材料裡也有食物，會自動判斷。判斷不到或不想算的，在這裡加物品 ID");
        t.entry("extra_dishes", "[]");
        t.entry("exclude_dishes", "[]").blank();

        // ------------------------------------------------------------ 經驗來源
        t.comment("============================================================",
                " 經驗來源 (xp_sources)：這些是「基礎經驗」，之後還會乘上主職倍率、種族加成、加倍券",
                "============================================================");
        t.section("party").blank();
        t.comment("組隊：/rpg party invite <玩家>，或按 O 開啟面板的「隊伍」分頁。false = 關閉組隊 (多人打怪仍會依傷害分經驗)");
        t.entry("enabled", "true").blank();
        t.comment("一隊最多幾人");
        t.entry("max_size", "5").blank();
        t.comment("附近每多一位隊友，這隻怪的總經驗增加多少 (0.2 = 20%)");
        t.entry("bonus_per_member", "0.2").blank();
        t.comment("沒動手的隊友要離怪物多少格內、而且在同一個維度才能分到經驗。有達到 min_share 的人死掉或跑遠了一樣有份");
        t.entry("range", "64.0").blank();
        t.comment("隊伍的經驗有多少比例大家平分，其餘依各自造成的傷害分 (0.5 = 一半一半)，讓坦克與輔助也有份。隊長可以在隊伍分頁改成全部平均或只看傷害");
        t.entry("equal_share", "0.5").blank();
        t.comment("用鐵魔法補隊友的血也算貢獻：把一位隊友從空血補滿，等於打掉怪物多少比例的血 (看死前 30 秒內的補血量，0 = 不算)");
        t.entry("heal_weight", "0.5").blank();
        t.comment("造成的傷害低於這個比例就分不到 (0.05 = 5%)，隊友的傷害會合併計算，補刀的人一定有");
        t.entry("min_share", "0.05").blank();
        t.comment("隊友能不能互相傷害 (含女僕與寵物)。這是預設值，隊長可以在隊伍分頁切換自己隊伍的");
        t.entry("friendly_fire", "false").blank();
        t.section("xp_sources").blank();
        t.comment("以下的挖礦、農業、飲食經驗只給女僕用；玩家的在 [life]", "挖礦基礎經驗 / 深板岩礦、下界石英、遠古遺骸的基礎經驗");
        t.entry("mining_xp", "12.0");
        t.entry("mining_rich_xp", "18.0").blank();
        t.comment("農作物完全成熟時收成的基礎經驗 / 繁殖動物的基礎經驗");
        t.entry("farming_xp", "10.0");
        t.entry("breeding_xp", "25.0").blank();
        t.comment("挖礦 / 農業 / 飲食經驗隨玩家等級成長：每級多 5%，與打怪經驗的成長速度相同，後期才升得動。");
        t.entry("life_xp_per_level", "0.05").blank();
        t.comment("吃新料理的經驗公式。可用變數：nutrition (飢餓值)、saturation (飽和度)");
        t.str("food_formula", "(nutrition + saturation) * 5").blank();
        t.comment("擊殺怪物的經驗公式。",
                "可用變數：max_health (怪物基礎最大血量)、mob_level (怪物等級)、player_level (玩家等級)",
                "範例：想讓「打比自己低很多級的怪」經驗變少 → \"max_health * 1.5 * (1 + mob_level * 0.05) * clamp(1 - (player_level - mob_level) * 0.1, 0.1, 1)\"");
        t.comment("預設怪物等級最多只算到「玩家等級 + 5」，越級打怪拿不到暴增的經驗。菁英與 Boss 另有倍率 (mob_setting.toml 的 [tier.XXX] xp)。");
        t.str("combat_formula", "max_health * 1.5 * (1 + min(mob_level, player_level + 5) * 0.05)").blank();

        // ------------------------------------------------------------ 熟練度
        t.section("proficiency").blank();
        t.comment("熟練度等級上限");
        t.entry("max_level", "50").blank();
        t.comment("熟練度升級所需經驗公式：升到第 level 級需要多少熟練經驗。可用變數：level、max_level",
                "預設 \"50 * level\" = 升 1 級要 50、升 2 級要 100 ...");
        t.str("cost_formula", "50 * level").blank();
        t.comment("每次有效行動獲得的熟練經驗",
                "melee = 近戰命中　ranged = 遠程命中 (槍械依造成的傷害換算，連射不會刷得特別快)　magic = 魔法傷害");
        t.entry("exp_melee", "2.0");
        t.entry("exp_ranged", "3.0");
        t.entry("exp_magic", "3.0").blank();
        t.comment("熟練度「每一級」提供的加成 (0.01 = +1%)",
                "melee / ranged / magic = 該類傷害加成");
        t.entry("bonus_per_level_melee", "0.01");
        t.entry("bonus_per_level_ranged", "0.01");
        t.entry("bonus_per_level_magic", "0.01").blank();

        // ------------------------------------------------------------ 槍械
        t.comment("============================================================",
                " 槍械 (gun)：有安裝 TaC Zero 時生效，所有槍包 (包含自己加的) 都會自動套用",
                " 槍的原始傷害在 1 級就等於 50 級的近戰，所以先換算成符合玩家等級的強度，",
                " 再加上靈巧、遠程熟練度、職業與種族的加成。",
                "============================================================");
        t.section("gun").blank();
        t.comment("true = 使用槍械平衡；false = 完全使用槍包原本的傷害 (仍會加上屬性與熟練度)");
        t.entry("enabled", "true").blank();
        t.comment("標準槍枝 (不含屬性加成) 在該等級的每秒傷害。數字越大，所有的槍越強。可用變數：level (玩家等級)、max_level",
                "預設 1 級 9、60 級約 21，加上屬性後與同級的弓箭相當");
        t.str("dps_formula", "9 + (level - 1) * 0.2").blank();
        t.comment("每把槍只跟同類型的槍比較：同類型中等的槍倍率是 1.0，越好的槍越高",
                "quality_spread = 好槍與爛槍的差距：0 = 同類型的槍都一樣強，1 = 保留槍包原本的全部差距");
        t.entry("quality_spread", "0.5").blank();
        t.comment("軟上限 / 軟下限：倍率超過 soft_max 的部分只算 soft_rate (0.5 = 一半)，低於 soft_min 的部分也一樣",
                "不會鎖死，所以貴的槍還是比較強。soft_rate = 1 不限制，0 = 完全鎖死");
        t.entry("soft_max", "1.5");
        t.entry("soft_min", "0.7");
        t.entry("soft_rate", "0.5").blank();
        t.comment("同類型最強槍的基準來自哪些槍包 (槍 ID 冒號前面那段)。比基準還強的槍，超過的部分開根號 (以百分點計算，無條件進位)，打身體與爆頭分開算",
                "例：原版狙擊槍最強 184%，槍包的槍 271% → 184 + √87 = 194%。留空 = 不限制");
        t.entry("top_packs", "[ \"tacz\" ]").blank();
        t.comment("各類型的加成：1.15 = 這類槍全部 +15%",
                "pistol 手槍、smg 衝鋒槍、rifle 步槍、dmr 精確射手步槍、shotgun 霰彈槍、sniper 狙擊槍、mg 機槍、rpg 發射器");
        RpgSetting.GUN_TYPES.forEach((type, bonus) -> t.entry(type + "_bonus", String.valueOf(bonus)));
        t.blank();
        t.comment("各類型標準槍的原始每秒傷害：0 = 自動 (用已安裝的同類型槍的中間值)，加了新槍包會自動重算");
        RpgSetting.GUN_TYPES.keySet().forEach(type -> t.entry(type + "_reference", "0.0"));
        t.blank();
        t.comment("子彈命中時回收一發彈藥的機率 (0.6 = 60%)。槍的傷害降低後要打比較多發，用這個補回彈藥成本。神槍手另外 +20%。");
        t.entry("ammo_return", "0.6").blank();

        // ------------------------------------------------------------ 裝備與等級
        t.comment("============================================================",
                " 裝備與等級 (gear)：盔甲、保護附魔與武器超過目前等級時打折，玩家與女僕都適用",
                " 上限以內完全不變，超過的部分只發揮一部分，升級後會自動恢復。槍械請看 [gun]。",
                " 體質、種族、女僕等級給的盔甲不會打折。",
                "============================================================");
        t.section("gear").blank();
        t.comment("false = 裝備不受等級影響");
        t.entry("enabled", "true").blank();
        t.comment("各等級可以完全發揮的盔甲值與盔甲強度。可用變數：level、max_level",
                "預設：20 級可完全發揮鐵裝，約 36 級鑽石裝，約 56 級獄髓裝 (原版全套：鐵 15/0、鑽石 20/8、獄髓 20/12)");
        t.str("armor_formula", "8 + (level - 1) * 0.4");
        t.str("toughness_formula", "1 + (level - 1) * 0.2").blank();
        t.comment("超過上限的裝備能發揮多少：實際值 = 上限 x (裝備值 ÷ 上限) 的 N 次方。0 = 超過的完全無效，1 = 不打折",
                "例：上限 15 時，0.25 會讓盔甲 20 變成約 16、40 變成約 19、100 變成約 24");
        t.entry("excess_power", "0.25").blank();
        t.comment("各等級可以完全發揮的保護附魔點數 (保護每級 1 點，全套保護 IV = 16；爆炸、火焰等專用保護每級 2 點)。",
                "超過的部分同樣使用 excess_power。只影響生物造成的傷害，摔落、火燒等不打折");
        t.str("protection_formula", "4 + (level - 1) * 0.21").blank();
        t.comment("各等級可以完全發揮的近戰武器攻擊力，包含鋒利等附魔，並依攻擊速度換算 (攻速 1.6 = 劍為準，越慢的武器允許越高)。",
                "參考：鐵劍 6、鑽石劍 7、獄髓劍 8，鋒利 V +3。預設 60 級可完全發揮獄髓劍鋒利 V");
        t.str("weapon_formula", "7 + (level - 1) * 0.08");
        t.comment("弓箭、三叉戟等投射武器每一發的傷害上限。參考：弓拉滿平均約 9，力量 V 約 18");
        t.str("bow_formula", "12 + (level - 1) * 0.2");
        t.comment("法術每一下的原始傷害上限 (還沒乘智力、熟練度與職業加成)。一般法術就算滿級也不會超過，只有數值特別誇張的法術才會打折");
        t.str("spell_formula", "32 + (level - 1) * 0.6");
        t.comment("武器與法術超過上限能發揮多少，算法與 excess_power 相同。例：上限 8.5 時，0.4 會讓攻擊力 20 變成約 12、40 變成約 16");
        t.entry("weapon_excess_power", "0.4").blank();
        t.comment("每秒傷害標準線：對同一個目標在 burst_seconds 秒內打出的總傷害 (加上屬性與職業加成之後)，正常玩法不會超過這條線。",
                "超過的部分照 weapon_excess_power 打折，不管是哪個模組的法術或武器都適用 (槍械看 [gun]，不算在內)。burst_seconds = 0 表示關閉");
        t.str("burst_formula", "115 * 1.037 ^ (level - 1)");
        t.entry("burst_seconds", "5").blank();
        t.comment("其他模組的飾品，有些會在傷害算完之後才再乘幾倍，上面的標準線看不到。戴著這種飾品時，",
                "一下最後被乘的倍數在 late_boost_free 倍以內不變，超過的部分照 late_boost_power 次方打折 (0 = 完全無效，1 = 不打折)。",
                "真的戴著怪物設定檔 full_pain_items 裡的飾品 (七咒戒) 的人，改用 late_boost_free_trinket 倍；只是帶著或戴其他七咒道具不算。沒戴其他模組飾品的人不受影響。late_boost_free = 0 表示關閉。");
        t.entry("late_boost_free", "1.25");
        t.entry("late_boost_free_trinket", "6.0");
        t.entry("late_boost_power", "0.15");
        t.comment("late_boost_free 用在打 Boss (怪物設定檔的 boss 分級)、玩家和設成 Boss 的訓練假人；打一般怪與菁英怪用 late_boost_free_mob 倍，超過的一樣打折。0 = 打一般怪不打折。清怪標準線都照樣算。");
        t.entry("late_boost_free_mob", "2.0");
        t.comment("打中時還會追加閃電、魔法的飾品：追加的和本來那一下合起來打折。追加的已經把額度用完時，本來那一下至少剩 late_extra_least 倍 (0.01～1)。");
        t.entry("late_extra_least", "0.05");
        t.comment("同樣的飾品 (含它給的狀態、旁邊隊友的光環) 加的最大血量，late_health_free 倍以內不變，超過的部分照 late_boost_power 打折。0 = 關閉。");
        t.entry("late_health_free", "1.3");
        t.comment("戰鬥中，其他模組飾品 (含附近隊友的) 每秒最多回最大血量的多少，2 秒一結。0.02 = 2%，0 = 不限制。脫離戰鬥後不限制。",
                "自然回血、食物、藥水、職業與種族的回血都不算。trinket_heal_exempt = 這些模組的回血不算 (法術模組的治療術)。");
        t.entry("trinket_heal", "0.02");
        t.entry("trinket_heal_exempt", "[ \"irons_spellbooks\", \"ars_nouveau\" ]");
        t.comment("飾品一直給的「再生」狀態也算進 trinket_heal (1 = 算，0 = 不算)。自己喝藥水、吃金蘋果得到的再生不受影響。");
        t.entry("trinket_heal_effects", "1");
        t.comment("其他模組飾品的減傷與閃避：最近 10 秒內擋掉的，加上戰鬥中補回來的血，再加上飾品讓怪物虛弱少打的，合起來最多抵掉幾成傷害。0.2 = 兩成，0 = 不限制。沒擋的時候額度會存著，存夠了還是能整下閃掉。");
        t.entry("trinket_guard", "0.2");
        t.comment("其他模組的飾品把人從死亡救回來時，最多剩幾成血，也不會多給無敵時間。0.1 = 一成，1 = 不限制。不死圖騰不受影響。");
        t.entry("trinket_revive", "0.1");
        t.comment("其他模組的飾品給的吸收護盾 (黃心)，最多是最大血量的幾成。0.2 = 兩成，1 = 不限制。自己吃金蘋果得到的不算。");
        t.entry("trinket_shield", "0.2");
        t.comment("其他模組的飾品全部加起來，輸出最多變成幾倍 (沒戴 = 1)。攻擊力、攻速、力量與急迫狀態、打中時加傷、追加傷害都乘在一起算。",
                "上限的前四成照給，之後越加越少，不會超過上限。mob = 一般怪與菁英怪，boss = Boss 與玩家。0 = 關閉，改用上面的 late_boost_free。戴著七咒戒的人照舊。");
        t.entry("trinket_total_mob", "1.8");
        t.entry("trinket_total_boss", "1.6");
        t.comment("怪物與玩家受傷後有 0.5 秒打不出傷害。1 = 其他模組的飾品不能縮短對手的 (近戰)，也不能加長自己的；0 = 照飾品的。");
        t.entry("trinket_cooldown", "1");
        t.comment("其他模組的飾品能不能讓「玩家」中虛弱 (扣攻擊力)。0 = 不能，1 = 可以。對怪物一律可以。");
        t.entry("trinket_weaken_player", "0").blank();
        t.comment("清怪標準線：近戰範圍劍技與其他模組的槍 (含爆炸)，在 burst_seconds 秒內對「所有怪」加起來的傷害超過這條線就打折。",
                "crowd_formula 填 0 表示關閉；crowd_power = 超過的部分能發揮多少 (0 = 完全無效，1 = 不打折)。",
                "打最多的那一隻永遠算滿，所以打單隻與 Boss 不變。法術、弓箭與已支援的槍不受影響");
        t.str("crowd_formula", "40 + level * 4.5");
        t.entry("crowd_power", "0.05").blank();
        t.comment("怪物等級越高，護甲與盾牌的耐久掉得越快的程度：0 = 和原版一樣，只看怪物原本的傷害；1 = 跟著等級傷害一起放大 (高等級時幾下就壞)");
        t.entry("mob_wear", "0.0").blank();

        // ------------------------------------------------------------ 重製券與加倍券
        t.comment("============================================================",
                " 道具 (items)：重製券與經驗加倍券的取得方式，預設只能從創造模式取得",
                " 用 /rpg admin 的「道具」頁可以直接用滑鼠排合成表。",
                "============================================================");
        t.section("items").blank();
        t.comment("只在這些寶箱出現 (戰利品表 ID，例 \"minecraft:chests/end_city_treasure\")。留空 = 所有寶箱，包含其他模組的");
        t.entry("loot_only", "[]").blank();
        t.comment("不會出現的寶箱 (loot_only 留空時才有作用)");
        t.list("loot_exclude", "minecraft:chests/spawn_bonus_chest", "minecraft:chests/jungle_temple_dispenser").blank();
        ticket(t, "reset_race", "種族重製券", "minecraft:ender_pearl", "minecraft:diamond", "minecraft:paper", "0.03");
        ticket(t, "reset_class", "職業重製券", "minecraft:amethyst_shard", "minecraft:diamond", "minecraft:paper", "0.03");
        ticket(t, "reset_stats", "屬性點重製券", "minecraft:lapis_block", "minecraft:diamond", "minecraft:paper", "0.03");
        ticket(t, "xp_boost_2", "經驗加倍券 x2", "minecraft:gold_ingot", "minecraft:emerald", "minecraft:paper", "0.05");
        ticket(t, "xp_boost_3", "經驗加倍券 x3", "minecraft:gold_block", "minecraft:diamond", "mmorpgcore:xp_boost_2", "0.03");
        ticket(t, "xp_boost_5", "經驗加倍券 x5", "minecraft:diamond_block", "minecraft:netherite_ingot", "mmorpgcore:xp_boost_3", "0.01");

        // ------------------------------------------------------------ 女僕
        t.comment("============================================================",
                " 女僕 (maid)：有安裝車萬女僕 (Touhou Little Maid) 時生效",
                " 女僕的升級經驗與等級上限和 [leveling] 相同，但不用選種族、職業，也不用配點。",
                " 打怪、吃東西、挖礦、收成與繁殖都會獲得經驗；看著女僕就能看到等級與資質。",
                "============================================================");
        t.section("maid").blank();
        t.comment("false = 女僕沒有等級 (維持原本的女僕模組)");
        t.entry("enabled", "true").blank();
        t.comment("每隻女僕的「戰鬥、飲食、挖礦、農業」各骰一次經驗倍率，介於 xp_min 與 xp_max 之間，骰好就固定。",
                "參考：玩家的戰鬥職業是 1.2，沒有選職業是 0.5");
        t.entry("xp_min", "0.5");
        t.entry("xp_max", "0.8").blank();
        t.comment("女僕傷害的等級倍率，近戰、弓、彈幕、槍都適用 (槍另外會套用 [gun] 的平衡)。可用變數：level (女僕等級)、max_level");
        t.str("damage_formula", "1 + (level - 1) * 0.035").blank();
        t.comment("女僕每升一級增加的最大生命與護甲");
        t.entry("health_per_level", "0.5");
        t.entry("armor_per_level", "0.05").blank();

        // ------------------------------------------------------------ 面板顯示
        t.section("display").blank();
        t.comment("按 Tab 的玩家列表要不要顯示等級和主職");
        t.entry("tab_level", "true").blank();
        t.comment("玩家第一次進遊戲時送一本冒險手冊 (說明與目標)。弄丟可以用書＋青金石再做，或從 O 面板打開");
        t.entry("give_handbook", "true").blank();
        t.comment("面板顯示用：下列屬性的數值會以「百分比」顯示，不再顯示一長串小數。",
                "格式 \"屬性ID, 基準值\"：顯示值 = 數值 / 基準值 x 100%。基準值可省略 (預設 1)。",
                "例：移動速度原版基礎值 0.1，所以每點 +0.002 會顯示為 +2%；攻擊速度基礎值 4.0。",
                "ADD_MULTIPLIED_BASE / ADD_MULTIPLIED_TOTAL 與 mmorpgcore: 特殊效果本來就一律以百分比顯示。",
                "這個設定只影響面板上的文字，不影響實際屬性數值。");
        t.list("percent_attributes",
                "minecraft:generic.movement_speed, 0.1",
                "minecraft:generic.attack_speed, 4.0",
                "minecraft:generic.knockback_resistance, 1.0",
                "apothic_attributes:crit_chance, 1.0",
                "apothic_attributes:crit_damage, 1.0",
                "apothic_attributes:dodge_chance, 1.0",
                "apothic_attributes:life_steal, 1.0",
                "apothic_attributes:armor_pierce, 1.0",
                "apothic_attributes:prot_pierce, 1.0",
                "apothic_attributes:healing_received, 1.0",
                "apothic_attributes:cold_damage, 1.0",
                "apothic_attributes:fire_damage, 1.0",
                "irons_spellbooks:spell_power, 1.0",
                "irons_spellbooks:mana_regen, 1.0",
                "irons_spellbooks:cooldown_reduction, 1.0",
                "irons_spellbooks:spell_resist, 1.0").blank();

        // ------------------------------------------------------------ 進階 (最底下)
        t.comment("############################################################",
                "#  進階設定 (advanced)",
                "############################################################");
        t.section("advanced").blank();
        t.comment("【重複吃同一種料理】",
                "false = 同一種料理只有第一次給經驗 (預設)",
                "true  = 重複吃也會給經驗，但每吃一次會遞減 (見下方 repeat_food_decay)");
        t.entry("repeat_food_xp", "false").blank();
        t.comment("每「重複」吃一次，經驗倍率就減少多少。0.25 = 第 2 次 75%、第 3 次 50%、第 4 次 25%、第 5 次起 0%",
                "(第 1 次永遠是 100%)");
        t.entry("repeat_food_decay", "0.25").blank();
        t.comment("遞減的最低倍率。0 = 最後會完全沒有經驗；0.1 = 最少仍保留 10%");
        t.entry("repeat_food_min_multiplier", "0.0").blank();
        t.comment("【各職業自訂等級上限與升級經驗】",
                "false = 所有職業都使用上面 [leveling] 的設定 (預設)",
                "true  = 每個職業使用下方 [advanced.class.XXX] 自己的 max_level 與 xp_formula",
                "        (max_level 不會超過 [leveling] 的 max_level；公式變數：level、max_level，其中 max_level 為該職業的上限)");
        t.entry("class_custom_enabled", "false").blank();

        advClass(t, "NONE");
        advClass(t, "WARRIOR");
        advClass(t, "MAGE");
        advClass(t, "ARCHER");
        advClass(t, "GUNNER");
        advClass(t, "ASSASSIN");
        advClass(t, "GUARDIAN");
        advClass(t, "PRIEST");
        return t;
    }

    private static void stat(ConfigTemplate t, String id, String name, String... effects) {
        t.comment("------------------------------------------------------------",
                "屬性 " + id + " (" + name + ")：每投入 1 點屬性點獲得的效果",
                "------------------------------------------------------------");
        t.section("stat." + id);
        t.str("display_name", name);
        t.list("effects", effects).blank();
    }

    private static void race(ConfigTemplate t, String id, String name, String... effects) {
        t.section("race." + id);
        t.str("display_name", name);
        t.list("effects", effects).blank();
    }

    private static String num(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v); }

    /** steps = 等級、效果 (多個用分號隔開)、等級、效果… */
    private static void steps(ConfigTemplate t, String... steps) {
        for (int i = 0; i < steps.length; i += 2) t.list("lv_" + steps[i], steps[i + 1].split(";\\s*"));
        t.blank();
    }

    private static void effects(ConfigTemplate t, String key, List<String> list) {
        if (list.isEmpty()) t.entry(key, "[]");
        else t.list(key, list.toArray(String[]::new));
    }

    private static void cls(ConfigTemplate t, String id, String name, double combat, List<String> start, List<String> effects, String... steps) {
        t.section("class." + id);
        t.str("display_name", name);
        t.entry("xp_combat", String.valueOf(combat));
        t.inlineList("start_stats", start.toArray(String[]::new));
        effects(t, "effects", effects);
        steps(t, steps);
    }

    private static void job(ConfigTemplate t, String id, String name, List<String> perLevel, String... steps) {
        t.section("job." + id);
        t.str("display_name", name);
        effects(t, "per_level", perLevel);
        steps(t, steps);
    }

    private static void advClass(ConfigTemplate t, String id) {
        t.section("advanced.class." + id);
        t.entry("max_level", "60");
        t.str("xp_formula", "(100 + level * 50 + level ^ 2 * 2) * (1 + max(0, level - 20) * 0.03)").blank();
    }

    private static void ticket(ConfigTemplate t, String id, String name, String corner, String side, String center, String chance) {
        t.comment(name);
        t.section("item." + id).blank();
        t.comment("是否可以合成");
        t.entry("craft", "false");
        t.comment("合成表：工作台 3x3 的 9 格，由左到右、由上到下。空格填 \"\"，標籤用 # 開頭 (例 \"#minecraft:logs\")");
        t.inlineList("recipe", corner, side, corner, side, center, side, corner, side, corner);
        t.comment("合成一次得到幾張 (最多 16)");
        t.entry("recipe_count", "1").blank();
        t.comment("是否會出現在寶箱裡");
        t.entry("loot", "false");
        t.comment("每個寶箱出現的機率 (0.05 = 5%)。每種券分開計算，只影響還沒打開過的寶箱");
        t.entry("loot_chance", chance).blank();
    }
}
