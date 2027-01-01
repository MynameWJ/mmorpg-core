package com.mmorpgcore.client;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

/** 面板共用的基底：固定虛擬座標排版 (視窗太小時整體縮小)、可點擊區域、捲動區與提示文字。 */
abstract class PanelScreen extends Screen {
    /** 可點擊區域，每次繪製時重建。 */
    protected record Hit(String id, int x, int y, int w, int h, Runnable action) {
        boolean has(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    protected static final int PAD = 6;
    /** 自動測試用：假裝滑鼠在這裡 (虛擬座標)，平常是 null。 */
    public static int[] pointer;

    protected final List<Hit> hits = new ArrayList<>();
    protected List<Component> tooltip;

    // 版面 (虛擬座標)
    protected int w;
    protected int h;
    protected int ox;
    protected int oy;
    protected float scale = 1;
    protected int mx;
    protected int my;

    // 捲動區
    protected int scroll;
    protected int scrollMax;
    protected int viewX;
    protected int viewY;
    protected int viewW;
    protected int viewH;
    protected boolean dragging;

    protected PanelScreen(Component title) {
        super(title);
    }

    /** 以虛擬座標繪製內容 (0,0 ~ w,h)，並登記可點擊區域。 */
    protected abstract void draw(GuiGraphics g);

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        w = Mth.clamp(this.width - 16, 400, 460);
        h = Mth.clamp(this.height - 12, 226, 250);
        scale = Math.min(1F, Math.min((this.width - 4F) / w, (this.height - 4F) / h));
        ox = Math.round((this.width - w * scale) / 2);
        oy = Math.round((this.height - h * scale) / 2);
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
        if (pointer != null) { mouseX = Math.round(ox + pointer[0] * scale); mouseY = Math.round(oy + pointer[1] * scale); }
        mx = (int) ((mouseX - ox) / scale);
        my = (int) ((mouseY - oy) / scale);
        hits.clear();
        tooltip = null;
        scrollMax = 0;

        g.pose().pushPose();
        g.pose().translate(ox, oy, 0);
        g.pose().scale(scale, scale, 1);
        Theme.panel(g, 0, 0, w, h, Theme.BG, Theme.BORDER);
        draw(g);
        g.pose().popPose();

        if (tooltip != null && !tooltip.isEmpty()) {
            List<FormattedCharSequence> lines = new ArrayList<>();
            for (Component c : tooltip) lines.addAll(this.font.split(Theme.tr(c), 220));
            g.renderTooltip(this.font, lines, mouseX, mouseY);
        }
    }

    // ------------------------------------------------------------------ 小元件
    protected boolean over(int x, int y, int bw, int bh) {
        return mx >= x && mx < x + bw && my >= y && my < y + bh;
    }

    protected void button(GuiGraphics g, String id, String label, int x, int y, int bw, int bh,
                        boolean active, int accent, Runnable action) {
        boolean hov = active && over(x, y, bw, bh);
        Theme.panel(g, x, y, bw, bh, hov ? Theme.BORDER : Theme.PANEL_HI,
                active ? (hov ? Theme.TEXT : accent) : Theme.PANEL_HI);
        Theme.slim(g, label, x + bw / 2, y + (bh - 8) / 2, bw - 4, active ? Theme.TEXT : Theme.DIM, 1);
        if (active) hits.add(new Hit(id, x, y, bw, bh, action));
    }

    /** enableScissor 不吃 pose 的縮放，所以自己換算成螢幕座標。 */
    protected void clip(GuiGraphics g, int x, int y, int cw, int ch) {
        g.enableScissor((int) Math.floor(ox + x * scale), (int) Math.floor(oy + y * scale),
                (int) Math.ceil(ox + (x + cw) * scale), (int) Math.ceil(oy + (y + ch) * scale));
    }

    /** 宣告捲動區並畫出捲軸，呼叫後請自行 clip。 */
    protected void scrollArea(GuiGraphics g, int x, int y, int cw, int ch, int contentH) {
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

    protected int thumb() {
        return Math.max(16, viewH * viewH / (viewH + scrollMax));
    }

    // ------------------------------------------------------------------ 輸入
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

    protected void dragTo(double vy) {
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
