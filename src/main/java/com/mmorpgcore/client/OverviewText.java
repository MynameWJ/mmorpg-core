package com.mmorpgcore.client;

import static com.mmorpgcore.network.OverviewPayload.*;

import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.network.OverviewPayload;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** 「整體」分頁的文字：能力名稱、數字格式、滑鼠說明。 */
final class OverviewText {
    private OverviewText() {}

    static final String[] GROUPS = {"裝備", "飾品", "屬性點", "其他"};
    private static final int LINES = 22;

    /** 算法、公式、打折前的數字只給管理員看；玩家只要看到自己的結果。 */
    static boolean admin() { var p = net.minecraft.client.Minecraft.getInstance().player; return p != null && p.hasPermissions(2); }

    static String name(String key) {
        if (key.equals(CUT)) return "對同級怪減傷";
        if (key.startsWith(SWING)) return key.endsWith("boss") ? "普攻打 Boss" : "普攻打小怪";
        if (key.startsWith(DAMAGE)) return switch (key.substring(DAMAGE.length())) { case "MELEE" -> "近戰傷害"; case "RANGED" -> "弓箭傷害"; case "MAGIC" -> "法術傷害"; default -> "槍械傷害"; };
        String own = "mmorpgcore.attr." + key.replace(':', '.');
        if (I18n.exists(own)) return I18n.get(own);
        return BuiltInRegistries.ATTRIBUTE.getOptional(ResourceLocation.parse(key)).map(a -> Component.translatable(a.getDescriptionId()).getString()).orElse(key);
    }

    /** 顯示成百分比時要乘多少，0 = 直接顯示數字。 */
    private static double scale(String key) {
        if (key.startsWith(DAMAGE) || key.equals(CUT)) return 100;
        if (key.startsWith(SWING)) return 0;
        if (key.equals("minecraft:generic.attack_speed")) return 0; // 每秒幾下
        Double base = RpgSetting.get().percentBase(key);
        if (base != null) return 100 / base;
        return BuiltInRegistries.ATTRIBUTE.getOptional(ResourceLocation.parse(key)).filter(a -> a instanceof net.neoforged.neoforge.common.PercentageAttribute).isPresent() ? 100 : 0;
    }

    private static String num(double v) {
        double a = Math.abs(v);
        return EffectText.trim(a >= 100 ? Math.rint(v) : a >= 1 ? Math.rint(v * 10) / 10 : Math.rint(v * 100) / 100);
    }
    static String show(String key, double v) { double k = scale(key); return k > 0 ? num(v * k) + "%" : num(v); }
    static String signed(String key, double v) { return (v > 0 ? "+" : "") + show(key, v); }
    private static String percent(double v) { return (v > 0 ? "+" : "") + num(v * 100) + "%"; }

    /** 合計：傷害顯示「多幾 %」、減傷顯示「少幾 %」，其他顯示現在的數值。 */
    static double total(Row r) { return r.key().startsWith(DAMAGE) ? r.total(-1) - 1 : r.key().equals(CUT) ? 1 - r.total(-1) : r.value(); }

    /** 一格 = 拿掉這一組會少多少。 */
    static double cell(Row r, int group) {
        if (r.parts().stream().noneMatch(p -> p.group() == group)) return 0;
        double diff = r.total(-1) - r.total(group);
        return r.key().equals(CUT) ? -diff : diff;
    }

    /** 打折的那幾行是給管理員看的。 */
    private static boolean shown(Part p) { return admin() || !p.name().getString().endsWith("打折"); }

    private static String raw(String key, Part p) {
        if (key.equals(CUT)) return "少受 " + num(-p.amount() * 100) + "%";
        return p.op() == ADD ? signed(key, p.amount()) : percent(p.amount()) + (p.op() == TIMES && admin() ? " (再乘)" : "");
    }

    static List<Component> cellTip(Row r, int group) {
        List<Component> out = new ArrayList<>();
        out.add(Component.literal("§6" + name(r.key()) + "§7　" + GROUPS[group]));
        boolean any = false;
        for (Part p : r.parts()) if (p.group() == group && shown(p)) { any = true; out.add(line(p.name(), raw(r.key(), p))); }
        if (!any) out.add(Component.literal("§7這一類沒有加到"));
        else if (admin()) out.add(Component.literal("§7全部拿掉的話，會" + (cell(r, group) < 0 ? "多 " : "少 ") + show(r.key(), Math.abs(cell(r, group)))));
        return cut(out);
    }

    private static Component line(Component name, String text) {
        return Component.literal("§f").append(name).append(Component.literal("§r　" + (text.startsWith("-") ? "§c" : "§a") + text));
    }

