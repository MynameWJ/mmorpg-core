package com.mmorpgcore.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/** 檢查指令輸入的設定值，並轉成設定檔的寫法。型別以目前的值為準。 */
final class ConfigValue {
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]*)\"");

    private ConfigValue() {}

    static String normalize(String section, String key, String current, String input) {
        String in = input.trim();
        String cur = current.trim();
        if (in.isEmpty()) throw new IllegalArgumentException("沒有輸入數值");
        if (in.indexOf('\n') >= 0 || in.indexOf('\r') >= 0) throw new IllegalArgumentException("不能包含換行");
        if (cur.startsWith("[")) return list(key, in);

        String text = in.length() >= 2 && in.startsWith("\"") && in.endsWith("\"") ? in.substring(1, in.length() - 1) : in;
        if (text.indexOf('"') >= 0) throw new IllegalArgumentException("文字裡不能有雙引號");
        if (cur.equals("true") || cur.equals("false")) {
            String b = text.toLowerCase(Locale.ROOT);
            if (!b.equals("true") && !b.equals("false")) throw new IllegalArgumentException("這一項只能填 true 或 false");
            return b;
        }
        if (cur.startsWith("\"")) {
            Set<String> vars = formulaVars(key);
            if (vars != null) {
                try {
                    Expr.parse(text, vars);
                } catch (RuntimeException e) {
                    throw new IllegalArgumentException("公式錯誤：" + e.getMessage() + "；可用變數 " + vars);
                }
            }
            if (key.equals("level_mode") && !Set.of("player", "distance").contains(text)) {
                throw new IllegalArgumentException("只能填 player 或 distance");
            }
            if (key.equals("class_mode") && !RpgSetting.CLASS_MODES.contains(text)) {
                throw new IllegalArgumentException("只能填 auto、mage、archer、gunner 或 mage_gunner");
            }
            return "\"" + text + "\"";
        }
        double v = number(text);
        if (v < 0 && !key.startsWith("offset_") && !key.startsWith("late_")) throw new IllegalArgumentException("這一項不能是負數");
        if (section.equals("leveling") && key.equals("max_level") && (v < 1 || v > RpgSetting.LEVEL_LIMIT || v != Math.rint(v))) {
            throw new IllegalArgumentException("等級上限必須是 1 到 " + RpgSetting.LEVEL_LIMIT + " 的整數");
        }
        if (v == 0 && section.equals("difficulty") && Set.of("player", "normal", "elite", "boss").contains(key)) {
            throw new IllegalArgumentException("難度必須大於 0");
        }
        return text;
    }

    private static double number(String text) {
        double v;
        try {
            v = Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("\"" + text + "\" 不是數字");
        }
        if (Double.isNaN(v) || Double.isInfinite(v)) throw new IllegalArgumentException("\"" + text + "\" 不是有效的數字");
        return v;
    }

    /** 清單可寫成 [ "a", "b" ]，或用分號隔開：a; b。 */
    private static String list(String key, String in) {
        List<String> items = new ArrayList<>();
        if (in.startsWith("[")) {
            if (!in.endsWith("]")) throw new IllegalArgumentException("清單少了結尾的 ]");
            Matcher m = QUOTED.matcher(in);
            while (m.find()) items.add(m.group(1).trim());
            if (items.isEmpty() && !in.substring(1, in.length() - 1).isBlank()) {
                throw new IllegalArgumentException("清單裡的每一項都要加雙引號");
            }
        } else {
            for (String s : in.split(";")) {
                if (s.indexOf('"') >= 0) throw new IllegalArgumentException("用分號隔開時不需要雙引號");
                if (!s.isBlank()) items.add(s.trim());
            }
        }
        if (key.equals("recipe")) {
            if (items.size() != 9) throw new IllegalArgumentException("合成表必須剛好 9 格，空格填 \"\"");
            for (String s : items) {
                if (s.isEmpty() || s.startsWith("#")) continue;
                ResourceLocation rl = ResourceLocation.tryParse(s);
                if (rl == null || !BuiltInRegistries.ITEM.containsKey(rl)) throw new IllegalArgumentException("找不到物品 " + s);
            }
        }
        if (key.equals("start_stats")) {
            for (String s : items) if (!s.matches("[A-Za-z0-9_]+\\s*,\\s*\\d+")) throw new IllegalArgumentException("應為 \"屬性, 點數\"，例如 STR, 3");
        }
        if (key.equals("effects") || key.equals("per_level") || key.startsWith("lv_")) {
            for (String s : items) {
                Effect e;
                try {
                    e = Effect.parse(s);
                } catch (RuntimeException ex) {
                    throw new IllegalArgumentException("效果 \"" + s + "\" 格式錯誤，應為：屬性ID, 數值, 運算方式, 上限");
                }
                if (Double.isNaN(e.amount()) || Double.isInfinite(e.amount())) {
                    throw new IllegalArgumentException("效果 \"" + s + "\" 的數值無效");
                }
            }
        }
        return items.isEmpty() ? "[]" : "[\n  \"" + String.join("\",\n  \"", items) + "\"\n]";
    }

    private static Set<String> formulaVars(String key) {
        return switch (key) {
            case "xp_formula", "cost_formula", "points_per_level", "dps_formula", "damage_formula",
                    "armor_formula", "toughness_formula",
                    "protection_formula", "weapon_formula", "bow_formula", "spell_formula", "burst_formula", "crowd_formula" -> Set.of("level", "max_level");
            case "food_formula", "dish_formula" -> Set.of("nutrition", "saturation");
            case "combat_formula" -> Set.of("max_health", "mob_level", "player_level");
            default -> null;
        };
    }
}
