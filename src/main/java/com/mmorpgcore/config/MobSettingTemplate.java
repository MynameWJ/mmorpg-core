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
                "修改後，重新進入世界即可生效；也可以在遊戲內輸入 /mmorpg reload。",
                "注意：只有「之後新生成」的怪物會套用新設定，已經存在的怪物維持原本的等級與數值。",
                "公式與屬性效果的寫法請參考 setting.toml 最上方的說明。",
                "");

        t.section("general").blank();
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

        t.section("spawn").blank();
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
                "預設：每點 +1.5% 最大血量 (60 級約 3.95 倍)。",
                "minecraft:generic.max_health, 0.015, ADD_MULTIPLIED_TOTAL");
        mobStat(t, "DAMAGE", "傷害", 1.0,
                "預設：每點 +0.9% 攻擊力 (60 級約 2.77 倍)。",
                "minecraft:generic.attack_damage, 0.009, ADD_MULTIPLIED_TOTAL");
        mobStat(t, "DEFENSE", "防禦", 1.0,
                "預設：每點 +0.03 護甲、+0.01 護甲韌性。不想要怪物有防禦就把 weight 改成 0。",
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
