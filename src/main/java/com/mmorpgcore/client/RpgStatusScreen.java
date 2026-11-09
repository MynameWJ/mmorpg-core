package com.mmorpgcore.client;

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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * O 鍵面板：未創角 → 初始創角選單；已創角 → 三欄狀態面板 (角色資訊 / 屬性配點 / 熟練度)。
 * 所有名稱、數值、效果說明都讀取 RpgSetting (伺服器的 setting.toml)。中欄與右欄可捲動。
 */
public class RpgStatusScreen extends Screen {
    private static final int WHITE = 0xFFFFFFFF;
    private static final int GRAY = 0xFFAAAAAA;
    private static final int GOLD = 0xFFFFAA00;
    private static final int GREEN = 0xFF55FF55;
    private static final int AQUA = 0xFF55FFFF;
    private static final int RED = 0xFFFF5555;
    private static final int YELLOW = 0xFFFFFF55;

    private final Map<String, Button> raceButtons = new LinkedHashMap<>();
    private final Map<String, Button> classButtons = new LinkedHashMap<>();
    private final Map<String, Button> plusButtons = new LinkedHashMap<>();
    private Button confirmButton;

    private boolean creationMode;
    private boolean syncRequested;
    private String selRace = RpgRules.NONE;
    private String selClass = RpgRules.NONE;
    private boolean raceLocked;   // 種族已選定 (例如只使用了職業重製券)
    private boolean classLocked;  // 職業已選定

    // 版面快取
    private int colW;
    private int left;
    private int top;
    private int panelH;
    private static final int GAP = 8;

    // 捲動區設定
    private static final int MID_HEADER = 46;    // 中欄固定標題高度
    private static final int RIGHT_HEADER = 26;  // 右欄固定標題高度
    private static final int ENTRY_H = 67;       // 熟練度每項高度
    private static final int ROW_MIN_H = 46;     // 配點每列最小高度
    private static final int BAR_W = 4;
    private int scrollMid;
    private int scrollRight;
    private int draggingCol;   // 0 = 沒有拖曳, 1 = 中欄, 2 = 右欄
    private int dragOffset;

    /** 配點列 (每個屬性一列，高度依說明文字行數而變)。 */
    private record Row(String statId, String name, int points, int height,
                       List<FormattedCharSequence> perPoint, List<FormattedCharSequence> current) {}

    private final List<Row> rows = new ArrayList<>();
    private int midContentH;

