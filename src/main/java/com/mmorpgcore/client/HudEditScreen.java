package com.mmorpgcore.client;

import com.mmorpgcore.client.HudLayout.Place;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;

/** 調整畫面上個人與組隊顯示：畫面變暗，拖動換位置，拖右下角或滾輪改大小，按確定才存。 */
public final class HudEditScreen extends Screen {
    private static final int BW = 74, BH = 18, GRIP = 9;
    private static final String[] NAMES = {"個人", "組隊"}, BUTTONS = {"還原預設", "取消", "確定"};

    private final Screen back;
    private final Place[] places = {HudLayout.self, HudLayout.party};
    private int held = -1; // 正在拖哪一塊
    private boolean resizing;
    private double offX, offY;

    public HudEditScreen(Screen back) {
        super(Theme.lit("調整畫面位置"));
        this.back = back;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) { g.fill(0, 0, width, height, 0xB4000000); }

    /** 這一塊目前的左上角、寬高 (螢幕座標)。 */
    public double[] box(int i) {
        double[] self = RpgHud.box(places[0], 0, width, height, null);
        return i == 0 ? self : RpgHud.box(places[1], 1, width, height, self);
    }

    private int buttonX(int i) { return width / 2 - (BW * 3 + 12) / 2 + i * (BW + 6); }
    private int buttonY() { return height / 2 + 14; }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int hot = held >= 0 ? held : button(mouseX, mouseY) >= 0 ? -1 : at(mouseX, mouseY);
        for (int i = 0; i < 2; i++) {
            double[] b = box(i);
            g.pose().pushPose();
            g.pose().translate(b[0], b[1], 0);
            g.pose().scale(places[i].scale(), places[i].scale(), 1);
            if (i == 0) RpgHud.sampleSelf(g);
            else RpgHud.sampleParty(g);
            g.pose().popPose();
            int x = (int) b[0], y = (int) b[1], r = (int) Math.ceil(b[0] + b[2]), d = (int) Math.ceil(b[1] + b[3]), color = i == hot ? Theme.GOLD : Theme.SUB;
            g.renderOutline(x - 1, y - 1, r - x + 2, d - y + 2, color);
            g.fill(r - 5, d - 5, r + 1, d + 1, color); // 右下角：拉大小
            String tag = NAMES[i] + " " + Math.round(places[i].scale() * 100) + "%";
            int tw = Theme.width(tag) + 6, ty = d + 13 <= height ? d + 1 : y - 13, tx = Mth.clamp(x - 1, 0, width - tw);
            g.fill(tx, ty, tx + tw, ty + 12, 0xD0131722);
            Theme.text(g, tag, tx + 3, ty + 2, color);
        }
        int cx = width / 2, y = buttonY();
        Theme.panel(g, cx - 125, y - 42, 250, 68, Theme.BG, Theme.BORDER);
        Theme.center(g, "拖動方框可以換位置", cx, y - 34, Theme.TEXT);
        Theme.center(g, "拖右下角，或指著方框滾滑鼠滾輪，可以改大小", cx, y - 20, Theme.SUB);
        for (int i = 0; i < 3; i++) {
            boolean hov = held < 0 && button(mouseX, mouseY) == i;
            Theme.panel(g, buttonX(i), y, BW, BH, hov ? Theme.BORDER : Theme.PANEL_HI, hov ? Theme.TEXT : i == 2 ? Theme.GOLD : Theme.BORDER);
            Theme.center(g, BUTTONS[i], buttonX(i) + BW / 2, y + 5, Theme.TEXT);
        }
    }

    private int button(double mx, double my) {
        for (int i = 0; i < 3; i++) if (mx >= buttonX(i) && mx < buttonX(i) + BW && my >= buttonY() && my < buttonY() + BH) return i;
        return -1;
    }

    private boolean grip(int i, double mx, double my) {
        double[] b = box(i);
        double r = b[0] + b[2], d = b[1] + b[3];
        return mx >= r - GRIP && mx <= r + 3 && my >= d - GRIP && my <= d + 3;
    }

    private int at(double mx, double my) {
        for (int i = 1; i >= 0; i--) {
            double[] b = box(i);
            if (grip(i, mx, my) || mx >= b[0] && mx < b[0] + b[2] && my >= b[1] && my < b[1] + b[3]) return i;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int mouse) {
        if (mouse != 0) return super.mouseClicked(mx, my, mouse);
        int press = button(mx, my);
        if (press >= 0) {
            Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
            if (press == 0) places[0] = places[1] = Place.AUTO;
            else {
                if (press == 2) {
                    HudLayout.self = places[0];
                    HudLayout.party = places[1];
                    HudLayout.save();
                }
                onClose();
            }
            return true;
        }
        held = at(mx, my);
        if (held < 0) return true;
        resizing = grip(held, mx, my);
        double[] b = box(held);
        offX = mx - (resizing ? b[0] + b[2] : b[0]);
        offY = my - (resizing ? b[1] + b[3] : b[1]);
        return true;
    }

    @Override
    public boolean mouseDragged(double mx, double my, int mouse, double dx, double dy) {
        if (held < 0 || mouse != 0) return super.mouseDragged(mx, my, mouse, dx, dy);
        double[] b = box(held);
        if (resizing) resize(held, (float) Math.max((mx - offX - b[0]) / RpgHud.WIDTH, (my - offY - b[1]) / RpgHud.height(held)), b);
        else put(held, mx - offX, my - offY, places[held].scale());
        return true;
    }

    @Override
    public boolean mouseReleased(double mx, double my, int mouse) {
        held = -1;
        return super.mouseReleased(mx, my, mouse);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int i = held >= 0 ? held : at(mx, my);
        if (i < 0 || sy == 0) return false;
        resize(i, Math.round(places[i].scale() * 20 + Math.signum(sy)) / 20F, box(i));
        return true;
    }

    /** 左上角不動；放不下時最大只到塞滿畫面。 */
    private void resize(int i, float scale, double[] b) {
        float fit = (float) Math.min(width / (double) RpgHud.WIDTH, height / (double) RpgHud.height(i));
        put(i, b[0], b[1], Mth.clamp(scale, HudLayout.MIN, Math.max(HudLayout.MIN, Math.min(HudLayout.MAX, fit))));
    }

    private void put(int i, double x, double y, float scale) {
        double freeX = Math.max(1, width - RpgHud.WIDTH * scale), freeY = Math.max(1, height - RpgHud.height(i) * scale);
        if (i == 0 && places[1].auto()) { // 個人移走時，組隊留在原地，不會跟著跳
            double[] p = box(1);
            put(1, p[0], p[1], places[1].scale());
        }
        places[i] = new Place(Mth.clamp(x / freeX, 0, 1), Mth.clamp(y / freeY, 0, 1), scale);
    }

    @Override
    public void onClose() { Minecraft.getInstance().setScreen(back); }

    /** 自動測試用：按鈕的中心位置。 */
    public double[] buttonAt(int i) { return new double[] {buttonX(i) + BW / 2.0, buttonY() + BH / 2.0}; }
}
