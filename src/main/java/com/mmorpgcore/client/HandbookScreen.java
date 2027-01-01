package com.mmorpgcore.client;

import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.network.PartyPayload;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgRules;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** 冒險手冊：左邊章節、右邊內容。數字都讀伺服器目前的設定，改了設定手冊也會跟著變。 */
public final class HandbookScreen extends PanelScreen {
    private enum Page {
        GOALS("冒險目標", "talent"), START("開始冒險", RpgRules.HUMAN), CLASSES("種族與主職", RpgRules.WARRIOR), STATS("配點與熟練", "STR"), JOBS("副職", RpgRules.CRAFT_LIFE),
        MOBS("怪物與 Boss", RpgRules.ASSASSIN), PARTY("組隊", RpgRules.PRIEST), GEAR("裝備與飾品", RpgRules.GUARDIAN), ITEMS("道具", RpgRules.FISHER), COMMANDS("按鍵與指令", RpgRules.INT);

        final String title, icon;
        Page(String title, String icon) { this.title = title; this.icon = icon; }
    }

    /** 一行內容：icon = 左邊的小圖；done = 目標的完成度 (小於 0 = 不是目標)。 */
    private record Line(String text, int color, String icon, double done, String note) {}

    private static Page page = Page.GOALS;
    private final Screen back;
    private final List<Line> out = new ArrayList<>();

    private HandbookScreen(Screen back) {
        super(Component.translatable("item.mmorpgcore.handbook"));
        this.back = back;
    }

    public static void open() { open(null); }
    static void open(Screen back) { Minecraft.getInstance().setScreen(new HandbookScreen(back)); }

    @Override
    public void onClose() { Minecraft.getInstance().setScreen(back); }

    @Override
    protected void draw(GuiGraphics g) {
        int side = 98;
        Theme.text(g, "冒險手冊", PAD + 2, 8, Theme.GOLD);
        Page[] all = Page.values();
        int gap = Math.min(21, (h - 24 - PAD) / all.length);
        for (int i = 0; i < all.length; i++) {
            Page p = all[i];
            int y = 22 + i * gap;
            boolean on = p == page;
            Theme.panel(g, PAD, y, side, gap - 1, on || over(PAD, y, side, gap - 1) ? Theme.PANEL_HI : Theme.PANEL, on ? Theme.GOLD : Theme.BORDER);
            Theme.icon(g, p.icon, PAD + 4, y + (gap - 15) / 2, 14);
            Theme.slim(g, p.title, PAD + 22, y + (gap - 9) / 2, side - 26, on ? Theme.GOLD : Theme.TEXT, 0);
            hits.add(new Hit("book_" + p.name(), PAD, y, side, gap - 1, () -> { page = p; scroll = 0; }));
        }
        int x = PAD * 2 + side, cw = w - x - PAD, top = 22, ch = h - top - PAD;
        button(g, "book_close", back == null ? "闔上" : "返回", w - PAD - 46, 5, 46, 14, true, Theme.BORDER, this::onClose);
        Theme.panel(g, x, top, cw, ch, Theme.PANEL, Theme.BORDER);

        out.clear();
        write(Minecraft.getInstance().player.getData(ModAttachments.PLAYER_DATA));
        int tw = cw - 26;
        List<List<FormattedCharSequence>> split = new ArrayList<>();
        int total = 4;
        for (Line l : out) {
            int left = l.icon != null ? 24 : l.done >= 0 ? 16 : 0;
            List<FormattedCharSequence> s = this.font.split(Theme.lit(l.text), tw - left - (l.note == null ? 0 : Theme.width(l.note) + 6));
            split.add(s);
            total += height(l, s);
        }
        scrollArea(g, x + 4, top + 4, cw - 8, ch - 8, total);
        clip(g, x + 4, top + 4, cw - 8, ch - 8);
        int y = top + 8 - scroll;
        for (int i = 0; i < out.size(); i++) {
            Line l = out.get(i);
            List<FormattedCharSequence> s = split.get(i);
            int tx = x + 10, hgt = height(l, s);
            if (l.icon != null) {
                Theme.icon(g, l.icon, tx, y, 18);
                tx += 24;
            } else if (l.done >= 0) {
                boolean done = l.done >= 1;
                Theme.round(g, tx, y, 9, 9, done ? Theme.GREEN : Theme.BORDER);
                if (!done) Theme.round(g, tx + 1, y + 1, 7, 7, Theme.SLOT);
                tx += 16;
            }
            int ty = l.icon != null && s.size() == 1 ? y + 5 : y;
            for (int k = 0; k < s.size(); k++) g.drawString(this.font, s.get(k), tx, ty + k * 10, l.done >= 1 ? Theme.GREEN : l.color, false);
            if (l.note != null) Theme.right(g, l.note, x + cw - 14, y, l.done >= 1 ? Theme.GREEN : Theme.SUB);
            if (l.done > 0 && l.done < 1) Theme.bar(g, tx, y + s.size() * 10 + 1, tw - 16, 4, l.done, Theme.GOLD);
            y += hgt;
        }
        g.disableScissor();
    }