    public RpgStatusScreen() {
        super(Component.literal("RPG 狀態面板"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private PlayerRpgData data() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? null : player.getData(ModAttachments.PLAYER_DATA);
    }

    // ------------------------------------------------------------------
    // 初始化
    // ------------------------------------------------------------------
    @Override
    protected void init() {
        PlayerRpgData d = data();
        if (d == null) {
            onClose();
            return;
        }
        if (!syncRequested) {
            syncRequested = true;
            PacketDistributor.sendToServer(RequestSyncPayload.INSTANCE);
        }
        raceButtons.clear();
        classButtons.clear();
        plusButtons.clear();
        confirmButton = null;

        computeLayout();
        creationMode = !d.hasIdentity();
        if (creationMode) initCreation(); else initMain();
    }

    private void computeLayout() {
        colW = Math.max(120, Math.min(150, (this.width - 40) / 3));
        int total = colW * 3 + GAP * 2;
        left = (this.width - total) / 2;
        top = 24;
        panelH = Math.max(200, this.height - 48);
    }

    private int colX(int i) {
        return left + i * (colW + GAP);
    }

    // ---- 捲動輔助 (col: 1 = 中欄, 2 = 右欄) ----
    private int viewY(int col) { return top + (col == 1 ? MID_HEADER : RIGHT_HEADER); }
    private int viewH(int col) { return Math.max(20, top + panelH - 4 - viewY(col)); }
    private int contentH(int col) { return col == 1 ? midContentH : RpgRules.PROFS.size() * ENTRY_H; }
    private int maxScroll(int col) { return Math.max(0, contentH(col) - viewH(col)); }
    private int scroll(int col) { return col == 1 ? scrollMid : scrollRight; }

    private void setScroll(int col, int value) {
        int v = Math.max(0, Math.min(value, maxScroll(col)));
        if (col == 1) scrollMid = v; else scrollRight = v;
    }

    private int barX(int col) { return colX(col) + colW - 7; }

    private int thumbH(int col) {
        return Math.max(16, (int) ((long) viewH(col) * viewH(col) / Math.max(1, contentH(col))));
    }

    private int thumbY(int col) {
        int ms = maxScroll(col);
        if (ms == 0) return viewY(col);
        return viewY(col) + (int) ((long) (viewH(col) - thumbH(col)) * scroll(col) / ms);
    }

    private void scrollToMouse(int col, double mouseY) {
        int track = viewH(col) - thumbH(col);
        if (track <= 0) return;
        double ratio = (mouseY - dragOffset - viewY(col)) / track;
        setScroll(col, (int) Math.round(ratio * maxScroll(col)));
    }

    private void drawScrollbar(GuiGraphics g, int col) {
        if (maxScroll(col) <= 0) return;
        int x = barX(col);
        g.fill(x, viewY(col), x + BAR_W, viewY(col) + viewH(col), 0xFF202020);
        int color = draggingCol == col ? 0xFFD0D0D0 : 0xFF909090;
        g.fill(x, thumbY(col), x + BAR_W, thumbY(col) + thumbH(col), color);
    }

    /** 依目前設定與點數重建配點列 (含自動換行後的高度)。 */
    private void buildRows(PlayerRpgData d) {
        rows.clear();
        midContentH = 0;
        int wrapW = Math.max(40, colW - 16 - 34);
        for (RpgSetting.StatDef st : RpgSetting.get().stats()) {
            int n = d.getStat(st.id());
            List<FormattedCharSequence> per = this.font.split(
                    Component.literal("每點：" + EffectText.describeAll(st.effects(), 1.0)), wrapW);
            List<FormattedCharSequence> cur = n > 0
                    ? this.font.split(Component.literal("目前：" + EffectText.describeAll(st.effects(), n)), wrapW)
                    : List.of();
            int h = Math.max(ROW_MIN_H, 8 + 12 + 10 * (per.size() + cur.size()) + 8);
            rows.add(new Row(st.id(), st.displayName(), n, h, per, cur));
            midContentH += h;
        }
    }

    /** 每幀依捲動位置移動 [+] 按鈕；沒有完整落在可視範圍內就隱藏 (隱藏的按鈕不會被點到)。 */
    private void updateScrollWidgets() {
        if (creationMode) return;
        setScroll(1, scrollMid);
        setScroll(2, scrollRight);
        int vy = viewY(1);
        int vh = viewH(1);
        int offset = 0;
        for (Row r : rows) {
            Button b = plusButtons.get(r.statId());
            if (b != null) {
                int y = vy + offset + 6 - scrollMid;
                b.setY(y);
                b.visible = y >= vy && y + b.getHeight() <= vy + vh;
            }
            offset += r.height();
        }
    }

    // ---------------- 創角選單 ----------------
    private void initCreation() {
        int centerX = this.width / 2;
        RpgSetting s = RpgSetting.get();

        PlayerRpgData cd = data();
        raceLocked = cd != null && !RpgRules.NONE.equals(cd.getRace());
        classLocked = cd != null && !RpgRules.NONE.equals(cd.getPlayerClass());
        if (raceLocked) selRace = cd.getRace();
        if (classLocked) selClass = cd.getPlayerClass();

        int rw = Math.min(100, (this.width - 40 - 3 * 6) / 4);
        int rowW = rw * 4 + 3 * 6;
        int x = centerX - rowW / 2;
        for (String race : RpgRules.RACES) {
            Button b = Button.builder(Component.literal(s.raceName(race)), btn -> {
                selRace = race;
                refreshCreation();
            }).bounds(x, 52, rw, 20).build();
            raceButtons.put(race, addRenderableWidget(b));
            x += rw + 6;
        }

        int cw = Math.min(80, (this.width - 40 - 4 * 6) / 5);
        int classRowW = cw * 5 + 4 * 6;
        x = centerX - classRowW / 2;
        for (String cls : RpgRules.CLASSES) {
            Button b = Button.builder(Component.literal(s.className(cls)), btn -> {
                selClass = cls;
                refreshCreation();
            }).bounds(x, 102, cw, 20).build();
            classButtons.put(cls, addRenderableWidget(b));
            x += cw + 6;
        }

        confirmButton = addRenderableWidget(Button.builder(Component.literal("確認創角"), btn -> {
            if (!RpgRules.NONE.equals(selRace) && !RpgRules.NONE.equals(selClass)) {
                PacketDistributor.sendToServer(new SelectIdentityPayload(selRace, selClass));
            }
        }).bounds(centerX - 60, this.height - 40, 120, 20).build());

        refreshCreation();
    }

    private void refreshCreation() {
        RpgSetting s = RpgSetting.get();
        raceButtons.forEach((race, b) ->
                b.setMessage(Component.literal((race.equals(selRace) ? "▶ " : "") + s.raceName(race))));
        classButtons.forEach((cls, b) ->
                b.setMessage(Component.literal((cls.equals(selClass) ? "▶ " : "") + s.className(cls))));
        raceButtons.values().forEach(b -> b.active = !raceLocked);
        classButtons.values().forEach(b -> b.active = !classLocked);
        if (confirmButton != null) {
            confirmButton.active = !RpgRules.NONE.equals(selRace) && !RpgRules.NONE.equals(selClass);
        }
    }

    // ---------------- 主面板 ----------------
    private void initMain() {
        int midX = colX(1);
        for (RpgSetting.StatDef st : RpgSetting.get().stats()) {
            String stat = st.id();
            Button b = Button.builder(Component.literal("+"), btn -> onPlus(stat))
                    .bounds(midX + colW - 32, 0, 24, 20).build();
            plusButtons.put(stat, addRenderableWidget(b));
        }
    }

    private void onPlus(String stat) {
        PlayerRpgData d = data();
        if (d == null) return;
        int amount = Math.min(hasShiftDown() ? 5 : 1, d.getStatusPoints());
        if (amount <= 0) return;
        PacketDistributor.sendToServer(new AllocateStatPayload(stat, amount));
    }

    // ------------------------------------------------------------------
    // 更新與按鍵
    // ------------------------------------------------------------------
    @Override
    public void tick() {
        PlayerRpgData d = data();
        if (d == null) {
            onClose();
            return;
        }
        // 創角完成 (或被 /mmorpg reset、職業重製券) → 切換畫面
        if (d.hasIdentity() == creationMode) {
            rebuildWidgets();
            return;
        }
        if (!creationMode) {
            boolean hasPoints = d.getStatusPoints() > 0;
            plusButtons.values().forEach(b -> b.active = hasPoints);
        }
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (KeybindHandler.OPEN_STATUS.matches(keyCode, scanCode)) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    // ------------------------------------------------------------------
    // 滑鼠：滾輪捲動 + 拖曳捲軸
    // ------------------------------------------------------------------
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!creationMode) {
            for (int col = 1; col <= 2; col++) {
                if (mouseX >= colX(col) && mouseX <= colX(col) + colW && mouseY >= top && mouseY <= top + panelH) {
                    setScroll(col, scroll(col) - (int) Math.round(scrollY * 16));
                    return true;
                }
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!creationMode && button == 0) {
            for (int col = 1; col <= 2; col++) {
                if (maxScroll(col) > 0
                        && mouseX >= barX(col) - 1 && mouseX <= barX(col) + BAR_W + 2
                        && mouseY >= viewY(col) && mouseY <= viewY(col) + viewH(col)) {
                    int ty = thumbY(col);
                    if (mouseY >= ty && mouseY <= ty + thumbH(col)) {
                        dragOffset = (int) mouseY - ty;
                    } else {
                        dragOffset = thumbH(col) / 2;
                        scrollToMouse(col, mouseY);
                    }
                    draggingCol = col;
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingCol != 0 && button == 0) {
            scrollToMouse(draggingCol, mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (draggingCol != 0 && button == 0) {
            draggingCol = 0;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    // ------------------------------------------------------------------
    // 繪製  (1.21：Screen.render 會自己呼叫 renderBackground，所以背景/面板放在 renderBackground 內)
    // ------------------------------------------------------------------
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderTransparentBackground(g);
        if (!creationMode) {
            for (int i = 0; i < 3; i++) drawPanel(g, colX(i), top, colW, panelH);
        } else {
            int w = Math.min(this.width - 20, 440);
            drawPanel(g, (this.width - w) / 2, 10, w, this.height - 20);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        PlayerRpgData d = data();
        if (d != null && !creationMode) {
            buildRows(d);
            updateScrollWidgets();
        }
        super.render(g, mouseX, mouseY, partialTick);
        if (d == null) return;
        if (creationMode) drawCreationText(g); else drawMainText(g, d);
    }

    private void drawPanel(GuiGraphics g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xC0101010);
        g.renderOutline(x, y, w, h, 0xFF606060);
    }

    private void drawBar(GuiGraphics g, int x, int y, int w, int h, double progress, int color) {
        g.fill(x, y, x + w, y + h, 0xFF202020);
        int fill = (int) Math.round((w - 2) * Math.max(0.0, Math.min(1.0, progress)));
        g.fill(x + 1, y + 1, x + 1 + fill, y + h - 1, color);
        g.renderOutline(x, y, w, h, 0xFF808080);
    }

    /** 自動換行繪製，回傳下一行的 y。 */
    private int drawWrapped(GuiGraphics g, String text, int x, int y, int maxW, int color) {
        for (FormattedCharSequence line : this.font.split(Component.literal(text), maxW)) {
            g.drawString(this.font, line, x, y, color);
            y += 10;
        }
        return y;
    }

    // ---------------- 創角文字 ----------------
    private String creationHint() {
        if (raceLocked) return "你的種族已確定，請重新選擇職業 (確認後不可更改，除非再使用重製券)";
        if (classLocked) return "你的職業已確定，請選擇種族 (確認後不可更改)";
        return "種族與職業只能選擇一次！(之後可用重製券或管理員指令重置)";
    }

    private void drawCreationText(GuiGraphics g) {
        RpgSetting s = RpgSetting.get();
        int centerX = this.width / 2;
        g.drawCenteredString(this.font, Component.literal("創建角色"), centerX, 18, GOLD);
        g.drawCenteredString(this.font, Component.literal(creationHint()), centerX, 32, RED);
        g.drawCenteredString(this.font, Component.literal("— 種族 —"), centerX, 42, AQUA);
        g.drawCenteredString(this.font, Component.literal("— 職業 —"), centerX, 92, AQUA);

        int boxW = Math.min(this.width - 40, 400);
        int x = centerX - boxW / 2;
        int y = 134;

        RpgSetting.RaceDef race = RpgRules.NONE.equals(selRace) ? null : s.race(selRace);
        if (race != null) {
            y = drawWrapped(g, "【" + race.displayName() + "】" + EffectText.describeAll(race.effects(), 1.0),
                    x, y, boxW, GREEN);
            y += 6;
        } else {
            y = drawWrapped(g, "請選擇一個種族", x, y, boxW, GRAY) + 6;
        }

        if (!RpgRules.NONE.equals(selClass)) {
            y = drawWrapped(g, "【" + s.className(selClass) + "】經驗倍率", x, y, boxW, YELLOW);
            y = drawWrapped(g, String.format(Locale.ROOT, "戰鬥 %.1fx　飲食 %.1fx　挖礦 %.1fx　農業 %.1fx",
                    s.classMultiplier(selClass, XpSource.COMBAT),
                    s.classMultiplier(selClass, XpSource.FOOD),
                    s.classMultiplier(selClass, XpSource.MINING),
                    s.classMultiplier(selClass, XpSource.FARMING)), x, y, boxW, WHITE);
            if (s.classCustomEnabled()) {
                y = drawWrapped(g, "此職業等級上限：" + s.maxLevelFor(selClass), x, y, boxW, GRAY);
            }
            if (s.magicMultiplier(selClass) != 1.0) {
                drawWrapped(g, String.format(Locale.ROOT, "魔法傷害 x%.2f", s.magicMultiplier(selClass)),
                        x, y, boxW, GRAY);
            }
        } else {
            drawWrapped(g, "請選擇一個職業", x, y, boxW, GRAY);
        }
    }

    // ---------------- 主面板文字 ----------------
    private void drawMainText(GuiGraphics g, PlayerRpgData d) {
        RpgSetting s = RpgSetting.get();
        LocalPlayer player = Minecraft.getInstance().player;
        int innerW = colW - 16;

        // ===== 左欄：角色資訊 =====
        int x = colX(0) + 8;
        int y = top + 8;
        g.drawString(this.font, Component.literal("角色資訊"), x, y, GOLD);
        y += 16;
        y = drawWrapped(g, "名稱：" + (player == null ? "?" : player.getName().getString()), x, y, innerW, WHITE);
        g.drawString(this.font, Component.literal("種族：" + s.raceName(d.getRace())), x, y, WHITE);
        y += 12;
        g.drawString(this.font, Component.literal("職業：" + s.className(d.getPlayerClass())), x, y, WHITE);
        y += 16;

        String cls = d.getPlayerClass();
        int maxLv = s.maxLevelFor(cls);
        g.drawString(this.font, Component.literal("Lv. " + d.getLevel() + " / " + maxLv), x, y, GREEN);
        y += 12;
        if (d.getLevel() >= maxLv) {
            drawBar(g, x, y, innerW, 8, 1.0, 0xFFFFAA00);
            y += 12;
            g.drawString(this.font, Component.literal("已達滿級"), x, y, GOLD);
        } else {
            double req = s.requiredXp(cls, d.getLevel());
            drawBar(g, x, y, innerW, 8, d.getXp() / req, 0xFF55FF55);
            y += 12;
            g.drawString(this.font, Component.literal(String.format(Locale.ROOT, "%.0f / %.0f XP", d.getXp(), req)),
                    x, y, GRAY);
        }
        y += 18;
        g.drawString(this.font, Component.literal("美食圖鑑：" + d.getEatenFoods().size() + " 種"), x, y, YELLOW);

        // 經驗加倍券 (只有最高倍率倒數，其他倍率排隊等待)
        y += 18;
        int activeBoost = d.activeBoostMultiplier();
        if (activeBoost > 1) {
            int shown = Math.max(0, d.getBoostTicks(activeBoost) - d.ticksSinceCreated());
            g.drawString(this.font, Component.literal("經驗加倍：x" + activeBoost), x, y, GREEN);
            y += 12;
            g.drawString(this.font, Component.literal("剩餘 " + RpgFormat.formatTicks(shown)), x, y, WHITE);
            y += 12;
            for (int tier : PlayerRpgData.BOOST_TIERS) {
                if (tier != activeBoost && d.getBoostTicks(tier) > 0) {
                    g.drawString(this.font, Component.literal("待機 x" + tier + "：" + RpgFormat.formatTicks(d.getBoostTicks(tier))),
                            x, y, GRAY);
                    y += 12;
                }
            }
        } else {
            g.drawString(this.font, Component.literal("經驗加倍：無"), x, y, GRAY);
        }

        // ===== 中欄：屬性配點 (標題固定，內容可捲動) =====
        x = colX(1) + 8;
        g.drawString(this.font, Component.literal("屬性配點"), x, top + 8, GOLD);
        g.drawString(this.font, Component.literal("剩餘點數：" + d.getStatusPoints()), x, top + 22,
                d.getStatusPoints() > 0 ? AQUA : GRAY);
        g.drawString(this.font, Component.literal("Shift+點擊 = 一次 +5"), x, top + 33, GRAY);
        g.fill(colX(1) + 4, viewY(1) - 3, colX(1) + colW - 4, viewY(1) - 2, 0xFF404040);

        g.enableScissor(colX(1) + 1, viewY(1), colX(1) + colW - 1, viewY(1) + viewH(1));
        int offset = 0;
        for (Row r : rows) {
            int ry = viewY(1) + offset - scrollMid;
            g.drawString(this.font, Component.literal(r.name() + "：" + r.points()), x, ry + 8, WHITE);
            int ly = ry + 20;
            for (FormattedCharSequence line : r.perPoint()) {
                g.drawString(this.font, line, x, ly, GRAY);
                ly += 10;
            }
            for (FormattedCharSequence line : r.current()) {
                g.drawString(this.font, line, x, ly, GREEN);
                ly += 10;
            }
            offset += r.height();
        }
        g.disableScissor();
        drawScrollbar(g, 1);

        // ===== 右欄：熟練度 (標題固定，內容可捲動) =====
        x = colX(2) + 8;
        g.drawString(this.font, Component.literal("熟練度"), x, top + 8, GOLD);
        g.fill(colX(2) + 4, viewY(2) - 3, colX(2) + colW - 4, viewY(2) - 2, 0xFF404040);

        g.enableScissor(colX(2) + 1, viewY(2), colX(2) + colW - 1, viewY(2) + viewH(2));
        y = viewY(2) + 4 - scrollRight;
        for (String key : RpgRules.PROFS) {
            double total = d.getProficiencyExp(key);
            int lvl = s.profLevel(total);
            g.drawString(this.font, Component.literal(RpgRules.profDisplayName(key) + "　Lv. "
                    + lvl + " / " + s.profMaxLevel()), x, y, WHITE);
            y += 12;
            drawBar(g, x, y, innerW - 6, 8, s.profProgress(total), 0xFF55AAFF);
            y += 11;
            String detail = lvl >= s.profMaxLevel() ? "已滿級"
                    : String.format(Locale.ROOT, "%.0f / %.0f", total - s.profThreshold(lvl), s.profCost(lvl + 1));
            g.drawString(this.font, Component.literal(detail), x, y, GRAY);
            y += 12;
            g.drawString(this.font, Component.literal(profBonus(key, lvl, s.profBonusPerLevel(key))), x, y, GREEN);
            y += 32;
        }
        g.disableScissor();
        drawScrollbar(g, 2);
    }

    private static String profBonus(String key, int lvl, double perLevel) {
        String name = switch (key) {
            case RpgRules.MELEE -> "近戰傷害";
            case RpgRules.RANGED -> "遠程傷害";
            case RpgRules.MAGIC -> "魔法傷害";
            case RpgRules.CRAFT_LIFE -> "生活經驗";
            default -> key;
        };
        return name + " +" + EffectText.trim(lvl * perLevel * 100.0) + "%";
    }
}
