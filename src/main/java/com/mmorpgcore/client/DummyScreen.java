package com.mmorpgcore.client;

import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.entity.TrainingDummy;
import com.mmorpgcore.network.DummyPayload;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

/** 訓練假人的設定畫面：等級、裝備、歸零、收回。 */
public final class DummyScreen extends PanelScreen {
    private final TrainingDummy dummy;

    private DummyScreen(TrainingDummy dummy) {
        super(Component.literal("訓練假人"));
        this.dummy = dummy;
    }

    public static void open(TrainingDummy dummy) { Minecraft.getInstance().setScreen(new DummyScreen(dummy)); }

    @Override
    protected void init() {
        w = 280;
        h = 142;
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
        int mine = minecraft.player.getData(ModAttachments.PLAYER_DATA).getLevel(), lv = dummy.dummyLevel();
        Theme.text(g, "訓練假人", 10, 9, Theme.GOLD);
        Theme.right(g, dummy.info().isEmpty() ? "打牠會顯示傷害" : dummy.info(), w - 10, 9, Theme.SUB);

        Theme.text(g, "等級", 10, 33, Theme.SUB);
        int[] step = {-10, -1, 1, 10};
        int[] at = {42, 74, 148, 180};
        for (int i = 0; i < 4; i++) {
            int d = step[i];
            button(g, "lv" + d, (d > 0 ? "+" : "") + d, at[i], 28, 28, 18, true, Theme.BORDER, () -> send(DummyPayload.LEVEL, Mth.clamp(dummy.dummyLevel() + d, 1, Integer.MAX_VALUE)));
        }
        Theme.center(g, "Lv." + lv, 125, 33, Theme.TEXT);
        button(g, "same", "同我等級", 214, 28, 56, 18, lv != mine, Theme.BLUE, () -> send(DummyPayload.LEVEL, mine));

        Theme.text(g, "裝備", 10, 59, Theme.SUB);
        for (int i = 0; i < TrainingDummy.ARMOR.length; i++) {
            int n = i;
            button(g, "armor" + i, TrainingDummy.ARMOR[i], 42 + i * 46, 54, 44, 18, true, dummy.armor() == i ? Theme.GOLD : Theme.PANEL_HI, () -> send(DummyPayload.ARMOR, n));
        }

        String note = lv > mine ? "牠比你高 " + (lv - mine) + " 級，你的傷害會被等級壓制" : "等級沒有比你高，不會被壓制";
        Theme.text(g, note, 10, 82, lv > mine ? Theme.RED : Theme.GREEN);
        Theme.text(g, "不給經驗與熟練度，也不算進隊伍傷害", 10, 96, Theme.DIM);

        button(g, "reset", "傷害歸零", 10, 114, 84, 18, true, Theme.BORDER, () -> send(DummyPayload.RESET, 0));
        button(g, "pickup", "收回", 98, 114, 84, 18, true, Theme.RED, () -> { send(DummyPayload.PICK_UP, 0); onClose(); });
        button(g, "close", "完成", 186, 114, 84, 18, true, Theme.GREEN, this::onClose);
        if (over(98, 114, 84, 18)) tooltip = List.of(Component.literal("變回道具放進背包，也可以空手蹲下右鍵"));
    }
}
