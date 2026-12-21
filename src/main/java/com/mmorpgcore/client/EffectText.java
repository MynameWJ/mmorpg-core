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

    public static String describe(Effect e, double points) {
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
