package com.mmorpgcore.client;

import com.mmorpgcore.config.Effect;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.util.ModCompat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;

/** 把設定檔裡的「效果」轉成面板上顯示的中文文字 (沒安裝的模組屬性不顯示)。 */
public final class EffectText {
    private EffectText() {}

    private static final Map<String, String> VIRTUAL = Map.ofEntries(
            Map.entry("melee_damage", "近戰傷害"),
            Map.entry("ranged_damage", "遠程傷害"),
            Map.entry("gun_damage", "槍械傷害"),
            Map.entry("ammo_return", "回收彈藥機率"),
            Map.entry("magic_damage", "魔法傷害"),
            Map.entry("night_damage", "夜間/地底傷害"),
            Map.entry("life_steal", "生命偷取"),
            Map.entry("xp_bonus", "經驗獲取"),
            Map.entry("draw_speed", "拉弓速度"),
            Map.entry("double_harvest", "雙倍收成機率"),
            Map.entry("food_heal", "進食額外回血"));

    /**
     * 屬性名稱優先使用本模組語言檔 (mmorpgcore.attr.<屬性ID，冒號換成點>)，
     * 其次才是該屬性自己的翻譯；找不到對應屬性 (模組沒安裝) 時回傳 null。
     */
    static String name(Effect e) {
        if (e.isVirtual()) {
            // 沒有魔法可用時不顯示魔法傷害；有 Apothic 時生命偷取由它的屬性顯示，避免重複
            if (e.virtualName().equals("magic_damage") && !RpgSetting.get().magicMode()) return null;
            if (e.virtualName().equals("life_steal") && ModCompat.lifeSteal().isPresent()) return null;
        }
        if (e.isVirtual()) return VIRTUAL.getOrDefault(e.virtualName(), e.virtualName());
        String key = "mmorpgcore.attr." + e.attributeId().replace(':', '.');
        if (ModCompat.isBuiltInFallback(e.attributeId())) return I18n.get(key);
        ResourceLocation rl = ResourceLocation.tryParse(e.attributeId());
        if (rl == null || BuiltInRegistries.ATTRIBUTE.getOptional(rl).isEmpty()) return null;

        if (I18n.exists(key)) return I18n.get(key);
        return Component.translatable(BuiltInRegistries.ATTRIBUTE.get(rl).getDescriptionId()).getString();
    }

    public static String trim(double v) {
        String s = String.format(Locale.ROOT, "%.3f", v);
        if (s.contains(".")) {
            s = s.replaceAll("0+$", "");
            if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        }
        return s.equals("-0") ? "0" : s;
    }

    /** 顯示成百分比時要乘的倍數；0 = 直接顯示數值。 */
    static double percentScale(Effect e) {
        boolean addValue = e.op() == AttributeModifier.Operation.ADD_VALUE;
        Double base = (!e.isVirtual() && addValue) ? RpgSetting.get().percentBase(e.attributeId()) : null;
        if (base != null) return 100.0 / base;
        return (e.isVirtual() && !e.virtualName().equals("food_heal")) || !addValue ? 100.0 : 0.0;
    }

    /** 屬性點：傷害加成超過軟上限的部分已打折。 */
    public static List<String> statLines(List<Effect> effects, double points) {
        List<String> parts = new ArrayList<>();
        for (Effect e : effects) {
            String d = describe(e, RpgSetting.get().effective(e, points));
            if (d != null && !parts.contains(d)) parts.add(d);
        }
        return parts;
    }

