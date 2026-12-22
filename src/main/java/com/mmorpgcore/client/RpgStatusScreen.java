package com.mmorpgcore.client;

import com.mmorpgcore.config.Effect;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.Mitigation;
import com.mmorpgcore.network.AdminEditPayload;
import com.mmorpgcore.network.AllocateStatPayload;
import com.mmorpgcore.network.PartyPayload;
import com.mmorpgcore.network.RequestSyncPayload;
import com.mmorpgcore.network.SelectIdentityPayload;
import com.mmorpgcore.util.RpgFormat;
import com.mmorpgcore.util.RpgRules;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * O 鍵面板：還沒選完 → 一步一步選種族、主職、副職；選完 → 角色卡 + 分頁 (屬性 / 主職 / 副職 / 熟練 / 隊伍)。
 * 所有名稱、數值、效果說明都讀取 RpgSetting (伺服器的 setting.toml)。
 * 以固定的「虛擬座標」排版，視窗太小時整體縮小，所以不會跑版。
 */
public class RpgStatusScreen extends PanelScreen {
    private enum Tab {
        STATS("屬性", "STR"), CLASS("主職", RpgRules.WARRIOR), JOB("副職", RpgRules.CRAFT_LIFE), PROFS("熟練", "TALENT"),
        PARTY("隊伍", RpgRules.HUMAN);

        final String title;
        final String icon;

        Tab(String title, String icon) {
            this.title = title;
            this.icon = icon;
        }
    }

    private static Tab tab = Tab.STATS; // 記住上次看的分頁
    private static List<Item> allFoods;

    private final Map<String, Integer> pending = new LinkedHashMap<>(); // 尚未確認的配點
    private boolean syncRequested;
    private String selRace = RpgRules.NONE;
    private String selClass = RpgRules.NONE;
    private String selJob = RpgRules.NONE;
    private static String viewClass = "", viewJob = "";
    private static boolean foodView; // 廚師頁：能力 / 美食圖鑑
    private int lastAsk;

    public RpgStatusScreen() {
        super(Component.literal("RPG 狀態面板"));
    }

    @Override
    protected void draw(GuiGraphics g) {
        PlayerRpgData d = data();
        if (d == null) return;
        if (Minecraft.getInstance().player.tickCount % 20 == 0 && tab == Tab.STATS && lastAsk != Minecraft.getInstance().player.tickCount) {
            lastAsk = Minecraft.getInstance().player.tickCount; // 換裝備後，實際減傷跟著更新
            PacketDistributor.sendToServer(RequestSyncPayload.INSTANCE);
        }
        if (d.hasIdentity()) drawMain(g, d);
        else drawCreation(g, d);
    }

