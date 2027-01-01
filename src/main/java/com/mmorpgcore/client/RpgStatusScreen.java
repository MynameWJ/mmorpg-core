package com.mmorpgcore.client;

import com.mmorpgcore.config.Effect;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.Mitigation;
import com.mmorpgcore.network.AdminEditPayload;
import com.mmorpgcore.network.AllocateStatPayload;
import com.mmorpgcore.network.OverviewPayload;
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
        STATS("屬性", "STR"), OVERVIEW("整體", RpgRules.HUMAN), CLASS("主職", RpgRules.WARRIOR), JOB("副職", RpgRules.CRAFT_LIFE), PROFS("熟練", "TALENT"),
        PARTY("隊伍", RpgRules.PRIEST);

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
    private static boolean showModel; // 角色卡：主職圖 / 自己的 3D 角色
    private static boolean foodView; // 廚師頁：能力 / 美食圖鑑
    private int lastAsk;

    public RpgStatusScreen() {
        super(Theme.lit("RPG 狀態面板"));
    }

    @Override
    protected void draw(GuiGraphics g) {
        PlayerRpgData d = data();
        if (d == null) return;
        if (Minecraft.getInstance().player.tickCount % 20 == 0 && (tab == Tab.STATS || tab == Tab.OVERVIEW) && lastAsk != Minecraft.getInstance().player.tickCount) {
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

    // ================================================================== 創角：種族、主職、副職三頁自由切換，都選好才一次送出
    private int page = -1; // 創角目前看的頁，-1 = 還沒決定 (從第一個沒選的開始)
    private static final String[] STEPS = {"種族", "主職", "副職"};

    /** 左邊選單、中間立繪、右邊能力。還沒點選時，先預覽滑鼠指到的 (或第一個)。 */
    private void drawCreation(GuiGraphics g, PlayerRpgData d) {
        RpgSetting s = RpgSetting.get();
        String[] own = {d.getRace(), d.getPlayerClass(), d.getFocus()}; // 已經定下來的 (用重製券時，其他兩項不會變)
        if (!RpgRules.NONE.equals(selClass) && !s.isActiveClass(selClass)) selClass = RpgRules.NONE; // 重新載入設定後可能不開放了
        if (page < 0) for (int i = 2; i >= 0; i--) if (RpgRules.NONE.equals(own[i])) page = i;
        int step = Math.max(0, page);
        List<String> ids = step == 0 ? RpgRules.RACES : step == 1 ? s.activeClasses() : RpgRules.JOBS;
        String[] picks = {selRace, selClass, selJob};
        for (int i = 0; i < 3; i++) if (!RpgRules.NONE.equals(own[i])) picks[i] = own[i];
        String sel = picks[step];
        boolean locked = !RpgRules.NONE.equals(own[step]);

        // 三個分頁：隨時可以點過去先看，選好的打勾並寫出選了什麼
        int sx = PAD;
        for (int i = 0; i < STEPS.length; i++) {
            boolean done = !RpgRules.NONE.equals(picks[i]), on = i == step;
            String label = STEPS[i] + (done ? "：" + (i == 0 ? s.raceName(picks[i]) : i == 1 ? s.className(picks[i]) : s.jobName(picks[i])) : "");
            String text = (done ? "✔ " : (i + 1) + " ") + label;
            int bw = Theme.width(text) + 14;
            boolean hov = over(sx, PAD, bw, 15);
            int go = i;
            Theme.panel(g, sx, PAD, bw, 15, on ? 0xFF3A3220 : hov ? Theme.PANEL_HI : Theme.SLOT, on ? Theme.GOLD : hov ? Theme.SUB : done ? Theme.GREEN : Theme.BORDER);
            Theme.text(g, text, sx + 7, PAD + 4, on ? Theme.GOLD : done ? Theme.GREEN : Theme.TEXT);
            hits.add(new Hit("step_" + i, sx, PAD, bw, 15, () -> { page = go; scroll = 0; }));
            sx += bw + 4;
        }
        String note = locked ? "這項已經選定，要用重製券才能更改" : step == 2 ? "四個都能練，專精可以練到 " + s.jobFocusMax() + " 級" : "三頁都能先看，按下開始冒險才會定下來";
        Theme.slim(g, note, w - PAD - 22, PAD + 4, w - sx - PAD - 28, Theme.SUB, 2);
        button(g, "handbook", "?", w - PAD - 16, PAD, 16, 16, true, Theme.GOLD, () -> HandbookScreen.open(this));
        if (over(w - PAD - 16, PAD, 16, 16)) tooltip = List.of(Theme.lit("冒險手冊"), Theme.lit("§7玩法說明與目標"));

        int top = PAD + 20, bottom = h - PAD, ch = bottom - top;
        int lw = 106, x = PAD;
        int rowH = Math.min(36, (ch + 3) / ids.size());
        String shown = sel;
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            int ry = top + i * rowH, rh = rowH - 3, ic = Math.min(26, rh - 4), color = Theme.accent(id);
            boolean on = id.equals(sel), hov = over(x, ry, lw, rh);
            if (hov && (locked || RpgRules.NONE.equals(sel))) shown = id;
            Theme.panel(g, x, ry, lw, rh, on || hov ? Theme.PANEL_HI : Theme.PANEL, on ? color : hov ? Theme.SUB : Theme.BORDER);
            g.fill(x + 1, ry + 2, x + 3, ry + rh - 2, on || hov ? color : color & 0x60FFFFFF);
            Theme.icon(g, id, x + 6, ry + (rh - ic) / 2, ic);
            Theme.slim(g, step == 0 ? s.raceName(id) : step == 1 ? s.className(id) : s.jobName(id), x + 10 + ic, ry + rh / 2 - 9, lw - ic - 14, on ? color : Theme.TEXT, 0);
            Theme.slim(g, tagline(id), x + 10 + ic, ry + rh / 2 + 1, lw - ic - 14, Theme.SUB, 0);
            hits.add(new Hit(id, x, ry, lw, rh, () -> {
                if (locked) return;
                scroll = 0;
                if (step == 0) selRace = id;
                else if (step == 1) selClass = id;
                else selJob = id;
            }));
        }
        if (RpgRules.NONE.equals(shown)) shown = ids.get(0);

        int px = x + lw + PAD, pw = step == 1 ? Math.min(128, w * 28 / 100) : Math.min(148, w * 32 / 100);
        String name = step == 0 ? s.raceName(shown) : step == 1 ? s.className(shown) : s.jobName(shown);
        portrait(g, shown, name, px, top, pw, ch, step == 1);

        int dx = px + pw + PAD, dw = w - PAD - dx, foot = bottom - 22;
        Theme.panel(g, dx, top, dw, foot - 4 - top, Theme.SLOT, Theme.BORDER);
        int ax = dx + 6, aw = dw - 12, ay = top + 6;
        if (step == 0) drawRace(g, s.race(shown), ax, ay, aw, foot - 10 - ay);
        else {
            if (step == 1) ay = gift(g, s.classDef(shown), ax, ay, aw);
            else {
                Theme.text(g, jobHint(shown), ax, ay, Theme.SUB);
                ay += 13;
            }
            abilities(g, step == 1 ? s.classDef(shown).abilities() : s.job(shown).abilities(), step == 1 ? d.getLevel() : 0,
                    step == 1 ? s.maxLevel() : s.jobFocusMax(), ax, ay, aw, foot - 9 - ay, Theme.accent(shown));
        }
        int next = -1; // 下一個還沒選的
        for (int i = 1; i <= 2; i++) if (next < 0 && RpgRules.NONE.equals(picks[(step + i) % 3])) next = (step + i) % 3;
        boolean ready = !RpgRules.NONE.equals(sel), all = ready && next < 0;
        int to = next;
        button(g, "later", "之後再選", dx, foot, 54, 22, true, Theme.BORDER, this::onClose);
        button(g, "confirm", !ready ? "← 先選一個" : all ? "確定，開始冒險" : "接著選" + STEPS[to], dx + 58, foot, dw - 58, 22, ready, Theme.GOLD, () -> {
            scroll = 0;
            if (all) PacketDistributor.sendToServer(new SelectIdentityPayload(picks[0], picks[1], picks[2]));
            else page = to;
        });
    }

    /** 一句話特色。 */
    static String tagline(String id) {
        return switch (id) {
            case RpgRules.HUMAN -> "全能、升級快";
            case RpgRules.ELF -> "遠程與魔法";
            case RpgRules.DWARF -> "耐打、挖礦";
            case RpgRules.DEMON -> "吸血、越殺越強";
            case RpgRules.ORC -> "越挨打越痛";
            case RpgRules.ANGEL -> "團隊補血";
            case RpgRules.WARRIOR -> "近戰輸出";
            case RpgRules.ASSASSIN -> "近戰爆發";
            case RpgRules.GUARDIAN -> "坦克扛傷";
            case RpgRules.ARCHER -> "遠程輸出";
            case RpgRules.MAGE -> "範圍魔法";
            case RpgRules.GUNNER -> "槍械連射";
            case RpgRules.PRIEST -> "輔助補血";
            case RpgRules.CHEF -> "料理藥效";
            case RpgRules.MINER -> "多挖礦石";
            case RpgRules.FARMER -> "收成畜牧";
            case RpgRules.FISHER -> "釣魚尋寶";
            default -> "";
        };
    }

    private static final String[] RATE = {"輸出", "生存", "輔助", "簡單"};

    /** 主職的四項評分 (1~5)，只給新手參考，不影響數值。 */
    private static int[] rating(String cls) {
        return switch (cls) {
            case RpgRules.WARRIOR -> new int[] {5, 3, 1, 5};
            case RpgRules.ASSASSIN -> new int[] {5, 2, 1, 2};
            case RpgRules.GUARDIAN -> new int[] {2, 5, 4, 4};
            case RpgRules.ARCHER -> new int[] {4, 2, 1, 4};
            case RpgRules.MAGE -> new int[] {4, 2, 2, 3};
            case RpgRules.GUNNER -> new int[] {4, 2, 1, 4};
            case RpgRules.PRIEST -> new int[] {2, 3, 5, 3};
            default -> null;
        };
    }

    /** 立繪：下方壓暗後放大名稱、特色；rated = 再加四項評分。 */
    private void portrait(GuiGraphics g, String id, String name, int x, int y, int pw, int ph, boolean rated) {
        int color = Theme.accent(id);
        int[] rate = rated ? rating(id) : null;
        Theme.panel(g, x, y, pw, ph, Theme.SLOT, color);
        int block = 34 + (rate == null ? 0 : 44);
        art(g, id, x + 1, y + 1, pw - 2, ph - block);
        g.fillGradient(x + 1, y + ph - block - 14, x + pw - 1, y + ph - block, 0x0010141D, 0xFF10141D);
        g.fill(x + 1, y + ph - block, x + pw - 1, y + ph - 1, 0xFF10141D);
        int ty = y + ph - block - 2;
        float big = pw >= 100 ? 2F : 1.5F;
        g.pose().pushPose();
        g.pose().translate(x + 7, ty, 0);
        g.pose().scale(big, big, 1);
        g.drawString(this.font, Theme.fit(name, (int) ((pw - 12) / big)), 0, 0, color, true);
        g.pose().popPose();
        Theme.slim(g, tagline(id), x + 7, ty + 20, pw - 14, Theme.TEXT, 0);
        if (rate == null) return;
        int lead = 20; // 文字欄寬，其他語言比較長
        for (String s : RATE) lead = Math.max(lead, Theme.width(s));
        for (int i = 0; i < 4; i++) {
            int ry = ty + 34 + i * 10;
            Theme.text(g, RATE[i], x + 7, ry, Theme.SUB);
            int from = x + 10 + lead, cell = (pw - 18 - lead) / 5;
            for (int k = 0; k < 5; k++) Theme.round(g, from + k * cell, ry + 2, cell - 2, 5, k < rate[i] ? color : 0xFF2B3448);
        }
    }

    /** 角色圖完整放在區域裡 (不裁到頭和角)，靠下對齊，上方多出來的地方延伸圖的背景色。 */
    private static void art(GuiGraphics g, String id, int x, int y, int aw, int ah) {
        if (aw >= ah) { // 區域偏寬時照樣填滿
            Theme.portrait(g, id, x, y, aw, ah);
            return;
        }
        Theme.artTop(g, id, x, y, aw, ah - aw);
        Theme.portrait(g, id, x, y + ah - aw, aw, aw);
    }

    /** 種族：優點和代價分開列。 */
    private void drawRace(GuiGraphics g, RpgSetting.RaceDef race, int x, int y, int cw, int ch) {
        if (race == null) return;
        List<String> good = new ArrayList<>(), bad = new ArrayList<>();
        for (String line : EffectText.lines(race.effects(), 1.0)) (line.contains(" -") && !line.startsWith("摔落") ? bad : good).add(line);
        int total = 0;
        for (List<String> part : List.of(good, bad)) if (!part.isEmpty()) {
            total += 17;
            for (String line : part) total += this.font.split(Theme.lit(line), cw - 22).size() * 10 + 8;
        }
        scrollArea(g, x, y, cw, ch, total);
        clip(g, x, y, cw, ch);
        int ry = y - scroll;
        for (List<String> part : List.of(good, bad)) {
            if (part.isEmpty()) continue;
            int color = part == good ? Theme.GREEN : Theme.RED;
            Theme.text(g, part == good ? "種族能力" : "代價", x + 1, ry + 2, color);
            ry += 14;
            for (String line : part) {
                List<FormattedCharSequence> lines = this.font.split(Theme.lit(line), cw - 22);
                int rh = lines.size() * 10 + 8;
                Theme.round(g, x, ry, cw - 6, rh - 3, Theme.PANEL_HI);
                g.fill(x, ry + 1, x + 2, ry + rh - 4, color);
                for (int i = 0; i < lines.size(); i++) g.drawString(this.font, lines.get(i), x + 8, ry + 3 + i * 10, Theme.TEXT, false);
                ry += rh;
            }
            ry += 3;
        }
        g.disableScissor();
    }

    /** 開局送的屬性點，回傳下一行 y。 */
    private int gift(GuiGraphics g, RpgSetting.ClassDef c, int x, int y, int cw) {
        List<String> gift = new ArrayList<>();
        c.startStats().forEach((id, n) -> RpgSetting.get().stats().stream().filter(st -> st.id().equals(id)).findFirst().ifPresent(st -> gift.add(st.displayName() + " +" + n)));
        if (gift.isEmpty()) return y;
        Theme.slim(g, "開局送 " + String.join("、", gift), x, y, cw, Theme.BLUE, 0);
        return y + 13;
    }

    // ================================================================== 主職
    /** 上排是所有主職，下面左邊立繪、右邊是選到的那個的全部能力。 */
    private void drawClasses(GuiGraphics g, PlayerRpgData d, int x, int y, int cw, int ch, String sel, Consumer<String> pick) {
        RpgSetting s = RpgSetting.get();
        iconRow(g, s.activeClasses(), x, y, cw, sel, d.getPlayerClass(), true, pick);
        int top = y + 43, ph = y + ch - top, pw = 92;
        RpgSetting.ClassDef c = s.classDef(sel);
        boolean mine = sel.equals(d.getPlayerClass());
        portrait(g, sel, c.displayName(), x, top, pw, ph, true);
        int ax = x + pw + 5, aw = cw - pw - 5;
        Theme.panel(g, ax, top, aw, ph, Theme.SLOT, Theme.BORDER);
        int ay = gift(g, c, ax + 6, top + 5, aw - 60);
        Theme.right(g, mine ? "目前主職" : "預覽", ax + aw - 6, top + 5, mine ? Theme.GREEN : Theme.DIM);
        ay = Math.max(ay, top + 18);
        abilities(g, c.abilities(), mine ? d.getLevel() : 0, s.maxLevel(), ax + 6, ay, aw - 12, top + ph - ay - 4, Theme.accent(sel));
    }

    private void iconRow(GuiGraphics g, List<String> ids, int x, int y, int rw, String sel, String mine, boolean classes, Consumer<String> pick) {
        RpgSetting s = RpgSetting.get();
        int gap = 3;
        int cw = (rw - gap * (ids.size() - 1)) / ids.size();
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            int cx = x + i * (cw + gap);
            boolean on = id.equals(sel);
            Theme.panel(g, cx, y, cw, 39, on || over(cx, y, cw, 39) ? Theme.PANEL_HI : Theme.SLOT, on ? Theme.accent(id) : id.equals(mine) ? Theme.GREEN : Theme.BORDER);
            if (on) g.fill(cx + 3, y + 37, cx + cw - 3, y + 38, Theme.accent(id));
            Theme.icon(g, id, cx + cw / 2 - 11, y + 3, 22);
            Theme.slim(g, classes ? s.className(id) : s.jobName(id), cx + cw / 2, y + 28, cw - 2, on ? Theme.accent(id) : id.equals(mine) ? Theme.GREEN : Theme.TEXT, 1);
            hits.add(new Hit(id, cx, y, cw, 39, () -> {
                scroll = 0;
                pick.accept(id);
            }));
        }
    }

    /** 能力時間軸：一直都有的在最上面，其他依等級往下排。學會的點亮，下一個用金色標出來，還沒到的變暗。 */
    private void abilities(GuiGraphics g, RpgSetting.Abilities a, int level, int maxLevel, int x, int y, int cw, int ch, int accent) {
        record Row(String when, List<FormattedCharSequence> lines, int state, boolean bad) {} // state：0 學會、1 下一個、2 還沒到
        List<Row> rows = new ArrayList<>();
        int tw = cw - 58;
        for (String line : EffectText.lines(a.always(), 1)) rows.add(new Row("固定", this.font.split(Theme.lit(line), tw), 0, line.contains(" -")));
        for (String line : EffectText.lines(a.perLevel(), 1)) rows.add(new Row("每級", this.font.split(Theme.lit(line), tw), 0, false));
        boolean[] next = {false};
        a.steps().forEach((lv, effects) -> {
            String text = String.join("、", EffectText.lines(effects, 1));
            if (lv > maxLevel || text.isEmpty()) return;
            int state = level >= lv ? 0 : next[0] ? 2 : 1;
            if (state == 1) next[0] = true;
            rows.add(new Row("Lv." + lv, this.font.split(Theme.lit(text), tw), state, false));
        });
        int total = rows.stream().mapToInt(r -> r.lines.size() * 10 + 8).sum();
        scrollArea(g, x, y, cw, ch, total);
        clip(g, x, y, cw, ch);
        int ry = y - scroll;
        for (int n = 0; n < rows.size(); n++) {
            Row r = rows.get(n);
            int rh = r.lines.size() * 10 + 8;
            int color = r.state == 0 ? accent : r.state == 1 ? Theme.GOLD : Theme.DIM;
            if (n > 0) g.fill(x + 3, ry, x + 4, ry + 5, r.state == 0 ? accent : Theme.BORDER);
            if (n < rows.size() - 1) g.fill(x + 3, ry + 9, x + 4, ry + rh, rows.get(n + 1).state == 0 ? accent : Theme.BORDER);
            Theme.round(g, x + 1, ry + 4, 5, 5, color);
            if (r.state != 0) g.fill(x + 2, ry + 5, x + 5, ry + 8, Theme.SLOT);
            Theme.round(g, x + 11, ry, cw - 17, rh - 2, r.state == 0 ? Theme.PANEL_HI : r.state == 1 ? 0xFF2E2A1E : Theme.PANEL);
            Theme.text(g, r.when, x + 15, ry + 3, color);
            for (int i = 0; i < r.lines.size(); i++) g.drawString(this.font, r.lines.get(i), x + 48, ry + 3 + i * 10, r.bad ? Theme.RED : r.state == 0 ? Theme.TEXT : Theme.SUB, false);
            ry += rh;
        }
        g.disableScissor();
    }

    // ================================================================== 副職
    private void drawJobs(GuiGraphics g, PlayerRpgData d, int x, int y, int cw, int ch, String sel, Consumer<String> pick) {
        RpgSetting s = RpgSetting.get();
        iconRow(g, RpgRules.JOBS, x, y, cw, sel, d.getFocus(), false, pick);
        int top = y + 43, ph = y + ch - top, pw = 92;
        boolean focus = sel.equals(d.getFocus());
        int lv = s.jobLevel(d, sel), cap = s.jobCap(d, sel), raw = s.rawJobLevel(d.getLifeXp(sel));
        portrait(g, sel, s.jobName(sel), x, top, pw, ph, false);
        if (focus) {
            Theme.round(g, x + 4, top + 4, 36, 13, 0xE03A3220);
            Theme.center(g, "★專精", x + 22, top + 7, Theme.GOLD);
        }
        int ax = x + pw + 5, aw = cw - pw - 5;
        Theme.panel(g, ax, top, aw, ph, Theme.SLOT, Theme.BORDER);
        Theme.text(g, "Lv." + lv + " / " + cap, ax + 6, top + 6, Theme.GREEN);
        boolean chef = sel.equals(RpgRules.CHEF);
        if (chef) button(g, "food", foodView ? "看能力" : "美食圖鑑", ax + aw - 62, top + 3, 58, 14, true, Theme.GOLD, () -> {
            foodView = !foodView;
            scroll = 0;
        });
        else Theme.right(g, jobHint(sel), ax + aw - 6, top + 6, Theme.SUB);
        int by = top + 20;
        double xp = d.getLifeXp(sel), from = s.jobThreshold(lv), to = s.jobThreshold(lv + 1);
        boolean max = lv >= cap;
        Theme.bar(g, ax + 6, by, aw - 86, 7, max ? 1.0 : (xp - from) / (to - from), max ? Theme.GOLD : Theme.accent(sel));
        Theme.right(g, raw > cap ? raw + " 級已凍結" : max ? (focus ? "已滿級" : "專精才能再升") : String.format(Locale.ROOT, "%.0f / %.0f", xp - from, to - from), ax + aw - 6, by, Theme.SUB);
        by += 13;
        if (chef && foodView) drawFood(g, d, ax + 5, by, aw - 10, top + ph - by - 4);
        else abilities(g, s.job(sel).abilities(), lv, focus ? s.jobFocusMax() : LEVEL_ALL, ax + 6, by, aw - 12, top + ph - by - 4, Theme.accent(sel));
    }

    private static final int LEVEL_ALL = Integer.MAX_VALUE;

    static String jobHint(String job) {
        return switch (job) {
            case RpgRules.CHEF -> "吃料理、上菜升級";
            case RpgRules.MINER -> "挖天然的礦升級";
            case RpgRules.FARMER -> "收成、繁殖升級";
            default -> "釣魚升級，常換地方";
        };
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
            int cw = Math.min(tw - 4, 18 + Theme.width(t.title));
            Theme.icon(g, t == Tab.CLASS ? d.getPlayerClass() : t.icon, tx + (tw - cw) / 2 - 1, PAD + 2, 16);
            Theme.slim(g, t.title, tx + (tw - cw) / 2 + 18, PAD + 6, cw - 18, on ? Theme.GOLD : Theme.TEXT, 0);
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
            case OVERVIEW -> drawOverview(g, x + 5, y + 5, rw - 10, ch - 10);
            case PROFS -> drawProfs(g, d, x + 5, y + 5, rw - 10, ch - 10);
            case CLASS -> {
                if (viewClass.isEmpty() || !RpgSetting.get().isActiveClass(viewClass)) viewClass = d.getPlayerClass();
                drawClasses(g, d, x + 5, y + 5, rw - 10, ch - 10, viewClass, id -> viewClass = id);
            }
            case JOB -> {
                if (viewJob.isEmpty()) viewJob = d.getFocus();
                drawJobs(g, d, x + 5, y + 5, rw - 10, ch - 10, viewJob, id -> viewJob = id);
            }
            case PARTY -> drawParty(g, x + 5, y + 5, rw - 10, ch - 10);
        }
    }

    // ---------------- 左側角色卡 ----------------
    private void drawCharacter(GuiGraphics g, PlayerRpgData d, int x, int y, int pw, int ph) {
        RpgSetting s = RpgSetting.get();
        LocalPlayer p = Minecraft.getInstance().player;
        Theme.panel(g, x, y, pw, ph, Theme.PANEL, Theme.BORDER);
        int modelH = ph - 122;
        if (showModel) drawPlayer(g, x + 5, y + 5, pw - 10, modelH, Math.min(50, modelH * 2 / 5));
        else {
            Theme.panel(g, x + 5, y + 5, pw - 10, modelH, Theme.SLOT, Theme.accent(d.getPlayerClass()));
            art(g, d.getPlayerClass(), x + 6, y + 6, pw - 12, modelH - 2);
        }
        if (over(x + 5, y + 5, pw - 10, modelH)) tooltip = List.of(Theme.lit(showModel ? "§7點一下換回主職圖" : "§7點一下看自己的角色"));
        hits.add(new Hit("model", x + 5, y + 5, pw - 10, modelH, () -> showModel = !showModel));

        int cx = x + pw / 2;
        int ly = y + modelH + 10;
        Theme.slim(g, p == null ? "?" : p.getName().getString(), cx, ly, pw - 10, Theme.TEXT, 1);
        ly += 12;
        Theme.slim(g, s.raceName(d.getRace()) + " · " + s.className(d.getPlayerClass()) + " · " + s.jobName(d.getFocus()), cx, ly, pw - 8, Theme.GOLD, 1);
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
                tip.add(Theme.lit("§6經驗加倍券"));
                for (int tier : PlayerRpgData.BOOST_TIERS) {
                    if (d.getBoostTicks(tier) <= 0) continue;
                    tip.add(Theme.lit(tier == boost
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
        button(g, "hud_edit", "調整畫面位置", x + 5, y + ph - 35, pw - 28, 14, true, Theme.BORDER,
                () -> Minecraft.getInstance().setScreen(new HudEditScreen(this)));
        button(g, "handbook", "?", x + pw - 19, y + ph - 35, 14, 14, true, Theme.GOLD, () -> HandbookScreen.open(this));
        if (over(x + pw - 19, y + ph - 35, 14, 14)) tooltip = List.of(Theme.lit("冒險手冊"), Theme.lit("§7玩法說明與目標"));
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
        Theme.text(g, String.valueOf(left), x + 6 + Theme.width("可分配點數"), y + 1, left > 0 ? Theme.GOLD : Theme.SUB);
        Theme.right(g, "Shift ×5　Ctrl 全部", x + cw, y + 1, Theme.DIM);

        // 對同級怪的實際減傷
        Mitigation m = Mitigation.current;
        String cut = String.format(Locale.ROOT, "對同級怪減傷 %.0f%%", m.total() * 100);
        String parts = String.format(Locale.ROOT, "　裝備與體質 %.0f%%、主職 %.0f%%", m.gear() * 100, m.job() * 100);
        Theme.text(g, cut, x + 1, y + 13, Theme.GREEN);
        Theme.text(g, parts, x + 1 + Theme.width(cut), y + 13, Theme.SUB);
        if (over(x, y + 11, cw, 11)) tooltip = List.of(Theme.lit("§6對同級一般怪的實際減傷"),
                Theme.lit("§7護甲、保護附魔和體質給的護甲合在一起算，超過 45% 的部分只算 6 成"), Theme.lit("§7主職的最後減傷另外乘，不受裝備影響"));

        int footY = y + ch - 18;
        int listY = y + 25;
        int listH = footY - 4 - listY;
        int[] rows = new int[stats.size()];
        int sum = -3;
        for (int i = 0; i < rows.length; i++) sum += rows[i] = statText(d, stats.get(i), cw - 6).size() * 10 + 17;
        int spare = Math.max(0, listH - sum) / Math.max(1, rows.length);
        scrollArea(g, x, listY, cw, listH, sum);
        int rowW = cw - (scrollMax > 0 ? 6 : 0);

        clip(g, x, listY, cw, listH);
        int next = listY - scroll;
        for (int i = 0; i < stats.size(); i++) {
            int ry = next, rowH = rows[i] + Math.min(8, spare);
            next += rowH;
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

    /** 屬性說明 (套用後的總效果)，太長會分成兩行，再放不下就省略 (指著看得到全部)。 */
    private List<FormattedCharSequence> statText(PlayerRpgData d, RpgSetting.StatDef st, int rw) {
        int total = d.getStat(st.id()) + pending.getOrDefault(st.id(), 0) + RpgSetting.get().classDef(d.getPlayerClass()).startStats().getOrDefault(st.id(), 0);
        List<String> parts = EffectText.statLines(st.effects(), Math.max(1, total));
        for (int n = parts.size(); ; n--) {
            String desc = (total > 0 ? "" : "每點 ") + String.join("、", parts.subList(0, n)) + (n < parts.size() ? "…" : "");
            List<FormattedCharSequence> lines = this.font.split(Theme.lit(desc), rw - 38 - 48);
            if (lines.size() <= 2 || n <= 1) return lines;
        }
    }

    private void statRow(GuiGraphics g, PlayerRpgData d, RpgSetting.StatDef st, int x, int y, int rw, int rh, int left) {
        int have = d.getStat(st.id());
        int add = pending.getOrDefault(st.id(), 0);
        boolean hov = over(x, y, rw, rh) && my >= viewY && my < viewY + viewH;
        Theme.panel(g, x, y, rw, rh, hov ? Theme.PANEL_HI : Theme.SLOT, add > 0 ? Theme.GOLD : hov ? Theme.accent(st.id()) : Theme.BORDER);
        g.fill(x + 1, y + 2, x + 3, y + rh - 2, Theme.accent(st.id()));
        Theme.icon(g, st.id(), x + 8, y + (rh - 22) / 2, 22);

        List<FormattedCharSequence> lines = statText(d, st, rw);
        int shownLines = lines.size();
        int tx = x + 38;
        int ty = y + Math.max(2, (rh - 8 - shownLines * 10) / 2);
        Theme.text(g, st.displayName(), tx, ty, Theme.TEXT);
        int nx = tx + Theme.width(st.displayName()) + 6;
        Theme.text(g, String.valueOf(have), nx, ty, Theme.GOLD);
        if (add > 0) Theme.text(g, "+" + add, nx + Theme.width(String.valueOf(have)) + 4, ty, Theme.GREEN);

        int gift = RpgSetting.get().classDef(d.getPlayerClass()).startStats().getOrDefault(st.id(), 0);
        if (gift > 0) Theme.text(g, "主職 +" + gift, nx + Theme.width(have + (add > 0 ? " +" + add : "")) + 10, ty, Theme.BLUE);
        int total = have + add + gift;
        int color = add > 0 ? Theme.GREEN : total > 0 ? Theme.TEXT : Theme.SUB;
        for (int i = 0; i < shownLines; i++) {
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
            tip.add(Theme.lit("§6" + st.displayName() + "§7　每點效果"));
            for (String l : EffectText.lines(st.effects(), 1)) tip.add(Theme.lit("§f" + l));
            if (total > 0) {
                tip.add(Theme.lit(add > 0 ? "§7套用後 " + total + " 點" : "§7目前 " + total + " 點"));
                for (String l : EffectText.statLines(st.effects(), total)) tip.add(Theme.lit("§a" + l));
                if (total > RpgSetting.get().damageSoft()) tip.add(Theme.lit("§7超過 " + EffectText.trim(RpgSetting.get().damageSoft()) + " 點後，傷害加成只算一半"));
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

    // ---------------- 整體 ----------------
    /** 自動測試用：假裝滑鼠在某處，null = 恢復。 */
    public static void point(int[] at) { pointer = at; }

    /** 自動測試用：第幾列 (不含捲動)、第幾欄 (-1 = 名稱) 的位置；row = -1 是標題。 */
    public int[] overviewAt(int row, int column) {
        int x = PAD + 108 + PAD + 5, cw = w - (PAD + 108 + PAD) - PAD - 10, col = Math.min(46, (cw - 6 - 74) / 5), nameW = cw - 6 - col * 5, y = PAD + 24 + 5;
        return new int[] {column < 0 ? x + 20 : x + nameW + column * col + col / 2, row < 0 ? y + 6 : y + 16 + row * 14 + 6};
    }

    /** 一列一種能力，欄位是哪一類給的。滑鼠放在格子上看是哪幾件、怎麼算。 */
    private void drawOverview(GuiGraphics g, int x, int y, int cw, int ch) {
        OverviewPayload now = OverviewPayload.current;
        int col = Math.min(46, (cw - 6 - 74) / 5), nameW = cw - 6 - col * 5, rowH = 14;
        String[] heads = {OverviewText.GROUPS[0], OverviewText.GROUPS[1], OverviewText.GROUPS[2], OverviewText.GROUPS[3], "合計"};
        Theme.text(g, "放上去看明細", x + 2, y + 3, Theme.DIM);
        for (int i = 0; i < 5; i++) {
            int cx = x + nameW + i * col;
            boolean hov = over(cx, y, col, 13);
            Theme.round(g, cx + 1, y, col - 2, 13, hov ? Theme.PANEL_HI : Theme.SLOT);
            Theme.slim(g, heads[i], cx + col / 2, y + 3, col - 3, i == 4 ? Theme.GOLD : hov ? Theme.TEXT : Theme.SUB, 1);
            if (hov) tooltip = i < 4 ? OverviewText.groupTip(now, i) : List.of(Theme.lit("§6合計§7　你現在的數值" + (OverviewText.admin() ? "，放在數字上看怎麼算" : "")));
        }
        List<OverviewPayload.Late> late = now.trinkets() ? List.of(now.mob(), now.boss()) : List.of();
        int damage = (int) now.rows().stream().filter(r -> r.key().startsWith(OverviewPayload.DAMAGE)).count(); // 飾品加傷接在傷害加成下面
        int count = now.rows().size() + late.size(), listY = y + 16, listH = ch - 16;
        scrollArea(g, x, listY, cw, listH, count * rowH);
        clip(g, x, listY, cw, listH);
        for (int i = 0; i < count; i++) {
            int ry = listY + i * rowH - scroll;
            if (ry + rowH <= listY || ry >= listY + listH) continue;
            int extra = i - damage;
            boolean isLate = extra >= 0 && extra < late.size(), seen = my >= listY && my < listY + listH, hov = seen && over(x, ry, cw - 6, rowH);
            if (hov || i % 2 == 0) g.fill(x, ry, x + cw - 6, ry + rowH - 1, hov ? Theme.PANEL_HI : 0x40101420);
            if (isLate) {
                OverviewPayload.Late l = late.get(extra);
                Theme.slim(g, OverviewText.BY[now.kind()] + (extra == 1 ? "加傷 Boss" : "加傷 小怪"), x + 2, ry + 3, nameW - 4, Theme.TEXT, 0);
                String text = l.hits() == 0 ? "先打幾下" : (l.given() >= 1 ? "+" : "") + Math.round((l.given() - 1) * 100) + "%";
                Theme.slim(g, text, x + nameW + (l.hits() == 0 ? col * 2 + 16 : now.kind() == OverviewPayload.BY_GEAR ? col : col * 2) - 3, ry + 3, col * 5 - 4, l.hits() == 0 ? Theme.DIM : l.given() < 1 ? Theme.RED : Theme.GREEN, 2);
                if (l.hits() > 0) Theme.right(g, text, x + nameW + col * 5 - 3, ry + 3, Theme.GOLD);
                if (hov) tooltip = OverviewText.lateTip(l, extra == 1, now.kind());
                continue;
            }
            OverviewPayload.Row r = now.rows().get(i < damage ? i : i - late.size());
            Theme.slim(g, OverviewText.name(r.key()), x + 2, ry + 3, nameW - 4, Theme.TEXT, 0);
            for (int k = 0; k < 4; k++) {
                double v = OverviewText.cell(r, k);
                boolean zero = Math.abs(v) < 1.0E-6;
                Theme.right(g, zero ? "-" : Theme.fit(OverviewText.signed(r.key(), v), col), x + nameW + (k + 1) * col - 3, ry + 3, zero ? Theme.DIM : v < 0 ? Theme.RED : Theme.GREEN);
                if (seen && over(x + nameW + k * col, ry, col, rowH)) tooltip = OverviewText.cellTip(r, k);
            }
            double total = OverviewText.total(r);
            Theme.slim(g, r.key().startsWith(OverviewPayload.DAMAGE) ? OverviewText.signed(r.key(), total) : OverviewText.show(r.key(), total), x + nameW + col * 5 - 3, ry + 3, col, Theme.GOLD, 2);
            if (seen && (over(x, ry, nameW, rowH) || over(x + nameW + 4 * col, ry, col, rowH))) tooltip = OverviewText.totalTip(r);
        }
        g.disableScissor();
        if (count == 0) Theme.center(g, "讀取中", x + cw / 2, listY + 20, Theme.SUB);
    }

    // ---------------- 熟練 ----------------
    private void drawProfs(GuiGraphics g, PlayerRpgData d, int x, int y, int cw, int ch) {
        RpgSetting s = RpgSetting.get();
        List<String> profs = s.activeProfs();
        int rowH = Math.min(68, (ch + 3) / profs.size());
        for (int i = 0; i < profs.size(); i++) {
            String key = profs.get(i);
            int ry = y + i * rowH;
            int rh = rowH - 3;
            double total = d.getProficiencyExp(key);
            int lvl = s.profLevel(total);
            boolean max = lvl >= s.profMaxLevel();
            Theme.panel(g, x, ry, cw, rh, Theme.SLOT, Theme.BORDER);
            int color = Theme.accent(key), ic = Math.min(52, rh - 8);
            g.fill(x + 1, ry + 2, x + 3, ry + rh - 2, color);
            Theme.icon(g, key, x + 8, ry + (rh - ic) / 2, ic);
            int tx = x + 16 + ic;
            int rx = x + cw - 7;
            int ty = ry + (rh - 30) / 2;
            String name = RpgRules.profDisplayName(key);
            Theme.text(g, name, tx, ty, color);
            Theme.text(g, "Lv." + lvl, tx + Theme.width(name) + 6, ty, Theme.GOLD);
            Theme.right(g, name + "傷害"
                    + " +" + EffectText.trim(lvl * s.profBonusPerLevel(key) * 100.0) + "%", rx, ty, Theme.GREEN);
            Theme.bar(g, tx, ty + 11, rx - tx, 7, s.profProgress(total), max ? Theme.GOLD : color);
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
        if (!now.members().isEmpty()) {
            if (now.members().get(0).name().equals(myName())) button(g, "party_disband", "解散", x + cw - 83, y, 40, 16, true, Theme.RED, () -> party("disband"));
            button(g, "party_leave", "離開", x + cw - 40, y, 40, 16, true, Theme.BORDER, () -> party("leave"));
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
            Theme.slim(g, now.inviter() + " 邀請你組隊", x + 6, top + 6, cw - 92, Theme.GOLD, 0);
            button(g, "party_accept", "接受", x + cw - 84, top + 2, 38, 16, true, Theme.GREEN, () -> party("accept"));
            button(g, "party_decline", "拒絕", x + cw - 42, top + 2, 38, 16, true, Theme.RED, () -> party("decline"));
            top += 24;
        }
        String each = EffectText.trim(s.partyBonus() * 100);
        if (!members.isEmpty()) {
            String count = members.size() + " / " + s.partyMaxSize() + " 人";
            Theme.text(g, count, x + 1, top + 4, Theme.GOLD);
            Theme.slim(g, "總經驗 +" + EffectText.trim(Math.round(now.bonus() * 1000) / 10.0) + "%", x + 9 + Theme.width(count), top + 4, cw - 148 - Theme.width(count), now.bonus() > 0 ? Theme.GREEN : Theme.SUB, 0);
            if (over(x, top, cw - 136, 16)) tooltip = List.of(Theme.lit("§7同維度 " + EffectText.trim(s.partyRange()) + " 格內一起分經驗，附近每多一人 +" + each + "%"));
            boolean fire = now.friendlyFire();
            button(g, "party_fire", "友傷：" + (fire ? "開" : "關"), x + cw - 60, top, 60, 16, leader,
                    fire ? Theme.RED : Theme.GREEN, () -> party("friendlyfire " + (fire ? "off" : "on")));
            int even = now.even();
            button(g, "party_share", "分配：" + (even >= 100 ? "平均" : even <= 0 ? "看傷害" : "混合"), x + cw - 131, top, 68, 16, leader, Theme.BLUE,
                    () -> party("share " + (even >= 100 ? "damage" : even <= 0 ? "mixed" : "even")));
            top += 20;
        }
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
        int vh = y + ch - top;
        int rowH = 21;
        int inner = cw - 6, cardW = (inner - 4) / 2, cardH = 48;
        int slots = members.size() + (members.size() % 2 == 1 && members.size() < s.partyMaxSize() ? 1 : 0); // 只補滿最後一排，不把邀請名單擠下去
        int grid = members.isEmpty() ? 46 : (slots + 1) / 2 * cardH;
        scrollArea(g, x, top, cw, vh, grid + (leader ? 14 + Math.max(1, (others.size() + 1) / 2) * rowH : 0));
        clip(g, x, top, cw, vh);
        int ry = top - scroll;
        if (members.isEmpty()) {
            Theme.panel(g, x, ry, inner, 42, Theme.SLOT, Theme.BORDER);
            Theme.center(g, "還沒有隊伍", x + inner / 2, ry + 9, Theme.GOLD);
            Theme.slim(g, "邀請別人就會自動建立，附近每多一人總經驗 +" + each + "%", x + inner / 2, ry + 24, inner - 8, Theme.SUB, 1);
        }
        double best = Math.max(1.0, members.stream().mapToDouble(PartyPayload.Member::damage).sum());
        for (int i = 0; i < slots; i++) {
            int cx = x + i % 2 * (cardW + 4), cy = ry + i / 2 * cardH;
            if (i < members.size()) memberCard(g, members.get(i), i == 0, leader && i > 0 && shown(cy, cardH, top, vh), members.get(i).damage() / best, cx, cy, cardW, cardH - 4);
            else {
                Theme.panel(g, cx, cy, cardW, cardH - 4, 0xFF151A25, 0xFF262E3F);
                Theme.center(g, "＋ 空位", cx + cardW / 2, cy + (cardH - 12) / 2, Theme.DIM);
            }
        }
        ry += grid;
        if (leader) {
            Theme.text(g, "邀請線上玩家", x + 1, ry + 3, Theme.SUB);
            ry += 14;
            if (others.isEmpty()) Theme.text(g, canInvite ? "目前沒有可以邀請的人" : "隊伍已滿", x + 5, ry + 5, Theme.DIM);
            for (int i = 0; i < others.size(); i++) {
                String n = others.get(i);
                int cx = x + i % 2 * (cardW + 4), cy = ry + i / 2 * rowH;
                Theme.panel(g, cx, cy, cardW, rowH - 2, Theme.SLOT, Theme.BORDER);
                var info = mc.getConnection().getPlayerInfo(n);
                if (info != null) RpgHud.face(g, info.getProfile().getId(), cx + 3, cy + 3, 13);
                Theme.slim(g, n, cx + 20, cy + 6, cardW - 62, Theme.TEXT, 0);
                if (shown(cy, rowH, top, vh)) button(g, "party_invite_" + n, "邀請", cx + cardW - 38, cy + 1, 36, 17, true, Theme.GREEN, () -> party("invite " + n));
            }
        }
        g.disableScissor();
    }

    /** 隊員卡片：頭像、名字、等級、主職、血量，下面細條是全隊傷害占比。 */
    private void memberCard(GuiGraphics g, PartyPayload.Member m, boolean captain, boolean manage, double share, int x, int y, int cw, int ch) {
        boolean online = m.state() != PartyPayload.OFFLINE, near = m.state() == PartyPayload.NEAR, hasClass = !RpgRules.NONE.equals(m.cls());
        int accent = online && hasClass ? Theme.accent(m.cls()) : Theme.BORDER;
        Theme.panel(g, x, y, cw, ch, Theme.SLOT, captain ? Theme.GOLD : Theme.BORDER);
        g.fill(x + 1, y + 2, x + 3, y + ch - 2, accent);
        RpgHud.face(g, m.id(), x + 6, y + 4, 22);
        if (!near) g.fill(x + 6, y + 4, x + 28, y + 26, 0x90101010);
        if (online && hasClass) Theme.icon(g, m.cls(), x + 20, y + 16, 12);
        int tx = x + 35, right = x + cw - 5;
        Theme.slim(g, m.name(), tx, y + 5, cw - 40 - (captain ? 24 : manage ? 38 : 0), near ? Theme.TEXT : Theme.DIM, 0);
        String lv = online ? "Lv." + m.level() : "離線";
        Theme.text(g, lv, tx, y + 16, online ? Theme.GOLD : Theme.DIM);
        if (online && hasClass) Theme.text(g, RpgSetting.get().className(m.cls()), tx + Theme.width(lv) + 5, y + 16, accent);
        if (captain) Theme.right(g, "隊長", right, y + 5, Theme.GOLD);
        if (manage) {
            button(g, "party_leader_" + m.name(), "升隊長", x + cw - 39, y + 2, 36, 12, true, Theme.BORDER, () -> party("leader " + m.name()));
            button(g, "party_kick_" + m.name(), "踢出", x + cw - 39, y + 15, 36, 12, true, Theme.RED, () -> party("kick " + m.name()));
        }
        if (!online) return;
        if (!near) {
            Theme.text(g, "太遠，分不到經驗", x + 7, y + 31, Theme.DIM);
            return;
        }
        String hp = (int) Math.ceil(m.health() * m.maxHealth()) + "/" + (int) Math.ceil(m.maxHealth());
        Theme.bar(g, x + 6, y + 30, cw - 16 - Theme.width(hp), 6, m.health(), m.health() <= 0.3F ? Theme.RED : m.health() <= 0.6F ? Theme.GOLD : Theme.GREEN);
        Theme.right(g, hp, right, y + 29, Theme.TEXT);
        Theme.bar(g, x + 6, y + 38, cw - 12, 3, share, Theme.BLUE);
        if (over(x, y + 28, cw, ch - 28)) tooltip = List.of(Theme.lit("§a血量 " + hp), Theme.lit(String.format(Locale.ROOT, "§9全隊傷害的 %.0f%%", share * 100)));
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
        Theme.slim(g, boss.name(), x + 1, y + 2, cw - 100, Theme.GOLD, 0);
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
            Theme.slim(g, (i + 1) + ". " + hit.name(), x + 5, ry + 3, inner - 110, me ? Theme.GOLD : Theme.TEXT, 0);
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
                tooltip = List.of(stack.getHoverName(), Theme.lit(times > 0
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
