package com.mmorpgcore.client;

import com.mmorpgcore.config.Effect;
import com.mmorpgcore.config.RpgSetting;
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

    private static final Map<String, String> VIRTUAL = Map.of(
            "melee_damage", "近戰傷害",
            "ranged_damage", "遠程傷害",
            "magic_damage", "魔法傷害",
            "night_damage", "夜間/地底傷害",
            "life_steal", "生命偷取",
            "xp_bonus", "經驗獲取");

    /**
     * 屬性名稱優先使用本模組語言檔 (mmorpgcore.attr.<屬性ID，冒號換成點>)，
     * 其次才是該屬性自己的翻譯；找不到對應屬性 (模組沒安裝) 時回傳 null。
     */
    private static String name(Effect e) {
        if (e.isVirtual()) return VIRTUAL.getOrDefault(e.virtualName(), e.virtualName());
        ResourceLocation rl = ResourceLocation.tryParse(e.attributeId());
        if (rl == null || BuiltInRegistries.ATTRIBUTE.getOptional(rl).isEmpty()) return null;

        String key = "mmorpgcore.attr." + e.attributeId().replace(':', '.');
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

    public static String describe(Effect e, double points) {
        String name = name(e);
        if (name == null) return null;

        double v = e.totalFor(points);
        boolean addValue = e.op() == AttributeModifier.Operation.ADD_VALUE;
        Double base = (!e.isVirtual() && addValue) ? RpgSetting.get().percentBase(e.attributeId()) : null;

        boolean percent = e.isVirtual() || !addValue || base != null;
        double shown = base != null ? v / base : v;
        String sign = v >= 0 ? "+" : "";
        return name + " " + sign + (percent ? trim(shown * 100.0) + "%" : trim(shown));
    }

    public static String describeAll(List<Effect> effects, double points) {
        List<String> parts = new ArrayList<>();
        for (Effect e : effects) {
            String d = describe(e, points);
            if (d != null) parts.add(d);
        }
        return parts.isEmpty() ? "無" : String.join("、", parts);
    }
}
