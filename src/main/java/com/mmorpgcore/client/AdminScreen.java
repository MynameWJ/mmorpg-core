package com.mmorpgcore.client;

import com.mmorpgcore.config.ConfigFile;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.Effect;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.network.AdminConfigPayload;
import com.mmorpgcore.network.AdminEditPayload;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgRules;
import com.mmorpgcore.util.RpgTags;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * /rpg admin 管理介面：左邊分類、右邊設定。
 * 修改先留在客戶端 (金色)，按「套用」才送到伺服器驗證、存檔並立刻生效。
 */
public final class AdminScreen extends PanelScreen {
    private enum Page {
        DIFFICULTY("難度"), BATTLE("戰鬥平衡"), GROWTH("怪物成長"), SPAWN("怪物等級"), TIERS("怪物分級"), LEVELING("玩家全局設置"),
        STATS("能力數值"), CLASSES("主職能力"), JOBS("副職能力"), PROGRESS("熟練與經驗"), PARTY("組隊"), GEAR("裝備打折"), ITEMS("道具"), GUN_MAID("槍械與女僕"), PLAYERS("玩家管理"), ALL("全部設定");

        final String title;

        Page(String title) { this.title = title; }
    }

    private enum Type { NUMBER, PERCENT, BOOL, TEXT, MODE }

    /** 一列設定。mob = 屬於 mob_setting.toml。 */
    private record Row(boolean mob, String section, String key, String label, Type type, String step) {
        String id() { return (mob ? "mob|" : "setting|") + section + "|" + key; }
    }

    private static final int ROW_H = 19;
    private static final String MAID = "@e[type=touhou_little_maid:maid,limit=1,sort=nearest]";
    private static final List<String> CLASS_MODES = List.of("auto", "mage", "archer", "gunner", "mage_gunner");

    private static Page page = Page.DIFFICULTY;
    private static boolean allMob = true;
    private static String allSection = "";

    private final ConfigFile[] defaults = {ConfigManager.template(false).defaults(), ConfigManager.template(true).defaults()};
    private final List<Map<String, String>> docs = List.of(ConfigManager.template(false).docs(), ConfigManager.template(true).docs());
    private ConfigFile[] current;
    private final Map<String, AdminEditPayload.Edit> pending = new LinkedHashMap<>();
    private String status = "";
    private String search = "";
    private String target = "";
    private String amount = "10";
    private boolean confirmReset;
    private String statGroup = "stat";
    private String statId = "";

    // 道具頁
    private String ticket = RpgSetting.TICKETS.get(0);
    private String brush = "minecraft:paper";
    private String itemSearch = "";
    private String foundFor = "";
    private List<Item> found;

    // 文字輸入框：同一時間只有一個，畫在所屬的列上
    private EditBox box;
    private String editing = "";
    private Consumer<String> commit;

    private AdminScreen(AdminConfigPayload data) {
        super(Theme.lit("RPG 管理"));
        load(data);
    }