    private static int height(Line l, List<FormattedCharSequence> s) { return Math.max(l.icon != null ? 22 : 0, s.size() * 10 + (l.color == Theme.GOLD ? 5 : 4) + (l.done > 0 && l.done < 1 ? 5 : 0)); }

    // ------------------------------------------------------------------ 內容
    private void head(String t) { if (!out.isEmpty()) out.add(new Line("", Theme.TEXT, null, -1, null)); out.add(new Line(t, Theme.GOLD, null, -1, null)); }
    private void say(String t) { out.add(new Line(t, Theme.TEXT, null, -1, null)); }
    private void note(String t) { out.add(new Line(t, Theme.SUB, null, -1, null)); }
    private void item(String icon, String t) { out.add(new Line(t, Theme.TEXT, icon, -1, null)); }
    private void goal(String t, double now, double need) {
        double done = Math.min(1, Math.max(0, now / need));
        out.add(new Line(t, Theme.TEXT, null, done, need <= 1 ? null : EffectText.trim(Math.min(now, need)) + " / " + EffectText.trim(need)));
    }

    private void write(PlayerRpgData d) {
        RpgSetting s = RpgSetting.get();
        String key = KeybindHandler.OPEN_STATUS.getTranslatedKeyMessage().getString();
        int max = s.maxLevel();
        switch (page) {
            case GOALS -> {
                head("照著做，很快就上手");
                int chosen = 0;
                for (String id : new String[] {d.getRace(), d.getPlayerClass(), d.getFocus()}) if (!RpgRules.NONE.equals(id)) chosen++;
                goal("選好種族、主職與副職專精", chosen, 3);
                goal("用掉第一個屬性點", d.spentPoints(), 1);
                int skill = 0, job = 0;
                for (String p : s.activeProfs()) skill = Math.max(skill, d.getProficiencyLevel(p));
                for (String j : RpgRules.JOBS) job = Math.max(job, s.jobLevel(d, j));
                goal("升到 10 級", d.getLevel(), Math.min(10, max));
                goal("任一熟練度練到 10 級", skill, 10);
                goal("任一副職練到 10 級", job, 10);
                goal("品嚐 10 種料理", d.getEatenFoods().size(), 10);
                if (s.partyEnabled()) goal("加入一支隊伍", PartyPayload.current.members().size() > 1 ? 1 : 0, 1);
                if (max > 30) goal("升到 30 級", d.getLevel(), 30);
                goal("升到最高等級", d.getLevel(), max);
                head("還想挑戰更多");
                say("按 L 打開成就頁，裡面有更多目標，還有每個主職專屬的挑戰。");
            }
            case START -> {
                head("三步開始");
                say("第一步：按 " + key + " 打開角色面板。");
                say("第二步：選種族、主職和副職專精。三頁都能先看，按下「確定，開始冒險」才會定下來。");
                say("第三步：出去打怪！打怪會升級，升級會拿到屬性點。");
                head("面板有什麼");
                say("屬性：分配點數。整體：看你所有的加成從哪裡來。");
                say("主職、副職：看能力和下一個解鎖的等級。熟練：武器用得越多越強。隊伍：找朋友一起打。");
                note("選錯了也不用重開，用重製券就能重選。");
            }
            case CLASSES -> {
                head("種族");
                for (String id : RpgRules.RACES) item(id, s.raceName(id) + "：" + RpgStatusScreen.tagline(id));
                head("主職");
                for (String id : s.activeClasses()) item(id, s.className(id) + "：" + RpgStatusScreen.tagline(id));
                if (!s.activeClasses().contains(RpgRules.MAGE)) note("法師要安裝鐵魔法或新生魔藝才會出現。");
                if (!s.activeClasses().contains(RpgRules.GUNNER)) note("神槍手要安裝 TaC Zero 才會出現。");
                say("主職的能力會隨等級自動解鎖，打開面板的主職頁就看得到。");
            }
            case STATS -> {
                head("每 1 點的效果");
                for (RpgSetting.StatDef st : s.stats()) item(st.id(), st.displayName() + "：" + String.join("、", EffectText.statLines(st.effects(), 1)));
                note("同一種屬性點太多，後面的傷害加成會變少，可以分一些給別的屬性。");
                head("熟練度");
                say("用哪一類武器打怪，那一類的熟練度就會上升，傷害也跟著提高。換武器不會歸零。");
            }
            case JOBS -> {
                head("四個都能練");
                for (String id : RpgRules.JOBS) item(id, s.jobName(id) + "：" + RpgStatusScreen.tagline(id) + "。" + RpgStatusScreen.jobHint(id));
                say("專精的副職最高 " + s.jobFocusMax() + " 級，其他的最高 " + s.jobOtherMax() + " 級。");
                note("自己放的礦石、用絲綢之觸挖的礦不算經驗。");
            }
            case MOBS -> {
                head("看清楚等級再打");
                say("怪物頭上的 [Lv.] 就是牠的等級。等級比你高的怪，你打牠比較不痛，牠打你比較痛。");
                say("菁英怪和 Boss 比一般怪更強，建議找隊友一起打。");
                head("練習");
                say("用羊毛、木棒和乾草捆可以做訓練假人。右鍵能調等級和裝備，打牠會顯示每一下和每秒的傷害。");
            }
            case PARTY -> {
                head("一起打比較快");
                say("在面板的隊伍頁邀請線上玩家，最多 " + s.partyMaxSize() + " 人。");
                say("同一個維度、" + EffectText.trim(s.partyRange()) + " 格內的隊友會一起分經驗，人越多總經驗越高。");
                say("隊長可以開關友傷、改經驗分法、踢人和轉讓隊長。");
                head("分工");
                item(RpgRules.GUARDIAN, "守護者會幫附近的隊友扛傷害。");
                item(RpgRules.PRIEST, "牧師戰鬥中會自動補附近的隊友。");
                item(RpgRules.CHEF, "廚師 30 級後，蹲下右鍵可以把料理的效果分給隊友。");
                note("打完 Boss，隊伍頁的傷害總表會列出每個人的傷害。");
            }
            case GEAR -> {
                head("裝備");
                say("任何裝備都能穿。超過你目前等級太多的裝備只會發揮一部分，升級後就會慢慢發揮全力。");
                head("飾品");
                say("其他模組的飾品會讓你變強，但全部加起來有上限，戴再多也不會無限疊。沒戴也不會吃虧。");
                note("想知道哪件裝備加了多少，打開面板的整體頁，把滑鼠放在數字上。");
            }
            case ITEMS -> {
                head("重製券");
                say("種族、主職、屬性點各有一種重製券，右鍵使用。等級和熟練度都會保留。");
                head("經驗加倍券");
                say("右鍵使用，30 分鐘內經驗加倍。同時用好幾種時，只有倍率最高的會倒數。");
                note("這些券可以合成，也可能在寶箱裡找到，要看伺服器的設定。");
                head("這本手冊");
                say("弄丟了可以用一本書和一顆青金石再做一本，或直接從角色面板打開。");
            }
            case COMMANDS -> {
                head("按鍵");
                say(key + "　角色面板");
                say("L　成就與挑戰");
                head("指令");
                say("/rpg party invite　邀請玩家組隊");
                say("/rpg party accept　接受邀請");
                say("/rpg party leave　離開隊伍");
                if (Minecraft.getInstance().player.hasPermissions(2)) {
                    say("/rpg admin　管理介面 (管理員)");
                    say("/rpg admin help　所有管理指令 (管理員)");
                }
                note("畫面上的血條和等級條可以搬位置：角色面板左下角的「調整畫面位置」。");
            }
        }
    }

    /** 自動測試用：目前這頁的行數。 */
    public int lineCount() { return out.size(); }
}
