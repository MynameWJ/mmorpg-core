package com.mmorpgcore.client;

import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.entity.TrainingDummy;
import com.mmorpgcore.network.DummyPayload;
import com.mmorpgcore.util.ModCompat;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/** 訓練假人的設定畫面：等級、裝備、歸零、收回。 */
public final class DummyScreen extends PanelScreen {
    private final TrainingDummy dummy;

    private static final int BAR_X = 44, BAR_Y = 54, BAR_W = 224;
    /** 正在拖等級條時的等級，0 = 沒在拖。 */
    private int pulled;

    /** 沒有飾品模組時，一般怪與 Boss 沒有差別，不顯示。 */
    private static boolean trinkets() { return ModCompat.isLoaded("curios") || ModCompat.isLoaded("accessories"); }

    private DummyScreen(TrainingDummy dummy) {
        super(Theme.lit("訓練假人"));
        this.dummy = dummy;
    }

    public static void open(TrainingDummy dummy) { Minecraft.getInstance().setScreen(new DummyScreen(dummy)); }

    @Override
    protected void init() {
        w = 280;
        h = trinkets() ? 188 : 164;
        scale = Math.min(1F, Math.min((this.width - 4F) / w, (this.height - 4F) / h));
        ox = Math.round((this.width - w * scale) / 2);
        oy = Math.round((this.height - h * scale) / 2);
    }

    @Override
    public void tick() {
        if (dummy.isRemoved() || minecraft.player == null || minecraft.player.distanceTo(dummy) > 10) onClose();
    }

    private void send(int action, int value) { PacketDistributor.sendToServer(new DummyPayload(dummy.getId(), action, value)); }

    @Override
    protected void draw(GuiGraphics g) {
        int mine = minecraft.player.getData(ModAttachments.PLAYER_DATA).getLevel(), lv = pulled > 0 ? pulled : dummy.dummyLevel();
        Theme.text(g, "訓練假人", 10, 9, Theme.GOLD);
        Theme.slim(g, dummy.info().isEmpty() ? "打牠會顯示傷害" : dummy.info(), w - 10, 9, w - 24 - Theme.width("訓練假人"), Theme.SUB, 2);

        Theme.text(g, "等級", 10, 33, Theme.SUB);
        int[] step = {-10, -1, 1, 10};
        int[] at = {42, 74, 148, 180};
        for (int i = 0; i < 4; i++) {
            int d = step[i];
            button(g, "lv" + d, (d > 0 ? "+" : "") + d, at[i], 28, 28, 18, true, Theme.BORDER, () -> send(DummyPayload.LEVEL, Mth.clamp(dummy.dummyLevel() + d, TrainingDummy.MIN_LEVEL, TrainingDummy.MAX_LEVEL)));
        }
        Theme.center(g, "Lv." + lv, 125, 33, Theme.TEXT);
        button(g, "same", "同我等級", 214, 28, 56, 18, lv != mine, Theme.BLUE, () -> send(DummyPayload.LEVEL, mine));

        int knob = BAR_X + Math.round((lv - TrainingDummy.MIN_LEVEL) * (float) BAR_W / (TrainingDummy.MAX_LEVEL - TrainingDummy.MIN_LEVEL));
        Theme.round(g, BAR_X, BAR_Y + 3, BAR_W, 4, Theme.SLOT);
        Theme.round(g, BAR_X, BAR_Y + 3, Math.max(1, knob - BAR_X), 4, Theme.BLUE);
        Theme.round(g, knob - 3, BAR_Y, 6, 10, pulled > 0 || onBar(mx, my) ? Theme.TEXT : Theme.SUB);
        if (onBar(mx, my)) tooltip = List.of(Theme.lit("拖動調整等級，" + TrainingDummy.MIN_LEVEL + "～" + TrainingDummy.MAX_LEVEL + " 級"));

        int y = 72;
        if (trinkets()) {
            Theme.text(g, "類型", 10, y + 5, Theme.SUB);
            button(g, "normal", "一般怪", 42, y, 113, 18, true, dummy.boss() ? Theme.PANEL_HI : Theme.GOLD, () -> send(DummyPayload.BOSS, 0));
            button(g, "boss", "Boss", 157, y, 113, 18, true, dummy.boss() ? Theme.GOLD : Theme.PANEL_HI, () -> send(DummyPayload.BOSS, 1));
            if (over(42, y, 113, 18)) tooltip = List.of(Theme.lit(OverviewText.admin() ? "照打一般怪與菁英怪的規則算，飾品傷害打折比較少" : "當成一般怪打"));
            if (over(157, y, 113, 18)) tooltip = List.of(Theme.lit(OverviewText.admin() ? "照打 Boss 的規則算，飾品傷害打折比較多" : "當成 Boss 打"));
            y += 24;
        }
        Theme.text(g, "裝備", 10, y + 5, Theme.SUB);
        for (int i = 0; i < TrainingDummy.ARMOR.length; i++) {
            int n = i;
            button(g, "armor" + i, TrainingDummy.ARMOR[i], 42 + i * 46, y, 44, 18, true, dummy.armor() == i ? Theme.GOLD : Theme.PANEL_HI, () -> send(DummyPayload.ARMOR, n));
        }

        String note = lv > mine ? "牠比你高 " + (lv - mine) + " 級，你的傷害會被等級壓制" : "等級沒有比你高，不會被壓制";
        Theme.slim(g, note, 10, y + 28, w - 20, lv > mine ? Theme.RED : Theme.GREEN, 0);
        Theme.slim(g, "不給經驗與熟練度，也不算進隊伍傷害", 10, y + 42, w - 20, Theme.DIM, 0);

        button(g, "reset", "傷害歸零", 10, y + 62, 84, 18, true, Theme.BORDER, () -> send(DummyPayload.RESET, 0));
        button(g, "pickup", "收回", 98, y + 62, 84, 18, true, Theme.RED, () -> { send(DummyPayload.PICK_UP, 0); onClose(); });
        button(g, "close", "完成", 186, y + 62, 84, 18, true, Theme.GREEN, this::onClose);
        if (over(98, y + 62, 84, 18)) tooltip = List.of(Theme.lit("變回道具放進背包，也可以空手蹲下右鍵"));
    }

    // ------------------------------------------------------------------ 等級條
    private static boolean onBar(double x, double y) { return x >= BAR_X - 4 && x <= BAR_X + BAR_W + 4 && y >= BAR_Y - 2 && y < BAR_Y + 12; }

    private void pull(double mouseX) {
        double at = Mth.clamp(((mouseX - ox) / scale - BAR_X) / BAR_W, 0, 1);
        int lv = TrainingDummy.MIN_LEVEL + (int) Math.round(at * (TrainingDummy.MAX_LEVEL - TrainingDummy.MIN_LEVEL));
        if (lv != pulled) send(DummyPayload.LEVEL, lv);
        pulled = lv;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0 || !onBar((mouseX - ox) / scale, (mouseY - oy) / scale)) return super.mouseClicked(mouseX, mouseY, button);
        pull(mouseX);
        return true;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (pulled == 0) return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
        pull(mouseX);
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        pulled = 0;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    /** 自動測試用：用真的滑鼠動作把等級條從一處拖到另一處 (0～1)。 */
    public void drag(double from, double to) {
        double y = oy + (BAR_Y + 5) * scale, a = ox + (BAR_X + BAR_W * from) * scale, b = ox + (BAR_X + BAR_W * to) * scale;
        mouseClicked(a, y, 0);
        mouseDragged(b, y, 0, b - a, 0);
        mouseReleased(b, y, 0);
    }
}
