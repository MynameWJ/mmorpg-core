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
        t.comment("怪物最高等級");
        t.entry("max_level", "60").blank();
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
        t.comment("等級壓制：怪物每比玩家高 1 級，該玩家打牠的傷害減少、牠打該玩家的傷害增加的比例 (0.015 = 1.5%)。",
                "依每位玩家自己的等級計算，不影響隊友；玩家等級比怪物高時沒有壓制。填 0 = 關閉。");
        t.entry("suppression_per_level", "0.015");
        t.comment("玩家傷害最多被壓制多少 (0.9 = 最少還有 10% 傷害)");
        t.entry("suppression_max_reduction", "0.9").blank();
        t.comment("體質差異：每隻一般怪出生時各骰一次，最多差這個比例 (0.05 = 5%)。血量比較多的，傷害就等比例比較少，",
                "所以平均難度不變。菁英與 Boss 不骰。填 0 = 同種同級的怪完全一樣");
        t.entry("body_variance", "0.05").blank();
        t.comment("裝備太差時的保護：滿血時至少要被同級的一般怪打幾下才會倒 (爆炸不算，仍使用下面的 max_hit)。填 0 = 關閉");
        t.entry("min_hits", "3").blank();

        t.comment("各分級的細部設定：",
                "  health_growth / damage_growth = 隨等級成長的速度 (1 = 完整吃到下面 mob_stat 的成長)。",
                "     菁英與 Boss 的原版數值本來就是為好裝備設計的，所以成長比一般怪慢，不代表比較弱。",
                "  vanilla_damage_growth / vanilla_damage_curve = 沒裝 Apothic Attributes 時改用這組傷害成長 (因為護甲公式不同)。",
                "     curve 越大，前期成長越慢、後期越快；0 = 固定速度",
                "  max_hit = 單次攻擊最多打掉玩家最大血量的多少，避免滿血被秒殺 (0 = 不限制；等級壓制另外加上去)",
                "  xp = 擊殺經驗倍率");
        tier(t, "NORMAL", 1.0, 1.0, 1.58, 0.95, 0.7, 1.0);
        tier(t, "ELITE", 0.44, 0.15, 0.13, 0.0, 0.8, 1.5);
        tier(t, "BOSS", 0.44, 0.11, 0.1, 0.0, 0.9, 2.0);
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
                             double maxHit, double xp) {
        t.section("tier." + id);
        t.entry("health_growth", String.valueOf(health));
        t.entry("damage_growth", String.valueOf(damage));
        t.entry("vanilla_damage_growth", String.valueOf(vanilla));
        t.entry("vanilla_damage_curve", String.valueOf(curve));
        t.entry("max_hit", String.valueOf(maxHit));
        t.entry("xp", String.valueOf(xp)).blank();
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
            if (type == EntityType.PLAYER || type == EntityType.ARMOR_STAND) continue;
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
