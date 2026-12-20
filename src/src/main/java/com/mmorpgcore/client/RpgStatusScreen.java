package com.mmorpgcore.client;

import com.mmorpgcore.config.Effect;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.network.AllocateStatPayload;
import com.mmorpgcore.network.RequestSyncPayload;
import com.mmorpgcore.network.SelectIdentityPayload;
import com.mmorpgcore.util.RpgFormat;
import com.mmorpgcore.util.RpgRules;
import com.mmorpgcore.util.RpgRules.XpSource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * O 鍵面板：未創角 → 創角畫面；已創角 → 角色卡 + 四個分頁 (屬性 / 熟練 / 天賦 / 美食)。
 * 所有名稱、數值、效果說明都讀取 RpgSetting (伺服器的 setting.toml)。
 * 以固定的「虛擬座標」排版，視窗太小時整體縮小，所以不會跑版。
 */
public class RpgStatusScreen extends Screen {
    private enum Tab {
        STATS("屬性", "STR"), PROFS("熟練", RpgRules.CRAFT_LIFE), TALENT("天賦", "TALENT"), FOOD("美食", RpgRules.CHEF);

        final String title;
        final String icon;

        Tab(String title, String icon) {
            this.title = title;
            this.icon = icon;
        }
    }

    /** 可點擊區域，每次繪製時重建。 */
    private record Hit(String id, int x, int y, int w, int h, Runnable action) {
        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private static final int PAD = 6;
    private static Tab tab = Tab.STATS; // 記住上次看的分頁
    private static List<Item> allFoods;

    private final List<Hit> hits = new ArrayList<>();
    private final Map<String, Integer> pending = new LinkedHashMap<>(); // 尚未確認的配點
    private List<Component> tooltip;
    private boolean syncRequested;
    private String selRace = RpgRules.NONE;
    private String selClass = RpgRules.NONE;

    // 版面 (虛擬座標)
    private int w;
    private int h;
    private int ox;
    private int oy;
    private float scale = 1;
    private int mx;
    private int my;

    // 捲動區
    private int scroll;
    private int scrollMax;
    private int viewX;
    private int viewY;
    private int viewW;
    private int viewH;
    private boolean dragging;

    public RpgStatusScreen() {
        super(Component.literal("RPG 狀態面板"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static PlayerRpgData data() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? null : player.getData(ModAttachments.PLAYER_DATA);
    }

    @Override
    protected void init() {
        w = Mth.clamp(this.width - 16, 400, 460);
        h = Mth.clamp(this.height - 12, 226, 250);
        scale = Math.min(1F, Math.min((this.width - 4F) / w, (this.height - 4F) / h));
        ox = Math.round((this.width - w * scale) / 2);
        oy = Math.round((this.height - h * scale) / 2);
        if (!syncRequested) {
            syncRequested = true;
            PacketDistributor.sendToServer(RequestSyncPayload.INSTANCE);
        }
    }

    // ------------------------------------------------------------------ 繪製入口
    /** 1.21 的 Screen.render 會自己呼叫 renderBackground；這裡只要半透明底，不要模糊。 */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderTransparentBackground(g);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        PlayerRpgData d = data();
        if (d == null) return;
        mx = (int) ((mouseX - ox) / scale);
        my = (int) ((mouseY - oy) / scale);
        hits.clear();
        tooltip = null;
        scrollMax = 0;

        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(scale, scale, 1);
        Theme.panel(g, 0, 0, w, h, Theme.BG, Theme.BORDER);
        if (d.hasIdentity()) drawMain(g, d);
        else drawCreation(g, d);
        g.pose().popPose();

        if (tooltip != null && !tooltip.isEmpty()) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            for (Component c : tooltip) lines.addAll(this.font.split(c, 220));
            g.renderTooltip(this.font, lines, mouseX, mouseY);
        }
    }

    // ------------------------------------------------------------------ 小元件
    private boolean over(int x, int y, int bw, int bh) {
        return mx >= x && mx < x + bw && my >= y && my < y + bh;
    }

    private void button(GuiGraphics g, String id, String label, int x, int y, int bw, int bh,
                        boolean active, int accent, Runnable action) {
        boolean hov = active && over(x, y, bw, bh);
        Theme.panel(g, x, y, bw, bh, hov ? Theme.BORDER : Theme.PANEL_HI,
                active ? (hov ? Theme.TEXT : accent) : Theme.PANEL_HI);
        Theme.center(g, label, x + bw / 2, y + (bh - 8) / 2, active ? Theme.TEXT : Theme.DIM);
        if (active) hits.add(new Hit(id, x, y, bw, bh, action));
    }

    /** enableScissor 不吃 pose 的縮放，所以自己換算成螢幕座標。 */
    private void clip(GuiGraphics g, int x, int y, int cw, int ch) {
        g.enableScissor((int) Math.floor(ox + x * scale), (int) Math.floor(oy + y * scale),
                (int) Math.ceil(ox + (x + cw) * scale), (int) Math.ceil(oy + (y + ch) * scale));
    }