    /** 合計的算法，照遊戲真正的順序寫。 */
    static List<Component> totalTip(Row r) {
        List<Component> out = new ArrayList<>();
        String key = r.key();
        if (!admin()) return simple(r);
        out.add(Component.literal("§6" + name(key) + "§7　怎麼算 (管理員)"));
        double add = 0, base = 0, cls = 0, dealt = 0;
        List<Double> times = new ArrayList<>();
        for (Part p : r.parts()) switch (p.op()) { case ADD -> add += p.amount(); case BASE -> base += p.amount(); case CLASS -> cls += p.amount(); case DEALT -> dealt += p.amount(); default -> times.add(1 + p.amount()); }
        if (key.equals(CUT)) {
            StringBuilder f = new StringBuilder("怪打 100 → ");
            double left = 100;
            for (Part p : r.parts()) if (p.amount() != 0) { left *= 1 + p.amount(); f.append(p.group() == GEAR ? "裝備擋掉 " : "主職再擋 ").append(num(-p.amount() * 100)).append("%，剩 ").append(num(left)).append("　"); }
            out.add(Component.literal("§f" + f));
            out.add(Component.literal("§7所以總共少受 " + num(100 - left) + "%"));
            return out;
        }
        if (key.startsWith(DAMAGE)) {
            StringBuilder f = new StringBuilder("(100% " + percent(add).replaceFirst("^([+-])", "$1 ") + ")");
            if (cls != 0) f.append(" × (100% ").append(percent(cls).replaceFirst("^([+-])", "$1 ")).append(")");
            if (dealt != 0) f.append(" × (100% ").append(percent(dealt).replaceFirst("^([+-])", "$1 ")).append(")");
            for (double t : times) f.append(" × ").append(EffectText.trim(Math.rint(t * 1000) / 1000));
            out.add(Component.literal("§f" + f + " = " + num(r.total(-1) * 100) + "%"));
            out.add(Component.literal("§7第一個括號：屬性點＋熟練" + (cls != 0 ? "；第二個：主職＋種族" : "")));
            for (Part p : r.parts()) out.add(line(p.name(), raw(key, p)));
            out.add(Component.literal("§7不含連打、偷襲、距離這類看情況的加成，也不含飾品打中時的加傷"));
            return cut(out);
        }
        StringBuilder f = new StringBuilder("(" + show(key, r.base()) + (add == 0 ? "" : (add < 0 ? " - " : " + ") + show(key, Math.abs(add))) + ")");
        if (base != 0) f.append(" × (100% ").append(percent(base).replaceFirst("^([+-])", "$1 ")).append(")");
        for (double t : times) f.append(" × ").append(EffectText.trim(Math.rint(t * 1000) / 1000));
        out.add(Component.literal("§f" + f + " = " + show(key, r.total(-1))));
        out.add(Component.literal("§7原本就有 " + show(key, r.base()) + "，再加上："));
        for (Part p : r.parts()) out.add(line(p.name(), raw(key, p)));
        if (key.startsWith(SWING)) {
            out.add(Component.literal("§7打同級、沒護甲、蓄滿力、沒暴擊。不含偷襲這類看情況的"));
            var p = net.minecraft.client.Minecraft.getInstance().player;
            double combo = p == null ? 0 : RpgSetting.get().virtualBonus(p.getData(com.mmorpgcore.data.ModAttachments.PLAYER_DATA), "combo");
            if (combo > 0 && r.parts().stream().noneMatch(x -> x.name().getString().equals(BARE))) out.add(Component.literal("§7連打疊滿再多 " + num(combo * 100) + "%，一下約 §f" + show(key, r.total(-1) * (1 + combo))));
        }
        if (key.equals("minecraft:generic.attack_speed")) out.add(Component.literal("§7數字是每秒最多揮幾下"));
        if (Math.abs(r.total(-1) - r.value()) > 1.0E-3 * Math.max(1, Math.abs(r.value()))) out.add(Component.literal("§e這個能力有上下限，實際是 " + show(key, r.value())));
        if (key.equals("minecraft:generic.attack_damage")) {
            int lv = level();
            out.add(Component.literal("§7你 " + lv + " 級，武器超過 " + num(RpgSetting.get().weaponLimit(lv)) + " 的攻擊力會打折"));
        }
        return cut(out);
    }

    /** 給玩家看的：現在是多少、哪些東西給的。 */
    private static List<Component> simple(Row r) {
        List<Component> out = new ArrayList<>();
        String key = r.key(), now = show(key, Math.abs(total(r)));
        if (key.startsWith(SWING)) {
            out.add(Component.literal("§6" + name(key) + "§7　一下約 §f" + now));
            var p = net.minecraft.client.Minecraft.getInstance().player;
            double combo = p == null ? 0 : RpgSetting.get().virtualBonus(p.getData(com.mmorpgcore.data.ModAttachments.PLAYER_DATA), "combo");
            if (combo > 0 && r.parts().stream().noneMatch(x -> x.name().getString().equals(BARE))) out.add(Component.literal("§7連打疊滿約 §f" + show(key, r.total(-1) * (1 + combo))));
            return out;
        }
        String word = key.equals(CUT) ? "少受 " : key.startsWith(DAMAGE) ? total(r) < 0 ? "少打 " : "多打 " : key.equals("minecraft:generic.attack_speed") ? "每秒最多揮 " : "現在 ";
        out.add(Component.literal("§6" + name(key) + "§7　" + word + "§f" + now));
        for (Part p : r.parts()) if (p.amount() != 0 && shown(p)) out.add(line(p.name(), raw(key, p)));
        return cut(out);
    }

