package com.mmorpgcore.config;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;

/** config/mmorpg/mob_setting.toml 的範本 (含中文說明與「全部生物」清單)。 */
public final class MobSettingTemplate {
    private MobSettingTemplate() {}

    public static ConfigTemplate build() {
        ConfigTemplate t = new ConfigTemplate();

        t.comment("============================================================",
                " MMORPG Core 怪物設定檔 (mob_setting.toml)",
                "============================================================",
                "修改後，重新進入世界即可生效；也可以在遊戲內輸入 /rpg reload。",
                "重新載入後，玩家附近已經存在的怪物也會立刻套用新數值 (等級不變)。",
                "公式與屬性效果的寫法請參考 setting.toml 最上方的說明。",
                "");

        t.section("general").blank();
        t.comment("平衡版本，請勿修改。版本較舊的檔案會先備份成 mob_setting.backup-v*.toml，再換成新的平衡數值。");
        t.entry("balance_version", String.valueOf(ConfigManager.BALANCE_VERSION)).blank();
        t.comment("是否啟用怪物等級系統 (false = 完全關閉，怪物維持原版)");
        t.entry("enabled", "true").blank();
        t.comment("怪物最低等級 (沒有玩家在附近、又離重生點很近時的初始等級)");
        t.entry("min_level", "1").blank();
        t.comment("怪物最高等級。0 = 跟著玩家的等級上限 (setting.toml 的 [leveling] max_level)");
        t.entry("max_level", "0").blank();
        t.comment("是否在怪物頭頂顯示 [Lv.XX] 名稱");
        t.entry("show_level_name", "true").blank();
        t.comment("非敵對生物 (例如鐵魔像、狼) 被擊殺時是否給經驗。false = 只有敵對怪物給經驗，避免殺友善生物刷經驗");
        t.entry("non_hostile_gives_xp", "false").blank();

        t.comment("============================================================",
                " 難度 (difficulty)：整個模組最重要的旋鈕",
                "============================================================",
                "把玩家當成 player，怪物當成 normal / elite / boss，數字越大越強。",
                "基準 1.0 = 原版打同一種怪的手感；實際倍率 = 怪物 ÷ 玩家，所以預設是：",
                "  一般怪 1.0/0.8 = 1.25 倍、菁英 1.2/0.8 = 1.5 倍、Boss 1.5/0.8 = 1.875 倍 (血量與傷害各乘一次)",
                "怪物的等級成長已經配合玩家的屬性點與裝備調整，1 級到 60 級的手感大致相同。",
                "覺得太難就把 player 調高 (例如 1.0)，太簡單就調低。");
        t.section("difficulty");
        t.entry("player", "0.8");
        t.entry("normal", "1.0");
        t.entry("elite", "1.2");
        t.entry("boss", "1.5").blank();
        t.comment("等級壓制：怪物每比玩家高 1 級，該玩家打牠的傷害減少、牠打該玩家的傷害增加的比例 (0.0165 = 1.65%)。",
                "依每位玩家自己的等級計算，不影響隊友。填 0 = 關閉。");
        t.entry("suppression_per_level", "0.0165");
        t.comment("玩家傷害最多被壓制多少 (0.9 = 最少還有 10% 傷害)");
        t.entry("suppression_max_reduction", "0.9").blank();
        t.comment("玩家每比怪物高 1 級，受到的傷害減少的比例 (0.01 = 1%)。填 0 = 關閉");
        t.entry("relief_per_level", "0.01");
        t.comment("上面那項最多減少多少 (0.4 = 最多少 40%)");
        t.entry("relief_max", "0.4").blank();
        t.comment("被圍毆時的減傷：2 秒內每多一隻不同的怪打到你，每一下減少多少，以及最多減少多少。單挑不受影響 (0 = 關閉)");
        t.entry("crowd_relief", "0.12");
        t.entry("crowd_relief_max", "0.4").blank();
        t.comment("連續命中遞減：同一隻怪在 burst_window 秒內連續打出重擊，後面幾下會越來越輕 (0 = 關閉)。",
                "一下打掉標準血量超過 burst_free 才算重擊，超過多少就累積多少；累積值 x burst_relief = 下一下減少的比例。",
                "例如凋零每下約 33%：第一下照算，之後大約減 20%、40%、60%。一般怪一下不到 20%，完全不受影響");
        t.entry("burst_relief", "1.5");
        t.comment("上面那項最多減少多少 (0.6 = 最多少 60%)");
        t.entry("burst_relief_max", "0.6");
        t.comment("一下打掉標準血量的多少才算重擊 (0.2 = 20%)。設 0 的話一般小怪也會遞減");
        t.entry("burst_free", "0.2");
        t.comment("重擊要記多少秒，超過就重新算。越長，慢慢打的 Boss 也會被減越多");
        t.entry("burst_window", "3.0").blank();
        t.comment("體質差異：每隻一般怪出生時各骰一次，最多差這個比例 (0.05 = 5%)。血量比較多的，傷害就等比例比較少，",
                "所以平均難度不變。菁英與 Boss 不骰。填 0 = 同種同級的怪完全一樣");
        t.entry("body_variance", "0.05").blank();
        t.comment("裝備太差時的保護：標準血量的玩家，滿血時至少要被同級的一般怪打幾下才會倒 (爆炸不算，仍使用下面的 max_hit)。填 0 = 關閉",
                "傷害超過上限的一半後會越加越少，所以裝備好還是會比較耐打");
        t.entry("min_hits", "5").blank();
        t.comment("同等級「標準玩家」的血量 = standard_health + (等級 - 1) x standard_health_per_level，預設是把 15% 屬性點給體質的人 (60 級約 48)。",
                "min_hits 與 max_hit 都用它計算，所以血比標準少的人會更快倒，體質點得多的人能多扛幾下");
        t.entry("standard_health", "20.0");
        t.entry("standard_health_per_level", "0.475").blank();
        t.comment("原版就很強的怪，超過標準的部分吃到幾成等級成長 (標準看下面各分級的 health_reference / damage_reference)。",
                "看的是實際血量與每一下的原始傷害，所以穿裝、拿鑽石劍、附魔弓和所有模組怪都會自動套用。",
                "0 = 超過的部分只保留原版數值，1 = 全部照倍率放大 (1.5.0 以前的做法)");
        t.entry("excess_growth", "0.15").blank();
        t.comment("菁英與 Boss 原始傷害偏低的招式要補多少，免得菁英法師的普攻比小怪還輕 (0 = 不補，1 = 補最多)");
        t.entry("weak_boost", "0.6").blank();
        t.comment("怪物穿裝時，護甲與保護附魔能完整擋掉多少傷害 (0.3 = 30%)。Boss 不受限制");
        t.entry("mob_gear_soft", "0.3");
        t.comment("超過上面那項的部分只算幾成 (0.25 = 四分之一；1 = 和原版一樣，全套鑽石保護 IV 會擋九成)");
        t.entry("mob_gear_rate", "0.25").blank();
        t.comment("玩家與女僕被怪物打時，護甲與保護附魔能完整擋掉多少傷害 (0.45 = 45%，大約是鐵裝)");
        t.entry("player_gear_soft", "0.45");
        t.comment("超過上面那項的部分算幾成。1 = 和原版一樣 (好裝備幾乎無敵)，0 = 鑽石裝和鐵裝差不多");
        t.entry("player_gear_rate", "0.6").blank();
        t.comment("正在用這些模組道具的玩家 (戴著、拿著、穿著)，道具的減傷與反傷會照作者寫的生效，不會被單下上限吃掉。",
                "沒用這些道具的人完全照原本的公式算。填 [] = 關閉，也可以自己加其他飾品模組的 id");
        t.list("trinket_mods", RpgMobSetting.DEFAULT_TRINKETS.toArray(String[]::new)).blank();
        t.comment("(只對上面那些人) 寫死數值的附帶傷害 (反傷飾品、其他模組的侵蝕、隕石) 跟著怪物血量成長幾成。",
                "這類傷害不吃玩家的任何加成，怪物血量變多之後會完全沒感覺。原版的火燒、中毒、摔落不受影響。0 = 不成長，1 = 完全跟上");
        t.entry("fixed_damage_share", "0.5").blank();
        t.comment("戴著這些飾品的玩家，被怪物打時「受到的傷害加倍」會完整生效，不會被上面的單下上限壓掉 (例如七咒之戒)。其他飾品加傷的寬限 late_boost_free_trinket 也只給戴著它們的人。填 [] = 兩個都關閉");
        t.list("full_pain_items", RpgMobSetting.DEFAULT_PAIN.toArray(String[]::new)).blank();

        t.comment("各分級的細部設定：",
                "  health_growth / damage_growth = 隨等級成長的速度 (1 = 完整吃到下面 mob_stat 的成長)。",
                "     菁英與 Boss 的原版數值本來就是為好裝備設計的，所以成長比一般怪慢，不代表比較弱。",
                "  vanilla_damage_growth / vanilla_damage_curve = 沒裝 Apothic Attributes 時改用這組傷害成長 (因為護甲公式不同)。",
                "     curve 越大，前期成長越慢、後期越快；0 = 固定速度",
                "     預設以「沒附魔的鐵裝打起來普通」為基準，鑽石、獄髓與保護附魔會越來越耐打。",
                "  max_hit = 單次攻擊最多打掉標準血量的多少，避免滿血被秒殺 (0 = 不限制；等級壓制另外加上去)",
                "  xp = 擊殺經驗倍率",
                "  health_reference / damage_reference = 標準怪的原版血量與單下傷害，超過的部分成長變少 (0 = 不限制)",
                "  late_health / late_damage = 超過 60 級後，每多一級血量與傷害另外乘多少 (0.01 = 每級 +1%，可以是負的)。60 級以下完全不受影響",
                "     預設是讓 100 級的難度約為 60 級的 0.92 倍，三種怪原本的成長不同，所以有加有減");
        tier(t, "NORMAL", 1.0, 0.45, 0.42, 0.4, 0.6, 1.0, 20, 3, -0.0035, -0.006);
        tier(t, "ELITE", 0.44, 0.05, 0.04, 0.0, 0.35, 1.5, 27, 13, -0.0033, 0.003);
        tier(t, "BOSS", 0.44, 0.04, 0.03, 0.0, 0.5, 2.0, 500, 30, 0.002, 0.0005);
        t.comment("哪些怪物屬於哪一級 (填生物 ID)。沒列出的：被模組標記為 Boss 的算 Boss，其餘算一般怪。",
                "也可以在遊戲內用 /rpg admin tier <生物> <normal|elite|boss> 修改。");
        t.section("tier_list");
        t.list("elite",
                "minecraft:elder_guardian", "minecraft:evoker", "minecraft:illusioner", "minecraft:vindicator",
                "minecraft:ravager", "minecraft:piglin_brute", "minecraft:wither_skeleton", "minecraft:zoglin",
                "minecraft:breeze",
                "irons_spellbooks:archevoker", "irons_spellbooks:citadel_keeper", "irons_spellbooks:necromancer",
                "irons_spellbooks:pyromancer", "irons_spellbooks:cryomancer", "irons_spellbooks:apothecarist",
                "irons_spellbooks:magehunter_vindicator", "irons_spellbooks:ice_spider",
                "ars_nouveau:wilden_guardian");
        t.list("boss", "minecraft:ender_dragon", "minecraft:wither", "minecraft:warden",
                "irons_spellbooks:dead_king", "irons_spellbooks:fire_boss", "ars_nouveau:wilden_boss");
        t.comment("強制當成一般怪 (用來取消模組標記的 Boss)");
        t.entry("normal", "[]").blank();

        t.section("spawn").blank();
        t.comment("怪物等級的決定方式：",
                "player   = 依附近玩家的等級 (使用下面的 player_scan_radius 與 offset)",
                "distance = 依離世界重生點的距離，越往外越高，與玩家等級無關 (使用下面的 distance_ 設定)",
                "已經生成的怪物不會改變等級，只影響之後新生成的。");
        t.str("level_mode", "player").blank();
        t.comment("【distance】重生點周圍多少格內是最低等級的新手區");
        t.entry("distance_start", "200").blank();
        t.comment("【distance】離開新手區後，每多少格算一圈，等級提高一次");
        t.entry("distance_zone", "200").blank();
        t.comment("【distance】每一圈提高幾級 (可以是小數，例 0.5 = 每兩圈 1 級)",
                "預設：200 格內 Lv.1，之後每 200 格 +2 級，約 6000 格到 Lv.60");
        t.entry("distance_levels", "2").blank();
        t.comment("【distance】同一圈內的隨機上下幾級");
        t.entry("distance_random", "1").blank();
        t.comment("【distance】各維度額外增加的等級，格式 \"維度ID, 等級\"。地獄的距離會自動換算 (1 格 = 主世界 8 格)");
        t.list("dimension_bonus", "minecraft:the_nether, 10", "minecraft:the_end, 30").blank();
        t.comment("以怪物為中心，多少格內有玩家，就依該玩家等級決定怪物等級");
        t.entry("player_scan_radius", "64.0").blank();
        t.comment("怪物等級 = 附近玩家等級 + 隨機偏移，偏移範圍在這兩個值之間 (含)。-2 ~ 2 = 玩家等級上下 2 級");
        t.entry("offset_min", "-2");
        t.entry("offset_max", "2").blank();
        t.comment("附近沒有玩家時 (例如區塊生成、結構內的怪)：",
                "等級 = min_level + 與世界重生點的距離 / 下面這個值 + 隨機 0 ~ random_extra");
        t.entry("no_player_distance_per_level", "150.0");
        t.entry("no_player_random_extra", "4").blank();

        t.section("name").blank();
        t.comment("怪物等級比附近玩家高出幾級以上時，名稱的 [Lv.XX] 顯示為紅色");
        t.entry("dangerous_level_diff", "5").blank();

        t.comment("============================================================",
                " 怪物成長 (mob_stats)",
                "============================================================");
        t.section("mob_stats").blank();
        t.comment("怪物每升一級獲得多少「怪物屬性點」(可以是小數)。",
                "這些點數會分配到下面 mob_stat_ids 列出的各項屬性，每項屬性再依 [mob_stat.XXX] 的效果換算成實際數值。");
        t.entry("points_per_level", "10.0").blank();
        t.comment("是否使用「隨機分配」。",
                "false = 平均分配：所有點數平均分給權重 > 0 的屬性 (預設)",
                "true  = 前 guaranteed_levels 級的點數先平均分配，剩下的點數依各屬性的 weight 權重隨機骰");
        t.entry("random_distribution", "false").blank();
        t.comment("隨機分配時，「保證平均分配」的等級數。",
                "例：10 → 怪物前 10 級的點數 (含) 平均分給每個屬性；等級 <= 10 的怪物完全不隨機；",
                "    50 級怪物就是前 10 級平均分配，其餘 40 級的點數隨機骰。");
        t.entry("guaranteed_levels", "10").blank();
        t.comment("怪物屬性清單，每個都需要對應的 [mob_stat.名稱] 區段。");
        t.inlineList("mob_stat_ids", "HEALTH", "DAMAGE", "DEFENSE", "SPEED").blank();

        mobStat(t, "HEALTH", "血量", 1.0,
                "預設：每點 +1.7% 最大血量 (每級 +8.5%，60 級約 6 倍，對應玩家輸出的成長)。",
                "minecraft:generic.max_health, 0.017, ADD_MULTIPLIED_TOTAL");
        mobStat(t, "DAMAGE", "傷害", 1.0,
                "預設：每點 +2.6% 傷害 (每級 +13%，60 級約 8.7 倍，用來追上護甲與附魔)。mmorpgcore:mob_damage 會套用到所有攻擊，包含箭、爆炸與法術。",
                "mmorpgcore:mob_damage, 0.026");
        mobStat(t, "DEFENSE", "防禦", 0.0,
                "預設 weight = 0 (關閉)：護甲對各職業的影響不同，會破壞職業平衡。想讓怪物有防禦就改成 1。",
                "minecraft:generic.armor, 0.03, ADD_VALUE",
                "minecraft:generic.armor_toughness, 0.01, ADD_VALUE");
        mobStat(t, "SPEED", "速度", 0.0,
                "預設 weight = 0 (關閉)。想讓高等怪跑更快就改成 1，並注意數值不要太大。",
                "minecraft:generic.movement_speed, 0.0003, ADD_MULTIPLIED_BASE");

        t.comment("============================================================",
                " 哪些生物有等級 (mob_enabled)",
                "============================================================",
                "這裡列出所有已安裝模組的生物。true = 有等級、false = 沒有等級 (維持原版)。",
                "預設：敵對怪物、Boss、鐵魔像、狼、北極熊等「會反擊」的生物 = true；其他友善生物 = false。",
                "安裝新模組後，新生物會自動加進這份清單；你改過的值會保留。");
        t.section("mob_enabled").blank();

        String lastNs = null;
        for (EntityType<?> type : candidates()) {
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if (!id.getNamespace().equals(lastNs)) {
                lastNs = id.getNamespace();
                t.blank().comment("---- " + lastNs + " ----");
            }
            t.entry(id.toString(), String.valueOf(RpgMobSetting.defaultEnabled(type)));
        }
        return t;
    }