    /** 宣告捲動區並畫出捲軸，呼叫後請自行 clip。 */
    private void scrollArea(GuiGraphics g, int x, int y, int cw, int ch, int contentH) {
        viewX = x;
        viewY = y;
        viewW = cw;
        viewH = ch;
        scrollMax = Math.max(0, contentH - ch);
        scroll = Mth.clamp(scroll, 0, scrollMax);
        if (scrollMax == 0) return;
        Theme.round(g, x + cw - 3, y, 3, ch, Theme.SLOT);
        int th = thumb();
        Theme.round(g, x + cw - 3, y + (ch - th) * scroll / scrollMax, 3, th, dragging ? Theme.TEXT : Theme.SUB);
    }

    private int thumb() {
        return Math.max(16, viewH * viewH / (viewH + scrollMax));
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

    // ================================================================== 創角
    private void drawCreation(GuiGraphics g, PlayerRpgData d) {
        RpgSetting s = RpgSetting.get();
        boolean raceLocked = !RpgRules.NONE.equals(d.getRace());
        boolean classLocked = !RpgRules.NONE.equals(d.getPlayerClass());
        if (raceLocked) selRace = d.getRace();
        if (classLocked) selClass = d.getPlayerClass();
        // 伺服器重新載入設定後，原本選的職業可能已不開放
        if (!RpgRules.NONE.equals(selClass) && !s.isActiveClass(selClass)) selClass = RpgRules.NONE;

        Theme.text(g, raceLocked ? "重新選擇職業" : classLocked ? "重新選擇種族" : "創建角色", PAD + 2, 8, Theme.GOLD);
        Theme.right(g, "選定後要用重製券才能更改", w - PAD - 2, 8, Theme.SUB);

        int top = 22;
        int lw = 92;
        int bottom = h - PAD;
        drawPlayer(g, PAD, top, lw, bottom - top - 24, 46);
        boolean ready = !RpgRules.NONE.equals(selRace) && !RpgRules.NONE.equals(selClass);
        button(g, "confirm", "開始冒險", PAD, bottom - 20, lw, 20, ready, Theme.GOLD,
                () -> PacketDistributor.sendToServer(new SelectIdentityPayload(selRace, selClass)));

        int x = PAD + lw + PAD;
        int rw = w - x - PAD;
        int cardH = 42;
        Theme.text(g, "種族", x, top, Theme.SUB);
        cards(g, RpgRules.RACES, x, top + 11, rw, cardH, selRace, raceLocked, true);
        int y2 = top + 11 + cardH + 5;
        Theme.text(g, "職業", x, y2, Theme.SUB);
        Theme.right(g, "目前開放：" + s.modeName(), x + rw, y2, Theme.DIM);
        cards(g, s.activeClasses(), x, y2 + 11, rw, cardH, selClass, classLocked, false);

        // 說明：左種族、右職業
        int dy = y2 + 11 + cardH + 5;
        int dh = bottom - dy;
        int half = (rw - 4) / 2;
        int cx = x + half + 4;
        int cw = rw - half - 4;
        Theme.panel(g, x, dy, half, dh, Theme.PANEL, Theme.BORDER);
        Theme.panel(g, cx, dy, cw, dh, Theme.PANEL, Theme.BORDER);
        RpgSetting.RaceDef race = s.race(selRace);
        if (race == null) {
            Theme.center(g, "選擇一個種族", x + half / 2, dy + dh / 2 - 4, Theme.SUB);
        } else {
            Theme.text(g, race.displayName(), x + 6, dy + 5, Theme.GOLD);
            effectLines(g, race.effects(), x + 6, dy + 17, half - 12, dh - 19);
        }
        if (RpgRules.NONE.equals(selClass)) {
            Theme.center(g, "選擇一個職業", cx + cw / 2, dy + dh / 2 - 4, Theme.SUB);
        } else {
            Theme.text(g, s.className(selClass), cx + 6, dy + 5, Theme.GOLD);
            int ly = classLines(g, s, selClass, cx + 6, dy + 17, cw - 12);
            int col = (cw - 12) / 2;
            XpSource[] src = XpSource.values();
            for (int i = 0; i < src.length; i++) {
                double m = s.classMultiplier(selClass, src[i]);
                Theme.text(g, xpName(src[i]) + " x" + EffectText.trim(m), cx + 6 + (i % 2) * col, ly + 2 + (i / 2) * 10, xpColor(m));
            }
        }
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

    private int classLines(GuiGraphics g, RpgSetting s, String cls, int x, int y, int maxW) {
        if (s.magicMultiplier(cls) != 1.0) {
            Theme.text(g, "魔法傷害 x" + EffectText.trim(s.magicMultiplier(cls)), x, y, Theme.GREEN);
            y += 10;
        }
        return effectLines(g, s.classDef(cls).effects(), x, y, maxW, 60);
    }

    private static String xpName(XpSource src) {
        return switch (src) {
            case COMBAT -> "戰鬥經驗";
            case FOOD -> "飲食經驗";
            case MINING -> "挖礦經驗";
            case FARMING -> "農業經驗";
        };
    }

    private static int xpColor(double m) {
        return m >= 1.0 ? Theme.GREEN : m >= 0.6 ? Theme.TEXT : Theme.SUB;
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
            Theme.icon(g, t.icon, tx + (tw - cw) / 2 - 1, PAD + 2, 16);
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
            case TALENT -> drawTalent(g, d, x + 5, y + 5, rw - 10, ch - 10);
            case FOOD -> drawFood(g, d, x + 5, y + 5, rw - 10, ch - 10);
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
        Theme.center(g, Theme.fit(s.raceName(d.getRace()) + " · " + s.className(d.getPlayerClass()), pw - 10), cx, ly, Theme.GOLD);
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
        button(g, "hud", "等級條：" + (RpgHud.enabled() ? "顯示" : "隱藏"), x + 5, y + ph - 19, pw - 10, 14,
                true, Theme.BORDER, RpgHud::toggle);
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

        int footY = y + ch - 18;
        int listY = y + 13;
        int listH = footY - 4 - listY;
        int rowH = Math.max(34, listH / Math.max(1, stats.size()));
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

        int total = have + add;
        String desc = (total > 0 ? "" : "每點 ") + String.join("、", EffectText.lines(st.effects(), Math.max(1, total)));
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
                for (String l : EffectText.lines(st.effects(), total)) tip.add(Component.literal("§a" + l));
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
            Theme.right(g, (key.equals(RpgRules.CRAFT_LIFE) ? "生活類經驗" : name + "傷害")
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
            default -> "挖礦、收成、繁殖、吃新料理";
        };
    }

    // ---------------- 天賦 ----------------
    private void drawTalent(GuiGraphics g, PlayerRpgData d, int x, int y, int cw, int ch) {
        RpgSetting s = RpgSetting.get();
        int half = (cw - 4) / 2;
        int boxH = ch - 66;
        RpgSetting.RaceDef race = s.race(d.getRace());
        talentBox(g, "種族", s.raceName(d.getRace()), d.getRace(), x, y, half, boxH);
        if (race != null) effectLines(g, race.effects(), x + 7, y + 31, half - 12, boxH - 33);
        int cx = x + half + 4;
        talentBox(g, "職業", s.className(d.getPlayerClass()), d.getPlayerClass(), cx, y, cw - half - 4, boxH);
        classLines(g, s, d.getPlayerClass(), cx + 7, y + 31, cw - half - 16);

        int by = y + boxH + 4;
        Theme.panel(g, x, by, cw, ch - boxH - 4, Theme.SLOT, Theme.BORDER);
        XpSource[] src = XpSource.values();
        for (int i = 0; i < src.length; i++) {
            double m = s.classMultiplier(d.getPlayerClass(), src[i]);
            int ly = by + 5 + i * 14;
            Theme.text(g, xpName(src[i]), x + 7, ly, Theme.TEXT);
            Theme.bar(g, x + 52, ly + 1, cw - 88, 7, m / 1.5, m >= 1.0 ? Theme.GREEN : Theme.BLUE);
            Theme.right(g, "x" + EffectText.trim(m), x + cw - 7, ly, xpColor(m));
        }
    }

    private void talentBox(GuiGraphics g, String kind, String name, String icon, int x, int y, int bw, int bh) {
        Theme.panel(g, x, y, bw, bh, Theme.SLOT, Theme.BORDER);
        Theme.icon(g, icon, x + 5, y + 4, 22);
        Theme.text(g, name, x + 32, y + 11, Theme.GOLD);
        Theme.right(g, kind, x + bw - 6, y + 11, Theme.SUB);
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

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollMax <= 0) return false;
        scroll = Mth.clamp(scroll - (int) Math.round(scrollY * 18), 0, scrollMax);
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        double vx = (mouseX - ox) / scale;
        double vy = (mouseY - oy) / scale;
        if (scrollMax > 0 && vx >= viewX + viewW - 5 && vx <= viewX + viewW + 2 && vy >= viewY && vy < viewY + viewH) {
            dragging = true;
            dragTo(vy);
            return true;
        }
        for (Hit hit : List.copyOf(hits)) {
            if (!hit.has(vx, vy)) continue;
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            hit.action().run();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (!dragging) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        dragTo((mouseY - oy) / scale);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private void dragTo(double vy) {
        int th = thumb();
        double ratio = (vy - viewY - th / 2.0) / Math.max(1, viewH - th);
        scroll = Mth.clamp((int) Math.round(ratio * scrollMax), 0, scrollMax);
    }

    /** 自動測試用：以真正的滑鼠點擊按下指定元件，找不到回傳 false。 */
    public boolean press(String id) {
        for (Hit hit : List.copyOf(hits)) {
            if (hit.id().equals(id)) {
                return mouseClicked(ox + (hit.x() + hit.w() / 2.0) * scale, oy + (hit.y() + hit.h() / 2.0) * scale, 0);
            }
        }
        return false;
    }
}