    private static PlayerRpgData data() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? null : player.getData(ModAttachments.PLAYER_DATA);
    }

    @Override
    protected void init() {
        super.init();
        if (!syncRequested) {
            syncRequested = true;
            PacketDistributor.sendToServer(RequestSyncPayload.INSTANCE);
        }
    }

    private void drawPlayer(GuiGraphics g, int x, int y, int pw, int ph, int size) {
        Theme.panel(g, x, y, pw, ph, Theme.SLOT, Theme.BORDER);
        g.fillGradient(x + 1, y + ph / 2, x + pw - 1, y + ph - 1, 0x003F6FB0, 0x503F6FB0);
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        float cx = x + pw / 2F;
        float cy = y + ph / 2F;
        float ax = (float) Math.atan((cx - mx) / 40F);
        float ay = (float) Math.atan((cy - 20 - my) / 40F);
        Quaternionf tilt = new Quaternionf().rotateX(ay * 20F * (float) (Math.PI / 180.0));
        Quaternionf pose = new Quaternionf().rotateZ((float) Math.PI).mul(tilt);
        float body = p.yBodyRot;
        float yRot = p.getYRot();
        float xRot = p.getXRot();
        float headO = p.yHeadRotO;
        float head = p.yHeadRot;
        p.yBodyRot = 180F + ax * 20F;
        p.setYRot(180F + ax * 40F);
        p.setXRot(-ay * 20F);
        p.yHeadRot = p.getYRot();
        p.yHeadRotO = p.getYRot();
        float ps = p.getScale();
        InventoryScreen.renderEntityInInventory(g, cx, cy, size / ps,
                new Vector3f(0, p.getBbHeight() / 2F + 0.0625F * ps, 0), pose, tilt, p);
        p.yBodyRot = body;
        p.setYRot(yRot);
        p.setXRot(xRot);
        p.yHeadRotO = headO;
        p.yHeadRot = head;
    }

    // ================================================================== 創角：種族 → 主職 → 副職專精
    private void drawCreation(GuiGraphics g, PlayerRpgData d) {
        RpgSetting s = RpgSetting.get();
        int step = RpgRules.NONE.equals(d.getRace()) ? 0 : RpgRules.NONE.equals(d.getPlayerClass()) ? 1 : 2;
        if (!RpgRules.NONE.equals(selClass) && !s.isActiveClass(selClass)) selClass = RpgRules.NONE; // 重新載入設定後可能不開放了
        String[] titles = {"選擇種族", "選擇主職：打怪升級", "選擇副職專精：四個都能練，專精可以練到 " + s.jobFocusMax() + " 級"};
        Theme.text(g, (step + 1) + " / 3　" + titles[step], PAD + 2, 8, Theme.GOLD);
        Theme.right(g, "選定後要用重製券才能更改", w - PAD - 2, 8, Theme.SUB);

        int top = 22;
        int lw = 92;
        int bottom = h - PAD;
        drawPlayer(g, PAD, top, lw, bottom - top - 42, 46);
        String sel = step == 0 ? selRace : step == 1 ? selClass : selJob;
        button(g, "confirm", step == 2 ? "開始冒險" : "確定", PAD, bottom - 38, lw, 20, !RpgRules.NONE.equals(sel), Theme.GOLD, () -> {
            scroll = 0;
            PacketDistributor.sendToServer(new SelectIdentityPayload(step == 0 ? sel : RpgRules.NONE, step == 1 ? sel : RpgRules.NONE, step == 2 ? sel : RpgRules.NONE));
        });
        button(g, "later", "之後再選", PAD, bottom - 15, lw, 15, true, Theme.BORDER, this::onClose);

        int x = PAD + lw + PAD;
        int rw = w - x - PAD;
        int ch = bottom - top;
        if (step == 0) {
            cards(g, RpgRules.RACES, x, top, rw, 56, selRace, false, true);
            Theme.panel(g, x, top + 61, rw, ch - 61, Theme.PANEL, Theme.BORDER);
            RpgSetting.RaceDef race = s.race(selRace);
            if (race == null) Theme.center(g, "點一個種族看效果", x + rw / 2, top + 61 + (ch - 61) / 2 - 4, Theme.SUB);
            else {
                Theme.text(g, race.displayName(), x + 8, top + 68, Theme.GOLD);
                effectLines(g, race.effects(), x + 8, top + 82, rw - 16, ch - 88);
            }
        } else if (step == 1) drawClasses(g, d, x, top, rw, ch, selClass, id -> selClass = id, true);
        else drawJobs(g, d, x, top, rw, ch, selJob, id -> selJob = id, true);
    }

    // ================================================================== 主職
    private static final Map<String, String> ROLE = Map.of(RpgRules.WARRIOR, "近戰輸出", RpgRules.ASSASSIN, "近戰爆發", RpgRules.GUARDIAN, "坦克",
            RpgRules.ARCHER, "遠程輸出", RpgRules.MAGE, "魔法輸出", RpgRules.GUNNER, "槍械輸出", RpgRules.PRIEST, "輔助補血");

    /** 上排是所有主職，下面是選到的那個的全部能力。choosing = 還沒選，標題不顯示「目前主職」。 */
    private void drawClasses(GuiGraphics g, PlayerRpgData d, int x, int y, int cw, int ch, String sel, Consumer<String> pick, boolean choosing) {
        RpgSetting s = RpgSetting.get();
        List<String> ids = s.activeClasses();
        iconRow(g, ids, x, y, cw, sel, choosing ? "" : d.getPlayerClass(), true, pick);
        int top = y + 43;
        Theme.panel(g, x, top, cw, y + ch - top, Theme.SLOT, Theme.BORDER);
        if (RpgRules.NONE.equals(sel)) {
            Theme.center(g, "點一個主職看能力", x + cw / 2, top + 40, Theme.SUB);
            return;
        }
        RpgSetting.ClassDef c = s.classDef(sel);
        Theme.text(g, c.displayName(), x + 6, top + 5, Theme.GOLD);
        Theme.text(g, ROLE.getOrDefault(sel, ""), x + 12 + this.font.width(c.displayName()), top + 5, Theme.SUB);
        List<String> gift = new ArrayList<>();
        c.startStats().forEach((id, n) -> s.stats().stream().filter(st -> st.id().equals(id)).findFirst().ifPresent(st -> gift.add(st.displayName() + " +" + n)));
        if (!gift.isEmpty()) Theme.right(g, "開局送 " + String.join("、", gift), x + cw - 6, top + 5, Theme.BLUE);
        abilities(g, c.abilities(), sel.equals(d.getPlayerClass()) || choosing ? d.getLevel() : 0, s.maxLevel(), x + 6, top + 18, cw - 12, y + ch - top - 22);
    }

    private void iconRow(GuiGraphics g, List<String> ids, int x, int y, int rw, String sel, String mine, boolean classes, Consumer<String> pick) {
        RpgSetting s = RpgSetting.get();
        int gap = 3;
        int cw = (rw - gap * (ids.size() - 1)) / ids.size();
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            int cx = x + i * (cw + gap);
            boolean on = id.equals(sel);
            Theme.panel(g, cx, y, cw, 39, on || over(cx, y, cw, 39) ? Theme.PANEL_HI : Theme.SLOT, on ? Theme.GOLD : id.equals(mine) ? Theme.GREEN : Theme.BORDER);
            Theme.icon(g, id, cx + cw / 2 - 11, y + 3, 22);
            Theme.center(g, Theme.fit(classes ? s.className(id) : s.jobName(id), cw - 2), cx + cw / 2, y + 28, on ? Theme.GOLD : id.equals(mine) ? Theme.GREEN : Theme.TEXT);
            hits.add(new Hit(id, cx, y, cw, 39, () -> {
                scroll = 0;
                pick.accept(id);
            }));
        }
    }

    /** 能力表：一直都有的寫最上面，其他依等級一列一列；到了的亮起來，沒到的變暗。 */
    private void abilities(GuiGraphics g, RpgSetting.Abilities a, int level, int maxLevel, int x, int y, int cw, int ch) {
        record Row(String when, List<FormattedCharSequence> lines, int color) {}
        List<Row> rows = new ArrayList<>();
        int tw = cw - 48;
        for (String line : EffectText.lines(a.always(), 1)) rows.add(new Row("固定", this.font.split(Component.literal(line), tw), line.contains(" -") ? Theme.RED : Theme.TEXT));
        for (String line : EffectText.lines(a.perLevel(), 1)) rows.add(new Row("每級", this.font.split(Component.literal(line), tw), Theme.TEXT));
        a.steps().forEach((lv, effects) -> {
            String text = String.join("、", EffectText.lines(effects, 1));
            if (lv <= maxLevel && !text.isEmpty()) rows.add(new Row("Lv." + lv, this.font.split(Component.literal(text), tw), level >= lv ? Theme.GREEN : Theme.SUB));
        });
        int total = rows.stream().mapToInt(r -> r.lines.size() * 10 + 6).sum();
        scrollArea(g, x, y, cw, ch, total);
        clip(g, x, y, cw, ch);
        int ry = y - scroll;
        for (Row r : rows) {
            int rh = r.lines.size() * 10 + 6;
            boolean open = r.color != Theme.SUB;
            Theme.round(g, x, ry, cw - 6, rh - 2, open ? Theme.PANEL_HI : Theme.PANEL);
            Theme.text(g, r.when, x + 5, ry + 3, open ? Theme.GOLD : Theme.DIM);
            for (int i = 0; i < r.lines.size(); i++) g.drawString(this.font, r.lines.get(i), x + 38, ry + 3 + i * 10, r.color, false);
            ry += rh;
        }
        g.disableScissor();
    }

    // ================================================================== 副職
    private void drawJobs(GuiGraphics g, PlayerRpgData d, int x, int y, int cw, int ch, String sel, Consumer<String> pick, boolean choosing) {
        RpgSetting s = RpgSetting.get();
        iconRow(g, RpgRules.JOBS, x, y, cw, sel, choosing ? "" : d.getFocus(), false, pick);
        int top = y + 43;
        Theme.panel(g, x, top, cw, y + ch - top, Theme.SLOT, Theme.BORDER);
        if (RpgRules.NONE.equals(sel)) {
            Theme.center(g, "點一個副職看能力", x + cw / 2, top + 40, Theme.SUB);
            return;
        }
        boolean focus = sel.equals(d.getFocus());
        int lv = s.jobLevel(d, sel), cap = choosing ? s.jobFocusMax() : s.jobCap(d, sel), raw = s.rawJobLevel(d.getLifeXp(sel));
        String name = s.jobName(sel) + (focus ? " ★專精" : "");
        Theme.text(g, name, x + 6, top + 5, Theme.GOLD);
        Theme.text(g, jobHint(sel), x + 12 + this.font.width(name), top + 5, Theme.SUB);
        boolean chef = sel.equals(RpgRules.CHEF) && !choosing;
        if (chef) button(g, "food", foodView ? "看能力" : "美食圖鑑", x + cw - 62, top + 2, 58, 14, true, Theme.GOLD, () -> {
            foodView = !foodView;
            scroll = 0;
        });
        int by = top + 19;
        if (!choosing) {
            double xp = d.getLifeXp(sel), from = s.jobThreshold(lv), to = s.jobThreshold(lv + 1);
            boolean max = lv >= cap;
            Theme.text(g, "Lv." + lv + " / " + cap, x + 6, by, Theme.GREEN);
            Theme.bar(g, x + 62, by, cw - 138, 8, max ? 1.0 : (xp - from) / (to - from), max ? Theme.GOLD : Theme.BLUE);
            Theme.right(g, raw > cap ? raw + " 級已凍結" : max ? (focus ? "已滿級" : "專精才能再升") : String.format(Locale.ROOT, "%.0f / %.0f", xp - from, to - from), x + cw - 6, by, Theme.SUB);
            by += 13;
        }
        if (chef && foodView) drawFood(g, d, x + 5, by + 2, cw - 10, y + ch - by - 6);
        else abilities(g, s.job(sel).abilities(), choosing ? 0 : lv, focus || choosing ? s.jobFocusMax() : LEVEL_ALL, x + 6, by, cw - 12, y + ch - by - 4);
    }

    private static final int LEVEL_ALL = Integer.MAX_VALUE;

    private static String jobHint(String job) {
        return switch (job) {
            case RpgRules.CHEF -> "吃料理、上菜升級";
            case RpgRules.MINER -> "挖天然的礦升級";
            case RpgRules.FARMER -> "收成、繁殖升級";
            default -> "釣魚升級，常換地方";
        };
    }

    private void cards(GuiGraphics g, List<String> ids, int x, int y, int rw, int ch, String sel, boolean locked, boolean race) {
        RpgSetting s = RpgSetting.get();
        int gap = 4;
        int cw = (rw - gap * (ids.size() - 1)) / ids.size();
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            int cx = x + i * (cw + gap);
            boolean on = id.equals(sel);
            boolean hov = !locked && over(cx, y, cw, ch);
            Theme.panel(g, cx, y, cw, ch, on || hov ? Theme.PANEL_HI : Theme.PANEL,
                    on ? Theme.GOLD : hov ? Theme.SUB : Theme.BORDER);
            Theme.icon(g, id, cx + cw / 2 - 13, y + 3, 26);
            Theme.center(g, race ? s.raceName(id) : s.className(id), cx + cw / 2, y + ch - 12, on ? Theme.GOLD : Theme.TEXT);
            if (locked && !on) g.fill(cx, y, cx + cw, y + ch, 200, 0xB0131722);
            if (locked) continue;
            hits.add(new Hit(id, cx, y, cw, ch, () -> {
                if (race) selRace = id;
                else selClass = id;
            }));
        }
    }

    /** 每條效果一行：增益綠色、減益紅色。回傳下一行 y。 */
    private int effectLines(GuiGraphics g, List<Effect> effects, int x, int y, int maxW, int maxH) {
        int end = y + maxH;
        for (String line : EffectText.lines(effects, 1.0)) {
            if (y + 8 > end) break;
            Theme.text(g, Theme.fit(line, maxW), x, y, line.contains(" -") ? Theme.RED : Theme.GREEN);
            y += 10;
        }
        return y;
    }

    // ================================================================== 主面板
    private void drawMain(GuiGraphics g, PlayerRpgData d) {
        int lw = 108;
        drawCharacter(g, d, PAD, PAD, lw, h - PAD * 2);

        int x = PAD + lw + PAD;
        int rw = w - x - PAD;
        Tab[] tabs = Tab.values();
        int tw = (rw - 3 * (tabs.length - 1)) / tabs.length;
        for (int i = 0; i < tabs.length; i++) {
            Tab t = tabs[i];
            int tx = x + i * (tw + 3);
            boolean on = t == tab;
            boolean hov = over(tx, PAD, tw, 20);
            Theme.panel(g, tx, PAD, tw, 20, on || hov ? Theme.PANEL_HI : Theme.PANEL, on ? Theme.GOLD : Theme.BORDER);
            int cw = 18 + this.font.width(t.title);
            Theme.icon(g, t == Tab.CLASS ? d.getPlayerClass() : t.icon, tx + (tw - cw) / 2 - 1, PAD + 2, 16);
            Theme.text(g, t.title, tx + (tw - cw) / 2 + 18, PAD + 6, on ? Theme.GOLD : Theme.TEXT);
            if (t == Tab.STATS && d.getStatusPoints() > 0) Theme.round(g, tx + tw - 7, PAD + 3, 4, 4, Theme.RED);
            hits.add(new Hit("tab_" + t.name(), tx, PAD, tw, 20, () -> {
                tab = t;
                scroll = 0;
            }));
        }
        int y = PAD + 24;
        int ch = h - PAD - y;
        Theme.panel(g, x, y, rw, ch, Theme.PANEL, Theme.BORDER);
        switch (tab) {
            case STATS -> drawStats(g, d, x + 5, y + 5, rw - 10, ch - 10);
            case PROFS -> drawProfs(g, d, x + 5, y + 5, rw - 10, ch - 10);
            case CLASS -> {
                if (viewClass.isEmpty() || !RpgSetting.get().isActiveClass(viewClass)) viewClass = d.getPlayerClass();
                drawClasses(g, d, x + 5, y + 5, rw - 10, ch - 10, viewClass, id -> viewClass = id, false);
            }
            case JOB -> {
                if (viewJob.isEmpty()) viewJob = d.getFocus();
                drawJobs(g, d, x + 5, y + 5, rw - 10, ch - 10, viewJob, id -> viewJob = id, false);
            }
            case PARTY -> drawParty(g, x + 5, y + 5, rw - 10, ch - 10);
        }
    }

    // ---------------- 左側角色卡 ----------------
    private void drawCharacter(GuiGraphics g, PlayerRpgData d, int x, int y, int pw, int ph) {
        RpgSetting s = RpgSetting.get();
        LocalPlayer p = Minecraft.getInstance().player;
        Theme.panel(g, x, y, pw, ph, Theme.PANEL, Theme.BORDER);
        int modelH = ph - 106;
        drawPlayer(g, x + 5, y + 5, pw - 10, modelH, Math.min(50, modelH * 2 / 5));

        int cx = x + pw / 2;
        int ly = y + modelH + 10;
        Theme.center(g, Theme.fit(p == null ? "?" : p.getName().getString(), pw - 10), cx, ly, Theme.TEXT);
        ly += 12;
        Theme.center(g, Theme.fit(s.className(d.getPlayerClass()) + " · " + s.jobName(d.getFocus()), pw - 10), cx, ly, Theme.GOLD);
        ly += 15;

        String cls = d.getPlayerClass();
        int maxLv = s.maxLevelFor(cls);
        boolean max = d.getLevel() >= maxLv;
        double req = s.requiredXp(cls, d.getLevel());
        Theme.text(g, "Lv." + d.getLevel(), x + 6, ly, Theme.GREEN);
        Theme.right(g, max ? "已滿級" : "上限 " + maxLv, x + pw - 6, ly, Theme.SUB);
        ly += 11;
        Theme.bar(g, x + 5, ly, pw - 10, 7, max ? 1.0 : d.getXp() / req, max ? Theme.GOLD : Theme.GREEN);
        ly += 10;
        if (!max) Theme.center(g, String.format(Locale.ROOT, "%.0f / %.0f XP", d.getXp(), req), cx, ly, Theme.SUB);
        ly += 13;

        int boost = d.activeBoostMultiplier();
        if (boost > 1) {
            int left = Math.max(0, d.getBoostTicks(boost) - d.ticksSinceCreated());
            Theme.center(g, "經驗 x" + boost + "  " + RpgFormat.formatTicks(left), cx, ly, Theme.GREEN);
            if (over(x, ly - 2, pw, 12)) {
                List<Component> tip = new ArrayList<>();
                tip.add(Component.literal("§6經驗加倍券"));
                for (int tier : PlayerRpgData.BOOST_TIERS) {
                    if (d.getBoostTicks(tier) <= 0) continue;
                    tip.add(Component.literal(tier == boost
                            ? "§ax" + tier + " 生效中  " + RpgFormat.formatTicks(left)
                            : "§7x" + tier + " 等待中  " + RpgFormat.formatTicks(d.getBoostTicks(tier))));
                }
                tooltip = tip;
            }
        } else {
            Theme.center(g, "沒有經驗加倍", cx, ly, Theme.DIM);
        }
        boolean admin = p != null && p.hasPermissions(2);
        int bw = admin ? pw - 44 : pw - 10;
        button(g, "hud", "等級條：" + (RpgHud.enabled() ? "顯示" : "隱藏"), x + 5, y + ph - 19, bw, 14,
                true, Theme.BORDER, RpgHud::toggle);
        if (admin) {
            button(g, "admin", "管理", x + 8 + bw, y + ph - 19, pw - 13 - bw, 14, true, Theme.GOLD,
                    () -> PacketDistributor.sendToServer(new AdminEditPayload(List.of())));
        }
    }

    // ---------------- 屬性 ----------------
    private int pendingTotal() {
        return pending.values().stream().mapToInt(Integer::intValue).sum();
    }

    private void drawStats(GuiGraphics g, PlayerRpgData d, int x, int y, int cw, int ch) {
        List<RpgSetting.StatDef> stats = RpgSetting.get().stats();
        pending.keySet().removeIf(id -> !RpgSetting.get().isValidStat(id));
        if (pendingTotal() > d.getStatusPoints()) pending.clear(); // 點數被重置過
        int left = d.getStatusPoints() - pendingTotal();

        Theme.text(g, "可分配點數", x + 1, y + 1, Theme.SUB);
        Theme.text(g, String.valueOf(left), x + 6 + this.font.width("可分配點數"), y + 1, left > 0 ? Theme.GOLD : Theme.SUB);
        Theme.right(g, "Shift ×5　Ctrl 全部", x + cw, y + 1, Theme.DIM);

        // 對同級怪的實際減傷
        Mitigation m = Mitigation.current;
        String cut = String.format(Locale.ROOT, "對同級怪減傷 %.0f%%", m.total() * 100);
        String parts = String.format(Locale.ROOT, "　裝備與體質 %.0f%%、主職 %.0f%%", m.gear() * 100, m.job() * 100);
        Theme.text(g, cut, x + 1, y + 13, Theme.GREEN);
        Theme.text(g, parts, x + 1 + this.font.width(cut), y + 13, Theme.SUB);
        if (over(x, y + 11, cw, 11)) tooltip = List.of(Component.literal("§6對同級一般怪的實際減傷"),
                Component.literal("§7護甲、保護附魔和體質給的護甲合在一起算，超過 45% 的部分只算 6 成"), Component.literal("§7主職的最後減傷另外乘，不受裝備影響"));

        int footY = y + ch - 18;
        int listY = y + 25;
        int listH = footY - 4 - listY;
        int rowH = Math.max(31, listH / Math.max(1, stats.size()));
        scrollArea(g, x, listY, cw, listH, rowH * stats.size() - 3);
        int rowW = cw - (scrollMax > 0 ? 6 : 0);

        clip(g, x, listY, cw, listH);
        for (int i = 0; i < stats.size(); i++) {
            int ry = listY + i * rowH - scroll;
            if (ry + rowH <= listY || ry >= listY + listH) continue;
            statRow(g, d, stats.get(i), x, ry, rowW, rowH - 3, left);
        }
        g.disableScissor();

        boolean dirty = pendingTotal() > 0;
        button(g, "apply", dirty ? "確認配點 (" + pendingTotal() + ")" : "確認配點", x + cw - 96, footY, 96, 18,
                dirty, Theme.GREEN, this::applyPending);
        button(g, "undo", "還原", x + cw - 150, footY, 50, 18, dirty, Theme.BORDER, pending::clear);
        if (dirty) Theme.text(g, "尚未套用", x + 1, footY + 5, Theme.GOLD);
    }

    private void statRow(GuiGraphics g, PlayerRpgData d, RpgSetting.StatDef st, int x, int y, int rw, int rh, int left) {
        int have = d.getStat(st.id());
        int add = pending.getOrDefault(st.id(), 0);
        boolean hov = over(x, y, rw, rh) && my >= viewY && my < viewY + viewH;
        Theme.panel(g, x, y, rw, rh, hov ? Theme.PANEL_HI : Theme.SLOT, add > 0 ? Theme.GOLD : Theme.BORDER);
        Theme.icon(g, st.id(), x + 4, y + (rh - 24) / 2, 24);

        int tx = x + 33;
        int ty = y + Math.max(2, (rh - 28) / 2);
        Theme.text(g, st.displayName(), tx, ty, Theme.TEXT);
        int nx = tx + this.font.width(st.displayName()) + 6;
        Theme.text(g, String.valueOf(have), nx, ty, Theme.GOLD);
        if (add > 0) Theme.text(g, "+" + add, nx + this.font.width(String.valueOf(have)) + 4, ty, Theme.GREEN);

        int gift = RpgSetting.get().classDef(d.getPlayerClass()).startStats().getOrDefault(st.id(), 0);
        if (gift > 0) Theme.text(g, "主職 +" + gift, nx + this.font.width(have + (add > 0 ? " +" + add : "")) + 10, ty, Theme.BLUE);
        int total = have + add + gift;
        String desc = (total > 0 ? "" : "每點 ") + String.join("、", EffectText.statLines(st.effects(), Math.max(1, total)));
        int color = add > 0 ? Theme.GREEN : total > 0 ? Theme.TEXT : Theme.SUB;
        List<FormattedCharSequence> lines = this.font.split(Component.literal(desc), rw - 33 - 48);
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            g.drawString(this.font, lines.get(i), tx, ty + 10 + i * 10, color, false);
        }

        int by = y + (rh - 18) / 2;
        int plus = x + rw - 23;
        int minus = plus - 21;
        // 按鈕沒有完整露出時不給按，避免點到捲動區外
        if (by >= viewY && by + 18 <= viewY + viewH) {
            button(g, "minus_" + st.id(), "-", minus, by, 18, 18, add > 0, Theme.BORDER, () -> change(st.id(), -1));
            button(g, "plus_" + st.id(), "+", plus, by, 18, 18, left > 0, Theme.GOLD, () -> change(st.id(), 1));
        }
        if (hov && mx < minus) {
            List<Component> tip = new ArrayList<>();
            tip.add(Component.literal("§6" + st.displayName() + "§7　每點效果"));
            for (String l : EffectText.lines(st.effects(), 1)) tip.add(Component.literal("§f" + l));
            if (total > 0) {
                tip.add(Component.literal(add > 0 ? "§7套用後 " + total + " 點" : "§7目前 " + total + " 點"));
                for (String l : EffectText.statLines(st.effects(), total)) tip.add(Component.literal("§a" + l));
                if (total > RpgSetting.get().damageSoft()) tip.add(Component.literal("§7超過 " + EffectText.trim(RpgSetting.get().damageSoft()) + " 點後，傷害加成只算一半"));
            }
            tooltip = tip;
        }
    }

    private void change(String stat, int dir) {
        PlayerRpgData d = data();
        if (d == null) return;
        int step = hasControlDown() ? Integer.MAX_VALUE : hasShiftDown() ? 5 : 1;
        int now = pending.getOrDefault(stat, 0);
        int next = dir > 0 ? now + Math.min(step, d.getStatusPoints() - pendingTotal()) : now - Math.min(step, now);
        if (next <= 0) pending.remove(stat);
        else pending.put(stat, next);
    }

    private void applyPending() {
        pending.forEach((stat, n) -> PacketDistributor.sendToServer(new AllocateStatPayload(stat, n)));
        pending.clear();
    }

    // ---------------- 熟練 ----------------
    private void drawProfs(GuiGraphics g, PlayerRpgData d, int x, int y, int cw, int ch) {
        RpgSetting s = RpgSetting.get();
        List<String> profs = s.activeProfs();
        int rowH = Math.min(54, (ch + 3) / profs.size());
        for (int i = 0; i < profs.size(); i++) {
            String key = profs.get(i);
            int ry = y + i * rowH;
            int rh = rowH - 3;
            double total = d.getProficiencyExp(key);
            int lvl = s.profLevel(total);
            boolean max = lvl >= s.profMaxLevel();
            Theme.panel(g, x, ry, cw, rh, Theme.SLOT, Theme.BORDER);
            Theme.icon(g, key, x + 6, ry + (rh - 26) / 2, 26);
            int tx = x + 38;
            int rx = x + cw - 7;
            int ty = ry + (rh - 30) / 2;
            String name = RpgRules.profDisplayName(key);
            Theme.text(g, name, tx, ty, Theme.TEXT);
            Theme.text(g, "Lv." + lvl, tx + this.font.width(name) + 6, ty, Theme.GOLD);
            Theme.right(g, name + "傷害"
                    + " +" + EffectText.trim(lvl * s.profBonusPerLevel(key) * 100.0) + "%", rx, ty, Theme.GREEN);
            Theme.bar(g, tx, ty + 11, rx - tx, 7, s.profProgress(total), max ? Theme.GOLD : Theme.BLUE);
            Theme.text(g, profHint(key), tx, ty + 21, Theme.SUB);
            Theme.right(g, max ? "已滿級" : String.format(Locale.ROOT, "%.0f / %.0f",
                    total - s.profThreshold(lvl), s.profCost(lvl + 1)), rx, ty + 21, Theme.SUB);
        }
    }

    private static String profHint(String key) {
        return switch (key) {
            case RpgRules.MELEE -> "用劍或斧攻擊";
            case RpgRules.RANGED -> RpgSetting.get().gunMode() ? "用槍、弓或弩射擊" : "用弓或弩射擊";
            case RpgRules.MAGIC -> "用法術造成傷害";
            default -> "";
        };
    }

    // ---------------- 隊伍 ----------------
    private static int partyView; // 0 = 隊員，1 = 傷害總表，2 = Boss
    private static final String[] PARTY_VIEWS = {"隊員", "傷害總表", "Boss"};

    private static void party(String command) {
        var connection = Minecraft.getInstance().getConnection();
        if (connection != null) connection.sendCommand("rpg party " + command);
    }

    private void drawParty(GuiGraphics g, int x, int y, int cw, int ch) {
        PartyPayload now = PartyPayload.current;
        int vw = 54;
        for (int i = 0; i < PARTY_VIEWS.length; i++) {
            int view = i;
            button(g, "party_view_" + i, PARTY_VIEWS[i], x + i * (vw + 3), y, vw, 16, true,
                    partyView == i ? Theme.GOLD : Theme.BORDER, () -> {
                        partyView = view;
                        scroll = 0;
                    });
        }
        int top = y + 20;
        int bh = ch - 20;
        if (partyView == 2) {
            drawBoss(g, now.boss(), x, top, cw, bh);
            return;
        }
        if (!RpgSetting.get().partyEnabled()) {
            Theme.center(g, "伺服器沒有開放組隊", x + cw / 2, top + bh / 2 - 4, Theme.SUB);
            return;
        }
        if (partyView == 1) drawTotals(g, now, x, top, cw, bh);
        else drawMembers(g, now, x, top, cw, bh);
    }

    private static String myName() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p == null ? "" : p.getScoreboardName();
    }

    private void drawMembers(GuiGraphics g, PartyPayload now, int x, int y, int cw, int ch) {
        RpgSetting s = RpgSetting.get();
        Minecraft mc = Minecraft.getInstance();
        String me = myName();
        List<PartyPayload.Member> members = now.members();
        boolean leader = members.isEmpty() || members.get(0).name().equals(me);
        int top = y;
        if (!now.inviter().isEmpty()) {
            Theme.panel(g, x, top, cw, 20, 0xFF4A3D1C, Theme.GOLD);
            Theme.text(g, Theme.fit(now.inviter() + " 邀請你組隊", cw - 92), x + 6, top + 6, Theme.GOLD);
            button(g, "party_accept", "接受", x + cw - 84, top + 2, 38, 16, true, Theme.GREEN, () -> party("accept"));
            button(g, "party_decline", "拒絕", x + cw - 42, top + 2, 38, 16, true, Theme.RED, () -> party("decline"));
            top += 24;
        }
        if (members.isEmpty()) {
            Theme.text(g, "還沒有隊伍，邀請別人就會自動建立", x + 1, top + 4, Theme.GOLD);
        } else {
            Theme.text(g, members.size() + " / " + s.partyMaxSize() + " 人", x + 1, top + 4, Theme.GOLD);
            boolean fire = now.friendlyFire();
            button(g, "party_fire", "友傷：" + (fire ? "開" : "關"), x + cw - 146, top, 60, 16, leader,
                    fire ? Theme.RED : Theme.GREEN, () -> party("friendlyfire " + (fire ? "off" : "on")));
            int even = now.even();
            button(g, "party_share", "分配：" + (even >= 100 ? "平均" : even <= 0 ? "看傷害" : "混合"), x + cw - 217, top, 68, 16, leader, Theme.BLUE,
                    () -> party("share " + (even >= 100 ? "damage" : even <= 0 ? "mixed" : "even")));
            if (leader) button(g, "party_disband", "解散", x + cw - 83, top, 40, 16, true, Theme.RED, () -> party("disband"));
            button(g, "party_leave", "離開", x + cw - 40, top, 40, 16, true, Theme.BORDER, () -> party("leave"));
        }
        top += 20;
        // 隊友在上，下面接可以邀請的人，共用一個捲動區
        List<String> others = new ArrayList<>();
        boolean canInvite = leader && members.size() < s.partyMaxSize();
        if (canInvite && mc.getConnection() != null) {
            for (var p : mc.getConnection().getOnlinePlayers()) {
                String n = p.getProfile().getName();
                if (!n.equals(me) && members.stream().noneMatch(m -> m.name().equals(n))) others.add(n);
            }
            others.sort(String.CASE_INSENSITIVE_ORDER);
        }
        int vh = y + ch - 12 - top;
        int rowH = 21;
        scrollArea(g, x, top, cw, vh, members.size() * rowH + (leader ? 14 + Math.max(1, others.size()) * rowH : 0));
        clip(g, x, top, cw, vh);
        int ry = top - scroll;
        int inner = cw - 6;
        for (int i = 0; i < members.size(); i++, ry += rowH) {
            PartyPayload.Member m = members.get(i);
            boolean near = m.state() == PartyPayload.NEAR;
            Theme.panel(g, x, ry, inner, rowH - 2, Theme.SLOT, i == 0 ? Theme.GOLD : Theme.BORDER);
            RpgHud.face(g, m.id(), x + 4, ry + 3, 13);
            Theme.text(g, Theme.fit(m.name(), 62), x + 20, ry + 6, near ? Theme.TEXT : Theme.DIM);
            if (m.state() == PartyPayload.OFFLINE) Theme.text(g, "離線", x + 86, ry + 6, Theme.DIM);
            else {
                Theme.text(g, "Lv." + m.level(), x + 86, ry + 6, Theme.GREEN);
                if (near) Theme.bar(g, x + 120, ry + 6, Math.max(20, inner - 120 - (leader && i > 0 ? 92 : 46)), 7, m.health(), Theme.RED);
                else Theme.text(g, "太遠，分不到", x + 120, ry + 6, Theme.DIM);
            }
            if (i == 0) Theme.right(g, "隊長", x + inner - 6, ry + 6, Theme.GOLD);
            else if (leader && shown(ry, rowH, top, vh)) {
                button(g, "party_leader_" + m.name(), "升隊長", x + inner - 80, ry + 1, 40, 17, true, Theme.BORDER, () -> party("leader " + m.name()));
                button(g, "party_kick_" + m.name(), "踢出", x + inner - 38, ry + 1, 36, 17, true, Theme.BORDER, () -> party("kick " + m.name()));
            }
        }
        if (leader) {
            Theme.text(g, "邀請線上玩家", x + 1, ry + 3, Theme.SUB);
            ry += 14;
            if (others.isEmpty()) Theme.text(g, canInvite ? "目前沒有可以邀請的人" : "隊伍已滿", x + 5, ry + 5, Theme.DIM);
            for (String n : others) {
                Theme.panel(g, x, ry, inner, rowH - 2, Theme.SLOT, Theme.BORDER);
                Theme.text(g, Theme.fit(n, inner - 60), x + 5, ry + 6, Theme.TEXT);
                if (shown(ry, rowH, top, vh)) {
                    button(g, "party_invite_" + n, "邀請", x + inner - 38, ry + 1, 36, 17, true, Theme.GREEN, () -> party("invite " + n));
                }
                ry += rowH;
            }
        }
        g.disableScissor();
        String each = EffectText.trim(s.partyBonus() * 100);
        Theme.text(g, Theme.fit(members.isEmpty() ? "同維度 " + EffectText.trim(s.partyRange()) + " 格內一起分經驗，每多一人總經驗 +" + each + "%"
                : "目前總經驗 +" + EffectText.trim(Math.round(now.bonus() * 1000) / 10.0) + "% (附近每多一人 +" + each + "%)", cw),
                x + 1, y + ch - 9, now.bonus() > 0 ? Theme.GREEN : Theme.SUB);
    }

    /** 按鈕要完整露出才能按，避免按到捲動區外面。 */
    private static boolean shown(int ry, int rowH, int top, int vh) {
        return ry >= top - 2 && ry + rowH <= top + vh + 4;
    }

    private void drawTotals(GuiGraphics g, PartyPayload now, int x, int y, int cw, int ch) {
        if (now.members().isEmpty()) {
            Theme.center(g, "組隊後才會統計隊友的總傷害", x + cw / 2, y + ch / 2 - 4, Theme.SUB);
            return;
        }
        List<PartyPayload.Hit> hits = new ArrayList<>();
        for (PartyPayload.Member m : now.members()) hits.add(new PartyPayload.Hit(m.name() + (m.heal() >= 1F ? "  (補血 " + big(m.heal()) + ")" : ""), m.damage()));
        hits.sort(Comparator.comparing(PartyPayload.Hit::damage).reversed());
        if (now.members().get(0).name().equals(myName())) {
            button(g, "party_reset", "歸零", x + cw - 40, y, 40, 16, true, Theme.BORDER, () -> party("reset"));
        }
        Theme.text(g, "全隊 " + damageTable(g, hits, x, y + 20, cw, ch - 20) + " 傷害", x + 1, y + 4, Theme.GOLD);
    }

    private void drawBoss(GuiGraphics g, PartyPayload.Boss boss, int x, int y, int cw, int ch) {
        if (boss.name().isEmpty()) {
            Theme.center(g, "還沒打過 Boss，打到後會列出每個人的傷害", x + cw / 2, y + ch / 2 - 4, Theme.SUB);
            return;
        }
        boolean dead = boss.health() <= 0F;
        Theme.text(g, Theme.fit(boss.name(), cw - 100), x + 1, y + 2, Theme.GOLD);
        Theme.right(g, dead ? "已擊敗" : String.format(Locale.ROOT, "%.0f / %.0f", boss.health(), boss.maxHealth()),
                x + cw - 1, y + 2, dead ? Theme.GREEN : Theme.TEXT);
        Theme.bar(g, x, y + 13, cw, 6, boss.health() / Math.max(1F, boss.maxHealth()), Theme.RED);
        damageTable(g, boss.hits(), x, y + 24, cw, ch - 24);
    }

    /** 傷害排行，回傳總傷害的文字。 */
    private String damageTable(GuiGraphics g, List<PartyPayload.Hit> hits, int x, int y, int cw, int ch) {
        double total = hits.stream().mapToDouble(PartyPayload.Hit::damage).sum();
        double best = Math.max(1.0, hits.stream().mapToDouble(PartyPayload.Hit::damage).max().orElse(1.0));
        int rowH = 24;
        scrollArea(g, x, y, cw, ch, hits.size() * rowH);
        clip(g, x, y, cw, ch);
        int inner = cw - 6;
        for (int i = 0; i < hits.size(); i++) {
            PartyPayload.Hit hit = hits.get(i);
            int ry = y + i * rowH - scroll;
            boolean me = hit.name().equals(myName()) || hit.name().startsWith(myName() + "  (");
            Theme.panel(g, x, ry, inner, rowH - 2, Theme.SLOT, me ? Theme.GOLD : Theme.BORDER);
            Theme.text(g, Theme.fit((i + 1) + ". " + hit.name(), inner - 110), x + 5, ry + 3, me ? Theme.GOLD : Theme.TEXT);
            Theme.right(g, big(hit.damage()) + String.format(Locale.ROOT, "  %.0f%%", total <= 0 ? 0 : hit.damage() / total * 100), x + inner - 5, ry + 3, Theme.TEXT);
            Theme.bar(g, x + 5, ry + 14, inner - 10, 5, hit.damage() / best, i == 0 ? Theme.GOLD : Theme.BLUE);
        }
        g.disableScissor();
        return big(total);
    }

    private static String big(double v) {
        return v >= 1_000_000 ? String.format(Locale.ROOT, "%.1f 萬", v / 10000) : String.format(Locale.ROOT, "%,.0f", v);
    }

    // ---------------- 美食 ----------------
    private static String foodId(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private void drawFood(GuiGraphics g, PlayerRpgData d, int x, int y, int cw, int ch) {
        if (allFoods == null) {
            allFoods = BuiltInRegistries.ITEM.stream().filter(i -> i.components().has(DataComponents.FOOD)).toList();
        }
        List<Item> foods = new ArrayList<>(allFoods);
        foods.sort(Comparator.comparing(i -> !d.hasEaten(foodId(i)))); // 吃過的排前面
        long eaten = foods.stream().filter(i -> d.hasEaten(foodId(i))).count();

        Theme.text(g, "美食圖鑑", x + 1, y + 1, Theme.GOLD);
        Theme.right(g, eaten + " / " + foods.size(), x + cw - 1, y + 1, Theme.TEXT);
        Theme.bar(g, x, y + 12, cw, 6, foods.isEmpty() ? 0 : (double) eaten / foods.size(), Theme.GOLD);

        int listY = y + 22;
        int listH = ch - 22;
        int cell = 21;
        int cols = (cw - 6) / cell;
        int pad = (cw - 6 - cols * cell) / 2;
        scrollArea(g, x, listY, cw, listH, (foods.size() + cols - 1) / cols * cell);
        clip(g, x, listY, cw, listH);
        for (int i = 0; i < foods.size(); i++) {
            int cx = x + pad + i % cols * cell;
            int cy = listY + i / cols * cell - scroll;
            if (cy + cell <= listY || cy >= listY + listH) continue;
            int times = d.getEatCount(foodId(foods.get(i)));
            boolean hov = over(cx, cy, cell - 1, cell - 1) && my >= listY && my < listY + listH;
            Theme.panel(g, cx, cy, cell - 1, cell - 1, hov ? Theme.PANEL_HI : Theme.SLOT, times > 0 ? Theme.GOLD : Theme.BORDER);
            ItemStack stack = new ItemStack(foods.get(i));
            Theme.item(g, stack, cx + 2, cy + 2, 1);
            if (times == 0) g.fill(cx + 1, cy + 1, cx + cell - 2, cy + cell - 2, 200, 0xB010141D); // 沒吃過：變暗
            if (hov) {
                tooltip = List.of(stack.getHoverName(), Component.literal(times > 0
                        ? "§a已品嚐 " + times + " 次" : "§7尚未品嚐，第一次吃可獲得經驗"));
            }
        }
        g.disableScissor();
    }

    // ------------------------------------------------------------------ 輸入
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (KeybindHandler.OPEN_STATUS.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