    private static void tier(ConfigTemplate t, String id, double health, double damage, double vanilla, double curve,
                             double maxHit, double xp, int healthRef, int damageRef, double lateHealth, double lateDamage) {
        t.section("tier." + id);
        t.entry("health_growth", String.valueOf(health));
        t.entry("damage_growth", String.valueOf(damage));
        t.entry("vanilla_damage_growth", String.valueOf(vanilla));
        t.entry("vanilla_damage_curve", String.valueOf(curve));
        t.entry("max_hit", String.valueOf(maxHit));
        t.entry("xp", String.valueOf(xp));
        t.entry("health_reference", String.valueOf(healthRef));
        t.entry("damage_reference", String.valueOf(damageRef));
        t.entry("late_health", String.valueOf(lateHealth));
        t.entry("late_damage", String.valueOf(lateDamage)).blank();
    }

    private static void mobStat(ConfigTemplate t, String id, String name, double weight, String note, String... effects) {
        t.comment("------------------------------------------------------------",
                "怪物屬性 " + id + " (" + name + ")",
                note,
                "weight = 權重 (0 = 不分配點數)；effects = 每 1 點的效果",
                "------------------------------------------------------------");
        t.section("mob_stat." + id);
        t.str("display_name", name);
        t.entry("weight", String.valueOf(weight));
        t.list("effects", effects).blank();
    }

    /** 可能擁有等級的生物 (有屬性的生物，排除玩家與盔甲座)。 */
    @SuppressWarnings("unchecked")
    static List<EntityType<?>> candidates() {
        List<EntityType<?>> list = new ArrayList<>();
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            if (type == EntityType.PLAYER || type == EntityType.ARMOR_STAND || type == com.mmorpgcore.entity.ModEntities.TRAINING_DUMMY.get()) continue;
            boolean ok;
            try {
                ok = DefaultAttributes.hasSupplier((EntityType<? extends LivingEntity>) type);
            } catch (Throwable e) {
                ok = type.getCategory() != MobCategory.MISC;
            }
            if (ok) list.add(type);
        }
        // 保險：如果屬性表尚未就緒導致幾乎找不到生物，改用生物分類判斷
        if (list.size() < 10) {
            list.clear();
            for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                if (type == EntityType.PLAYER || type == EntityType.ARMOR_STAND) continue;
                if (type.getCategory() != MobCategory.MISC || RpgMobSetting.isRetaliator(type)) list.add(type);
            }
        }
        list.sort(Comparator.comparing(type -> BuiltInRegistries.ENTITY_TYPE.getKey(type).toString()));
        return list;
    }
}