    /** 職業能力寫成一句話；不是職業能力時回傳 null，空字串 = 不顯示。 */
    private static String sentence(Effect e, double v) {
        RpgSetting s = RpgSetting.get();
        String p = trim(Math.abs(v) * 100) + "%", n = trim(v);
        return switch (e.virtualName()) {
            case "class_melee" -> "近戰傷害 +" + p;
            case "class_ranged" -> "弓箭傷害 +" + p;
            case "class_magic" -> "魔法傷害 +" + p;
            case "class_gun" -> "槍械傷害 +" + p;
            case "damage_dealt" -> "造成的傷害 " + (v < 0 ? "-" : "+") + p;
            case "combo" -> "連打同一隻越打越痛，最多 +" + p;
            case "kill_heal" -> "打倒怪物回一點血 (標準血量的 " + p + ")";
            case "sneak_attack" -> "偷襲 +" + p + " (近戰打沒盯著你的怪)";
            case "sneak_reset" -> "打倒怪物後 " + n + " 秒內可以再偷襲一次";
            case "sneak_crit" -> "偷襲必定暴擊";
            case "final_reduction" -> v == 0 ? "" : "最後減傷 " + p;
            case "lone_reduction" -> "附近沒有隊友時，再減傷 " + p;
            case "shield_reflect" -> s.ability("reflect_cap") <= 0 ? "" : "盾牌擋下近戰時，反彈 " + p;
            case "guard_share" -> "幫附近隊友扛 " + p + " 傷害";
            case "crowd_guard" -> "抗圍攻：每多一隻怪盯著你，受傷再 -" + p + "，最多 -" + trim(s.ability("crowd_guard_max") * 100) + "%";
            case "heavy_guard" -> "抗重擊：怪物打很痛時，超出的傷害 -" + p;
            case "guard_range" -> "幫扛範圍 " + n + " 格";
            case "distance_damage" -> "離目標越遠越痛，最多 +" + p;
            case "arrow_save" -> p + " 機率不消耗箭";
            case "kill_mana" -> "打倒怪物回 " + p + " 魔力";
            case "ammo_return" -> "命中時 " + p + " 機率省一發子彈";
            case "kill_reload" -> "打倒怪物回填 " + p + " 彈匣";
            case "party_heal" -> "戰鬥中每 " + trim(s.ability("heal_seconds")) + " 秒補隊友，基礎 " + p;
            case "party_heal_vit" -> "體質越高補越多，每點 +" + p + "、最多 +" + trim(e.max() * 100) + "%";
            case "party_heal_range" -> "補血範圍 " + n + " 格";
            case "party_heal_plain" -> s.magicMode() ? "" : "基礎補血再 +" + p;
            case "spell_heal" -> s.magicMode() ? "補隊友的法術效果 +" + p : "";
            case "near_death" -> "隊友瀕死時立刻補 " + p + " 血 (每人 " + trim(s.ability("near_death_seconds")) + " 秒一次)";
            case "heal_targets" -> "一次可以補 " + n + " 個人";
            case "blood_pact" -> "血契：血越少吸血越多 (" + trim(Math.abs(v) * 100 / 3) + "%～" + p + ")";
            case "blood_rage" -> "狂血：打倒怪物後 " + trim(s.ability("rage_seconds")) + " 秒內傷害 +" + p;
            case "heal_taken" -> "隊友補你的血 " + (v < 0 ? "-" : "+") + p;
            case "hurt_rage" -> "蠻怒：每被怪打一下，傷害 +" + trim(s.ability("hurt_step") * 100) + "%，最多 +" + p;
            case "heal_aura" -> "聖光：自己和 " + trim(s.ability("aura_range")) + " 格內隊友受到的治療 +" + p;
            case "fall_reduction" -> "摔落傷害 -" + p;
            case "dish_haste" -> "料理附挖掘加速" + n + "級";
            case "dish_speed" -> "料理附移動加速" + n + "級";
            case "dish_night" -> "料理附夜視";
            case "dish_minutes" -> "藥效" + n + "分鐘";
            case "serve" -> "上菜：拿廚師做的料理蹲下右鍵，附近隊友一起有效果";
            case "dish_save" -> p + " 機率不消耗料理";
            case "ore_extra" -> p + " 機率多掉一份礦";
            case "ore_sense" -> "挖到礦時，" + n + " 格內同種的礦會發亮，同隊也看得到";
            case "breed_extra" -> "繁殖 " + p + " 機率多生一隻";
            case "animal_drops" -> "動物 " + p + " 機率多掉一份";
            case "double_harvest" -> "雙倍收成機率 +" + p;
            case "bumper_harvest" -> "大豐收：" + p + " 機率變 5 倍";
            case "fishing_speed" -> "魚上鉤快 " + p;
            case "fish_extra" -> p + " 機率多釣一份";
            case "fish_treasure" -> "寶物機率 +" + p;
            default -> null;
        };
    }

    public static String describe(Effect e, double points) {
        if (e.isVirtual()) {
            String text = sentence(e, e.virtualName().equals("party_heal_vit") ? e.amount() : e.totalFor(points));
            if (text != null) return text.isEmpty() ? null : text;
        }
        String name = name(e);
        if (name == null) return null;

        double v = e.totalFor(points);
        double scale = percentScale(e);
        String sign = v >= 0 ? "+" : "";
        return name + " " + sign + (scale > 0.0 ? trim(v * scale) + "%" : trim(v));
    }

    /** 每條效果一行，內容相同的只留一條。 */
    public static List<String> lines(List<Effect> effects, double points) {
        List<String> parts = new ArrayList<>();
        for (Effect e : effects) {
            String d = describe(e, points);
            if (d != null && !parts.contains(d)) parts.add(d);
        }
        return parts;
    }

    public static String describeAll(List<Effect> effects, double points) {
        List<String> parts = lines(effects, points);
        return parts.isEmpty() ? "無" : String.join("、", parts);
    }
}