    private static int level() {
        var p = net.minecraft.client.Minecraft.getInstance().player;
        return p == null ? 1 : p.getData(com.mmorpgcore.data.ModAttachments.PLAYER_DATA).getLevel();
    }

    /** 欄位標題：這一類的每一件各給什麼。 */
    static List<Component> groupTip(OverviewPayload now, int group) {
        Map<String, Component> names = new LinkedHashMap<>();
        Map<String, List<String>> gives = new LinkedHashMap<>();
        for (Row r : now.rows()) {
            if (r.key().equals(CUT) || r.key().startsWith(SWING)) continue;
            for (Part p : r.parts()) if (p.group() == group && shown(p)) {
                String id = p.name().getString();
                names.putIfAbsent(id, p.name());
                gives.computeIfAbsent(id, k -> new ArrayList<>()).add((p.amount() < 0 ? "§c" : "§a") + name(r.key()) + " " + raw(r.key(), p));
            }
        }
        List<Component> out = new ArrayList<>();
        out.add(Component.literal("§6" + GROUPS[group] + "加成" + (admin() ? "§7　每一格 = 拿掉這一類會少多少" : "")));
        gives.forEach((id, list) -> out.add(Component.literal("§f").append(names.get(id)).append(Component.literal("§r　" + String.join("§7、", list)))));
        if (group == TRINKET) for (Component c : now.silent()) out.add(Component.literal("§f").append(c).append(Component.literal("§r　§7效果看它自己的說明")));
        if (out.size() == 1) out.add(Component.literal("§7目前沒有"));
        return cut(out);
    }

    private static String more(double times) { return times < 1 ? "少打 §c" + num((1 - times) * 100) + "%" : "多打 §a" + num((times - 1) * 100) + "%"; }

    private static String times(double v) { return (v >= 1 ? "+" : "") + num((v - 1) * 100) + "%"; }

    static final String[] BY = {"打中", "飾品", "武器", "飾品武器"};

    static List<Component> lateTip(Late l, boolean boss, int kind) {
        List<Component> out = new ArrayList<>();
        out.add(Component.literal("§6" + (kind == BY_GEAR ? "武器、防具" : kind == BY_BOTH ? "飾品、武器、防具" : "飾品") + "打中時的加傷§7　" + (boss ? "打 Boss、玩家" : "打一般怪、菁英怪")));
        if (!admin()) {
            out.add(Component.literal(l.hits() == 0 ? "§7先打幾下怪就會顯示" : "§f" + (kind == BY_GEAR ? "武器、防具" : kind == BY_BOTH ? "飾品和武器" : "飾品") + "讓你" + more(l.given())));
            return out;
        }
        if (l.hits() == 0) {
            out.add(Component.literal("§7有些飾品和武器打中的瞬間才加傷，要打幾下才量得到"));
            out.add(Component.literal("§7可以打訓練假人" + (boss ? "，類型切到 Boss" : "")));
        } else {
            out.add(Component.literal("§f原本讓你" + more(l.raw())));
            if (l.raw() - l.given() > 0.005) out.add(Component.literal("§f打折後實際" + more(l.given())));
            if (l.high() - l.low() > 0.03 * Math.max(0.1, l.given())) out.add(Component.literal("§e每下不一定：" + times(l.low()) + "～" + times(l.high()) + "，上面是平均"));
            out.add(Component.literal("§7最近 " + l.hits() + " 下的平均"));
        }
        out.add(Component.literal("§7只對不死族、只對真 Boss、照對方血量扣的，打假人量不準，要打那種怪"));
        if (l.free() > 0) {
            String free = EffectText.trim(l.free());
            out.add(Component.literal("§b公式：原本 " + free + " 倍以內 = 全給"));
            out.add(Component.literal("§b超過時 = " + free + " × (原本倍數 ÷ " + free + ")^" + EffectText.trim(RpgSetting.get().latePower()) + "，每一下分開算"));
        }
        return out;
    }

    private static List<Component> cut(List<Component> lines) {
        if (lines.size() <= LINES) return lines;
        List<Component> out = new ArrayList<>(lines.subList(0, LINES - 1));
        out.add(Component.literal("§7…還有 " + (lines.size() - LINES + 1) + " 項"));
        return out;
    }
}