    /** 收到伺服器的設定內容。 */
    public static void receive(AdminConfigPayload data) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof AdminScreen open) open.load(data);
        else if (data.open()) mc.setScreen(new AdminScreen(data));
    }

    private void load(AdminConfigPayload data) {
        current = new ConfigFile[] {ConfigFile.parse(data.setting()), ConfigFile.parse(data.mob())};
        pending.clear();
        status = data.message();
    }

    // ================================================================== 數值存取
    private String raw(boolean mob, String section, String key) {
        AdminEditPayload.Edit e = pending.get((mob ? "mob|" : "setting|") + section + "|" + key);
        if (e != null) return e.value();
        String r = current[mob ? 1 : 0].getRaw(section, key);
        return r == null ? "" : flat(r);
    }

    private static String flat(String s) { return s.replaceAll("\\s*\\n\\s*", " ").trim(); }

    private void put(boolean mob, String section, String key, String value) {
        String id = (mob ? "mob|" : "setting|") + section + "|" + key;
        String old = current[mob ? 1 : 0].getRaw(section, key);
        status = "";
        if (old != null && same(flat(old), value)) pending.remove(id);
        else if (pending.size() < AdminEditPayload.MAX_EDITS || pending.containsKey(id)) {
            pending.put(id, new AdminEditPayload.Edit(mob, section, key, value));
        }
    }

    private double number(boolean mob, String section, String key) {
        try {
            return Double.parseDouble(raw(mob, section, key));
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    private static String plain(BigDecimal v) {
        return v.signum() == 0 ? "0" : v.stripTrailingZeros().toPlainString();
    }

    /** 顯示用文字：百分比乘 100，文字去掉引號。 */
    private String shown(Row r) {
        String v = raw(r.mob, r.section, r.key);
        try {
            if (r.type == Type.PERCENT) return plain(new BigDecimal(v).movePointRight(2)) + "%";
            if (r.type == Type.NUMBER) return plain(new BigDecimal(v));
        } catch (NumberFormatException e) {
            return v;
        }
        if (v.startsWith("[")) { // 清單顯示成 a; b
            ConfigFile f = new ConfigFile();
            f.put("a", "b", v);
            return String.join("; ", f.getStringList("a", "b", List.of()));
        }
        return unquote(v);
    }

    private static String unquote(String v) {
        return v.length() >= 2 && v.startsWith("\"") && v.endsWith("\"") ? v.substring(1, v.length() - 1) : v;
    }

    private void input(Row r, String text) {
        String in = text.trim();
        if (r.type == Type.TEXT) {
            boolean quoted = raw(r.mob, r.section, r.key).startsWith("\"");
            if (in.isEmpty() && raw(r.mob, r.section, r.key).startsWith("[")) in = "[]";
            if (!in.isEmpty()) put(r.mob, r.section, r.key, quoted ? "\"" + unquote(in) + "\"" : in);
            return;
        }
        try {
            BigDecimal v = new BigDecimal(in.replace("%", "").trim());
            if (r.type == Type.PERCENT) v = v.movePointLeft(2);
            if (v.signum() < 0 && !r.key.startsWith("offset_")) throw new NumberFormatException();
            put(r.mob, r.section, r.key, plain(v));
        } catch (NumberFormatException e) {
            status = "§c" + r.label + "：請輸入有效的數字";
        }
    }

    private void step(Row r, int dir) {
        try {
            BigDecimal step = new BigDecimal(r.step).multiply(BigDecimal.valueOf(hasShiftDown() ? 10L * dir : dir));
            BigDecimal v = new BigDecimal(raw(r.mob, r.section, r.key)).add(step).setScale(6, RoundingMode.HALF_UP);
            if (v.signum() < 0 && !r.key.startsWith("offset_")) v = BigDecimal.ZERO;
            if (r.section.equals("difficulty") && List.of("player", "normal", "elite", "boss").contains(r.key)) {
                v = v.max(new BigDecimal("0.05")); // 難度不能是 0
            }
            put(r.mob, r.section, r.key, plain(v));
        } catch (NumberFormatException e) {
            status = "§c目前的值不是數字，請直接點數值輸入";
        }
    }

    // ================================================================== 繪製
    @Override
    protected void draw(GuiGraphics g) {
        int sw = 72;
        Theme.text(g, "RPG 管理", PAD + 2, 8, Theme.GOLD);
        List<Page> pages = new ArrayList<>(List.of(Page.values()));
        if (!gun() && !maid()) pages.remove(Page.GUN_MAID); // 沒裝對應模組就不顯示
        if (!pages.contains(page)) page = Page.DIFFICULTY;
        int gap = Math.min(21, (h - PAD - 22) / pages.size()); // 分類多，視窗矮時排密一點
        int bh = Math.min(18, gap - 1);
        for (int i = 0; i < pages.size(); i++) {
            Page p = pages.get(i);
            int y = 22 + i * gap;
            boolean on = p == page;
            Theme.panel(g, PAD, y, sw, bh, on || over(PAD, y, sw, bh) ? Theme.PANEL_HI : Theme.PANEL, on ? Theme.GOLD : Theme.BORDER);
            String title = p != Page.GUN_MAID ? p.title : !maid() ? "槍械" : !gun() ? "女僕" : p.title;
            Theme.slim(g, title, PAD + 7, y + (bh - 8) / 2, sw - 10, on ? Theme.GOLD : Theme.TEXT, 0);
            hits.add(new Hit("page_" + p.name(), PAD, y, sw, bh, () -> open(p)));
        }

        int x = PAD + sw + PAD;
        int rw = w - x - PAD;
        int footer = h - PAD - 16;
        Theme.panel(g, x, PAD, rw, footer - PAD - 4, Theme.PANEL, Theme.BORDER);
        int cx = x + 6;
        int cw = rw - 12;
        int top = PAD + 5;
        int ch = footer - 4 - top - 5;
        switch (page) {
            case DIFFICULTY -> rows(g, difficultyRows(), cx, intro(g, "1.0 = 原版手感；實際倍率 = 怪物 ÷ 玩家", cx, top), cw, top + ch);
            case BATTLE -> rows(g, battleRows(), cx, intro(g, "被打多痛、裝備多有用、等級差的影響", cx, top), cw, top + ch);
            case GROWTH -> rows(g, growthRows(), cx, intro(g, "怪物升級後變多強；超過標準的強怪會加得比較少", cx, top), cw, top + ch);
            case PROGRESS -> rows(g, progressRows(), cx, intro(g, "熟練度加成與各種經驗來源", cx, top), cw, top + ch);
            case SPAWN -> drawSpawn(g, cx, top, cw, ch);
            case TIERS -> drawTiers(g, cx, top, cw, ch);
            case LEVELING -> rows(g, levelingRows(), cx, intro(g, "所有玩家共用，女僕的等級上限也相同", cx, top), cw, top + ch);
            case STATS -> drawStats(g, cx, top, cw, ch);
            case CLASSES -> rows(g, classRows(), cx, intro(g, "同一種效果升級時取代，不相加；多個效果用分號隔開", cx, top), cw, top + ch);
            case JOBS -> rows(g, jobRows(), cx, intro(g, "1 點副職經驗大約等於花 1 秒", cx, top), cw, top + ch);
            case PARTY -> rows(g, partyRows(), cx, intro(g, "多人打怪依傷害分經驗，隊友另有平分與加成", cx, top), cw, top + ch);
            case GEAR -> rows(g, gearRows(), cx, intro(g, "上限內完整發揮，超過的部分打折", cx, top), cw, top + ch);
            case GUN_MAID -> rows(g, gunMaidRows(), cx, intro(g, "槍械與女僕的能力隨等級成長", cx, top), cw, top + ch);
            case ITEMS -> drawItems(g, cx, top, cw, ch);
            case PLAYERS -> drawPlayers(g, cx, top, cw);
            case ALL -> drawAll(g, cx, top, cw, ch);
        }

        int n = pending.size();
        String hint = !status.isEmpty() ? status : n > 0 ? "§e" + n + " 項尚未套用" : "§7點數值可直接輸入，Shift + 按鈕 x10";
        Theme.slim(g, hint, x + 2, footer + 4, rw - 112, Theme.TEXT, 0);
        button(g, "revert", "取消修改", x + rw - 106, footer, 52, 16, n > 0, Theme.BORDER, () -> {
            stopEdit(false);
            pending.clear();
            status = "";
        });
        button(g, "apply", "套用", x + rw - 50, footer, 50, 16, n > 0 || commit != null, Theme.GREEN, this::apply);
    }

    private void apply() {
        status = "";
        stopEdit(true);
        if (pending.isEmpty() || status.startsWith("§c")) return;
        status = "§7套用中…";
        PacketDistributor.sendToServer(new AdminEditPayload(List.copyOf(pending.values())));
    }

    private void open(Page p) {
        status = "";
        stopEdit(true); // 輸入到一半的內容有錯時，訊息會留著
        page = p;
        scroll = 0;
        confirmReset = false;
    }

    private static boolean gun() { return ModCompat.gunInstalled(); }
    private static boolean maid() { return ModCompat.isLoaded(ModCompat.MAID); }

    private int intro(GuiGraphics g, String text, int x, int y) {
        Theme.slim(g, text, x, y, w - x - PAD * 2, Theme.SUB, 0);
        return y + 13;
    }

    private static Row num(boolean mob, String section, String key, String label, String step) {
        return new Row(mob, section, key, label, Type.NUMBER, step);
    }

    private static Row pct(boolean mob, String section, String key, String label, String step) {
        return new Row(mob, section, key, label, Type.PERCENT, step);
    }

    private static Row of(boolean mob, String section, String key, String label, Type type) {
        return new Row(mob, section, key, label, type, "1");
    }

    private static List<Row> difficultyRows() {
        return List.of(num(true, "difficulty", "player", "玩家強度", "0.05"), num(true, "difficulty", "normal", "一般怪", "0.05"),
                num(true, "difficulty", "elite", "菁英怪", "0.05"), num(true, "difficulty", "boss", "Boss", "0.05"));
    }

    /** 戰鬥平衡：等級差、裝備減傷、單下上限。 */
    private static List<Row> battleRows() {
        return List.of(num(true, "difficulty", "min_hits", "一般怪至少打幾下", "1"),
                pct(true, "difficulty", "suppression_per_level", "低等被壓制 (每級)", "0.005"),
                num(true, "difficulty", "burst_relief", "連續命中遞減強度", "0.1"),
                pct(true, "difficulty", "burst_relief_max", "連續命中遞減上限", "0.05"),
                pct(true, "difficulty", "burst_free", "一下多痛才算重擊", "0.05"),
                num(true, "difficulty", "fixed_damage_share", "反傷等固定傷害跟上怪物血量幾成", "0.1"),
                num(true, "difficulty", "burst_window", "幾秒內算連續命中", "0.5"),
                pct(true, "difficulty", "crowd_relief", "被圍毆減傷 (每多一隻)", "0.01"),
                pct(true, "difficulty", "crowd_relief_max", "被圍毆減傷上限", "0.05"),
                num(true, "difficulty", "standard_health", "標準玩家血量 (1 級)", "1"),
                num(true, "difficulty", "standard_health_per_level", "標準血量每級增加", "0.025"),
                pct(true, "tier.NORMAL", "max_hit", "爆炸單下最多扣血", "0.05"),
                pct(true, "tier.ELITE", "max_hit", "菁英單下最多扣血", "0.05"),
                pct(true, "tier.BOSS", "max_hit", "Boss 單下最多扣血", "0.05"),
                pct(true, "difficulty", "player_gear_soft", "玩家裝備完整擋傷", "0.05"),
                pct(true, "difficulty", "player_gear_rate", "玩家裝備超過算幾成", "0.05"),
                pct(true, "difficulty", "mob_gear_soft", "怪物裝備完整擋傷", "0.05"),
                pct(true, "difficulty", "mob_gear_rate", "怪物裝備超過算幾成", "0.05"),
                pct(true, "difficulty", "suppression_max_reduction", "壓制最多減少傷害", "0.05"),
                pct(true, "difficulty", "relief_per_level", "高等減傷 (每級)", "0.005"),
                pct(true, "difficulty", "relief_max", "高等減傷上限", "0.05"));
    }

    /** 怪物成長：血量與傷害隨等級增加多少。 */
    private static List<Row> growthRows() {
        boolean apothic = ModCompat.isLoaded(ModCompat.APOTHIC_ATTRIBUTES); // 兩種護甲公式各有一組傷害成長
        List<Row> out = new ArrayList<>(List.of(num(true, "mob_stats", "points_per_level", "怪物每級成長點數", "0.5"),
                pct(true, "difficulty", "excess_growth", "強怪超標吃幾成等級", "0.05"),
                pct(true, "difficulty", "weak_boost", "菁英低傷招式補強", "0.05"),
                pct(true, "difficulty", "body_variance", "一般怪體質差異", "0.01")));
        String[][] tiers = {{"NORMAL", "一般怪"}, {"ELITE", "菁英"}, {"BOSS", "Boss"}};
        for (String[] t : tiers) {
            String sec = "tier." + t[0];
            out.add(num(true, sec, apothic ? "damage_growth" : "vanilla_damage_growth", t[1] + "傷害成長", t[0].equals("NORMAL") ? "0.05" : "0.01"));
            if (!apothic) out.add(num(true, sec, "vanilla_damage_curve", t[1] + "傷害成長曲線", "0.05"));
            out.add(num(true, sec, "health_growth", t[1] + "血量成長", "0.05"));
            out.add(num(true, sec, "late_health", t[1] + "60 級後每級血量", "0.001"));
            out.add(num(true, sec, "late_damage", t[1] + "60 級後每級傷害", "0.001"));
            out.add(num(true, sec, "damage_reference", t[1] + "標準傷害", "1"));
            out.add(num(true, sec, "health_reference", t[1] + "標準血量", t[0].equals("BOSS") ? "50" : "1"));
            out.add(num(true, sec, "xp", t[1] + "經驗倍率", "0.1"));
        }
        return out;
    }

    /** 熟練度與經驗來源。 */
    private static List<Row> progressRows() {
        List<Row> out = new ArrayList<>();
        out.add(num(false, "proficiency", "max_level", "熟練度等級上限", "1"));
        out.add(of(false, "proficiency", "cost_formula", "熟練度升級公式", Type.TEXT));
        String[][] kinds = {{"melee", "近戰"}, {"ranged", "遠程"}, {"magic", "魔法"}};
        for (String[] k : kinds) {
            if (k[0].equals("magic") && !RpgSetting.get().magicMode()) continue;
            out.add(pct(false, "proficiency", "bonus_per_level_" + k[0], k[1] + "每級加成", "0.0025"));
            out.add(num(false, "proficiency", "exp_" + k[0], k[1] + "每次經驗", "0.5"));
        }
        out.addAll(List.of(of(false, "xp_sources", "combat_formula", "擊殺經驗公式", Type.TEXT),
                of(false, "xp_sources", "food_formula", "女僕料理經驗公式", Type.TEXT),
                num(false, "xp_sources", "mining_xp", "女僕挖礦經驗", "1"), num(false, "xp_sources", "mining_rich_xp", "女僕稀有礦經驗", "1"),
                num(false, "xp_sources", "farming_xp", "女僕收成經驗", "1"), num(false, "xp_sources", "breeding_xp", "女僕繁殖經驗", "1"),
                pct(false, "xp_sources", "life_xp_per_level", "女僕生活經驗每級增加", "0.01")));
        return out;
    }

    private static List<Row> levelingRows() {
        return List.of(num(false, "leveling", "max_level", "玩家等級上限", "1"),
                num(true, "general", "max_level", "怪物等級上限 (0=同玩家)", "1"),
                num(false, "leveling", "max_levels_per_gain", "單次最多升幾級", "1"),
                of(false, "leveling", "xp_formula", "升級經驗公式", Type.TEXT),
                of(false, "stat_points", "points_per_level", "每級屬性點", Type.TEXT),
                num(false, "stat_points", "damage_soft", "單一屬性幾點後傷害打折", "10"),
                pct(false, "stat_points", "damage_soft_rate", "打折後算幾成", "0.05"),
                of(false, "display", "tab_level", "Tab 列表顯示等級職業", Type.BOOL),
                of(false, "display", "give_handbook", "第一次進遊戲送冒險手冊", Type.BOOL),
                of(false, "general", "class_mode", "職業模式", Type.MODE));
    }

    /** 主職能力：每個職業的效果清單，以及共用的細節數值。 */
    private static List<Row> classRows() {
        List<Row> out = new ArrayList<>();
        RpgSetting s = RpgSetting.get();
        for (String id : s.activeClasses()) abilityRows(out, "class." + id, s.className(id), s.classDef(id).abilities());
        for (RpgSetting.Knob k : RpgSetting.ABILITY) if (!k.key().startsWith("serve") && !k.key().startsWith("dish") && !k.key().startsWith("sense")) out.add(knob("ability", k));
        return out;
    }

    private static List<Row> jobRows() {
        List<Row> out = new ArrayList<>();
        RpgSetting s = RpgSetting.get();
        for (String id : RpgRules.JOBS) abilityRows(out, "job." + id, s.jobName(id), s.job(id).abilities());
        out.add(num(false, "life", "focus_max_level", "專精等級上限", "1"));
        out.add(num(false, "life", "other_max_level", "其他副職等級上限", "1"));
        out.add(of(false, "life", "cost_formula", "副職升級公式", Type.TEXT));
        out.add(of(false, "life", "dish_formula", "吃料理經驗公式", Type.TEXT));
        out.add(of(false, "life", "extra_dishes", "手動加入料理", Type.TEXT));
        out.add(of(false, "life", "exclude_dishes", "不算料理", Type.TEXT));
        for (RpgSetting.Knob k : RpgSetting.LIFE) out.add(knob("life", k));
        for (RpgSetting.Knob k : RpgSetting.ABILITY) if (k.key().startsWith("serve") || k.key().startsWith("dish") || k.key().startsWith("sense")) out.add(knob("ability", k));
        return out;
    }

    private static Row knob(String section, RpgSetting.Knob k) {
        return k.value() <= 1 ? pct(false, section, k.key(), k.label(), "0.01") : num(false, section, k.key(), k.label(), "1");
    }

    private static void abilityRows(List<Row> out, String sec, String name, RpgSetting.Abilities a) {
        out.add(of(false, sec, sec.startsWith("class.") ? "effects" : "per_level", name + (sec.startsWith("class.") ? "固定效果" : "每級效果"), Type.TEXT));
        for (int lv : a.steps().keySet()) out.add(of(false, sec, "lv_" + lv, name + " Lv." + lv, Type.TEXT));
    }

    private static List<Row> partyRows() {
        return List.of(of(false, "party", "enabled", "啟用組隊", Type.BOOL),
                num(false, "party", "max_size", "一隊最多幾人", "1"),
                pct(false, "party", "bonus_per_member", "每多一人總經驗增加", "0.05"),
                num(false, "party", "range", "沒動手的隊友距離 (格)", "8"),
                pct(false, "party", "equal_share", "平均分的比例", "0.05"),
                pct(false, "party", "heal_weight", "補滿隊友等於打掉怪物", "0.05"),
                pct(false, "party", "min_share", "最低傷害門檻", "0.01"),
                of(false, "party", "friendly_fire", "預設友傷 (隊長可改)", Type.BOOL));
    }

    private static List<Row> gearRows() {
        return List.of(of(false, "gear", "enabled", "啟用裝備打折", Type.BOOL),
                of(false, "gear", "armor_formula", "盔甲上限", Type.TEXT),
                of(false, "gear", "toughness_formula", "盔甲強度上限", Type.TEXT),
                of(false, "gear", "protection_formula", "保護附魔上限", Type.TEXT),
                of(false, "gear", "weapon_formula", "近戰武器上限", Type.TEXT),
                of(false, "gear", "bow_formula", "弓箭上限", Type.TEXT),
                of(false, "gear", "spell_formula", "法術單下上限", Type.TEXT),
                of(false, "gear", "burst_formula", "每秒傷害標準線", Type.TEXT),
                num(false, "gear", "burst_seconds", "標準線算幾秒 (0 = 關閉)", "1"),
                num(false, "gear", "late_boost_free", "打 Boss：飾品最多幾倍不打折 (0 = 關閉)", "0.05"),
                num(false, "gear", "late_boost_free_trinket", "同上，戴著七咒戒的人", "0.5"),
                num(false, "gear", "late_health_free", "其他模組飾品血量最多幾倍不打折", "0.1"),
                num(false, "gear", "late_boost_power", "飾品超過倍數發揮程度", "0.05"),
                num(false, "gear", "late_boost_free_mob", "打一般怪：飾品最多幾倍不打折 (0 = 關閉)", "0.5"),
                num(false, "gear", "late_extra_least", "飾品追加傷害用完額度時，主攻擊至少剩幾倍", "0.05"),
                num(false, "gear", "trinket_heal", "戰鬥中飾品每秒最多回血 (0 = 不限)", "0.005"),
                num(false, "gear", "trinket_heal_effects", "飾品給的再生也算回血 (1 = 算)", "1"),
                num(false, "gear", "trinket_total_mob", "飾品總輸出最多幾倍：一般怪 (0 = 關閉)", "0.1"),
                num(false, "gear", "trinket_total_boss", "飾品總輸出最多幾倍：Boss、玩家 (0 = 關閉)", "0.1"),
                num(false, "gear", "trinket_guard", "飾品減傷、閃避、補血最多抵幾成 (0 = 不限)", "0.05"),
                num(false, "gear", "trinket_revive", "飾品救命後最多剩幾成血 (1 = 不限)", "0.05"),
                num(false, "gear", "trinket_shield", "飾品護盾最多幾成血量 (1 = 不限)", "0.05"),
                num(false, "gear", "trinket_weaken_player", "飾品能讓玩家虛弱 (0 = 不能)", "1"),
                num(false, "gear", "trinket_cooldown", "飾品不能縮短無敵時間 (1 = 開)", "1"),
                of(false, "gear", "crowd_formula", "清怪標準線 (0 = 關閉)", Type.TEXT),
                num(false, "gear", "crowd_power", "清怪超過線發揮程度", "0.05"),
                num(false, "gear", "excess_power", "防具超過發揮程度", "0.05"),
                num(false, "gear", "weapon_excess_power", "武器法術超過發揮程度", "0.05"),
                pct(false, "gear", "mob_wear", "耐久隨怪物等級加快", "0.05"));
    }

    private static List<Row> gunMaidRows() {
        List<Row> out = new ArrayList<>();
        if (gun()) {
            out.addAll(List.of(of(false, "gun", "enabled", "啟用槍械平衡", Type.BOOL),
                    of(false, "gun", "dps_formula", "槍械每秒傷害", Type.TEXT),
                    num(false, "gun", "quality_spread", "好槍與爛槍差距", "0.05"),
                    of(false, "gun", "top_packs", "最強槍的基準槍包", Type.TEXT),
                    num(false, "gun", "soft_max", "軟上限從多少開始", "0.05"),
                    num(false, "gun", "soft_min", "軟下限從多少開始", "0.05"),
                    pct(false, "gun", "soft_rate", "超過上下限算幾成", "0.05"),
                    pct(false, "gun", "ammo_return", "命中回收彈藥", "0.05")));
            Map<String, String> names = Map.of("pistol", "手槍", "smg", "衝鋒槍", "rifle", "步槍", "dmr", "精確射手步槍",
                    "shotgun", "霰彈槍", "sniper", "狙擊槍", "mg", "機槍", "rpg", "發射器");
            for (String type : RpgSetting.GUN_TYPES.keySet()) {
                out.add(num(false, "gun", type + "_bonus", names.get(type) + "加成", "0.05"));
            }
            for (String type : RpgSetting.GUN_TYPES.keySet()) {
                out.add(num(false, "gun", type + "_reference", names.get(type) + "標準 (0=自動)", "5"));
            }
        }
        if (maid()) out.addAll(List.of(of(false, "maid", "enabled", "啟用女僕等級", Type.BOOL),
                num(false, "maid", "xp_min", "女僕經驗資質下限", "0.05"),
                num(false, "maid", "xp_max", "女僕經驗資質上限", "0.05"),
                of(false, "maid", "damage_formula", "女僕傷害成長", Type.TEXT),
                num(false, "maid", "health_per_level", "女僕每級生命", "0.1"),
                num(false, "maid", "armor_per_level", "女僕每級護甲", "0.01")));
        return out;
    }

    // ---------------- 設定列 ----------------
    /** 只有用得到的模組裝了才有意義的選項：七咒類道具、飾品欄。沒裝就不顯示，設定值照樣留著。 */
    private boolean shown(String key) {
        return switch (key) {
            case "fixed_damage_share", "late_boost_free_trinket", "trinket_mods", "full_pain_items" ->
                    current[1].getStringList("difficulty", "trinket_mods", com.mmorpgcore.config.RpgMobSetting.DEFAULT_TRINKETS).stream().anyMatch(ModCompat::isLoaded);
            case "late_boost_free", "late_health_free", "late_boost_power", "late_boost_free_mob", "late_extra_least", "trinket_heal", "trinket_heal_effects", "trinket_guard", "trinket_revive", "trinket_shield", "trinket_cooldown", "trinket_total_mob", "trinket_total_boss", "trinket_weaken_player" -> ModCompat.isLoaded("curios") || ModCompat.isLoaded("accessories");
            default -> true;
        };
    }
    private List<Row> drawn = List.of();
    /** 自動測試用：目前這頁有沒有列出這個選項。 */
    public boolean lists(String key) { return drawn.stream().anyMatch(r -> r.key.equals(key)); }

    private void rows(GuiGraphics g, List<Row> all, int x, int y, int rw, int bottom) {
        List<Row> list = all.stream().filter(r -> shown(r.key)).toList();
        drawn = list;
        int vh = bottom - y;
        scrollArea(g, x, y, rw, vh, list.size() * ROW_H);
        clip(g, x, y, rw, vh);
        int inner = scrollMax > 0 ? rw - 6 : rw;
        for (int i = 0; i < list.size(); i++) {
            int ry = y + i * ROW_H - scroll;
            if (ry + ROW_H > y && ry < bottom) row(g, list.get(i), x, ry, inner, y, bottom);
        }
        g.disableScissor();
    }

    private void row(GuiGraphics g, Row r, int x, int y, int rw, int top, int bottom) {
        boolean visible = y >= top - 2 && y + ROW_H <= bottom + 4; // 被捲軸切掉一半的列不能點
        boolean changed = pending.containsKey(r.id());
        int cw = r.type == Type.TEXT ? Math.min(190, rw * 3 / 5) : Math.min(112, rw * 11 / 20);
        int cx = x + rw - cw - 16;
        if (visible && over(x, y, rw, ROW_H - 1)) {
            Theme.round(g, x - 2, y, rw + 2, ROW_H - 1, 0x30FFFFFF);
            if (mx < cx) tooltip = help(r);
        }
        Theme.slim(g, r.label, x, y + 5, cx - x - 4, changed ? Theme.GOLD : Theme.TEXT, 0);
        switch (r.type) {
            case BOOL -> {
                boolean on = raw(r.mob, r.section, r.key).equals("true");
                button(g, r.id(), on ? "開啟" : "關閉", cx, y + 1, cw, 16, visible, on ? Theme.GREEN : Theme.BORDER,
                        () -> put(r.mob, r.section, r.key, String.valueOf(!on)));
            }
            case MODE -> {
                String mode = unquote(raw(r.mob, r.section, r.key));
                button(g, r.id(), modeName(mode), cx, y + 1, cw, 16, visible, Theme.BORDER, () -> put(r.mob, r.section, r.key,
                        "\"" + CLASS_MODES.get((CLASS_MODES.indexOf(mode) + 1) % CLASS_MODES.size()) + "\""));
            }
            case TEXT -> field(g, r.id(), shown(r), cx, y + 1, cw, 16, visible, t -> input(r, t), null);
            default -> {
                button(g, r.id() + "-", "-", cx, y + 1, 16, 16, visible, Theme.BORDER, () -> {
                    stopEdit(true);
                    step(r, -1);
                });
                field(g, r.id(), shown(r), cx + 18, y + 1, cw - 36, 16, visible, t -> input(r, t), null);
                button(g, r.id() + "+", "+", cx + cw - 16, y + 1, 16, 16, visible, Theme.BORDER, () -> {
                    stopEdit(true);
                    step(r, 1);
                });
            }
        }
        String def = defaults[r.mob ? 1 : 0].getRaw(r.section, r.key);
        if (def == null || same(flat(def), raw(r.mob, r.section, r.key))) return;
        button(g, r.id() + "~", "↺", cx + cw + 2, y + 1, 14, 16, visible, Theme.BORDER, () -> {
            stopEdit(false);
            put(r.mob, r.section, r.key, flat(def));
        });
        if (visible && over(cx + cw + 2, y + 1, 14, 16)) tooltip = List.of(Theme.lit("還原預設值：" + unquote(flat(def))));
    }

    private static boolean same(String a, String b) {
        if (a.equals(b)) return true;
        try {
            return new BigDecimal(a).compareTo(new BigDecimal(b)) == 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String modeName(String mode) {
        return switch (mode) {
            case "mage" -> "法師";
            case "archer" -> "弓箭手";
            case "gunner" -> "神槍手";
            case "mage_gunner" -> "法師 + 神槍手";
            default -> "自動偵測模組";
        };
    }

    private List<Component> help(Row r) {
        List<Component> out = new ArrayList<>();
        out.add(Theme.lit("§6" + r.label));
        String doc = docs.get(r.mob ? 1 : 0).getOrDefault(r.section + "|" + r.key, "");
        if (Theme.chinese()) for (String line : doc.split("\n")) { // 設定檔註解只有中文
            if (!line.isBlank()) out.add(Theme.lit("§7" + line.trim()));
        }
        out.add(Theme.lit("§8[" + r.section + "] " + r.key));
        return out;
    }

    // ---------------- 怪物等級 ----------------
    private void drawSpawn(GuiGraphics g, int x, int y, int rw, int ch) {
        boolean distance = unquote(raw(true, "spawn", "level_mode")).equals("distance");
        int half = (rw - 4) / 2;
        card(g, "mode_player", "依附近玩家", "跟著玩家等級生成", x, y, half, !distance, "\"player\"");
        card(g, "mode_distance", "依離出生點距離", "越往外走等級越高", x + half + 4, y, rw - half - 4, distance, "\"distance\"");
        List<Row> list = new ArrayList<>();
        String text;
        if (distance) {
            list.add(num(true, "spawn", "distance_start", "新手區範圍 (格)", "50"));
            list.add(num(true, "spawn", "distance_zone", "每一圈多寬 (格)", "50"));
            list.add(num(true, "spawn", "distance_levels", "每圈提高幾級", "0.5"));
            list.add(num(true, "spawn", "distance_random", "隨機上下幾級", "1"));
            list.add(of(true, "spawn", "dimension_bonus", "各維度加級", Type.TEXT));
            double start = number(true, "spawn", "distance_start");
            double zone = Math.max(1.0, number(true, "spawn", "distance_zone"));
            double per = number(true, "spawn", "distance_levels");
            double low = number(true, "general", "min_level");
            double high = number(true, "general", "max_level");
            text = per <= 0 ? "每圈 0 級：全世界都是最低等級" : String.format(Locale.ROOT, "%.0f 格內 Lv.%.0f，約 %.0f 格外 Lv.%.0f",
                    start, low, start + Math.max(0, Math.ceil((high - low) / per) - 1) * zone, high);
        } else {
            list.add(num(true, "spawn", "player_scan_radius", "偵測玩家範圍 (格)", "8"));
            list.add(num(true, "spawn", "offset_min", "最低相差幾級", "1"));
            list.add(num(true, "spawn", "offset_max", "最高相差幾級", "1"));
            list.add(num(true, "spawn", "no_player_distance_per_level", "沒玩家時幾格一級", "10"));
            list.add(num(true, "spawn", "no_player_random_extra", "沒玩家時隨機加級", "1"));
            text = String.format(Locale.ROOT, "例：玩家 20 級，附近生成 Lv.%.0f ~ Lv.%.0f",
                    20 + number(true, "spawn", "offset_min"), 20 + number(true, "spawn", "offset_max"));
        }
        list.add(num(true, "general", "min_level", "怪物最低等級", "1"));
        list.add(num(true, "general", "max_level", "怪物最高等級", "1"));
        list.add(of(true, "general", "enabled", "啟用怪物等級", Type.BOOL));
        list.add(of(true, "general", "show_level_name", "頭頂顯示等級", Type.BOOL));
        Theme.slim(g, text, x, y + 35, rw, Theme.GREEN, 0);
        rows(g, list, x, y + 47, rw, y + ch);
    }

    private void card(GuiGraphics g, String id, String title, String sub, int x, int y, int cw, boolean on, String value) {
        Theme.panel(g, x, y, cw, 30, on || over(x, y, cw, 30) ? Theme.PANEL_HI : Theme.SLOT, on ? Theme.GOLD : Theme.BORDER);
        Theme.center(g, title, x + cw / 2, y + 5, on ? Theme.GOLD : Theme.TEXT);
        Theme.slim(g, sub, x + cw / 2, y + 17, cw - 6, Theme.SUB, 1);
        hits.add(new Hit(id, x, y, cw, 30, () -> {
            stopEdit(true);
            scroll = 0;
            put(true, "spawn", "level_mode", value);
        }));
    }

    // ---------------- 能力數值 ----------------
    private List<String> effectList(String section) {
        ConfigFile f = new ConfigFile();
        f.put("a", "b", raw(false, section, "effects"));
        return new ArrayList<>(f.getStringList("a", "b", List.of()));
    }

    private void setEffects(String section, List<String> list) {
        String value = list.isEmpty() ? "[]" : "[ \"" + String.join("\", \"", list) + "\" ]";
        // 設定檔是多行寫法，內容相同就視為沒有修改
        ConfigFile f = new ConfigFile();
        f.put("a", "b", current[0].getRaw(section, "effects"));
        if (f.getStringList("a", "b", List.of()).equals(list)) value = flat(current[0].getRaw(section, "effects"));
        put(false, section, "effects", value);
    }

    private static String write(Effect e, double amount, double max) {
        return e.attributeId() + ", " + plain(round(amount)) + ", " + e.op().name() + (Double.isNaN(max) ? "" : ", " + plain(round(max)));
    }

    private static BigDecimal round(double v) { return BigDecimal.valueOf(v).setScale(7, RoundingMode.HALF_UP); }

    /** amount / max 傳 null 代表不變。一定要讀最新內容，連續改兩格才不會互相蓋掉。 */
    private void setEffect(String section, int index, Double amount, Double max) {
        List<String> list = effectList(section);
        if (index >= list.size()) return;
        Effect e = Effect.parse(list.get(index));
        list.set(index, write(e, amount == null ? e.amount() : amount, max == null ? e.max() : max));
        setEffects(section, list);
    }

    private void drawStats(GuiGraphics g, int x, int y, int rw, int ch) {
        RpgSetting s = RpgSetting.get();
        List<String> groups = List.of("level_bonus", "stat", "race");
        String[] names = {"每級自動", "屬性點", "種族"};
        int gw = (rw - 6) / 3;
        for (int i = 0; i < 3; i++) {
            String id = groups.get(i);
            button(g, "stats_" + id, names[i], x + i * (gw + 3), y, gw, 16, true, id.equals(statGroup) ? Theme.GOLD : Theme.PANEL_HI, () -> {
                stopEdit(true);
                statGroup = id;
                statId = "";
                scroll = 0;
            });
        }
        List<String> ids = switch (statGroup) {
            case "stat" -> s.stats().stream().map(RpgSetting.StatDef::id).toList();
            case "race" -> RpgRules.RACES;
            default -> List.of();
        };
        int top = y + 20;
        if (!ids.isEmpty()) {
            if (!ids.contains(statId)) statId = ids.get(0);
            int cw = Math.min(58, (rw - 3 * (ids.size() - 1)) / ids.size());
            for (int i = 0; i < ids.size(); i++) {
                String id = ids.get(i);
                String name = unquote(raw(false, statGroup + "." + id, "display_name"));
                button(g, "stats_" + statGroup + "_" + id, Theme.fit(name, cw - 4), x + i * (cw + 3), top, cw, 16, true,
                        id.equals(statId) ? Theme.GOLD : Theme.PANEL_HI, () -> {
                            stopEdit(true);
                            statId = id;
                            scroll = 0;
                        });
            }
            top += 20;
        }
        String section = ids.isEmpty() ? statGroup : statGroup + "." + statId;
        String unit = statGroup.equals("stat") ? "每 1 點" : statGroup.equals("level_bonus") ? "每 1 級" : "固定";
        int right = x + rw - 6;
        int capX = right - 16 - 58;
        int valX = capX - 6 - 96;
        Theme.text(g, "能力 (沒裝的模組不顯示)", x, top + 2, Theme.SUB);
        Theme.text(g, unit, valX + 18, top + 2, Theme.SUB);
        Theme.text(g, "總量上限", capX, top + 2, Theme.SUB);
        top += 13;

        List<String> list = effectList(section);
        ConfigFile d = new ConfigFile();
        String defRaw = defaults[0].getRaw(section, "effects");
        d.put("a", "b", defRaw == null ? "[]" : defRaw);
        List<String> def = d.getStringList("a", "b", List.of());
        List<Integer> show = new ArrayList<>();
        List<Effect> parsed = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            try {
                Effect e = Effect.parse(list.get(i));
                parsed.add(e);
                if (EffectText.name(e) != null) show.add(i);
            } catch (RuntimeException e) {
                parsed.add(null);
            }
        }
        int vh = y + ch - top;
        scrollArea(g, x, top, rw, vh, (show.size() + 1) * ROW_H);
        clip(g, x, top, rw, vh);
        for (int k = 0; k <= show.size(); k++) {
            int ry = top + k * ROW_H - scroll;
            if (ry + ROW_H <= top || ry >= top + vh) continue;
            boolean visible = ry >= top - 2 && ry + ROW_H <= top + vh + 4;
            if (k == show.size()) { // 最後一列：自己加新的能力
                Theme.text(g, "新增能力", x, ry + 5, Theme.SUB);
                field(g, "stats_add", "", x + 48, ry + 1, right - x - 64, 16, visible, t -> addEffect(section, t), null);
                if (visible && over(x, ry, rw, ROW_H)) {
                    tooltip = List.of(Theme.lit("格式：屬性ID, 數值"), Theme.lit("§7例：minecraft:generic.luck, 0.1"));
                }
                continue;
            }
            int index = show.get(k);
            Effect e = parsed.get(index);
            double scale = EffectText.percentScale(e);
            double unitScale = scale > 0.0 ? scale : 1.0;
            String end = scale > 0.0 ? "%" : "";
            boolean changed = index >= def.size() || !sameEffect(def.get(index), e);
            Theme.slim(g, EffectText.name(e), x, ry + 5, valX - x - 4, changed ? Theme.GOLD : Theme.TEXT, 0);
            if (visible && over(x, ry, valX - x, ROW_H)) tooltip = List.of(Theme.lit(EffectText.name(e)), Theme.lit("§8" + e.attributeId()));
            String key = "eff|" + section + "|" + index;
            double step = Math.pow(10, Math.floor(Math.log10(Math.max(1.0E-6, Math.abs(e.amount()) * 1.0001)) - 0.3)) / 2; // 約 1/10
            button(g, key + "-", "-", valX, ry + 1, 16, 16, visible, Theme.BORDER, () -> {
                stopEdit(true);
                bump(section, index, -step);
            });
            field(g, key, exact(e.amount() * unitScale) + end, valX + 18, ry + 1, 60, 16, visible, t -> {
                Double v = parse(t);
                if (v != null) setEffect(section, index, v / unitScale, null);
            }, null);
            button(g, key + "+", "+", valX + 80, ry + 1, 16, 16, visible, Theme.BORDER, () -> {
                stopEdit(true);
                bump(section, index, step);
            });
            field(g, key + "|max", Double.isNaN(e.max()) ? "無" : exact(e.max() * unitScale) + end, capX, ry + 1, 58, 16, visible, t -> {
                if (t.isBlank() || t.trim().equals("無")) setEffect(section, index, null, Double.NaN);
                else {
                    Double v = parse(t);
                    if (v != null) setEffect(section, index, null, v <= 0 ? Double.valueOf(Double.NaN) : Double.valueOf(v / unitScale));
                }
            }, null);
            if (visible && over(capX, ry + 1, 58, 16)) tooltip = List.of(Theme.lit("點再多也不會超過這個值"), Theme.lit("§7填 0 或「無」= 不限制"));
            if (!changed || index >= def.size()) continue;
            button(g, key + "~", "↺", right - 14, ry + 1, 14, 16, visible, Theme.BORDER, () -> {
                stopEdit(false);
                List<String> next = effectList(section);
                next.set(index, def.get(index));
                setEffects(section, next);
            });
            if (visible && over(right - 14, ry + 1, 14, 16)) tooltip = List.of(Theme.lit("還原預設值"));
        }
        g.disableScissor();
    }

    private void bump(String section, int index, double step) {
        Effect now = Effect.parse(effectList(section).get(index));
        setEffect(section, index, now.amount() + (hasShiftDown() ? step * 10 : step), null);
    }

    private static String exact(double v) {
        return plain(BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP));
    }

    private static boolean sameEffect(String text, Effect e) {
        Effect d = Effect.parse(text);
        return d.attributeId().equals(e.attributeId()) && d.op() == e.op() && Math.abs(d.amount() - e.amount()) < 1.0E-7
                && (Double.isNaN(d.max()) ? Double.isNaN(e.max()) : Math.abs(d.max() - e.max()) < 1.0E-7);
    }

    private Double parse(String text) {
        try {
            return new BigDecimal(text.replace("%", "").trim()).doubleValue();
        } catch (NumberFormatException ex) {
            status = "§c請輸入有效的數字";
            return null;
        }
    }

    private void addEffect(String section, String text) {
        if (text.isBlank()) return;
        try {
            Effect e = Effect.parse(text);
            if (EffectText.name(e) == null) throw new IllegalArgumentException();
            List<String> list = effectList(section);
            list.add(write(e, e.amount(), e.max()));
            setEffects(section, list);
        } catch (RuntimeException ex) {
            status = "§c找不到這個能力，格式：屬性ID, 數值";
        }
    }

    // ---------------- 怪物分級 ----------------
    private List<String> tierList(String tier) {
        ConfigFile f = new ConfigFile();
        f.put("a", "b", raw(true, "tier_list", tier));
        return new ArrayList<>(f.getStringList("a", "b", List.of()));
    }

    private static boolean bossTag(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && BuiltInRegistries.ENTITY_TYPE.getOptional(rl).map(t -> t.is(RpgTags.BOSSES)).orElse(false);
    }

    private static String mobName(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? id : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).map(t -> t.getDescription().getString()).orElse(id);
    }

    private void setTier(String id, String tier) {
        put(true, "mob_enabled", id, String.valueOf(!tier.equals("off")));
        if (tier.equals("off")) return;
        for (String t : List.of("normal", "elite", "boss")) {
            List<String> ids = tierList(t);
            boolean changed = ids.removeIf(id::equals);
            if (t.equals(tier) && (!t.equals("normal") || bossTag(id))) changed |= ids.add(id);
            if (changed) put(true, "tier_list", t, ids.isEmpty() ? "[]" : "[ \"" + String.join("\", \"", ids) + "\" ]");
        }
    }

    private void drawTiers(GuiGraphics g, int x, int y, int rw, int ch) {
        Theme.text(g, "搜尋", x, y + 4, Theme.SUB);
        field(g, "search", search, x + 26, y, rw - 26, 16, true, null, t -> {
            search = t;
            scroll = 0;
        });
        String find = search.trim().toLowerCase(Locale.ROOT);
        List<String> ids = new ArrayList<>();
        for (String id : current[1].section("mob_enabled").keySet()) {
            if (find.isEmpty() || id.contains(find) || mobName(id).toLowerCase(Locale.ROOT).contains(find)) ids.add(id);
        }
        List<String> elite = tierList("elite");
        List<String> boss = tierList("boss");
        List<String> normal = tierList("normal");
        String[] keys = {"normal", "elite", "boss", "off"};
        String[] names = {"一般", "菁英", "Boss", "關"};
        int top = y + 20;
        int vh = y + ch - top;
        scrollArea(g, x, top, rw, vh, ids.size() * ROW_H);
        if (ids.isEmpty()) Theme.center(g, "找不到符合的生物", x + rw / 2, top + 20, Theme.SUB);
        clip(g, x, top, rw, vh);
        for (int i = 0; i < ids.size(); i++) {
            int ry = top + i * ROW_H - scroll;
            if (ry + ROW_H <= top || ry >= top + vh) continue;
            String id = ids.get(i);
            boolean visible = ry >= top - 2 && ry + ROW_H <= top + vh + 4;
            String now = !raw(true, "mob_enabled", id).equals("true") ? "off" : normal.contains(id) ? "normal"
                    : elite.contains(id) ? "elite" : boss.contains(id) || bossTag(id) ? "boss" : "normal";
            int bx = x + rw - 6 - 4 * 32;
            Theme.slim(g, mobName(id), x, ry + 5, bx - x - 4, now.equals("off") ? Theme.DIM : Theme.TEXT, 0);
            if (visible && over(x, ry, bx - x, ROW_H)) tooltip = List.of(Theme.lit(mobName(id)), Theme.lit("§7" + id));
            for (int k = 0; k < 4; k++) {
                String tier = keys[k];
                int tx = bx + k * 32;
                button(g, "tier_" + id + "_" + tier, names[k], tx, ry + 1, 31, 16, visible, Theme.PANEL_HI, () -> setTier(id, tier));
                if (!tier.equals(now)) continue;
                Theme.panel(g, tx, ry + 1, 31, 16, 0xFF4A3D1C, Theme.GOLD);
                Theme.center(g, names[k], tx + 15, ry + 5, Theme.GOLD);
            }
        }
        g.disableScissor();
    }

    // ---------------- 玩家管理 ----------------
    private void drawPlayers(GuiGraphics g, int x, int y, int rw) {
        Minecraft mc = Minecraft.getInstance();
        List<String> names = new ArrayList<>();
        if (mc.getConnection() != null) {
            for (PlayerInfo p : mc.getConnection().getOnlinePlayers()) names.add(p.getProfile().getName());
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        if (!names.contains(target) && mc.player != null) target = mc.player.getGameProfile().getName();

        Theme.text(g, "這一頁按下後立刻生效，不需要按套用", x, y, Theme.SUB);
        int cols = 3;
        int cw = (rw - 4 * (cols - 1)) / cols;
        int count = Math.min(names.size(), 12);
        for (int i = 0; i < count; i++) {
            String n = names.get(i);
            button(g, "player_" + n, Theme.fit(n, cw - 6), x + i % cols * (cw + 4), y + 14 + i / cols * 19, cw, 16, true,
                    n.equals(target) ? Theme.GOLD : Theme.PANEL_HI, () -> {
                        target = n;
                        confirmReset = false;
                    });
        }
        int ny = y + 14 + (count + cols - 1) / cols * 19 + 6;
        Theme.text(g, "對象 " + target, x, ny + 4, Theme.GOLD);
        Theme.text(g, "數值", x + rw - 92, ny + 4, Theme.SUB);
        field(g, "amount", amount, x + rw - 66, ny, 66, 16, true, null, t -> amount = t);
        ny += 21;
        int last = x + 2 * (cw + 4);
        button(g, "p_level", "設定等級", x, ny, cw, 18, true, Theme.BORDER, () -> run("setlevel " + target + " ", true));
        button(g, "p_xp", "給予經驗", x + cw + 4, ny, cw, 18, true, Theme.BORDER, () -> run("addxp " + target + " ", false));
        button(g, "p_reset", confirmReset ? "再按一次確定" : "重置角色", last, ny, cw, 18, true,
                confirmReset ? Theme.RED : Theme.BORDER, () -> {
                    if (confirmReset) send("reset " + target);
                    confirmReset = !confirmReset;
                });
        if (over(last, ny, cw, 18)) {
            tooltip = List.of(Theme.lit("§c清空種族、職業、配點與美食圖鑑"), Theme.lit("§7點數會退還"));
        }
        if (!maid()) return;
        ny += 28;
        Theme.text(g, "離你最近的女僕", x, ny, Theme.GOLD);
        ny += 12;
        button(g, "m_level", "設定等級", x, ny, cw, 18, true, Theme.BORDER, () -> run("maid " + MAID + " setlevel ", true));
        button(g, "m_xp", "給予經驗", x + cw + 4, ny, cw, 18, true, Theme.BORDER, () -> run("maid " + MAID + " addxp ", false));
        button(g, "m_roll", "重骰資質", last, ny, cw, 18, true, Theme.BORDER, () -> send("maid " + MAID + " reroll"));
    }

    private void run(String command, boolean level) {
        try {
            BigDecimal v = new BigDecimal(amount.trim());
            boolean bad = v.signum() < 0 || level && (v.compareTo(BigDecimal.ONE) < 0 || v.compareTo(BigDecimal.valueOf(9999)) > 0);
            if (bad) throw new NumberFormatException();
            send(command + (level ? String.valueOf(v.intValue()) : v.toPlainString()));
        } catch (NumberFormatException e) {
            status = "§c請在「數值」輸入有效的數字";
        }
    }

    private void send(String command) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection == null) return;
        connection.sendCommand("rpg admin " + command);
        status = "§a已執行，結果顯示在聊天欄";
    }

    // ---------------- 全部設定 ----------------
    private void drawAll(GuiGraphics g, int x, int y, int rw, int ch) {
        button(g, "file_mob", "怪物設定檔", x, y, 64, 16, true, allMob ? Theme.GOLD : Theme.PANEL_HI, () -> file(true));
        button(g, "file_setting", "玩家設定檔", x + 67, y, 64, 16, true, !allMob ? Theme.GOLD : Theme.PANEL_HI, () -> file(false));
        ConfigFile f = current[allMob ? 1 : 0];
        int top = y + 20;
        if (allSection.isEmpty() || !f.sections().contains(allSection)) {
            Theme.text(g, "選擇分類", x + 138, y + 4, Theme.SUB);
            List<String> secs = f.sections().stream().filter(s -> !s.equals("mob_enabled") && !f.section(s).isEmpty() && relevant(s)).toList();
            int cols = 2;
            int cw = (rw - 10) / cols;
            int vh = y + ch - top;
            scrollArea(g, x, top, rw, vh, (secs.size() + cols - 1) / cols * ROW_H);
            clip(g, x, top, rw, vh);
            for (int i = 0; i < secs.size(); i++) {
                String s = secs.get(i);
                int ry = top + i / cols * ROW_H - scroll;
                if (ry + ROW_H <= top || ry >= top + vh) continue;
                button(g, "sec_" + s, Theme.fit(s, cw - 8), x + i % cols * (cw + 3), ry + 1, cw, 16,
                        ry >= top - 2 && ry + ROW_H <= top + vh + 4, Theme.BORDER, () -> {
                            allSection = s;
                            scroll = 0;
                        });
            }
            g.disableScissor();
            return;
        }
        button(g, "back", "返回分類", x + rw - 50, y, 50, 16, true, Theme.BORDER, () -> {
            stopEdit(true);
            allSection = "";
            scroll = 0;
        });
        Theme.slim(g, "[" + allSection + "]", x + 138, y + 4, rw - 192, Theme.GOLD, 0);
        List<Row> list = new ArrayList<>();
        f.section(allSection).forEach((k, v) -> {
            if (!k.equals("balance_version")) list.add(guess(k, v.trim()));
        });
        rows(g, list, x, top, rw, y + ch);
    }

    /** 沒裝對應模組、目前用不到的分類不顯示。 */
    private static boolean relevant(String section) {
        if (section.equals("gun")) return gun();
        if (section.equals("maid")) return maid();
        RpgSetting s = RpgSetting.get();
        String name = section.substring(section.lastIndexOf('.') + 1);
        if (section.contains("class.") && List.of("MAGE", "ARCHER", "GUNNER").contains(name)) return s.isActiveClass(name);
        if (section.startsWith("stat.") && List.of("INT", "DEX").contains(name)) return s.isValidStat(name);
        return true;
    }

    // ---------------- 道具 ----------------
    private List<String> recipe() {
        ConfigFile f = new ConfigFile();
        f.put("a", "b", raw(false, "item." + ticket, "recipe"));
        List<String> out = new ArrayList<>(f.getStringList("a", "b", List.of()));
        while (out.size() < 9) out.add("");
        return out;
    }

    private void setRecipe(List<String> slots) {
        put(false, "item." + ticket, "recipe", "[ \"" + String.join("\", \"", slots) + "\" ]");
    }

    private static ItemStack stack(String id) {
        ResourceLocation rl = ResourceLocation.tryParse(id.startsWith("#") ? id.substring(1) : id);
        if (id.isEmpty() || rl == null) return ItemStack.EMPTY;
        if (!id.startsWith("#")) return new ItemStack(BuiltInRegistries.ITEM.get(rl));
        return BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, rl)).filter(t -> t.size() > 0)
                .map(t -> new ItemStack(t.get(0))).orElse(new ItemStack(Items.BARRIER));
    }

    /** 可選的材料：背包裡有的排前面，再來是全部物品。 */
    private List<Item> materials() {
        if (found != null && foundFor.equals(itemSearch)) return found;
        String find = itemSearch.trim().toLowerCase(Locale.ROOT);
        LinkedHashSet<Item> all = new LinkedHashSet<>();
        if (Minecraft.getInstance().player != null) {
            for (ItemStack s : Minecraft.getInstance().player.getInventory().items) if (!s.isEmpty()) all.add(s.getItem());
        }
        BuiltInRegistries.ITEM.forEach(all::add);
        all.remove(Items.AIR);
        foundFor = itemSearch;
        found = all.stream().filter(i -> find.isEmpty() || BuiltInRegistries.ITEM.getKey(i).toString().contains(find)
                || i.getDescription().getString().toLowerCase(Locale.ROOT).contains(find)).toList();
        return found;
    }

    private void drawItems(GuiGraphics g, int x, int y, int rw, int ch) {
        for (int i = 0; i < RpgSetting.TICKETS.size(); i++) {
            String id = RpgSetting.TICKETS.get(i);
            int tx = x + i * 25;
            boolean on = id.equals(ticket);
            Theme.panel(g, tx, y, 22, 22, on || over(tx, y, 22, 22) ? Theme.PANEL_HI : Theme.SLOT, on ? Theme.GOLD : Theme.BORDER);
            Theme.item(g, stack("mmorpgcore:" + id), tx + 3, y + 3, 1);
            hits.add(new Hit("ticket_" + id, tx, y, 22, 22, () -> {
                stopEdit(true);
                ticket = id;
            }));
        }
        Theme.slim(g, stack("mmorpgcore:" + ticket).getHoverName().getString(), x + 154, y + 7, rw - 156, Theme.GOLD, 0);

        String sec = "item." + ticket;
        int half = (rw - 8) / 2;
        int ry = y + 26;
        row(g, of(false, sec, "craft", "可以合成", Type.BOOL), x, ry, half, ry, ry + 40);
        row(g, of(false, sec, "loot", "寶箱出現", Type.BOOL), x + half + 8, ry, half, ry, ry + 40);
        row(g, num(false, sec, "recipe_count", "每次幾張", "1"), x, ry + ROW_H, half, ry, ry + 40);
        row(g, pct(false, sec, "loot_chance", "每箱機率", "0.01"), x + half + 8, ry + ROW_H, half, ry, ry + 40);

        // 左：3x3 合成表
        int gy = ry + 2 * ROW_H + 5;
        Theme.text(g, "合成表", x, gy + 3, Theme.SUB);
        button(g, "recipe_clear", "清空", x + 33, gy, 27, 14, true, Theme.BORDER, () -> setRecipe(new ArrayList<>(Collections.nCopies(9, ""))));
        List<String> slots = recipe();
        for (int i = 0; i < 9; i++) {
            int slot = i;
            int sx = x + i % 3 * 20;
            int sy = gy + 18 + i / 3 * 20;
            boolean hov = over(sx, sy, 19, 19);
            Theme.panel(g, sx, sy, 19, 19, hov ? Theme.PANEL_HI : Theme.SLOT, hov ? Theme.GOLD : Theme.BORDER);
            ItemStack st = stack(slots.get(i));
            if (!st.isEmpty()) Theme.item(g, st, sx + 1, sy + 1, 1);
            if (hov) {
                tooltip = List.of(st.isEmpty() ? Theme.lit("空格") : st.getHoverName(),
                        Theme.lit("§7點一下放入右邊選的材料，再點一次清空"));
            }
            hits.add(new Hit("slot_" + i, sx, sy, 19, 19, () -> {
                List<String> next = recipe();
                next.set(slot, brush.isEmpty() || next.get(slot).equals(brush) ? "" : brush);
                setRecipe(next);
            }));
        }

        // 右：選材料
        int px = x + 68;
        int pw = rw - 68;
        Theme.text(g, "材料", px, gy + 3, Theme.SUB);
        field(g, "item_search", itemSearch, px + 24, gy, pw - 24, 14, true, null, t -> {
            itemSearch = t;
            scroll = 0;
        });
        List<Item> items = materials();
        int cell = 19;
        int cols = Math.max(1, (pw - 6) / cell);
        int top = gy + 18;
        int vh = y + ch - top;
        scrollArea(g, px, top, pw, vh, (items.size() + cols - 1) / cols * cell);
        if (items.isEmpty()) Theme.center(g, "找不到符合的物品", px + pw / 2, top + 14, Theme.SUB);
        clip(g, px, top, pw, vh);
        for (int i = scroll / cell * cols; i < items.size(); i++) {
            int cy = top + i / cols * cell - scroll;
            if (cy >= top + vh) break;
            int cx = px + i % cols * cell;
            String id = BuiltInRegistries.ITEM.getKey(items.get(i)).toString();
            int hy = Math.max(cy, top);
            int hh = Math.min(cy + cell - 1, top + vh) - hy;
            boolean hov = hh > 0 && over(cx, hy, cell - 1, hh);
            Theme.panel(g, cx, cy, cell - 1, cell - 1, hov ? Theme.PANEL_HI : Theme.SLOT, id.equals(brush) ? Theme.GOLD : Theme.BORDER);
            ItemStack st = new ItemStack(items.get(i));
            Theme.item(g, st, cx + 1, cy + 1, 1);
            if (hh <= 0) continue;
            if (hov) tooltip = List.of(st.getHoverName(), Theme.lit("§8" + id));
            hits.add(new Hit("mat_" + id, cx, hy, cell - 1, hh, () -> brush = id));
        }
        g.disableScissor();
    }

    /** 依目前的值判斷要用哪種輸入方式。 */
    private static Row guess(String key, String value) {
        Type type = Type.TEXT;
        String step = "1";
        if (value.equals("true") || value.equals("false")) {
            type = Type.BOOL;
        } else {
            try {
                int digits = new BigDecimal(value).stripTrailingZeros().scale();
                if (value.contains(".")) step = BigDecimal.ONE.movePointLeft(Math.max(1, digits)).toPlainString();
                type = Type.NUMBER;
            } catch (NumberFormatException e) {
                // 公式、文字或清單
            }
        }
        return new Row(allMob, allSection, key, key, type, step);
    }

    private void file(boolean mob) {
        stopEdit(true);
        allMob = mob;
        allSection = "";
        scroll = 0;
    }

    // ================================================================== 文字輸入
    /** onCommit = 按 Enter 或點別處時呼叫；onType = 每次打字都呼叫。 */
    private void field(GuiGraphics g, String id, String value, int x, int y, int fw, int fh, boolean active,
                       Consumer<String> onCommit, Consumer<String> onType) {
        boolean on = editing.equals(id);
        Theme.panel(g, x, y, fw, fh, Theme.SLOT, on ? Theme.GOLD : active && over(x, y, fw, fh) ? Theme.SUB : Theme.BORDER);
        if (on) {
            box.setX(x + 4);
            box.setY(y + 4);
            box.setWidth(fw - 8);
            box.render(g, mx, my, 0);
            return;
        }
        Theme.slim(g, value, x + 4, y + 4, fw - 8, active ? Theme.TEXT : Theme.DIM, 0);
        if (active) hits.add(new Hit(id, x, y, fw, fh, () -> edit(id, value, onCommit, onType)));
    }

    private void edit(String id, String value, Consumer<String> onCommit, Consumer<String> onType) {
        status = "";
        stopEdit(true);
        box = new EditBox(this.font, 0, 0, 60, 10, Component.empty());
        box.setBordered(false);
        box.setMaxLength(8192);
        box.setValue(value);
        box.setFocused(true);
        box.moveCursorToEnd(false);
        box.setHighlightPos(0); // 全選，直接打字就會取代
        if (onType != null) box.setResponder(onType);
        editing = id;
        commit = onCommit;
    }

    private void stopEdit(boolean save) {
        if (editing.isEmpty()) return;
        Consumer<String> done = commit;
        String value = box.getValue();
        editing = "";
        commit = null;
        box = null;
        if (save && done != null) done.accept(value);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (editing.isEmpty()) return super.mouseClicked(mouseX, mouseY, button);
        double vx = (mouseX - ox) / scale;
        double vy = (mouseY - oy) / scale;
        if (vx >= box.getX() - 4 && vx < box.getX() + box.getWidth() + 4 && vy >= box.getY() - 4 && vy < box.getY() + 12) {
            box.onClick(vx, vy);
            return true;
        }
        String id = editing;
        super.mouseClicked(mouseX, mouseY, button);
        if (editing.equals(id)) stopEdit(true); // 點到別處 = 確認輸入
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (editing.isEmpty()) return super.keyPressed(keyCode, scanCode, modifiers);
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) stopEdit(false);
        else if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) stopEdit(true);
        else box.keyPressed(keyCode, scanCode, modifiers);
        return true;
    }

    @Override
    public boolean charTyped(char c, int modifiers) {
        return editing.isEmpty() ? super.charTyped(c, modifiers) : box.charTyped(c, modifiers);
    }

    /** 自動測試用：待套用的數量與狀態文字。 */
    public String state() { return pending.size() + "|" + status; }
}
